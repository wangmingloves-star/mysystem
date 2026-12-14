package com.example.mysystem

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

internal fun Row.studyText(key: String) = this[key]?.toString().orEmpty()
internal fun Row.studyNumber(key: String): Number = this[key] as? Number ?: 0
internal fun Row.studyFlag(key: String) = studyNumber(key).toInt() == 1

internal fun studyElapsed(s: Row, nowMs: Long): Long {
    val stored = s.studyNumber("timer_elapsed_ms").toLong()
    val since = s["timer_running_since_ms"] as? Number
    return stored + if (s["timer_status"] == "running" && since != null)
        (nowMs - since.toLong()).coerceAtLeast(0) else 0
}

internal enum class StudyGoal(val label: String) {
    Full("已达标"), Ember("火种保留"), Missed("未达标")
}
internal fun studyGoal(records: List<Row>, target: Int): StudyGoal = when {
    records.sumOf { it.studyNumber("actual_minutes").toDouble() } >= target -> StudyGoal.Full
    records.any { it.studyFlag("minimum_done") && it.studyText("blocker").isNotBlank() &&
        it.studyText("next_step").isNotBlank() } -> StudyGoal.Ember
    else -> StudyGoal.Missed
}
internal fun studyStreak(records: List<Row>, target: Int, today: LocalDate,
                        weekdays:Int=127, restDays:Set<String> = emptySet()): Int {
    require(weekdays in 1..127)
    val byDay = records.groupBy { it.studyText("date") }
    var date = today
    var streak = 0
    while (true) {
        if (date.studyDay(weekdays) && date.toString() !in restDays) {
            when (studyGoal(byDay[date.toString()].orEmpty(), target)) {
                StudyGoal.Full -> streak++
                StudyGoal.Ember -> Unit
                StudyGoal.Missed -> if (date != today) return streak
            }
        }
        date = date.minusDays(1)
    }
}

internal fun AppDb.studyRestDays(planId:String, options:Row=planOptions(planId)):Set<String> {
    val saved=query("SELECT value FROM trail_preferences WHERE name=?||value",arrayOf("study_rest/$planId/"))
    return buildSet {
        saved.forEach { add(it.studyText("value")) }
        options.studyText("rest_day").takeIf { it.isNotBlank() }?.let { add(it) }
    }
}

internal fun AppDb.setStudyRest(planId:String,today:LocalDate,rest:Boolean) = tx {
    ensureOptions(planId)
    val day=today.toString()
    // rest_day controls reminders. Keep older one-off rest days for the streak too.
    val old=planOptions(planId).studyText("rest_day")
    if(old.isNotBlank() && old!=day) setPref("study_rest/$planId/$old",old)
    if(!rest) db.execSQL("DELETE FROM trail_preferences WHERE name=?",arrayOf("study_rest/$planId/$day"))
    db.execSQL("UPDATE trail_plans SET rest_day=?,snooze_ms=NULL WHERE plan_id=?",
        arrayOf(if(rest) day else null,planId))
}

