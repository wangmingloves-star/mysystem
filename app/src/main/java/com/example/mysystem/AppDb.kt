package com.example.mysystem

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.time.Instant
import java.util.UUID
import org.json.JSONArray

typealias Row = Map<String, Any?>

internal val businessTables = listOf(
    "user_profile_settings", "notes", "study_plans", "study_sessions", "session_feedbacks",
    "adventure_templates", "adventure_logs", "media_attachments", "reminders", "weekly_reviews",
    "sync_peers", "sync_conflicts"
)

// Local extensions never participate in the Windows row digest or patch exchange.
internal val trailTables = listOf("trail_plans", "trail_stages", "trail_tasks", "trail_sessions",
    "trail_days", "trail_curiosity", "trail_seen", "trail_preferences")

class AppDb(val context: Context) : SQLiteOpenHelper(
    context, File(context.filesDir, "my_system.db").absolutePath, null, 3
) {
    val db get() = writableDatabase
    val filesDir: File get() = context.filesDir
    val deviceId: String get() = query("SELECT device_id FROM user_profile_settings LIMIT 1").single()["device_id"] as String

    internal val invites by lazy { context.assets.open("adventure_invites.json").bufferedReader().use { org.json.JSONObject(it.readText()) } }
    private fun asset(name: String) = context.assets.open(name).bufferedReader().use { JSONArray(it.readText()) }

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    private fun schema(db: SQLiteDatabase, version: Int) {
        val statements = asset("schema_v${version}.json")
        for (i in 0 until statements.length()) db.execSQL(statements.getString(i))
    }

    override fun onCreate(db: SQLiteDatabase) {
        schema(db, 1)
        val now = Instant.now().toString()
        val device = UUID.randomUUID().toString()
        db.insertOrThrow("user_profile_settings", null, values(mapOf(
            "id" to UUID.randomUUID().toString(), "device_id" to device, "created_at" to now, "updated_at" to now,
            "default_anchor" to "坐到书桌前", "default_minimum_action" to "打开资料，标出一个待解决的问题。",
            "default_recognition" to "今天的最低行动已完成。"
        )))
        onUpgrade(db, 1, 3)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        val cards = asset("adventure_cards.json")
        val known = db.rawQuery("SELECT id FROM adventure_templates", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }
        val device = db.rawQuery("SELECT device_id FROM user_profile_settings LIMIT 1", null).use {
            check(it.moveToFirst()); it.getString(0)
        }
        val now = Instant.now().toString()
        db.beginTransaction()
        try {
            for (i in 0 until cards.length()) {
                val card = cards.getJSONObject(i)
                if (card.getString("id") in known) continue
                val fields = card.keys().asSequence().associateWith { card.getString(it) }
                db.insertOrThrow("adventure_templates", null, values(fields + mapOf(
                    "device_id" to device, "is_builtin" to 1, "created_at" to now, "updated_at" to now)))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        require(old in 1 until new && new <= 3)
        for (version in (old + 1)..new) schema(db, version)
    }

    fun query(sql: String, args: Array<String> = emptyArray()): List<Row> =
        db.rawQuery(sql, args).use { c ->
            val columns = c.columnNames
            buildList {
                while (c.moveToNext()) add(columns.indices.associate { i ->
                    columns[i] to when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        Cursor.FIELD_TYPE_BLOB -> c.getBlob(i)
                        else -> c.getString(i)
                    }
                })
            }
        }

    fun list(table: String): List<Row> {
        require(table in businessTables)
        return query("SELECT * FROM $table WHERE deleted_at IS NULL ORDER BY created_at,id")
    }

    fun get(table: String, id: String): Row? {
        require(table in businessTables)
        return query("SELECT * FROM $table WHERE id=? AND deleted_at IS NULL", arrayOf(id)).firstOrNull()
    }

    fun insert(table: String, values: Row): String {
        require(table in businessTables)
        val id = values["id"] as? String ?: UUID.randomUUID().toString()
        val now = Instant.now().toString()
        db.insertOrThrow(table, null, values(mapOf("device_id" to deviceId, "created_at" to now,
            "updated_at" to now) + values + ("id" to id)))
        return id
    }

    fun update(table: String, id: String, values: Row) = tx {
        val old = get(table, id) ?: error("记录已删除或不存在")
        val status = values["sync_status"] ?: if (old["sync_status"] == "local_only") "local_only" else "pending_sync"
        val fields = values + mapOf("id" to id, "revision" to (old["revision"] as Number).toLong() + 1,
            "device_id" to deviceId, "updated_at" to Instant.now().toString(), "sync_status" to status)
        check(db.update(table, values(fields), "id=?", arrayOf(id)) == 1)
    }

    fun <T> tx(block: () -> T): T {
        val connection = db
        connection.beginTransaction()
        return try { block().also { connection.setTransactionSuccessful() } }
        finally { connection.endTransaction() }
    }

    private fun values(row: Row) = ContentValues().apply {
        for ((key, value) in row) when (value) {
            null -> putNull(key)
            is String -> put(key, value)
            is Int -> put(key, value)
            is Long -> put(key, value)
            is Double -> put(key, value)
            is Float -> put(key, value)
            is Boolean -> put(key, value)
            is ByteArray -> put(key, value)
            else -> error("无效字段 $key")
        }
    }
}
