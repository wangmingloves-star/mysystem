package com.example.mysystem

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

internal val studyFields = listOf("product" to "实际产物","blocker" to "阻塞原因","next_step" to "下一步","reflection" to "本人复盘")
internal fun studyMinutes(n: Number) = String.format(Locale.ROOT,"%.1f",n.toDouble())

@Composable
internal fun StudyField(label:String,value:String,modifier:Modifier=Modifier,hint:String="",
                        lines:Int=1,maxLines:Int=Int.MAX_VALUE,keyboard:KeyboardType=KeyboardType.Text,edit:(String)->Unit) {
    OutlinedTextField(value,edit,modifier.fillMaxWidth(),label={Text(label)},placeholder={if(hint.isNotEmpty()) Text(hint)},
        minLines=lines,maxLines=maxLines,shape=RoundedCornerShape(12.dp),
        colors=OutlinedTextFieldDefaults.colors(focusedContainerColor=JournalPalette.surface,unfocusedContainerColor=JournalPalette.surface,unfocusedBorderColor=JournalPalette.line,focusedBorderColor=JournalPalette.pine),
        keyboardOptions=KeyboardOptions(keyboardType=keyboard))
}

@Composable
internal fun StudyCard(inset:Dp=20.dp,content:@Composable ColumnScope.()->Unit) {
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp),color=JournalPalette.surface,
        border=BorderStroke(1.dp,JournalPalette.line)) {
        Column(Modifier.padding(inset),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
    }
}

@Composable
internal fun StudyControl(icon:String,label:String,onClick:()->Unit,style:String="text",
                          color:Color=JournalPalette.pine,enabled:Boolean=true) {
    val modifier=Modifier
    val content:@Composable RowScope.()->Unit = {
        JournalIcon(icon,17.dp); Spacer(Modifier.width(6.dp)); Text(label,fontWeight=FontWeight.SemiBold)
    }
    when(style){
        "filled" -> Button(onClick,modifier,enabled,shape=RoundedCornerShape(12.dp),
            contentPadding=PaddingValues(horizontal=18.dp,vertical=12.dp),
            colors=ButtonDefaults.buttonColors(containerColor=color),content=content)
        "outlined" -> OutlinedButton(onClick,modifier,enabled,shape=RoundedCornerShape(12.dp),
            contentPadding=PaddingValues(horizontal=15.dp,vertical=11.dp),border=BorderStroke(1.dp,JournalPalette.line),
            colors=ButtonDefaults.outlinedButtonColors(contentColor=JournalPalette.ink),content=content)
        else -> TextButton(onClick,modifier,enabled,content=content)
    }
}

@Composable
internal fun StudyWrap(content:@Composable FlowRowScope.()->Unit) {
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),
        verticalArrangement=Arrangement.spacedBy(4.dp),itemVerticalAlignment=Alignment.CenterVertically,content=content)
}

@Composable
internal fun StudyCopy(session: Row, history:Boolean=false) {
    val ctx=LocalContext.current
    val notice=LocalNotice.current
    StudyControl(if(history)"copy_outlined" else "copy_all_outlined",if(history)"复制摘要" else "复制简短复盘",{
        val timerMin=studyMinutes(studyElapsed(session,System.currentTimeMillis())/60000.0)
        val actual=(session["actual_minutes"] as? Number)?.let{studyMinutes(it)+" 分钟"+
            if(session.studyFlag("actual_minutes_manual")) "（本人校正）" else "（计时参考）"} ?: "$timerMin 分钟（计时进行中）"
        val summary=listOf(
            "日期："+session.studyText("date"), "锚点："+session.studyText("anchor").ifEmpty{"未填"},
            "最低行动："+session.studyText("minimum_action").ifEmpty{"未填"},
            "最低行动完成："+if(session.studyFlag("minimum_done")) "是" else "否",
            "启动时刻："+session.studyText("started_at").replace('T',' ').ifEmpty{"未记录"},
            "实际工作时长：$actual（计时器原始累计 $timerMin 分钟）",
            "实际产物："+session.studyText("product").trim().ifEmpty{"暂无产物"},
            "阻塞原因："+session.studyText("blocker").trim().ifEmpty{"无"},
            "下一步："+session.studyText("next_step").trim().ifEmpty{"未填写"},
            "本人复盘："+session.studyText("reflection").trim().ifEmpty{"未填写"}
        ).joinToString("\n")
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("学习复盘",summary))
        notice("✓ 已复制结构化复盘摘要，可直接粘贴回规划聊天")
    },"outlined")
}

