package com.example.mysystem

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatterBuilder

internal class LegacyBackup(private val db: AppDb) {
    private fun invalid(key: String): Nothing = throw IllegalArgumentException("旧备份字段无效或重复 · $key")
    private fun JSONObject.text(key: String) = opt(key) as? String ?: invalid(key)
    private fun JSONObject.flag(key: String) = when (opt(key)) { true -> 1; false -> 0; else -> invalid(key) }
    private fun JSONObject.integer(key: String): Long {
        val value = opt(key)
        if (value !is Int && value !is Long) invalid(key)
        return (value as Number).toLong().also { if (it < 0) invalid(key) }
    }

    private fun JSONObject.header(name: String) {
        require(text("format") == name && integer("version") == 1L) { "无法识别 $name 格式或版本" }
    }

    private fun instant(text: String): String {
        if (!text.matches(Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,6})?(?:Z|[+-]\d\d:\d\d)"""))) invalid("时间")
        val parsed = OffsetDateTime.parse(text)
        require(parsed.year > 0) { "日期无效" }
        val instant = parsed.toInstant()
        val digits = if (instant.nano % 1_000_000 == 0) 3 else 6
        return DateTimeFormatterBuilder().appendInstant(digits).toFormatter().format(instant)
    }

    private fun fields(data: JSONObject, draft: Boolean = false): Row = buildMap {
        val date = data.text("date")
        require(date.matches(Regex("""\d{4}-\d\d-\d\d""")) && LocalDate.parse(date).year >= 1) { "日期无效" }
        put("date", date)
        val start = data.text("startedAt")
        if (start.isNotEmpty()) {
            if (!start.matches(Regex("""\d{4}-\d\d-\d\dT\d\d:\d\d"""))) invalid("startedAt")
            require(LocalDateTime.parse(start).year > 0) { "日期无效" }
        }
        put("started_at", start.ifEmpty { null })
        require(data.has("actualMinutes"))
        val minutes = data.opt("actualMinutes")
        if (minutes !== JSONObject.NULL && (minutes !is Number || !minutes.toDouble().isFinite() || minutes.toDouble() < 0))
            invalid("actualMinutes")
        val manual = if (draft && !data.has("actualMinutesManual")) 0 else data.flag("actualMinutesManual")
        if (manual == 1 && minutes === JSONObject.NULL) invalid("actualMinutesManual")
        put("actual_minutes", minutes.takeIf { it !== JSONObject.NULL })
        put("actual_minutes_manual", manual)
        put("minimum_done", data.flag("minimumDone"))
        if (!draft || data.has("timerElapsedMs")) put("timer_elapsed_ms", data.integer("timerElapsedMs"))
        for ((from, to) in mapOf("anchor" to "anchor", "minimumAction" to "minimum_action", "product" to "product",
            "blocker" to "blocker", "nextStep" to "next_step", "reflection" to "reflection")) put(to, data.text(from))
    }

    private fun existing(table: String, id: String) = db.query("SELECT * FROM $table WHERE id=?", arrayOf(id)).singleOrNull()

    private fun equivalent(existing: Any?, incoming: JSONObject): Boolean {
        if (existing !is String) return false
        return runCatching { canonical(JSONObject(existing)) == canonical(incoming) }.getOrDefault(false)
    }

    private fun canonical(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> value.keys().asSequence().associateWith { canonical(value.get(it)) }
        is JSONArray -> (0 until value.length()).map { canonical(value.get(it)) }
        else -> value
    }

    private fun conflict(table: String, id: String, stored: Row, incoming: JSONObject) {
        val known = db.query("SELECT remote_json FROM sync_conflicts WHERE entity_type=? AND entity_id=?", arrayOf(table, id))
        if (known.none { equivalent(it["remote_json"], incoming) })
            db.insert("sync_conflicts", mapOf("entity_type" to table, "entity_id" to id,
                "local_json" to JSONObject(stored).toString(), "remote_json" to incoming.toString()))
    }

    fun importText(text: String): Int {
        val root = JSONObject(text.trim().removePrefix("\uFEFF"))
        root.header("microhabit-demo-backup")
        instant(root.text("exportedAt"))
        val data = root.getJSONObject("data")
        data.header("microhabit-demo")
        val settings = data.getJSONObject("settings")
        val defaults = mapOf("default_anchor" to settings.text("anchor"), "default_minimum_action" to settings.text("minimumAction"),
            "default_recognition" to settings.text("recognition"))
        val ids = mutableSetOf<String>()
        fun unique(value: JSONObject): String = value.text("id").also { if (it.isBlank() || !ids.add(it)) invalid("id") }
        return db.tx {
            var added = 0
            val profile = db.list("user_profile_settings").single()
            if (defaults.any { profile[it.key] != it.value }) db.update("user_profile_settings", profile["id"] as String, defaults)
            val records = data.getJSONArray("records")
            for (i in 0 until records.length()) {
                val record = records.getJSONObject(i)
                val id = unique(record)
                val current = record.getJSONObject("current")
                val original = record.getJSONObject("original")
                fields(original)
                val row = fields(current) + mapOf("id" to id, "created_at" to instant(record.text("createdAt")),
                    "updated_at" to instant(record.text("updatedAt")), "record_state" to "saved", "timer_status" to "ended",
                    "touched" to 1, "original_snapshot_json" to original.toString(), "legacy_current_json" to current.toString())
                val stored = existing("study_sessions", id)
                if (stored == null) {
                    db.insert("study_sessions", row)
                    added++
                } else {
                    if (stored["record_state"] != "saved") invalid("记录 $id 与已有草稿冲突")
                    if (!equivalent(stored["legacy_current_json"], current) || !equivalent(stored["original_snapshot_json"], original))
                        conflict("study_sessions", id, stored, record)
                }
                var next = (db.query("SELECT COALESCE(MAX(position),-1)+1 AS n FROM session_feedbacks WHERE session_id=?", arrayOf(id))
                    .single()["n"] as Number).toLong()
                val feedback = record.getJSONArray("feedback")
                for (j in 0 until feedback.length()) {
                    val item = feedback.getJSONObject(j)
                    val feedbackId = unique(item)
                    val content = item.text("text")
                    val at = instant(item.text("createdAt"))
                    val existing = existing("session_feedbacks", feedbackId)
                    if (existing == null) {
                        db.insert("session_feedbacks", mapOf("id" to feedbackId, "session_id" to id, "content" to content,
                            "created_at" to at, "updated_at" to at, "position" to next++, "source" to "manual_paste"))
                    } else {
                        if (existing["session_id"] != id) invalid("反馈 $feedbackId 所属记录冲突")
                        if (existing["content"] != content || instant(existing["created_at"] as String) != at)
                            conflict("session_feedbacks", feedbackId, existing, item)
                    }
                }
            }
            require(data.has("draft")) { "缺少 draft 字段" }
            if (!data.isNull("draft")) {
                val draft = data.getJSONObject("draft")
                val id = unique(draft)
                val timer = draft.getJSONObject("timer")
                val status = timer.text("status")
                if (status !in listOf("idle", "running", "paused", "ended")) invalid("timer.status")
                if (status == "running" || !timer.isNull("runningSince")) timer.integer("runningSince")
                val row = fields(draft, true) + mapOf("id" to id, "record_state" to "draft",
                    "timer_status" to if (status == "running") "paused" else status,
                    "timer_elapsed_ms" to timer.integer("elapsedMs"), "timer_running_since_ms" to null,
                    "touched" to draft.flag("touched"), "pending_feedback" to draft.text("pendingFeedback"),
                    "legacy_current_json" to draft.toString())
                val existing = existing("study_sessions", id)
                if (existing == null) db.insert("study_sessions", row)
                else if (!equivalent(existing["legacy_current_json"], draft)) conflict("study_sessions", id, existing, draft)
            }
            added
        }
    }
}
