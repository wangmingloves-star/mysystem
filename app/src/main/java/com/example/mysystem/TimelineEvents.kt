package com.example.mysystem

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate

private const val dayEvents = """
    SELECT id,'随手记' kind,content title,created_at stamp,'saved' status,'' extra
      FROM notes WHERE deleted_at IS NULL AND entry_date=?
    UNION ALL SELECT id,'冒险盖章',quest_text || CASE WHEN completion_note='' OR completion_note IS NULL
      THEN '' ELSE char(10)||completion_note END,completed_at,'completed',source
      FROM adventure_logs WHERE deleted_at IS NULL AND date=? AND status='completed'
    UNION ALL SELECT id,'学习记录',coalesce(nullif(product,''),'已保存学习记录'),created_at,
      CASE WHEN minimum_done=1 THEN 'min_done' ELSE 'saved' END,CAST(coalesce(round(actual_minutes,1),0) AS TEXT)
      FROM study_sessions WHERE deleted_at IS NULL AND date=? AND record_state='saved'
    UNION ALL SELECT id,'提醒',title,scheduled_at,alarm_status,CASE WHEN sync_status='synced' AND alarm_status='pending_phone_sync'
      THEN 'phone_received' WHEN snoozed_until IS NOT NULL AND alarm_status='pending_phone_sync' THEN 'pending_change' ELSE repeat_rule END
      FROM reminders WHERE deleted_at IS NULL AND date(scheduled_at,'localtime')=?
    ORDER BY stamp,id
"""