@Composable
private fun studyNow(session:Row):Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session["timer_status"],session["timer_running_since_ms"]) {
        now=System.currentTimeMillis()
        while(session["timer_status"]=="running"){delay(1000);now=System.currentTimeMillis()}
    }
    return now
}

@Composable
private fun StudyClock(db:AppDb,session:Row,defaultTarget:Int,timer:(String)->Unit) {
    val id=session.studyText("id")
    val prefs=remember(id,LocalRevision.current){db.sessionOptions(id)}
    var countdown by rememberSaveable(id){mutableStateOf(prefs.isEmpty() || prefs.studyFlag("countdown"))}
    var target by rememberSaveable(id,prefs["target"]){mutableIntStateOf((prefs["target"] as? Number)?.toInt()?:defaultTarget)}
    fun persist(){db.linkSession(id,prefs["task_id"] as? String,target,countdown)}
    val elapsed=studyElapsed(session,studyNow(session))/1000
    val limit=target*60L
    val reached=elapsed>=limit
    val running=session["timer_status"]=="running"
    fun fmt(s:Long)=String.format(Locale.ROOT,"%02d:%02d",s/60,s%60)
    StudyCard {
        Row(verticalAlignment=Alignment.CenterVertically){Text("专注时光",Modifier.weight(1f),fontWeight=FontWeight.Bold);TextButton(onClick={countdown=!countdown;persist()}){Text(if(countdown)"切换正计时" else "切换倒计时")}}
        StudyWrap { for(m in listOf(2,15,25,45,60,defaultTarget).distinct().sorted()) FilterChip(m==target,{target=m;persist()},{Text("${m}分",fontSize=12.sp)}) }
        Box(Modifier.size(188.dp).align(Alignment.CenterHorizontally),contentAlignment=Alignment.Center){
            CircularProgressIndicator(progress={(elapsed.toFloat()/limit).coerceIn(0f,1f)},modifier=Modifier.size(180.dp),
                color=if(reached)JournalPalette.amber else if(running)JournalPalette.pine else JournalPalette.muted,
                trackColor=JournalPalette.pineSoft,strokeWidth=10.dp,gapSize=0.dp)
            Column(horizontalAlignment=Alignment.CenterHorizontally){
                Text(when(session["timer_status"]){"running"->if(reached)"继续专注中" else "专注进行中";"paused"->"已暂停";"ended"->"本段已结束";else->"准备开始"},
                    color=if(reached)JournalPalette.amber else JournalPalette.muted,fontSize=11.5.sp,fontWeight=FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(if(countdown)(if(reached)"+" else "")+fmt(abs(limit-elapsed)) else fmt(elapsed),fontSize=38.sp,fontWeight=FontWeight.Light,letterSpacing=1.sp,
                    color=if(reached)JournalPalette.pine else JournalPalette.ink)
            }
        }
        Text(if(!countdown)"正向累计计时 · 目标参考 $target 分钟" else if(reached)"目标 $target 分钟已达成 · 累计专注 "+fmt(elapsed)
            else "倒计时目标 $target 分钟 · 已专注 "+fmt(elapsed),Modifier.fillMaxWidth(),textAlign=TextAlign.Center,fontSize=12.sp,color=JournalPalette.muted)
        if(reached) Text("这一段已走完。可以继续，也可以在下方写一句再收尾。",Modifier.fillMaxWidth().background(JournalPalette.amberSoft,RoundedCornerShape(10.dp)).padding(8.dp),
            textAlign=TextAlign.Center,fontSize=12.sp,color=JournalPalette.amber)
        Row(Modifier.align(Alignment.CenterHorizontally)){ StudyControl(if(running)"pause_rounded" else "play_arrow_rounded",if(running)"暂停" else if(session["timer_status"]=="paused")"继续专注" else "开始专注",
            {timer(if(running)"pause" else "focus")},if(running)"outlined" else "filled") }
        Text("锁屏后继续计时，保存时可以校正时长。",Modifier.fillMaxWidth(),textAlign=TextAlign.Center,fontSize=11.5.sp,color=JournalPalette.muted)
    }
}

@Composable
fun StudyPage(db: AppDb, changed: () -> Unit) {
    val rev = LocalRevision.current
    val plans = remember(rev){db.list("study_plans")}
    val plan = remember(rev){selectedStudyPlan(db,plans)}
    val pid = plan?.studyText("id")
    val today=LocalDate.now()
    val store=remember(db){StudyStore(db)}
    val draft=remember(rev,pid,today){store.draft(pid,today)}
    val id=draft.studyText("id")
    val notice=LocalNotice.current
    var dialog by rememberSaveable {mutableStateOf("")}
    var query by rememberSaveable {mutableStateOf("")}
    var offset by rememberSaveable {mutableIntStateOf(0)}
    val pageSize=8
    val history by produceState<List<Row>>(emptyList(),rev,query,offset){
        val term=query.trim()
        value=withContext(Dispatchers.IO){
            db.query("""SELECT * FROM study_sessions WHERE deleted_at IS NULL AND record_state='saved'
                AND instr(lower(date||anchor||minimum_action||product||blocker||next_step||reflection),lower(?))>0
                ORDER BY date DESC,updated_at DESC,id LIMIT ? OFFSET ?""",arrayOf(term,(pageSize+1).toString(),offset.toString()))
        }
    }
    val status=remember(rev,pid,today){
        db.query("""SELECT actual_minutes,minimum_done,blocker,next_step FROM study_sessions WHERE deleted_at IS NULL
            AND record_state='saved' AND date=? AND coalesce(plan_id,'')=?""",arrayOf(today.toString(),pid.orEmpty()))
    }
    val next=remember(rev,pid,today){db.nextStudy(today,plan,freeOnly=plan==null)}
    val current=remember(id,rev){db.sessionOptions(id)}
    val previous=draft["date"]!=today.toString()
    key(id){
        var product by rememberSaveable{mutableStateOf(draft.studyText("product"))}
        var blocker by rememberSaveable{mutableStateOf(draft.studyText("blocker"))}
        var nextStep by rememberSaveable{mutableStateOf(draft.studyText("next_step"))}
        var reflection by rememberSaveable{mutableStateOf(draft.studyText("reflection"))}
        var manual by rememberSaveable{mutableStateOf(if(draft.studyFlag("actual_minutes_manual")) draft.studyText("actual_minutes") else "")}
        var dirty by rememberSaveable{mutableStateOf(false)}
        var archived by remember{mutableStateOf(false)}
        var expected by rememberSaveable{mutableLongStateOf(draft.studyNumber("revision").toLong())}
        var saveError by remember{mutableStateOf("")}
        var more by rememberSaveable{mutableStateOf(blocker.isNotBlank() || reflection.isNotBlank() || manual.isNotBlank())}
        var adjusting by rememberSaveable{mutableStateOf(false)}
        LaunchedEffect(draft["revision"]){
            val latest=draft.studyNumber("revision").toLong()
            if(latest!=expected && !dirty){
                product=draft.studyText("product")
                blocker=draft.studyText("blocker")
                nextStep=draft.studyText("next_step")
                reflection=draft.studyText("reflection")
                manual=if(draft.studyFlag("actual_minutes_manual"))draft.studyText("actual_minutes") else ""
                expected=latest
            }
        }
        var finishTask by rememberSaveable{mutableStateOf(false)}
        var allowPrevious by rememberSaveable(today.toString()){mutableStateOf(false)}
        fun fields():Row {
            val minutes=manual.trim().toDoubleOrNull()
            require(manual.isBlank() || (minutes!=null && minutes.isFinite() && minutes>=0)){"实做分钟请填写非负数"}
            return mapOf("product" to product,"blocker" to blocker,"reflection" to reflection,"next_step" to nextStep,
                "actual_minutes" to minutes,"actual_minutes_manual" to if(manual.isBlank())0 else 1)
        }
        fun commit(extra:Row=emptyMap(), action:()->Unit={}):Boolean {
            if(archived)return false
            return try{
                db.tx {
                    val row=db.get("study_sessions",id)
                    check(row?.get("record_state")=="draft" && row.studyNumber("revision").toLong()==expected) {
                        "记录已在其他位置更新。请先复制此处的输入，再重新打开。"
                    }
                    if(dirty || extra.isNotEmpty())store.edit(id,fields()+extra,expected)
                    action()
                    expected=db.get("study_sessions",id)!!.studyNumber("revision").toLong()
                }
                dirty=false;saveError="";true
            }catch(e:Exception){saveError=e.localizedMessage?:"暂存失败";notice(saveError);false}
        }
        val latestSave by rememberUpdatedState { if(dirty && !archived)commit() else true }
        val owner=LocalLifecycleOwner.current
        DisposableEffect(owner,id) {
            val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)latestSave()}
            owner.lifecycle.addObserver(observer)
            onDispose {owner.lifecycle.removeObserver(observer);latestSave()}
        }
        LaunchedEffect(product,blocker,nextStep,reflection,manual,dirty){
            if(dirty){delay(450);commit()}
        }
        fun timer(action:String,task:TrailStep?=next.step) {
            if(previous && !allowPrevious){notice("请先选择继续上次或另开今天");return}
            if(commit {
                if(action=="focus" && draft["timer_status"]=="idle"){
                    val savedClock=db.sessionOptions(id)
                    db.linkSession(id,task?.id,(savedClock["target"] as? Number)?.toInt()?:plan?.studyNumber("default_focus_minutes")?.toInt()?:25,
                        savedClock.isEmpty() || savedClock.studyFlag("countdown"))
                }
                store.timer(id,action)
            })changed()
        }
        val scroll=rememberScrollState()
        LaunchedEffect(draft["timer_status"],previous,allowPrevious){
            if(previous || draft["timer_status"]=="running")scroll.scrollTo(0)
        }
        PageColumn(scroll) {
            val timerFirst=draft["timer_status"] in listOf("running","paused") && (!previous || allowPrevious)
            PageHeading("学习",if(timerFirst)next.action else "先做眼前这一小步。")
            if(timerFirst){
                StudyClock(db,draft,plan?.studyNumber("default_focus_minutes")?.toInt()?:25){timer(it)}
            }
            if(previous && !allowPrevious){
                StudyCard{
                    Text("${draft["date"]} 还有一份草稿",fontWeight=FontWeight.Bold)
                    Text(next.action,color=JournalPalette.pine)
                    Text("继续会保留原日期，另开今天会暂停并保留上次的内容。")
                    StudyWrap {
                        TextButton({allowPrevious=true}){Text("继续上次")}
                        Button({if(commit {store.draft(pid,today,true)})changed()}){Text("另开今天")}
                    }
                }
            }
            StudyCard(16.dp){
                StudyWrap {
                    plans.forEach { p ->
                        FilterChip(p["id"]==pid,{if(commit()){selectStudyPlan(db,p.studyText("id"));changed()}},{Text(p.studyText("name"))})
                    }
                    if(plans.isNotEmpty())FilterChip(pid==null,{if(commit()){selectStudyPlan(db,"free");changed()}},{Text("自由专注")})
                    StudyControl("add","新建计划",{dialog="new"},"outlined")
                    if(plan!=null)StudyControl("edit_outlined","编辑计划",{dialog="edit"})
                }
                if(plan==null){
                    Text("也可以先选一个起点，或者直接自由专注。",color=JournalPalette.muted)
                    StudyWrap { presets.forEach{p->AssistChip(onClick={dialog=p.label},label={Text(p.label)})} }
                }else{
                    val goal=plan.studyNumber("daily_target_minutes").toInt()
                    val minutes=status.sumOf{it.studyNumber("actual_minutes").toDouble()}
                    val opt=remember(rev,pid){db.planOptions(plan.studyText("id"))}
                    Text("今天 ${studyMinutes(minutes)} / $goal 分钟   ·   "+when(studyGoal(status,goal)){
                        StudyGoal.Full->"已达标"
                        StudyGoal.Ember->"火种保留"
                        StudyGoal.Missed->if(status.isNotEmpty()) "已有进展" else "按自己的节奏"
                    },fontSize=13.sp,color=JournalPalette.muted)
                    LinearProgressIndicator(progress={(minutes/goal).toFloat().coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                    val remind=when{
                        plan.studyFlag("strict_mode")->"三次督促"
                        opt.studyFlag("gentle")->"提醒一次"
                        else->""
                    }
                    val streak by produceState(0,rev,pid,today){
                        value=withContext(Dispatchers.IO){
                            val days=db.query("""SELECT date,actual_minutes,minimum_done,blocker,next_step FROM study_sessions
                                WHERE record_state='saved' AND deleted_at IS NULL AND plan_id=? AND date<=?
                                ORDER BY date DESC""", arrayOf(plan.studyText("id"),today.toString()))
                            studyStreak(days,goal,today,(opt["weekdays"] as? Number)?.toInt()?:127,
                                db.studyRestDays(plan.studyText("id"),opt))
                        }
                    }
                    if(streak>0)Text("已连续达标 $streak 天 · 休息和保留火种的日子不计天数，也不中断",fontSize=12.sp,color=JournalPalette.pine)
                    val deadline=plan.studyText("deadline_date")
                    if(deadline.isNotBlank())Text("目标日   $deadline",fontSize=13.sp)
                    val allDone=remember(pid,rev){ db.query("""SELECT 1 FROM trail_tasks t JOIN trail_stages s ON s.id=t.stage_id
                        WHERE s.plan_id=? GROUP BY s.plan_id HAVING min(t.done)=1""",arrayOf(plan.studyText("id"))).isNotEmpty() }
                    if(allDone)Text("本轮任务都完成了。想继续时，可以再排一段。",color=JournalPalette.pine)
                    if(remind.isNotBlank() && !allDone){
                        Text("${plan["prompt_time"]}   ·   $remind",fontSize=13.sp,color=JournalPalette.muted)
                        if(!SystemAlarms(db.context).ready()) Text("提醒待授权，可在设置中开启。",color=JournalPalette.coral,fontSize=12.sp)
                        if(remember(rev,today,pid){pid !in db.startedOn(today)}) {
                            val rest=opt["rest_day"]==today.toString()
                            StudyWrap {
                                if(!rest)TextButton({
                                    db.ensureOptions(pid!!)
                                    db.db.execSQL("UPDATE trail_plans SET snooze_ms=? WHERE plan_id=?",arrayOf(System.currentTimeMillis()+900000,pid))
                                    changed();notice(if(SystemAlarms(db.context).ready())"已选择 15 分钟后提醒" else "已保存，提醒待授权，请检查设置")
                                }){Text("稍后 15 分钟")}
                                TextButton({
                                    db.setStudyRest(pid!!,today,!rest)
                                    changed()
                                }){Text(if(rest)"恢复今日提醒" else "今天休息")}
                            }
                        }
                    }
                    PlanRoute(db,plan,changed){task->
                        if(draft["timer_status"]!="idle" || draft.studyFlag("touched") || dirty)notice("先保存当前这段学习，再切换任务")
                        else timer("focus",task)
                    }
                }
            }
            if(!previous || allowPrevious){
                StudyCard(16.dp) {
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text(next.step?.let{"${it.stage} · ${it.day}"}?:"第一步",Modifier.weight(1f),color=JournalPalette.pine)
                        TextButton({adjusting=true}){Text("微调本次")}
                    }
                    val action=if(draft.studyFlag("touched") && current["task_id"]==null)
                        draft.studyText("minimum_action").ifBlank{next.action} else next.action
                    Text(action,fontSize=18.sp,lineHeight=26.sp,fontWeight=FontWeight.SemiBold)
                    if(next.step!=null && next.step.title!=action)
                        Text("排期任务 · ${next.step.title}",fontSize=13.sp,color=JournalPalette.muted)
                    next.message?.let { message ->
                        Column(Modifier.fillMaxWidth().background(JournalPalette.pineSoft,RoundedCornerShape(12.dp)).padding(12.dp)){
                            Text("上次留给你的话",color=JournalPalette.pine,fontWeight=FontWeight.SemiBold,fontSize=13.sp)
                            Text(message.text,fontSize=15.sp,lineHeight=21.sp)
                            Text("采纳后只调整本次行动，原任务不变。",fontSize=12.sp,color=JournalPalette.muted)
                            StudyWrap {
                                TextButton({if(commit {db.decideStudyMessage(id,message,true)})changed()}){Text("采纳")}
                                TextButton({if(commit {db.decideStudyMessage(id,message,false)})changed()}){Text("略过")}
                            }
                        }
                    }
                    if(draft.studyText("anchor").isNotBlank())Text(draft.studyText("anchor"),fontSize=13.sp,color=JournalPalette.muted)
                    if(draft.studyText("started_at").isBlank())StudyControl("bolt_rounded","开始最低行动",{timer("minimum")},"outlined")
                    val minimum=draft.studyFlag("minimum_done")
                    Row(Modifier.clickable { if(commit(mapOf("minimum_done" to if(minimum)0 else 1)))changed() },
                        verticalAlignment=Alignment.CenterVertically){
                        Checkbox(minimum,null)
                        Text("已完成最低行动")
                    }
                    if(draft.studyFlag("minimum_done"))Text(plan?.studyText("recognition").orEmpty().ifBlank{
                        db.list("user_profile_settings").single().studyText("default_recognition")
                    },color=JournalPalette.pine)
                }
                if(!timerFirst)StudyClock(db,draft,plan?.studyNumber("default_focus_minutes")?.toInt()?:25){timer(it)}
                StudyCard(16.dp) {
                    Text("留给下次的自己",fontWeight=FontWeight.Bold,fontSize=18.sp)
                    Text(when{saveError.isNotBlank()->saveError;dirty->"正在暂存…";else->"${draft["date"]} · 草稿已保存"},color=if(saveError.isBlank())JournalPalette.muted else JournalPalette.coral,fontSize=12.sp)
                    StudyField("做了什么",product,hint="哪怕只是弄懂了一个概念",lines=2){product=it;dirty=true}
                    StudyField("下次从哪里开始",nextStep,hint="打开哪一页，先做什么？"){nextStep=it;dirty=true}
                    if(current["task_id"]!=null)Row(verticalAlignment=Alignment.CenterVertically){
                        Checkbox(finishTask,{finishTask=it});Text("同时完成这项任务")
                    }
                    TextButton({more=!more}){Text(if(more)"收起" else "卡点、复盘和时长校正")}
                    if(more){
                        StudyField("卡在哪里",blocker){blocker=it;dirty=true}
                        StudyField("我的观察",reflection){reflection=it;dirty=true}
                        StudyField("实做分钟 · 留空采用计时",manual,keyboard=KeyboardType.Decimal){manual=it;dirty=true}
                        Text("勾选最低行动，写下卡点和下一步，就能保留火种。",color=JournalPalette.muted,fontSize=12.sp)
                    }
                    StudyWrap {
                        StudyControl("save_outlined","正式保存",{
                            if(draft.studyText("started_at").isEmpty() && !draft.studyFlag("minimum_done") &&
                                product.isBlank() && nextStep.isBlank() && blocker.isBlank() && reflection.isBlank() && manual.isBlank()) {
                                notice("先开始计时，或留下一点这次学习的内容。")
                            } else if(commit {
                                store.save(id,fields(),manual)
                                if(finishTask && current["task_id"]!=null) db.db.execSQL("UPDATE trail_tasks SET done=1 WHERE id=?",arrayOf(current["task_id"]))
                            }){
                                archived=true;offset=0;query="";changed()
                                notice(if(nextStep.isBlank())"这段学习已保存。" else "已保存，也为下次留了言。")
                            }
                        },"filled")
                        StudyControl("bookmark_added_outlined","暂存草稿",{if(commit())notice("已保存在本机")})
                        StudyCopy(draft+mapOf("product" to product,"next_step" to nextStep,"blocker" to blocker,"reflection" to reflection,
                            "actual_minutes" to manual.toDoubleOrNull(), "actual_minutes_manual" to if(manual.isBlank())0 else 1))
                    }
                }
            }
            val older=remember(rev,id){db.query("""SELECT * FROM study_sessions WHERE record_state='draft' AND deleted_at IS NULL
                AND coalesce(plan_id,'')=? AND id<>? AND touched=1 ORDER BY date DESC""",arrayOf(pid.orEmpty(),id))}
            older.forEach{old->
                StudyCard{
                    Text("${old["date"]} · 未归档")
                    Text(listOf("product","next_step","blocker","reflection").map{old.studyText(it)}.filter{it.isNotBlank()}.joinToString("\n"))
                    StudyControl("save_outlined","归档上次草稿",{
                        store.save(old.studyText("id"),emptyMap(),if(old.studyFlag("actual_minutes_manual"))old.studyText("actual_minutes") else "")
                        changed()
                    },"outlined")
                }
            }
            Section("学习足迹") {
                StudyField("搜索日期、内容或卡点",query){query=it;offset=0}
                if(history.isEmpty())Text("保存后的学习记录会出现在这里。",color=JournalPalette.muted)
                history.take(pageSize).forEach { row ->
                    key(row["id"]){StudyHistory(db,store,row,changed)}
                }
                StudyWrap {
                    if(offset>0)TextButton({offset-=pageSize}){Text("上一页")}
                    if(history.size>pageSize)TextButton({offset+=pageSize}){Text("下一页")}
                }
            }
        }
        if(adjusting){
            var anchor by rememberSaveable{mutableStateOf(draft.studyText("anchor"))}
            var action by rememberSaveable{mutableStateOf(draft.studyText("minimum_action"))}
            PanelDialog("调整这一步","保存",{adjusting=false},{
                if(commit(mapOf("anchor" to anchor.trim(),"minimum_action" to action.trim()))){adjusting=false;changed()}
            }){StudyField("什么时候开始",anchor){anchor=it};StudyField("打算做什么",action){action=it}}
        }
        if(dialog.isNotBlank())StudyPlanDialog(db,if(dialog=="edit")plan else null,presets.find{it.label==dialog},{dialog=""}) {
            if(commit()) {selectStudyPlan(db,it);dialog="";changed()}
        }
    }
}
