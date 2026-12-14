package com.example.mysystem

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*
import kotlinx.coroutines.launch

internal fun Modifier.journalDescription(label:String)=semantics{contentDescription=label}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun JournalCalendar(db:AppDb,changed:()->Unit,initial:String="") {
    var selected by rememberSaveable{mutableStateOf(initial.ifBlank{LocalDate.now().toString()})}
    val day=LocalDate.parse(selected)
    var schedule by rememberSaveable{mutableStateOf(false)}
    var searching by rememberSaveable{mutableStateOf(false)}
    val scroll=rememberScrollState()
    val scope=rememberCoroutineScope()
    var detailsTop by remember{mutableIntStateOf(0)}
    PageColumn(scroll) {
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
            itemVerticalAlignment=Alignment.CenterVertically) {
            PageHeading("足迹","沿着日期，重访走过的路。")
            JournalAction("搜索足迹","search",{searching=true},tonal=true)
        }
        Box(Modifier.onPlaced { detailsTop=(it.positionInParent().y+it.size.height).toInt() }) {
            MonthCard(db,day){selected=it.toString()}
        }
        val pulse=remember(day,LocalRevision.current){db.dayState(day)}
        val memory=listOf("mood","energy","reflection").map{pulse.studyText(it)}.filter{it.isNotBlank()}
        if(memory.isNotEmpty())JournalCard{
            Text("这一天的我",color=JournalPalette.pine,fontWeight=FontWeight.Bold)
            Text(memory.joinToString("  ·  "))
        }
        val tasks=remember(day,LocalRevision.current){db.query("""SELECT t.*,p.name FROM trail_tasks t
            JOIN trail_stages s ON t.stage_id=s.id JOIN study_plans p ON p.id=s.plan_id
            WHERE p.deleted_at IS NULL AND t.day=? ORDER BY t.rowid""",arrayOf(day.toString()))}
        if(tasks.isNotEmpty())JournalCard{
            Text("学习安排",color=JournalPalette.pine,fontWeight=FontWeight.Bold)
            tasks.forEach{Text((if(it.studyFlag("done"))"✓ " else "○ ")+it["name"]+" · "+it["title"])}
        }
        JournalCard {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Text("$day (${weekdayZh(day)}) 的记录与约定",Modifier.weight(1f),fontSize=16.sp,fontWeight=FontWeight.Bold,lineHeight=22.sp)
                JournalAction("安排事项","add_alarm_outlined",{schedule=true},tonal=true)
            }
            Spacer(Modifier.height(14.dp))
            JournalTimeline(db,day,changed,false)
        }
        WeeklyReview(db,day,changed)
        Milestones(db)
    }
    if(searching) FootprintSearch(db,close={searching=false}) { date ->
        selected=date
        searching=false
        scope.launch {
            // The new month can occupy a different number of calendar rows.
            withFrameNanos { }
            scroll.scrollTo(detailsTop)
        }
    }
    if(schedule) ScheduleEditor(db,day,{schedule=false}){schedule=false;changed()}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthCard(db:AppDb,day:LocalDate,select:(LocalDate)->Unit) {
    val first=day.withDayOfMonth(1)
    val rev=LocalRevision.current
    val ctx=LocalContext.current
    val today=LocalDate.now()
    val marks=remember(first,rev) {
        val args=arrayOf(first.toString(),first.plusMonths(1).minusDays(1).toString())
        db.query("""SELECT DISTINCT day,kind FROM ($timelineSql) WHERE day BETWEEN ? AND ?
            UNION SELECT day,'随手记' FROM trail_days WHERE day BETWEEN ? AND ? AND (mood<>'' OR energy<>'' OR reflection<>'')
            UNION SELECT t.day,'学习记录' FROM trail_tasks t JOIN trail_stages s ON t.stage_id=s.id
            JOIN study_plans p ON p.id=s.plan_id WHERE p.deleted_at IS NULL AND t.day BETWEEN ? AND ?""",args+args+args).groupBy { it["day"] as String }
            .mapValues { (_,rows)->rows.map{it["kind"] as String}.toSet() }
    }
    JournalCard {
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalArrangement=Arrangement.spacedBy(8.dp),
            itemVerticalAlignment=Alignment.CenterVertically) {
            Row(verticalAlignment=Alignment.CenterVertically){
                IconButton(onClick={select(first.minusMonths(1))},modifier=Modifier.journalDescription("上个月")){JournalIcon("chevron_left",24.dp)}
                Text("${day.year} 年 ${day.monthValue} 月",fontSize=18.sp,fontWeight=FontWeight.Bold)
                IconButton(onClick={select(first.plusMonths(1))},modifier=Modifier.journalDescription("下个月")){JournalIcon("chevron_right",24.dp)}
            }
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                JournalAction("回到今日","my_location_outlined",{select(LocalDate.now())})
                JournalAction(day.toString(),"event",{journalPickDay(ctx,day,LocalDate.of(1900,1,1),LocalDate.of(2200,1,1),select)})
            }
        }
        Spacer(Modifier.height(12.dp))
        Row { "一二三四五六日".forEach{Text(it.toString(),Modifier.weight(1f),fontSize=12.sp,color=JournalPalette.muted,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)} }
        Spacer(Modifier.height(8.dp))
        val offset=first.dayOfWeek.value-1
        Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
            repeat((day.lengthOfMonth()+offset+6)/7){week->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    repeat(7){weekday->
                        val number=week*7+weekday-offset+1
                        if(number !in 1..day.lengthOfMonth()) Spacer(Modifier.weight(1f)) else {
                            val d=first.withDayOfMonth(number)
                            val selected=d==day
                            val kinds=marks[d.toString()].orEmpty()
                            Surface(onClick={select(d)}, modifier=Modifier.weight(1f).height(46.dp).journalDescription(d.toString()),
                                shape=RoundedCornerShape(12.dp),
                                color=when{selected->JournalPalette.pine;d==today->JournalPalette.amberSoft;else->Color.Transparent},
                                border=if(d==today && !selected)BorderStroke(1.2.dp,JournalPalette.amber) else null) {
                                Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                                    Text(number.toString(),fontSize=13.5.sp,lineHeight=17.sp,
                                        fontWeight=if(selected || d==today)FontWeight.Bold else FontWeight.Medium,
                                        color=if(selected)JournalPalette.onAccent else JournalPalette.ink)
                                    Spacer(Modifier.height(4.dp))
                                    Row(Modifier.height(7.dp),horizontalArrangement=Arrangement.spacedBy(2.dp),verticalAlignment=Alignment.CenterVertically){
                                        if("学习记录" in kinds) CalendarDot(if(selected) JournalPalette.onAccent else JournalPalette.pine)
                                        if("冒险盖章" in kinds) CalendarDot(if(selected) JournalPalette.amberSoft else JournalPalette.amber)
                                        if("随手记" in kinds) CalendarDot(if(selected) JournalPalette.onAccent.copy(alpha=.7f) else JournalPalette.muted)
                                        if("提醒" in kinds) CalendarDot(if(selected) JournalPalette.coralSoft else JournalPalette.coral)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp));HorizontalDivider(color=JournalPalette.line);Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement=Arrangement.spacedBy(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            listOf("学习" to JournalPalette.pine,"冒险盖章" to JournalPalette.amber,"随手记" to JournalPalette.muted,"日程提醒" to JournalPalette.coral).forEach{(name,tint)->
                Row(verticalAlignment=Alignment.CenterVertically){CalendarDot(tint);Spacer(Modifier.width(4.dp));Text(name,fontSize=11.5.sp,color=JournalPalette.muted)}
            }
        }
    }
}

@Composable
private fun CalendarDot(color:Color)=Box(Modifier.size(5.5.dp).background(color,CircleShape))

@Composable
private fun ScheduleEditor(db:AppDb,day:LocalDate,close:()->Unit,changed:()->Unit) {
    val notice=LocalNotice.current
    var text by rememberSaveable{mutableStateOf("")}
    var time by rememberSaveable{mutableStateOf(db.list("user_profile_settings").single()["default_reminder_time"] as String)}
    var invalid by rememberSaveable{mutableStateOf(false)}
    AlertDialog(onDismissRequest=close,title={Text("在 $day 安排事项或记录")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            JournalTextField("内容（如：给朋友发消息 / 复习第3章）",text,{text=it})
            JournalTextField("提醒时间 HH:mm（留空则只存记录不设提醒）",time,{time=it;invalid=false})
            if(invalid)Text("提醒时间请使用 HH:mm 格式，或留空",color=JournalPalette.coral)
        }},
        dismissButton={TextButton(onClick=close){Text("取消")}},
        confirmButton={Button(onClick={
            val raw=time.trim()
            val hhmm=runCatching{LocalTime.parse(raw)}.getOrNull()
            when {
                text.isBlank()->close()
                raw.isNotEmpty() && (raw.length!=5 || hhmm==null)->invalid=true
                else->try {
                    db.saveNote(text.trim(),day,hhmm?.let{Appointment(day.atTime(it))},emptyList())
                    changed()
                } catch(e:Exception){notice("操作未完成 · ${e.localizedMessage}")}
            }
        }){Text("保存")}})
}