@Composable
internal fun JournalTimeline(db:AppDb,day:LocalDate,changed:()->Unit,home:Boolean) {
    val rev=LocalRevision.current
    val rows=remember(db,rev,day){db.query(dayEvents,Array(4){day.toString()})}
    val pulse = remember(db,rev,day) { db.dayState(day).let { state ->
        listOf("mood","energy","reflection").any { state.studyText(it).isNotBlank() }
    } }
    if(rows.isEmpty() && pulse) {
        Text(if(home) "已记下今天的状态。" else "这天留下了心情、精力或回看。",color=JournalPalette.pine,fontSize=14.sp)
    } else if(rows.isEmpty()){
        if(!home) Text("这一天还没有记录。可点击右上角「安排事项」排定日程或补记想法。",
            Modifier.padding(vertical=18.dp),fontSize=13.5.sp,color=JournalPalette.muted)
        else Column(Modifier.fillMaxWidth().background(JournalPalette.surfaceWarm,RoundedCornerShape(14.dp))
            .padding(horizontal=16.dp,vertical=28.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            JournalIcon("edit_road_outlined",28.dp,JournalPalette.muted)
            Spacer(Modifier.height(8.dp))
            Text("今天这一页还是崭新的空白纸。",fontWeight=FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text("在上方写一句闪念、开启 2 分钟最低行动，或抽一张今日冒险来落第一笔吧。",
                fontSize=12.5.sp,lineHeight=18.sp,textAlign=TextAlign.Center,color=JournalPalette.muted)
        }
    } else Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        rows.forEach{r -> key(r["id"],r["kind"]){TimelineEntry(db,r,changed)}}
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimelineEntry(db:AppDb,r:Row,changed:()->Unit) {
    val ctx=LocalContext.current
    val notice=LocalNotice.current
    val id=r["id"] as String
    val kind=r["kind"] as String
    val title=r["title"].toString()
    val status=r["status"]
    val extra=r["extra"]
    val (icon,accent,bg)=when(kind){
        "冒险盖章"->Triple("explore",JournalPalette.amber,JournalPalette.amberSoft)
        "提醒"->Triple("alarm",JournalPalette.coral,JournalPalette.coralSoft)
        "学习记录"->Triple("menu_book",JournalPalette.pine,JournalPalette.pineSoft)
        else->Triple("edit_note",JournalPalette.ink,JournalPalette.surfaceWarm)
    }
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),
        color=if(kind=="冒险盖章")JournalPalette.amberSoft.copy(alpha=.32f) else JournalPalette.surface,
        border=BorderStroke(1.dp,if(kind=="冒险盖章")accent.copy(alpha=.35f) else JournalPalette.line)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(30.dp).background(bg,RoundedCornerShape(9.dp)),contentAlignment=Alignment.Center){JournalIcon(icon,17.dp,accent)}
                Spacer(Modifier.width(10.dp))
                FlowRow(Modifier.weight(1f), horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    StatusPill(if(kind=="冒险盖章")"冒险盖章" else kind,accent,bg)
                    if(kind=="学习记录")StatusPill("$extra 分钟",JournalPalette.pine,JournalPalette.pineSoft)
                    if(kind=="提醒"){
                        val badge=when(status){
                            "completed"->Triple("✓ 已完成",JournalPalette.pine,JournalPalette.pineSoft)
                            "local_scheduled"->Triple("本机已安排",JournalPalette.pine,JournalPalette.pineSoft)
                            "pending_phone_sync"->Triple("等待手机接收",JournalPalette.amber,JournalPalette.amberSoft)
                            "permission_missing"->Triple("待开启精确闹钟",JournalPalette.coral,JournalPalette.coralSoft)
                            else->Triple("已记录",JournalPalette.muted,JournalPalette.surfaceWarm)
                        }
                        StatusPill(when(extra){"phone_received"->"手机已接收";"pending_change"->"等待手机接收改期";else->badge.first},badge.second,badge.third)
                    }
                }
                IconButton(onClick={copyJournalText(ctx,title);notice("已复制内容到剪贴板")},modifier=Modifier.size(36.dp).journalDescription("复制文本")){
                    JournalIcon("copy_rounded",16.dp,JournalPalette.muted)
                }
            }
            Spacer(Modifier.height(10.dp))
            if(kind!="随手记" || title!="（多媒体随手记）") Text(title,fontSize=14.5.sp,lineHeight=22.sp,color=JournalPalette.ink,textDecoration=
                if(kind=="提醒" && status=="completed")TextDecoration.LineThrough else null)
            if(kind=="随手记" || kind=="冒险盖章") MediaViewer(db,if(kind=="随手记")"note" else "adventure_log",id)
            if(kind=="随手记"){
                var mode by remember {mutableStateOf("")}
                var show by remember {mutableStateOf(false)}
            NoteAdventureResults(db,id)
                TextButton({show=!show}){Text("从这条记录出发")}
                if(show)StudyWrap{
                    TextButton({db.addClue(title,noteId=id);notice("已收进好奇清单");show=false;changed()}){Text("想试试")}
                    TextButton({mode="task"}){Text("转学习任务")}
                    TextButton({mode="remind"}){Text("设提醒")}
                }
                if(mode=="task"){
                    val plans=remember{db.list("study_plans")}
                    var planId by remember{mutableStateOf(selectedStudyPlan(db,plans)?.studyText("id").orEmpty())}
                    var task by remember{mutableStateOf(title)}
                    PanelDialog("加入今天的学习","添加",{mode=""},{
                        if(task.isBlank())notice("请先写下具体任务")
                        else{
                            db.tx {
                                val pid=planId.ifEmpty{db.insert("study_plans",mapOf("name" to "从手记出发","daily_target_minutes" to 25))}
                                val plan=db.get("study_plans",pid)!!
                                val opts=db.planOptions(pid)
                                val mins=plan.studyNumber("daily_target_minutes").toInt()
                                db.addSteps(pid,listOf(TrailStep("来自手记",task,LocalDate.now(),
                                    minOf(mins,plan.studyNumber("default_focus_minutes").toInt()))),
                                    (opts["weekdays"] as? Number)?.toInt()?:127,mins)
                                selectStudyPlan(db,pid)
                            }
                            mode="";show=false;changed();notice("已添加到今天的学习")
                        }
                    }){
                        Column{
                            if(plans.isNotEmpty())Choice("计划",planId,plans.associate{it.studyText("id") to it.studyText("name")}){planId=it}
                            Entry("任务",task){task=it}
                        }
                    }
                }
                if(mode=="remind"){
                    LaunchedEffect(id){
                        mode=""
                        pickAppointment(ctx,java.time.LocalDateTime.now().plusHours(1)){time->
                            if(time<=java.time.LocalDateTime.now())notice("请选择未来的时间")
                            else{
                                db.insert("reminders",mapOf("note_id" to id,"title" to title,
                                    "scheduled_at" to time.atZone(java.time.ZoneId.systemDefault()).toInstant().toString(),
                                    "repeat_rule" to "none","alarm_status" to "permission_missing"))
                                changed();show=false;notice("已添加提醒，请在足迹查看安排状态")
                            }
                        }
                    }
                }
            }
            if(kind=="提醒" && status!="completed"){
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    JournalAction("完成约定","check",{db.update("reminders",id,mapOf("alarm_status" to "completed"));changed()})
                    JournalAction("稍后 +1小时","snooze",{
                        val at=Instant.now().plusSeconds(3600).toString()
                        db.update("reminders",id,mapOf("scheduled_at" to at,"snoozed_until" to at,"alarm_status" to "permission_missing"));changed()
                    })
                }
            }
        }
    }
}
