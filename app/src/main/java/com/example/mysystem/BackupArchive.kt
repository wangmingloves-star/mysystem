package com.example.mysystem

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import java.io.File
import java.io.Reader
import java.io.Writer
import java.util.UUID

internal class BackupArchive(private val store: AppDb) {
    private val tables = listOf("user_profile_settings", "notes", "study_plans", "study_sessions",
        "session_feedbacks", "adventure_templates", "adventure_logs", "media_attachments",
        "reminders", "weekly_reviews", "sync_peers", "sync_conflicts")

    fun export(output: Writer) = store.tx {
        val hashes = mutableSetOf<String>()
        val writer = JsonWriter(output)
        writer.beginObject().name("format").value("my-system-backup").name("version").value(1L)
            .name("schema").value(2L).name("tables").beginObject()
        val now = System.currentTimeMillis()
        for (table in tables + trailTables) {
            if (table == trailTables.first()) writer.endObject().name("androidTrailV1").beginObject()
            writer.name(table).beginArray()
            for (source in store.query("SELECT * FROM $table")) {
                val row = if (table == "study_sessions" && source["timer_status"] == "running")
                    source + mapOf("timer_status" to "paused", "timer_running_since_ms" to null,
                        "timer_elapsed_ms" to studyElapsed(source, now)) else source
                writer.beginObject()
                for ((key, value) in row) {
                    writer.name(key)
                    when (value) {
                        null -> writer.nullValue()
                        is Number -> writer.value(value)
                        is String -> writer.value(value)
                        else -> error("备份中有无法识别的字段 $table.$key")
                    }
                }
                writer.endObject()
                if (table == "media_attachments") {
                    val file = MediaFiles.locate(store.filesDir, row)
                    require(file.isFile && file.length() == (row["byte_size"] as Number).toLong()) { "附件缺失或长度错误" }
                    hashes += file.name
                }
            }
            writer.endArray()
        }
        writer.endObject().name("media").beginObject()
        writer.flush()
        writeBackupMedia(store.filesDir, hashes, output)
        writer.endObject().endObject()
        writer.flush()
    }

    fun preview(input: Reader): BackupPreview {
        val archive = readArchive(input, null)
        // Apply the real schema, checks, triggers and foreign keys to an isolated in-memory
        // database. Do not run a trial restore, even a rolled-back one, against the phone.
        val incoming = SQLiteDatabase.create(null).use { scratch ->
            store.onConfigure(scratch)
            store.onCreate(scratch)
            replace(scratch, archive)
            backupCounts(scratch)
        }
        return BackupPreview(backupCounts(store.db), incoming, archive.extended, archive.fingerprint)
    }

    fun restore(input: Reader, expected: BackupPreview? = null) {
        val temp = File(store.filesDir, "restore-" + UUID.randomUUID()).apply { check(mkdir()) }
        try {
            val archive = readArchive(input, temp)
            require(expected == null || expected.fingerprint == archive.fingerprint) {
                "所选备份已变化，请重新选择并核对"
            }
            store.tx {
                require(expected == null || expected.phone == backupCounts(store.db)) {
                    "手机资料数量已变化，请重新预览备份"
                }
                replace(store.db, archive)
                for ((hash, file) in archive.blobs) MediaFiles.publish(File(temp, hash), file)
            }
        } finally {
            temp.listFiles()?.forEach { it.delete() }
            temp.delete()
        }
    }

    private data class Archive(val records: Map<String, List<Row>>, val extended: Boolean,
        val blobs: Map<String, File>, val fingerprint: String)

