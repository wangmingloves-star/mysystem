package com.example.mysystem

import java.time.LocalDate
import java.util.UUID

internal fun AppDb.dayState(day: LocalDate): Row =
    query("SELECT * FROM trail_days WHERE day=?", arrayOf(day.toString())).firstOrNull().orEmpty()

internal fun AppDb.setDay(day: LocalDate, column: String, value: Any) = tx {
    require(column in setOf("pace","mood","energy","rest","reflection"))
    db.execSQL("INSERT OR IGNORE INTO trail_days(day) VALUES(?)", arrayOf(day.toString()))
    db.execSQL("UPDATE trail_days SET $column=? WHERE day=?", arrayOf(value,day.toString()))
}

internal fun AppDb.addClue(title: String, today: LocalDate = LocalDate.now(), noteId: String? = null): String = tx {
    require(title.isNotBlank())
    if (noteId != null) require(get("notes", noteId) != null) { "这条手记已不存在" }
    val id = UUID.randomUUID().toString()
    db.execSQL("INSERT INTO trail_curiosity(id,day,title) VALUES(?,?,?)",
        arrayOf(id,today.toString(),title.trim()))
    if (noteId != null) setPref("clue_note/$id", noteId)
    id
}

internal fun AppDb.pref(name:String) = query("SELECT value FROM trail_preferences WHERE name=?",arrayOf(name))
    .firstOrNull()?.studyText("value").orEmpty()

internal fun AppDb.setPref(name:String,value:String) {
    db.execSQL("INSERT OR REPLACE INTO trail_preferences(name,value) VALUES(?,?)",arrayOf(name,value))
}

internal data class TrailStep(val stage:String, val title:String, val day:LocalDate, val minutes:Int, val id:String = "")

internal fun LocalDate.studyDay(mask:Int) = mask and (1 shl (dayOfWeek.value-1)) != 0

// Project lines are deliverables. Numbered units can share a day, up to the time budget.
internal fun scheduleSteps(start: LocalDate, until: LocalDate?, mask:Int, budget:Int, unitMinutes:Int,
                           stages:List<String>, count:Int = 0, unit:String = "页"): List<TrailStep> {
    require(mask in 1..127 && budget in 1..1440 && unitMinutes in 1..budget) { "请选择学习日，单次预计用时不能超过每天的时间" }
    require(until == null || !until.isBefore(start)) { "请选择今天或之后的截止日" }
    require(stages.isNotEmpty() && stages.size <= 1000 && stages.none { it.isBlank() } && count in 0..100000) { "请填写阶段任务或合理的总量" }
    val work = if(count > 0) count else stages.size
    val capacity = budget / unitMinutes
    val available = if (until == null) 0 else generateSequence(start) { it.plusDays(1) }
        .takeWhile { it <= until }.filter { it.studyDay(mask) }.take(work).count()
    val slots = if (available == 0) capacity else minOf(capacity, (work+available-1)/available)
    require((work+slots-1)/slots <= 1500) { "排期太长，请拆成几个阶段分别安排" }
    var day = start
    val result = mutableListOf<TrailStep>()
    var n = 0
    while(n < work) {
        while(!day.studyDay(mask)) day = day.plusDays(1)
        val end = minOf(n+slots, work)
        if(count > 0) {
            val range = if(end == n+1) "第 $end $unit" else "第 ${n+1}–$end $unit"
            result.add(TrailStep(stages.first(),range,day,(end-n)*unitMinutes))
        } else for (i in n until end) {
            val line = stages[i]
            result.add(TrailStep(line.substringBefore('｜',"第 ${i+1} 阶段").trim().ifBlank { "阶段 ${i+1}" },
                line.substringAfter('｜').trim().ifBlank { line },day,unitMinutes))
        }
        day = day.plusDays(1)
        n = end
    }
    return result
}

internal fun shiftSteps(steps:List<TrailStep>, start:LocalDate, mask:Int):List<TrailStep> {
    require(mask in 1..127)
    var cursor = start
    var previous:LocalDate? = null
    return steps.sortedBy { it.day }.map { step ->
        if(previous != null && previous != step.day) cursor = cursor.plusDays(1)
        while(!cursor.studyDay(mask)) cursor = cursor.plusDays(1)
        previous = step.day
        step.copy(day = cursor)
    }
}

