package com.example.mysystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun showLearningFirst(next:NextStudy, day:LocalDate, accepted:Boolean, scheduled:Boolean):Boolean =
    next.running || next.paused || (!accepted && scheduled && next.step?.day?.let{it<=day}==true)

@Composable
internal fun footprintTotal(db: AppDb): Int {
    val count by produceState(0, db, LocalRevision.current) {
        value = withContext(Dispatchers.IO) {
            db.query("SELECT count(*) total FROM ($timelineSql) WHERE kind!='提醒'").single().studyNumber("total").toInt()
        }
    }
    return count
}

@Composable
internal fun JournalHome(
    db: AppDb, changed: () -> Unit, study: () -> Unit, adventure: () -> Unit,
    onCalendar: (LocalDate) -> Unit = {}, openWorld: () -> Unit = adventure
) {
    val rev=LocalRevision.current
    val now=LocalDateTime.now()
    val day=now.toLocalDate()
    val state=remember(rev,day){db.dayState(day)}
    val rest=state.studyFlag("rest")
    val pace=(state["pace"] as? Number)?.toInt()?:1
    val active=remember(rev,day){Adventures(db).current(day.toString())}
    val completed=remember(rev,day){db.query("SELECT quest_text,completion_note FROM adventure_logs WHERE date=? AND deleted_at IS NULL AND status='completed' ORDER BY completed_at DESC LIMIT 1",arrayOf(day.toString())).firstOrNull()}
    val invitation=remember(rev,day,rest,active,completed){if(!rest && active==null && completed==null)
        try{db.dailyInvite(day)}catch(_:IllegalArgumentException){null} else null}
    val total = footprintTotal(db)
    val notice=LocalNotice.current
    val next=remember(day,rev){db.nextStudy(day)}
    val pid=next.plan?.studyText("id")
    val old=next.draft?.let { it["date"]!=day.toString() }==true
    val options=remember(pid,rev){pid?.let { db.planOptions(it) }.orEmpty()}
    val scheduled=options["rest_day"]!=day.toString() && day.studyDay((options["weekdays"] as? Number)?.toInt()?:127)
    val first=showLearningFirst(next,day,active?.get("status")=="accepted",scheduled)
    val learningAction=when{
        old->"查看上次草稿"
        next.running->"回到专注"
        next.paused->"继续专注"
        next.step!=null && next.step.day>day->"提前开始"
        else->"先做两分钟"
    }
    fun openPlan() {
        selectStudyPlan(db,pid?:"free")
        changed()
        study()
    }
    fun start() {
        try {
            if(!old && !next.running) db.startShort(next,day)
            openPlan()
        } catch(e:Exception) { notice(e.localizedMessage?:"暂时无法启动") }
    }
    val adventureLabel=when{
        active?.get("status")=="accepted"->"继续冒险"
        active!=null->"待接取"
        completed!=null->"今天的发现"
        rest->"今天留白"
        else->"今日冒险"
    }
    val adventureTitle=active?.studyText("quest_text")?.substringBefore('\n')
        ?:completed?.let { it.studyText("completion_note").ifBlank{it.studyText("quest_text").substringBefore('\n')} }
        ?:if(rest)"今天留白，也很好。" else invitation?.question?:"今天，有什么想亲自去试试？"
    val learn:@Composable ()->Unit={
        Surface(Modifier.fillMaxWidth(),color=JournalPalette.pineSoft,shape=RoundedCornerShape(20.dp)){
            Column(Modifier.padding(horizontal=17.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    JournalIcon("menu_book",17.dp,JournalPalette.pine)
                    Spacer(Modifier.width(7.dp))
                    Text(next.plan?.studyText("name")?:"今天的第一步",Modifier.weight(1f),fontSize=13.sp,color=JournalPalette.pineDeep,
                        fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(when{
                        next.running->"专注中"
                        next.paused->"已暂停"
                        next.step!=null && next.step.day>day->"${next.step.day.monthValue} 月 ${next.step.day.dayOfMonth} 日"
                        next.step!=null->"${next.step.minutes} 分钟"
                        pid==null->"自由节奏"
                        else->"今天"
                    },color=JournalPalette.muted,fontSize=12.sp)
                }
                val title = if(old) "有一段学习还没结束" else next.step?.title
                    ?:next.plan?.studyText("minimum_action")?.takeIf { it.isNotBlank() }
                    ?:"翻开资料，标出一个想弄懂的问题。"
                Text(title,fontWeight=FontWeight.SemiBold,fontSize=17.sp,lineHeight=23.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                StudyWrap {
                    StudyControl("play_arrow_rounded",learningAction,::start,"filled")
                    TextButton(::openPlan){Text(if(pid==null)"创建计划" else "查看计划")}
                }
            }
        }
    }
    val explore:@Composable ()->Unit={
        Surface(onClick=adventure,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp),color=JournalPalette.surface,
            border=BorderStroke(1.dp,JournalPalette.line)){
            Column(Modifier.padding(horizontal=17.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    JournalIcon("explore",18.dp,JournalPalette.amber)
                    Spacer(Modifier.width(7.dp))
                    Text(adventureLabel,Modifier.weight(1f),
                        fontWeight=FontWeight.Bold,fontSize=13.sp,color=JournalPalette.amber)
                    Text(when{active!=null->"继续";completed!=null->"再去探索";rest->"重新出发";else->"揭开冒险"},fontSize=13.sp,color=JournalPalette.amber)
                    JournalIcon("chevron_right",17.dp,JournalPalette.amber)
                }
                Text(adventureTitle,
                    fontWeight=FontWeight.SemiBold,fontSize=18.sp,lineHeight=25.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
                if(invitation!=null){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                        paceNames.forEachIndexed{i,label->
                            val bg by animateColorAsState(if(i==pace)JournalPalette.amberSoft else JournalPalette.surfaceWarm,label="当前心情")
                            Surface(onClick={db.setDay(day,"pace",i);changed()},color=bg,shape=RoundedCornerShape(12.dp),modifier=Modifier.weight(1f)){
                                Box(Modifier.heightIn(min=38.dp),contentAlignment=Alignment.Center){
                                    Text(label,fontSize=12.sp,color=if(i==pace)JournalPalette.amber else JournalPalette.muted,fontWeight=FontWeight.Medium)
                                }
                            }
                        }
                        IconButton({db.dailyInvite(day,true);changed()},Modifier.size(38.dp).journalDescription("换个灵感")){
                            JournalIcon("casino_outlined",20.dp,JournalPalette.amber)
                        }
                    }
                }
            }
        }
    }
    PageColumn {
        Column(Modifier.fillMaxWidth()) {
            HomeScenery(db, now, total, onCalendar)
            TextButton(openWorld, Modifier.align(Alignment.End), contentPadding=PaddingValues(horizontal=6.dp)) {
                JournalIcon("explore_outlined", 16.dp)
                Spacer(Modifier.width(5.dp))
                Text(WORLD_LINK, fontSize=13.sp, lineHeight=18.sp)
                JournalIcon("chevron_right", 16.dp)
            }
            if(first) learn() else explore()
            Spacer(Modifier.height(8.dp))
            Surface(onClick=if(first) adventure else ::openPlan,
                color=JournalPalette.surface,shape=RoundedCornerShape(16.dp),border=BorderStroke(1.dp,JournalPalette.line),
                modifier=Modifier.fillMaxWidth()) {
                Row(Modifier.heightIn(min=54.dp).padding(start=15.dp,end=8.dp,top=4.dp,bottom=4.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    JournalIcon(if(first)"explore" else "menu_book",19.dp,if(first)JournalPalette.amber else JournalPalette.pine)
                    if(first){
                        Text(adventureLabel,fontSize=14.sp,fontWeight=FontWeight.SemiBold,color=JournalPalette.amber)
                        Text(adventureTitle,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=14.sp)
                        JournalIcon("chevron_right",18.dp,JournalPalette.muted)
                    } else {
                        Text(if(old)"上次的学习" else next.step?.title?:next.plan?.studyText("name")?:"自由专注",
                            Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold,fontSize=15.sp)
                        TextButton(onClick=::start){Text(learningAction)}
                    }
                }
            }
        }
        NoteEditor(db,day,changed)
        DailyPulse(db,day,changed)
        WeekPath(db,day,onCalendar)
        Section("今日轨迹 · $day"){JournalTimeline(db,day,changed,true)}
    }
}

@Composable
internal fun DailyPulse(db:AppDb,day:LocalDate,changed:()->Unit){
    val rev=LocalRevision.current
    val state=remember(day,rev){db.dayState(day)}
    var reflection by rememberSaveable(day.toString()){mutableStateOf(state.studyText("reflection"))}
    var open by rememberSaveable(day.toString()){mutableStateOf(LocalTime.now().hour>=18)}
    JournalCard {
        Text("此刻的我",fontWeight=FontWeight.Bold,fontSize=17.sp)
        listOf("mood" to listOf("开心","平静","烦闷","低落","期待"),"energy" to listOf("想休息","还不错","精力充沛")).forEach{(key,labels)->
            StudyWrap{labels.forEach{label->
                FilterChip(state[key]==label,{db.setDay(day,key,if(state[key]==label)"" else label);changed()},{Text(label,fontSize=13.sp)})
            }}
        }
        TextButton({open=!open}){Text(if(open)"收起晚间回看" else "晚间回看")}
        if(open){
            val pieces=remember(day,rev){db.query("""SELECT kind,title FROM ($timelineSql) WHERE day=? AND kind!='提醒'
                ORDER BY stamp DESC""",arrayOf(day.toString())).distinctBy{it["kind"]}}
            pieces.forEach{Text("${it["kind"]}   ${it["title"]}",maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=13.sp,color=JournalPalette.muted)}
            StudyField("哪一刻，你觉得自己做了选择？",reflection,lines=2){reflection=it}
            TextButton({db.setDay(day,"reflection",reflection);changed()},enabled=reflection!=state.studyText("reflection")){Text("保存回看")}
        }
    }
}

@Composable
private fun WeekPath(db:AppDb,day:LocalDate,select:(LocalDate)->Unit){
    val monday=day.minusDays(day.dayOfWeek.value-1L)
    val active=remember(day,LocalRevision.current){
        db.query("""SELECT day FROM ($timelineSql) WHERE kind!='提醒' AND day BETWEEN ? AND ?
            UNION SELECT day FROM trail_days WHERE day BETWEEN ?1 AND ?2 AND (mood<>'' OR energy<>'' OR reflection<>'')""",
            arrayOf(monday.toString(),monday.plusDays(6).toString())).map{it["day"]}.toSet()
    }
    JournalCard{
        Text("这一周走过的路",fontSize=17.sp,fontWeight=FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment=Alignment.CenterVertically){
            repeat(7){i->
                val date=monday.plusDays(i.toLong())
                val lit=date.toString() in active
                Column(Modifier.weight(1f).clickable{select(date)}.journalDescription("查看 $date"),horizontalAlignment=Alignment.CenterHorizontally){
                    Text("一二三四五六日"[i].toString(),fontSize=12.sp,color=JournalPalette.muted)
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.size(30.dp).background(if(lit)JournalPalette.pine else JournalPalette.surfaceWarm,CircleShape)
                        .then(if(date==day)Modifier.border(2.dp,JournalPalette.amber,CircleShape) else Modifier),contentAlignment=Alignment.Center){
                        Text(date.dayOfMonth.toString(),fontSize=12.sp,color=if(lit)JournalPalette.onAccent else JournalPalette.ink)
                    }
                }
            }
        }
    }
}