internal fun studyAlarmRules(db: AppDb, now: ZonedDateTime = ZonedDateTime.now()): Map<String, Map<String, Any?>> {
    val today = now.toLocalDate()
    val started = db.startedOn(today)
    val events = mutableMapOf<String, Map<String, Any?>>()
    for (plan in db.list("study_plans")) {
        val id = plan.studyText("id")
        val options = db.planOptions(id)
        val strict = plan.studyFlag("strict_mode")
        if (!strict && !options.studyFlag("gentle")) continue
        val prompt = runCatching { LocalTime.parse(plan.studyText("prompt_time")) }.getOrNull() ?: continue
        val mask = (options["weekdays"] as? Number)?.toInt() ?: 127
        val task = db.query("""SELECT t.day,t.title FROM trail_tasks t JOIN trail_stages s ON s.id=t.stage_id
            WHERE s.plan_id=? AND t.done=0 ORDER BY t.day,t.rowid LIMIT 1""",arrayOf(id)).firstOrNull()
        val planned = db.query("SELECT 1 FROM trail_stages WHERE plan_id=? LIMIT 1",arrayOf(id)).isNotEmpty()
        if(planned && task==null) continue
        val deferred=(options["snooze_ms"] as? Number)?.toLong()?.let {
            java.time.Instant.ofEpochMilli(it).atZone(now.zone)
        }
        if(deferred!=null && deferred>now && id !in started && options["rest_day"]!=today.toString()){
            val action=task?.studyText("title")?:plan.studyText("minimum_action").ifBlank{"先做两分钟"}
            events["study/$id/1"]=mapOf("at" to deferred.toInstant().toEpochMilli(),
                "repeat" to "none","plan" to id,"message" to "${plan["name"]} · $action")
            continue
        }
        val start = task?.let{maxOf(today,LocalDate.parse(it.studyText("day")))} ?: today
        for (offset in 0L..14L) {
            val date = start.plusDays(offset)
            if (!date.studyDay(mask) || options["rest_day"] == date.toString()) continue
            if (date == today && id in started) continue
            val first = date.atTime(prompt).atZone(now.zone)
            val night = if (prompt > LocalTime.of(21,0)) first.plusHours(1) else date.atTime(21,30).atZone(now.zone)
            val times = if(strict) listOf(first,first.plusMinutes(15),night) else listOf(first)
            if(deferred?.toLocalDate()==date)continue
            for ((index, at) in times.withIndex()) {
                if (at <= now || at.toLocalDate()!=date) continue
                val action = task?.studyText("title") ?: plan.studyText("minimum_action").ifBlank { "先做两分钟" }
                events.putIfAbsent("study/$id/${index+1}",mapOf("at" to at.toInstant().toEpochMilli(),
                    "repeat" to "none","plan" to id, "message" to "${plan["name"]} · $action"))
            }
            if ((1..times.size).all { "study/$id/$it" in events }) break
        }
    }
    return events
}

// An explicitly set-aside draft remains in the unarchived list. It must not
// displace a new session on Today, even after the newer session has been saved.
internal const val activeDraftSql = """SELECT x.* FROM study_sessions x
    WHERE x.record_state='draft' AND x.deleted_at IS NULL
    AND (x.timer_status='running' OR NOT EXISTS(
        SELECT 1 FROM trail_preferences p WHERE p.name='parked_study/'||x.id))"""
internal const val draftOrderSql = """ ORDER BY x.timer_status='running' DESC,
    x.timer_status='paused' DESC,x.date DESC,x.updated_at DESC,x.id"""

internal class StudyStore(private val data: AppDb) {
    fun draft(planId: String?, today: LocalDate = LocalDate.now(), fresh:Boolean=false): Row = data.tx {
        val select = "$activeDraftSql AND coalesce(x.plan_id,'')=?"
        var row = data.query(select + draftOrderSql + " LIMIT 1",arrayOf(planId.orEmpty())).firstOrNull()
        if(fresh && row!=null && row["date"]!=today.toString()){
            val oldId=row.studyText("id")
            if(row["timer_status"]=="running")timer(oldId,"pause")
            data.setPref("parked_study/$oldId","1")
            row=data.query("$select AND x.date=?$draftOrderSql LIMIT 1",
                arrayOf(planId.orEmpty(),today.toString())).firstOrNull()
        }
        if (row != null) {
            val current=row
            val blank = !row.studyFlag("touched") && row.studyText("started_at").isEmpty() &&
                row["timer_status"] == "idle" && !row.studyFlag("minimum_done") && row["actual_minutes"] == null &&
                listOf("product","blocker","next_step","reflection","pending_feedback").all { current.studyText(it).isEmpty() }
            if (!blank || row["date"] == today.toString()) return@tx row
            data.update("study_sessions", row.studyText("id"), mapOf("date" to today.toString()))
            return@tx data.get("study_sessions",row.studyText("id"))!!
        }
        val plan = planId?.let { data.get("study_plans", it) }
        val profile = data.list("user_profile_settings").first()
        val id = data.insert("study_sessions", mapOf(
            "plan_id" to planId, "date" to today.toString(), "record_state" to "draft", "timer_status" to "idle",
            "anchor" to (plan?.get("anchor") ?: profile["default_anchor"]),
            "minimum_action" to (plan?.get("minimum_action") ?: profile["default_minimum_action"])
        ))
        data.get("study_sessions", id)!!
    }