internal fun AppDb.planOptions(id:String) = query("SELECT * FROM trail_plans WHERE plan_id=?",arrayOf(id)).firstOrNull().orEmpty()

internal fun AppDb.ensureOptions(id:String) {
    db.execSQL("INSERT OR IGNORE INTO trail_plans(plan_id) VALUES(?)",arrayOf(id))
}

internal fun AppDb.openSteps(id:String):List<TrailStep> = query("""
    SELECT t.*,s.name FROM trail_tasks t JOIN trail_stages s ON s.id=t.stage_id
    WHERE s.plan_id=? AND t.done=0 ORDER BY t.day,t.rowid""",arrayOf(id)).map {
    TrailStep(it.studyText("name"),it.studyText("title"), LocalDate.parse(it.studyText("day")),
        it.studyNumber("minutes").toInt(),it.studyText("id"))
}

internal fun AppDb.addSteps(planId:String, steps:List<TrailStep>, mask:Int, budget:Int) = tx {
    require(get("study_plans",planId)!=null && steps.isNotEmpty() && steps.all { it.title.isNotBlank() })
    ensureOptions(planId)
    db.execSQL("UPDATE trail_plans SET weekdays=?,budget=? WHERE plan_id=?",arrayOf(mask,budget,planId))
    val stages = mutableMapOf<String,String>()
    for(step in steps) {
        val stage = stages.getOrPut(step.stage) {
            UUID.randomUUID().toString().also {
                db.execSQL("INSERT INTO trail_stages(id,plan_id,name) VALUES(?,?,?)",arrayOf(it,planId,step.stage))
            }
        }
        db.execSQL("INSERT INTO trail_tasks(id,stage_id,day,title,minutes) VALUES(?,?,?,?,?)",
            arrayOf(UUID.randomUUID().toString(),stage,step.day.toString(),step.title.trim(),step.minutes))
    }
}

internal fun AppDb.sessionOptions(id:String):Row =
    query("SELECT * FROM trail_sessions WHERE session_id=?",arrayOf(id)).firstOrNull().orEmpty()

internal fun AppDb.linkSession(session:String, task:String?, target:Int, countdown:Boolean=true) {
    db.execSQL("INSERT OR REPLACE INTO trail_sessions(session_id,task_id,target,countdown) VALUES(?,?,?,?)",
        arrayOf(session,task,target,if(countdown) 1 else 0))
}

internal const val startedSql = "(record_state='saved' OR minimum_done=1 OR COALESCE(started_at,'')<>'' OR timer_status IN ('running','paused'))"

internal fun AppDb.startedOn(day:LocalDate):Set<Any?> =
    query("SELECT DISTINCT plan_id FROM study_sessions WHERE deleted_at IS NULL AND date=? AND $startedSql",
        arrayOf(day.toString())).map { it["plan_id"] }.toSet()

internal data class StudyMessage(val sessionId:String, val text:String)

internal data class NextStudy(val plan:Row?, val draft:Row?,val step:TrailStep?, val action:String,
                              val message:StudyMessage?=null) {
    val running get() = draft?.get("timer_status")=="running"
    val paused get() = draft?.get("timer_status")=="paused"
}

internal fun AppDb.decideStudyMessage(draftId:String, message:StudyMessage, adopt:Boolean) = tx {
    val draft=get("study_sessions",draftId)
    val source=get("study_sessions",message.sessionId)
    check(draft!=null && draft["record_state"]=="draft" &&
        source!=null && source["record_state"]=="saved" && source["plan_id"]==draft["plan_id"] &&
        source.studyText("next_step")==message.text && pref("study_message/${message.sessionId}").isEmpty()) {
        "上次留言已变化，请重新打开学习页"
    }
    if(adopt) StudyStore(this).edit(draftId,mapOf("minimum_action" to message.text))
    setPref("study_message/${message.sessionId}",if(adopt) draftId else "skipped")
}

