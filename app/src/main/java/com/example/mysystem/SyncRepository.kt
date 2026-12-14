package com.example.mysystem

import android.content.ContentValues
import android.database.sqlite.SQLiteConstraintException
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.Instant

internal val syncTables = listOf("notes", "study_plans", "study_sessions", "session_feedbacks",
    "adventure_templates", "adventure_logs", "reminders", "weekly_reviews", "media_attachments")
private val localColumns = setOf("revision", "device_id", "created_at", "updated_at", "sync_status", "transfer_status")
internal val syncHashPattern = Regex("[0-9a-f]{64}")
internal fun ByteArray.syncHex(): String = buildString(size * 2) {
    val alphabet = "0123456789abcdef"
    for (byte in this@syncHex) {
        append(alphabet[(byte.toInt() and 255) ushr 4])
        append(alphabet[byte.toInt() and 15])
    }
}

// Dart jsonEncode preserves Unicode, does not escape '/', and distinguishes 1.0 from 1.
internal fun syncJson(value: Any?): String = when (value) {
    null, JSONObject.NULL -> "null"
    is JSONObject -> syncJson(value.syncMap())
    is JSONArray -> syncJson((0 until value.length()).map(value::get))
    is Map<*, *> -> value.entries.joinToString(",", "{", "}") { syncJson(it.key.toString()) + ":" + syncJson(it.value) }
    is Iterable<*> -> value.joinToString(",", "[", "]") { syncJson(it) }
    is Boolean, is Long, is Int, is Short -> value.toString()
    is Double, is Float -> {
        val number = (value as Number).toDouble()
        require(number.isFinite())
        if (number == 0.0) number.toString() else {
            val decimal = BigDecimal.valueOf(number).stripTrailingZeros()
            val exponent = decimal.precision() - 1 - decimal.scale()
            if (exponent in -6..20) decimal.toPlainString().let { if ('.' in it) it else "$it.0" }
            else decimal.movePointLeft(exponent).toPlainString() + "e" + (if (exponent >= 0) "+" else "") + exponent
        }
    }
    is String -> buildString {
        append('"')
        for ((i, c) in value.withIndex()) when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\t' -> append("\\t")
            '\n' -> append("\\n")
            '\u000c' -> append("\\f")
            '\r' -> append("\\r")
            else -> {
                val unmatched = (c.isHighSurrogate() && value.getOrNull(i + 1)?.isLowSurrogate() != true) ||
                    (c.isLowSurrogate() && value.getOrNull(i - 1)?.isHighSurrogate() != true)
                if (c.code < 32 || unmatched) append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }
    else -> error("不支持的同步字段类型")
}

internal fun JSONObject.syncMap(): Row = keys().asSequence().associateWith { key ->
    get(key).takeUnless { it === JSONObject.NULL }
}

internal fun syncDigest(table: String, row: Row): String {
    val values = row.toSortedMap()
    values.keys.removeAll(localColumns)
    if (table == "session_feedbacks") values.remove("position")
    if (table == "reminders" && values["alarm_status"] !in listOf("completed", "cancelled"))
        values["alarm_status"] = "active"
    return MessageDigest.getInstance("SHA-256").digest(syncJson(values).toByteArray()).syncHex()
}

internal data class SyncSnapshot(val rows: Map<String, Row>, val hashes: Map<String, String>) {
    fun patches(known: Map<String, String>, base: Map<String, String>): List<Row> =
        rows.filterKeys { hashes[it] != known[it] && hashes[it] != base[it] }.map { (key, row) ->
            mapOf("table" to key.substringBefore('/'), "row" to row, "base" to base[key])
        }
}

internal fun JSONObject.stringMap() = keys().asSequence().associateWith { getString(it) }

internal class SyncRepository(private val store: AppDb) {
    private val columnSets by lazy {
        syncTables.associateWith { table -> store.query("PRAGMA table_info($table)").map { it["name"] }.toSet() }
    }

    fun snapshot(): SyncSnapshot {
        val rows = mutableMapOf<String, Row>()
        val hashes = mutableMapOf<String, String>()
        for (table in syncTables) for (row in store.query("SELECT * FROM $table")) {
            val key = "$table/${row["id"]}"
            rows[key] = row
            hashes[key] = syncDigest(table, row)
        }
        return SyncSnapshot(rows, hashes)
    }

    private fun peer(id: String) = store.query("SELECT * FROM sync_peers WHERE peer_device_id=? AND deleted_at IS NULL", arrayOf(id)).singleOrNull()
    fun bind(id: String) = store.tx {
        if (peer(id) == null) store.insert("sync_peers", mapOf("peer_device_id" to id,
            "name" to "Windows 电脑", "paired_at" to Instant.now().toString(), "cursor" to "{}"))
        Unit
    }
    fun bases(id: String) = JSONObject(peer(id)?.get("cursor") as? String ?: "{}").stringMap()

    fun live(table: String, id: String): Row? {
        require(table in syncTables)
        return store.query("SELECT * FROM $table WHERE id=?", arrayOf(id)).singleOrNull()
    }

    fun conflicts() = store.query("SELECT * FROM sync_conflicts WHERE deleted_at IS NULL AND resolved_at IS NULL AND sync_status='conflict'")
        .filter { it["entity_type"] in syncTables }

    private fun contentValues(row: Row) = ContentValues().apply {
        for ((key, value) in row) when (value) {
            null -> putNull(key)
            is String -> put(key, value)
            is Number -> if (value is Double || value is Float) put(key, value.toDouble()) else put(key, value.toLong())
            else -> error("不支持的数据库字段")
        }
    }

    private fun write(table: String, old: Row?, remote: Row): Boolean {
        require(remote.keys == columnSets.getValue(table)) { "两端的数据表版本不一致" }
        val row = remote.toMutableMap()
        row["sync_status"] = "synced"
        if (table == "media_attachments") {
            validateMedia(row)
            row["transfer_status"] = "local_only"
        }
        if (table == "reminders" && row["alarm_status"] !in listOf("completed", "cancelled"))
            row["alarm_status"] = "pending_phone_sync"
        if (old == null) {
            if (table == "session_feedbacks") {
                val session = row["session_id"] as String
                val occupied = store.query("SELECT id FROM session_feedbacks WHERE session_id=? AND position=?",
                    arrayOf(session, row["position"].toString()))
                if (occupied.isNotEmpty()) row["position"] = store.query(
                    "SELECT MAX(position)+1 AS n FROM session_feedbacks WHERE session_id=?", arrayOf(session)).single()["n"]
            }
            store.db.insertOrThrow(table, null, contentValues(row))
        } else {
            if (table == "study_sessions" && old["original_snapshot_json"] != null &&
                (old["original_snapshot_json"] != row["original_snapshot_json"] || row["record_state"] != "saved")) return false
            if (table == "session_feedbacks") {
                for (field in listOf("session_id", "source", "content", "created_at")) {
                    if (row.remove(field) != old[field]) return false
                }
                row.remove("position")
            }
            store.db.update(table, contentValues(row), "id=?", arrayOf(row.getValue("id") as String))
        }
        return true
    }

    fun apply(patches: JSONArray) {
        val groups = (0 until patches.length()).map(patches::getJSONObject).groupBy { it.getString("table") }
        require(groups.keys.all { it in syncTables }) { "未知同步表" }
        for (table in syncTables) for (patch in groups[table].orEmpty()) {
            val remote = patch.getJSONObject("row").syncMap()
            val id = remote.getValue("id") as String
            val old = live(table, id)
            val current = old?.let { syncDigest(table, it) }
            val incoming = syncDigest(table, remote)
            if (incoming == current) continue
            if (old == null || current == patch.opt("base")) {
                try {
                    if (write(table, old, remote)) continue
                } catch (_: SQLiteConstraintException) { /* Preserve both versions for review. */ }
            }
            val pending = store.query("SELECT remote_json FROM sync_conflicts WHERE entity_type=? AND entity_id=? AND resolved_at IS NULL", arrayOf(table, id))
            if (pending.none { syncDigest(table, JSONObject(it["remote_json"] as String).syncMap()) == incoming }) {
                store.insert("sync_conflicts", mapOf("entity_type" to table, "entity_id" to id,
                    "local_json" to syncJson(old), "remote_json" to syncJson(remote), "sync_status" to "conflict"))
            }
        }
    }

    fun acknowledge(id: String, agreed: Map<String, String>) = store.tx {
        val now = snapshot()
        for ((key, digest) in agreed) {
            if (now.hashes[key] == digest && now.rows[key]?.get("sync_status") != "synced")
                store.db.execSQL("UPDATE ${key.substringBefore('/')} SET sync_status='synced' WHERE id=?", arrayOf(key.substringAfter('/')))
        }
        for (conflict in conflicts()) {
            val key = "${conflict["entity_type"]}/${conflict["entity_id"]}"
            if (agreed[key] != null && agreed[key] == now.hashes[key])
                store.update("sync_conflicts", conflict["id"] as String,
                    mapOf("resolution" to "converged", "resolved_at" to Instant.now().toString()))
        }
        store.db.execSQL("UPDATE sync_peers SET cursor=?,last_sync_at=? WHERE peer_device_id=?",
            arrayOf(syncJson(bases(id) + agreed), Instant.now().toString(), id))
    }

    fun resolve(conflict: Row, peerId: String, reviewedHash: String?, takeRemote: Boolean, merge: String?) = store.tx {
        val table = conflict["entity_type"] as String
        val id = conflict["entity_id"] as String
        val old = live(table, id)
        check(old?.let { syncDigest(table, it) } == reviewedHash) { "本机记录已变化，请重新核对" }
        val remote = JSONObject(conflict["remote_json"] as String).syncMap()
        if (takeRemote) check(write(table, old, remote)) { "首次原稿与追加反馈受保护，两个版本已保留" }
        if (merge != null) {
            require(table == "notes" && old != null)
            store.update(table, id, mapOf("content" to merge))
        }
        val base = bases(peerId) + ("$table/$id" to syncDigest(table, remote))
        store.db.execSQL("UPDATE sync_peers SET cursor=? WHERE peer_device_id=?", arrayOf(syncJson(base), peerId))
        store.update("sync_conflicts", conflict["id"] as String, mapOf(
            "resolution" to when { merge != null -> "merged"; takeRemote -> "remote"; else -> "local" },
            "resolved_at" to Instant.now().toString()))
    }
}

internal fun validateMedia(row: Row) {
    val hash = row["sha256"] as? String
    val size = row["byte_size"]
    require(hash != null && syncHashPattern.matches(hash) && row["relative_path"] == "media/$hash" &&
        (size is Long || size is Int) && (size as Number).toLong() >= 0) { "附件路径或大小无效" }
}