    fun edit(id: String, fields: Row, expected:Long?=null) = data.tx {
        if(expected!=null) check(data.get("study_sessions",id)?.studyNumber("revision")?.toLong()==expected) {
            "记录已在另一端更新，输入已保留，请复制后重新打开"
        }
        check(data.get("study_sessions", id)?.get("record_state") == "draft") { "草稿已归档" }
        data.update("study_sessions", id, fields + ("touched" to 1))
    }

    fun timer(id: String, action: String, now: Long = System.currentTimeMillis()) = data.tx {
        val row = data.get("study_sessions", id) ?: error("找不到本次草稿")
        check(row["record_state"]=="draft") { "该次学习已经保存" }
        val fields = mutableMapOf<String, Any?>()
        if (action != "pause" && row.studyText("started_at").isEmpty())
            fields["started_at"] = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES).toString()
        when {
            action == "focus" && row["timer_status"] in listOf("idle", "paused") -> {
                check(data.query("""SELECT 1 FROM study_sessions WHERE timer_status='running' AND
                    deleted_at IS NULL AND id<>? LIMIT 1""",arrayOf(id)).isEmpty()){"另一个计划正在计时，请先暂停。"}
                fields["timer_status"] = "running"
                fields["timer_running_since_ms"] = now
            }
            action == "pause" && row["timer_status"] == "running" -> {
                fields["timer_elapsed_ms"] = studyElapsed(row, now)
                fields["timer_status"] = "paused"
                fields["timer_running_since_ms"] = null
            }
        }
        if (fields.isNotEmpty()) edit(id, fields)
    }

    fun save(id: String, edits: Row, manual: String, editingSaved: Boolean = false) = data.tx {
        val current = data.get("study_sessions", id) ?: error("学习记录已移除")
        if (current["record_state"] == "saved" && !editingSaved) return@tx
        val elapsed = studyElapsed(current, System.currentTimeMillis())
        val minutes = if (manual.isBlank()) elapsed / 60000.0 else manual.trim().toDoubleOrNull()
        require(minutes != null && minutes.isFinite() && minutes >= 0) { "实做分钟需为有限非负数" }
        val values = edits.toMutableMap().apply {
            put("record_state", "saved"); put("timer_status", "ended"); put("timer_elapsed_ms", elapsed)
            put("timer_running_since_ms", null); put("actual_minutes", minutes)
            put("actual_minutes_manual", if (manual.isBlank()) 0 else 1); put("touched", 1)
        }
        if (current["original_snapshot_json"] == null) {
            val snapshot = (current + values).filterKeys { it !in metaKeys }
            values["original_snapshot_json"] = JSONObject(snapshot).toString()
        }
        data.update("study_sessions", id, values)
        data.db.execSQL("DELETE FROM trail_preferences WHERE name=?",arrayOf("parked_study/$id"))
    }

    fun append(id: String, content: String, source: String) = data.tx {
        require(content.isNotBlank() && data.get("study_sessions", id)?.get("record_state") == "saved")
        val next = data.query("SELECT COALESCE(MAX(position),-1)+1 AS n FROM session_feedbacks WHERE session_id=?", arrayOf(id)).first()
        data.insert("session_feedbacks", mapOf("session_id" to id, "source" to source, "content" to content.trim(), "position" to next["n"]))
    }

    private companion object {
        val metaKeys = setOf("original_snapshot_json","legacy_current_json","created_at","updated_at","deleted_at","device_id","revision","sync_status")
    }
}