internal fun AppDb.nextStudy(today:LocalDate, only:Row?=null, freeOnly:Boolean=false):NextStudy {
    val active = pref("active_plan")
    val plans = if(freeOnly)emptyList() else only?.let { listOf(it) } ?: list("study_plans")
    val ids=plans.map { it["id"] }.toSet()
    // Match StudyStore.draft's order so tapping the home card always opens that draft.
    val drafts=query(activeDraftSql + draftOrderSql)
        .filter { if(it["plan_id"]==null) only==null else it["plan_id"] in ids }
        .distinctBy { it["plan_id"] }
        .filter { it.studyFlag("touched") || it["timer_status"]!="idle" ||
            it.studyFlag("minimum_done") || it.studyText("started_at").isNotBlank() }
    val focus=drafts.firstOrNull { it["timer_status"]=="running" || it["timer_status"]=="paused" }
    val pending = plans.flatMap { plan ->
        val first=query("""SELECT s.plan_id,t.id,t.title,t.day,t.minutes,s.name FROM trail_tasks t
            JOIN trail_stages s ON t.stage_id=s.id WHERE t.done=0 AND s.plan_id=?
            ORDER BY t.day,t.rowid LIMIT 1""",arrayOf(plan.studyText("id")))
        first
    }
    val stopped=query("SELECT plan_id,rest_day,weekdays FROM trail_plans")
        .filter { it["rest_day"]==today.toString() || !today.studyDay(it.studyNumber("weekdays").toInt()) }
        .map{it["plan_id"]}.toSet()
    val due=pending.filter { it.studyText("day")<=today.toString() }.map { it["plan_id"] }.toSet()
    val plan = if(focus!=null) plans.firstOrNull { it["id"]==focus["plan_id"] } else plans.minWithOrNull(compareBy<Row>(
        { it["id"] in stopped },
        { it["id"] !in due },
        { p -> drafts.none { it["plan_id"]==p["id"] && it["date"]==today.toString() } },
        { it["id"]!=active },{ it.studyText("deadline_date").ifEmpty { "9999" } }))
    val pid = plan?.studyText("id")
    val draft = drafts.firstOrNull{it["plan_id"]==pid}
    val taskId = draft?.let { sessionOptions(it.studyText("id"))["task_id"] }
    val row = if(taskId==null)pending.firstOrNull {it["plan_id"]==pid} else
        query("""SELECT t.*,s.name FROM trail_tasks t JOIN trail_stages s ON s.id=t.stage_id
            WHERE t.id=? AND s.plan_id=?""",arrayOf(taskId.toString(),pid.orEmpty())).firstOrNull()
    val step = row?.let { TrailStep(it.studyText("name"),it.studyText("title"), LocalDate.parse(it.studyText("day")),
        it.studyNumber("minutes").toInt(),it.studyText("id")) }
    val history="""SELECT x.id,x.next_step,t.task_id FROM study_sessions x LEFT JOIN trail_sessions t ON x.id=t.session_id
        WHERE x.deleted_at IS NULL AND x.record_state='saved' AND coalesce(x.plan_id,'')=?"""
    val order=" ORDER BY x.date DESC,x.updated_at DESC,x.rowid DESC LIMIT 1"
    val recent=query(history+order,arrayOf(pid.orEmpty())).firstOrNull()
    val sameTask=recent?.get("task_id")==step?.id
    val last=if(sameTask)recent else query("$history AND coalesce(t.task_id,'')=?$order",
        arrayOf(pid.orEmpty(),step?.id.orEmpty())).firstOrNull()
    val handoff=recent?.takeIf { !sameTask && it.studyText("next_step").isNotBlank() }
        ?.let { StudyMessage(it.studyText("id"),it.studyText("next_step")) }
    val decision=handoff?.let { pref("study_message/${it.sessionId}") }.orEmpty()
    val adopted=draft?.takeIf { decision==it["id"] }?.get("minimum_action")
    val action = listOf(adopted,draft?.get("next_step"),last?.get("next_step"),step?.title,draft?.get("minimum_action"),
        plan?.get("minimum_action")).filterIsInstance<String>().firstOrNull { it.isNotBlank() } ?: "翻开资料，标出一个想弄懂的问题。"
    return NextStudy(plan,draft,step,action,handoff?.takeIf { decision.isEmpty() })
}

internal fun AppDb.startShort(next:NextStudy, today:LocalDate = LocalDate.now()) = tx {
    val store = StudyStore(this)
    val draft = store.draft(next.plan?.studyText("id"),today)
    check(draft["date"]==today.toString()) { "先处理上次的草稿" }
    val id = draft.studyText("id")
    if(draft["timer_status"]=="idle") {
        linkSession(id,next.step?.id,2)
        if(!draft.studyFlag("touched")) store.edit(id,mapOf("minimum_action" to next.action))
    }
    store.timer(id,"focus")
}
