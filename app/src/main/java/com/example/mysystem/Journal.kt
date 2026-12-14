package com.example.mysystem

import android.content.Context
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

data class Appointment(val at: LocalDateTime, val repeat: String = "none", val mask: Int = 0)
internal val minuteFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

object ChineseDate {
    private val dayPattern = Regex("""(?<!\d)(?:(\d{4})-(\d{1,2})-(\d{1,2})(?!\d)|(\d{1,2})[.月](\d{1,2})(?:日|(?!\d))|明天|后天|(?:本周|下周|每周|周)[一二三四五六日天]|每天)""")
    private val timePattern = Regex("""(?<!\d)(早上|上午|中午|下午|晚上|晚)?\s*(\d{1,2})(?:[:：](\d{1,2})|点(?:(半)|(\d{1,2})分?)?)(?!\d)""")

    fun parse(text: String, now: LocalDateTime, defaultTime: String): Appointment? {
        val day = dayPattern.find(text)
        val clock = timePattern.find(text)
        if (day == null && clock == null) return null
        return try {
            val time = if (clock == null) LocalTime.parse(defaultTime) else {
                val (period, h, m, half, minutes) = clock.destructured
                var hour = h.toInt()
                if (period in listOf("中午", "下午", "晚上", "晚") && hour < 12) hour += 12
                if (period in listOf("早上", "上午") && hour == 12) hour = 0
                LocalTime.of(hour, if (half.isNotEmpty()) 30 else (m.ifEmpty { minutes }).toIntOrNull() ?: 0)
            }
            var date = now.toLocalDate()
            val token = day?.value.orEmpty()
            var repeat = "none"
            var mask = 0
            when {
                day != null && day.groupValues[1].isNotEmpty() ->
                    date = LocalDate.of(day.groupValues[1].toInt(),day.groupValues[2].toInt(),day.groupValues[3].toInt())
                day != null && day.groupValues[4].isNotEmpty() -> {
                    val monthDay = MonthDay.of(day.groupValues[4].toInt(),day.groupValues[5].toInt())
                    var year = date.year + if (monthDay < MonthDay.from(date)) 1 else 0
                    while (!monthDay.isValidYear(year)) year++
                    date = monthDay.atYear(year)
                }
                token.contains("周") -> {
                    val weekday = DayOfWeek.of("一二三四五六日".indexOf(if (token.last() == '天') '日' else token.last()) + 1)
                    val monday = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    date = monday.plusDays(weekday.value.toLong()-1)
                    if (token.startsWith("下周")) date = date.plusWeeks(1)
                    if (token.startsWith("每周")) {
                        repeat = "weekly"
                        mask = 1 shl (weekday.value-1)
                        if (date.atTime(time) < now) date = date.plusWeeks(1)
                    }
                }
                token == "明天" -> date = date.plusDays(1)
                token == "后天" -> date = date.plusDays(2)
                else -> {
                    if (token == "每天") repeat = "daily"
                    if (date.atTime(time) < now) date = date.plusDays(1)
                }
            }
            Appointment(date.atTime(time), repeat, mask)
        } catch (_: DateTimeException) { null }
    }


}

internal fun storedInstant(text: String): Instant = runCatching { Instant.parse(text) }.getOrElse {
    LocalDateTime.parse(text).atZone(ZoneId.systemDefault()).toInstant()
}

internal fun reconcileAlarms(store: AppDb):Boolean {
    var changed=false
    val events = studyAlarmRules(store).toMutableMap()
    val now = Instant.now()
    val reminders = store.list("reminders")
    for (r in reminders) {
        if (r["alarm_status"] in listOf("completed","cancelled")) continue
        val at = storedInstant(r["scheduled_at"] as String)
        if (r["repeat_rule"] == "none" && at <= now) continue
        events[r["id"] as String] = mapOf("at" to at.toEpochMilli(), "repeat" to r["repeat_rule"],
            "mask" to r["weekdays_mask"], "message" to r["title"])
    }
    val scheduled = SystemAlarms(store.context).replace(events).toSet()
    store.tx {
        for (r in reminders) {
            val id = r["id"] as String
            if (id !in events) continue
            val status = if (id in scheduled) "local_scheduled" else "permission_missing"
            if (status != r["alarm_status"]) {
                changed=true
                store.db.execSQL(
                "UPDATE reminders SET alarm_status=? WHERE id=? AND revision=? AND deleted_at IS NULL",
                arrayOf(status, id, r["revision"]))
            }
        }
    }
    return changed
}

internal fun AppDb.saveNote(content:String, day:LocalDate, alarm:Appointment?, attachments:List<Row>) = tx {
    require(content.isNotBlank() || attachments.isNotEmpty())
    val text = content.ifBlank { "（多媒体随手记）" }
    val noteId = insert("notes", mapOf("content" to text,"entry_date" to day.toString()))
    attachMedia("note", noteId, attachments)
    if (alarm != null) insert("reminders", mapOf(
        "note_id" to noteId, "title" to text, "scheduled_at" to alarm.at.atZone(ZoneId.systemDefault()).toInstant().toString(),
        "repeat_rule" to alarm.repeat, "weekdays_mask" to alarm.mask, "alarm_status" to "permission_missing"))
    noteId
}

internal const val timelineSql = """
SELECT id,entry_date AS day, created_at AS stamp, '随手记' AS kind, content AS title, '' AS status FROM notes WHERE deleted_at IS NULL
UNION ALL SELECT id,date,completed_at,'冒险盖章',quest_text || coalesce(char(10)||completion_note,''),status FROM adventure_logs WHERE status='completed' AND deleted_at IS NULL
UNION ALL SELECT id,date,created_at,'学习记录',coalesce(nullif(product,''),'已保存学习记录') || ' · ' || round(coalesce(actual_minutes,0),1) || ' 分钟',record_state FROM study_sessions WHERE record_state='saved' AND deleted_at IS NULL
UNION ALL SELECT id,date(scheduled_at,'localtime'),scheduled_at,'提醒',title,alarm_status FROM reminders WHERE deleted_at IS NULL
"""