@Composable
private fun JournalTextField(label:String,value:String,onEdit:(String)->Unit,hint:String="",minLines:Int=1,maxLines:Int=4){
    OutlinedTextField(value,onEdit,Modifier.fillMaxWidth(),label={Text(label)},placeholder={Text(hint)},minLines=minLines,maxLines=maxLines,
        shape=RoundedCornerShape(12.dp),colors=journalFieldColors())
}

private data class WeekSummary(val notes:Int,val sessions:Int,val minutes:Double,val quests:Int,val pending:Int,val highlights:List<String>)
private fun weekSummary(db:AppDb,monday:LocalDate,sunday:LocalDate):WeekSummary {
    val args=arrayOf(monday.toString(),sunday.toString())
    val notes=db.query("SELECT content FROM notes WHERE deleted_at IS NULL AND entry_date BETWEEN ? AND ? ORDER BY created_at DESC",args)
    val sessions=db.query("SELECT product,actual_minutes FROM study_sessions WHERE deleted_at IS NULL AND record_state='saved' AND date BETWEEN ? AND ? ORDER BY date DESC,updated_at DESC",args)
    val quests=db.query("SELECT quest_text FROM adventure_logs WHERE deleted_at IS NULL AND status='completed' AND date BETWEEN ? AND ? ORDER BY completed_at DESC,created_at DESC,id",args)
    val pending=db.query("SELECT count(*) n FROM reminders WHERE deleted_at IS NULL AND alarm_status NOT IN ('completed','cancelled') AND date(scheduled_at,'localtime') BETWEEN ? AND ?",args)
    val highlights=buildList{
        quests.take(2).forEach{add("冒险："+it["quest_text"].toString().substringBefore('\n'))}
        sessions.take(2).forEach{val product=it["product"].toString().trim();if(product.isNotEmpty())add("学习：$product")}
        notes.take(3).forEach{add("手记："+it["content"].toString().trim().replace('\n',' '))}
    }
    return WeekSummary(notes.size,sessions.size,sessions.sumOf{(it["actual_minutes"] as? Number)?.toDouble()?:0.0},
        quests.size,(pending.single()["n"] as Number).toInt(),highlights)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeeklyReview(db:AppDb,day:LocalDate,changed:()->Unit) {
    val monday=day.minusDays(day.dayOfWeek.value-1L)
    val sunday=monday.plusDays(6)
    val rev=LocalRevision.current
    val ctx=LocalContext.current
    val notice=LocalNotice.current
    val saved=remember(monday,rev){db.query("SELECT * FROM weekly_reviews WHERE deleted_at IS NULL AND week_start=? ORDER BY updated_at DESC LIMIT 1",arrayOf(monday.toString())).firstOrNull()}
    val stats=remember(monday,rev){weekSummary(db,monday,sunday)}
    var summary by rememberSaveable(monday.toString()){mutableStateOf(saved?.get("summary")?.toString().orEmpty())}
    var next by rememberSaveable(monday.toString()){mutableStateOf(saved?.get("next_step")?.toString().orEmpty())}
    var remind by rememberSaveable(monday.toString()){mutableStateOf(false)}
    Section("这一周 · $monday ~ $sunday") {
        Text("每周花 3 分钟回看这一章的真实痕迹，从经历里提炼一句发现，再定一个下周想试的小行动。",fontSize=12.5.sp,lineHeight=18.sp,color=JournalPalette.muted)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            StatusPill("本周手记 ${stats.notes} 条",JournalPalette.pine,JournalPalette.pineSoft)
            StatusPill("学习 ${fixedMinutes(stats.minutes,0)} 分钟",JournalPalette.pine,JournalPalette.pineSoft)
            StatusPill("解锁冒险 ${stats.quests} 次",JournalPalette.amber,JournalPalette.amberSoft)
            if(stats.pending>0)StatusPill("待完成约定 ${stats.pending} 项",JournalPalette.coral,JournalPalette.coralSoft)
        }
        val states=remember(monday,rev){db.query("SELECT * FROM trail_days WHERE day BETWEEN ? AND ? AND (mood<>'' OR energy<>'' OR reflection<>'') ORDER BY day",
            arrayOf(monday.toString(),sunday.toString()))}
        states.forEach{
            Text(weekdayZh(LocalDate.parse(it.studyText("day")))+"   "+listOf("mood","energy","reflection").map { k -> it.studyText(k) }.filter(String::isNotEmpty).joinToString(" · "),fontSize=13.sp)
        }
        if(stats.highlights.isNotEmpty()) {
            Text("点选一条本周线索带入复盘：",fontSize=12.sp,color=JournalPalette.muted)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                stats.highlights.forEach{h->JournalChip(if(h.length>26)h.take(26)+"…" else h){
                    summary=(if(summary.isBlank())"" else summary+"\n")+"从「$h」里，我发现："
                }}
            }
        }
        JournalTextField("我发现……（本周最有启发的一个观察或规律）",summary,{summary=it},
            "例如：我发现只要晚饭后立刻做 2 分钟最低行动，后面往往能顺畅学满 40 分钟。",2,4)
        JournalTextField("下周想试的一个行动",next,{next=it},"例如：每天早上到工位先关掉群通知专注 25 分钟",1,1)
        Row(Modifier.fillMaxWidth().clickable{remind=!remind},verticalAlignment=Alignment.CenterVertically) {
            Checkbox(remind,{remind=it});Text("保存时同时将「下周想试的行动」加入下周一提醒",fontSize=14.sp)
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            JournalAction("保存本章小结","bookmark_added_outlined",{
                db.tx {
                    val fields=mapOf("week_start" to monday.toString(),"summary" to summary.trim(),"next_step" to next.trim())
                    if(saved==null) db.insert("weekly_reviews",fields) else db.update("weekly_reviews",saved["id"] as String,fields)
                    if(remind && next.isNotBlank()) {
                        val time=LocalTime.parse(db.list("user_profile_settings").single()["default_reminder_time"] as String)
                        db.saveNote("【下周行动】"+next.trim(),LocalDate.now(),Appointment(monday.plusWeeks(1).atTime(time)),emptyList())
                    }
                }
                remind=false;changed();notice("✓ 本周章节小结已归档")
            },filled=true)
            JournalAction("复制周摘要","copy_outlined",{
                val text=listOf("【我的系统 · 本周章节小结】($monday ~ $sunday)",
                    "• 随手记念头：${stats.notes} 条","• 学习：${stats.sessions} 次（累计 ${fixedMinutes(stats.minutes,1)} 分钟）",
                    "• 完成今日冒险：${stats.quests} 次","• 我发现：${summary.trim().ifEmpty{"（待补充）"}}","• 下周想试的行动：${next.trim().ifEmpty{"（待补充）"}}").joinToString("\n")
                copyJournalText(ctx,text);notice("✓ 本周章节摘要已复制，可直接发给规划聊天")
            })
        }
    }
}