    private fun readArchive(input: Reader, temp: File?): Archive {
        val source = BackupMediaReader(input, temp)
        val reader = JsonReader(source)
        val records = mutableMapOf<String, MutableList<Row>>()
        var format = ""
        var version = ""
        var schema = ""
        var haveMedia = false
        val keys = mutableSetOf<String>()
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            require(keys.add(key)) { "备份字段重复" }
            when (key) {
                "format" -> format = reader.nextString()
                "version", "schema" -> {
                    require(reader.peek() == JsonToken.NUMBER) { "备份版本无效" }
                    val value = reader.nextString()
                    if (key == "version") version = value else schema = value
                }
                "tables", "androidTrailV1" -> {
                    val allowed = if (key == "tables") tables else trailTables
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val table = reader.nextName()
                        if (table !in allowed) { reader.skipValue(); continue }
                        require(table !in records) { "备份表重复" }
                        val rows = mutableListOf<Row>()
                        reader.beginArray()
                        while (reader.hasNext()) rows += readRow(reader)
                        reader.endArray()
                        records[table] = rows
                    }
                    reader.endObject()
                }
                "media" -> {
                    haveMedia = true
                    val hashes = mutableSetOf<String>()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val hash = reader.nextName()
                        require(hash.matches(Regex("[0-9a-f]{64}"))) { "附件路径无效" }
                        require(hashes.add(hash)) { "附件摘要重复" }
                        require(reader.peek() == JsonToken.STRING && reader.nextString() == hash &&
                            hash in source.sizes) { "备份附件校验失败" }
                    }
                    reader.endObject()
                }
                else -> {
                    require(!key.startsWith("androidTrail")) { "请更新应用后再恢复此备份" }
                    reader.skipValue()
                }
            }
        }
        reader.endObject()
        require(reader.peek() == JsonToken.END_DOCUMENT && format == "my-system-backup" &&
            version == "1" && schema == "2" && haveMedia && records.keys.containsAll(tables)) { "无法识别备份版本或缺少有效表" }
        val extended = "androidTrailV1" in keys
        require(!extended || records.keys.containsAll(trailTables)) { "安卓手帐备份不完整" }
        val profile = records.getValue("user_profile_settings").singleOrNull()
        require(profile != null && profile["deleted_at"] == null) { "备份须包含一份本机设置" }
        val blobs = mutableMapOf<String, File>()
        for (row in records.getValue("media_attachments")) {
            val dest = MediaFiles.locate(store.filesDir, row)
            val size = source.sizes[dest.name]
            require(size != null && size == (row["byte_size"] as? Number)?.toLong()) { "备份缺少附件或附件长度错误" }
            blobs[dest.name] = dest
        }
        return Archive(records, extended, blobs, source.fingerprint())
    }

    private fun replace(target: SQLiteDatabase, archive: Archive) {
        val device = store.deviceId
        for (table in (tables + trailTables).asReversed()) target.delete(table, null, null)
        for (table in if (archive.extended) tables + trailTables else tables) {
            val columns = target.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
                val index = cursor.getColumnIndexOrThrow("name")
                buildSet { while (cursor.moveToNext()) add(cursor.getString(index)) }
            }
            for (raw in archive.records.getValue(table)) {
                require(if (table in trailTables) raw.keys == columns else raw.keys.all { it in columns }) { "$table 中有未知字段" }
                val row = raw.toMutableMap()
                if (table == "user_profile_settings") row["device_id"] = device
                if (table == "study_sessions" && row["timer_status"] == "running") {
                    row["timer_status"] = "paused"
                    row["timer_running_since_ms"] = null
                }
                if (table == "reminders" && row["alarm_status"] == "local_scheduled")
                    row["alarm_status"] = "permission_missing"
                target.insertOrThrow(table, null, contentValues(row))
            }
        }
    }

    private fun contentValues(row: Row) = ContentValues(row.size).apply {
        for ((key, value) in row) {
            when (value) {
                null -> putNull(key)
                is String -> put(key, value)
                is Long -> put(key, value)
                is Double -> put(key, value)
                else -> error("无效备份值 $key")
            }
        }
    }

    private fun readRow(reader: JsonReader): Row {
        val row = mutableMapOf<String, Any?>()
        reader.beginObject()
        while (reader.hasNext()) {
            val key = reader.nextName()
            require(key !in row) { "记录中存在重复字段" }
            row[key] = when (reader.peek()) {
                JsonToken.NULL -> { reader.nextNull(); null }
                JsonToken.STRING -> reader.nextString()
                JsonToken.NUMBER -> reader.nextString().let { it.toLongOrNull() ?: it.toDouble().also { n -> require(n.isFinite()) } }
                else -> error("无效备份值 $key")
            }
        }
        reader.endObject()
        return row
    }
}