@Composable
private fun Milestones(db:AppDb){
    val rev=LocalRevision.current
    val achievements=remember(rev){
        val days=db.query("""SELECT day FROM ($timelineSql) WHERE kind!='提醒'
            UNION SELECT day FROM trail_days WHERE mood<>'' OR energy<>'' OR reflection<>''
            ORDER BY day""").mapNotNull {
            runCatching { LocalDate.parse(it.studyText("day")) }.getOrNull()
        }
        val attempts=db.query("SELECT source,date FROM adventure_logs WHERE deleted_at IS NULL AND status='completed' ORDER BY date")
        val revisit=db.hasRevisitedClue()
        listOf(
            "第一次主动尝试" to attempts.isNotEmpty(),
            "给自己出题" to attempts.any{it["source"]=="user_custom"},
            "带着问题回来" to revisit,
            "重新出发" to days.zipWithNext().any{(a,b)->a.plusDays(1)<b},
            "七种日常" to (days.size>=7)
        )
    }
    Section("沿途印章"){
        Text("已点亮 ${achievements.count{it.second}} 枚。每一次回来都算数。",color=JournalPalette.muted,fontSize=13.sp)
        StudyWrap{
            achievements.forEach{(name,lit)->
                StatusPill(if(lit)"✓  $name" else name,if(lit)JournalPalette.amber else JournalPalette.muted,
                    if(lit)JournalPalette.amberSoft else JournalPalette.surfaceWarm)
            }
        }
    }
}

internal fun AppDb.hasRevisitedClue()=query("""
    SELECT 1 FROM trail_curiosity c JOIN trail_seen v ON c.id=v.clue_id
        WHERE c.resolved=1 AND v.day>c.day
    UNION ALL SELECT 1 FROM trail_curiosity c JOIN trail_preferences a ON a.value=c.id
        JOIN adventure_logs l ON a.name='adventure_clue/'||l.id
        WHERE l.deleted_at IS NULL AND l.status='completed' AND l.date>c.day
    LIMIT 1""").isNotEmpty()
