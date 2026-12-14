package com.example.mysystem

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.time.LocalDate

internal fun projectOutline(name:String) = when {
    listOf("论文","写作","研究").any { it in name } -> "文献整理｜写下要回答的问题\n文献整理｜挑出三篇相关文献并摘录依据\n分析｜整理一张关键图表\n正文｜围绕图表写一段解释\n修改｜核对论点和引用"
    listOf("编程","开发","技能").any { it in name } -> "范围｜写下要解决的一个问题\n原型｜让最小例子跑起来\n验证｜试一个最容易出错的场景\n交付｜整理演示和使用说明"
    listOf("读书","备考","考试","课程").any { it in name } -> "预习｜列出这一章的三个问题\n理解｜带着问题读重点内容\n练习｜独立做一道例题\n复习｜合上书复述，再核对遗漏"
    else -> "起步｜写下做完时希望看到的成果\n尝试｜做出第一份小样\n核对｜找出一个可以改进的地方\n完成｜修订并保存成果"
}

@Composable
internal fun PlannerDialog(db:AppDb,plan:Row,seed:String="",close:()->Unit,saved:()->Unit) {
    val pid=plan.studyText("id")
    val today=LocalDate.now()
    val options=remember(pid){db.planOptions(pid)}
    val firstDay=remember(pid,LocalRevision.current,today){db.openSteps(pid).lastOrNull()?.let{maxOf(today,it.day.plusDays(1))}?:today}
    var mask by rememberSaveable {mutableIntStateOf((options["weekdays"] as? Number)?.toInt()?:31)}
    var outline by rememberSaveable {mutableStateOf(seed.ifBlank { projectOutline(plan.studyText("name")) })}
    var budget by rememberSaveable {mutableStateOf(plan.studyText("daily_target_minutes"))}
    var duration by rememberSaveable {mutableStateOf(minOf(plan.studyNumber("daily_target_minutes").toInt(),plan.studyNumber("default_focus_minutes").toInt()).toString())}
    var total by rememberSaveable {mutableStateOf("")}
    var unit by rememberSaveable {mutableStateOf("页")}
    var numeric by rememberSaveable {mutableStateOf(false)}
    var date by rememberSaveable {mutableStateOf(plan.studyText("deadline_date"))}
    var error by remember {mutableStateOf("")}
    var preview by remember {mutableStateOf<List<TrailStep>>(emptyList())}
    var busy by remember {mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    AlertDialog(onDismissRequest=close,title={Text(if(preview.isEmpty())"拆到每天" else "排期预览")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(plan.studyText("name"),fontWeight=FontWeight.Bold,color=JournalPalette.pine)
            if(preview.isEmpty()) Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(8.dp)){
                StudyWrap {
                    FilterChip(!numeric,{numeric=false},{Text("阶段成果")})
                    FilterChip(numeric,{numeric=true},{Text("按数量")})
                }
                Text("可学习日",fontSize=13.sp)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    "一二三四五六日".forEachIndexed { index,c ->
                        val bit=1 shl index
                        FilterChip(mask and bit != 0,{mask=mask xor bit},{Text(c.toString())})
                    }
                }
                StudyField("截止日 · 可留空",date,hint="YYYY-MM-DD"){date=it}
                StudyField("每天可用的分钟数",budget){budget=it}
                if(numeric) {
                    StudyField("总量",total,hint="例如 240"){total=it}
                    Choice("单位",unit,listOf("页","题","课","章","个单词").associateWith{it}){unit=it}
                } else {
                    StudyField("每行一项，可写 阶段｜动作",outline,lines=4,maxLines=8){outline=it}
                    Text("可选。点下方按钮将计划名、步骤、用时和截止日发给已配置的 AI。",fontSize=12.sp,color=JournalPalette.muted)
                    TextButton(enabled=!busy,onClick={
                        val minutes=duration.toIntOrNull()
                        if(minutes==null || minutes !in 1..1440) {error="先填写单项用时";return@TextButton}
                        busy=true;error=""
                        val original=outline
                        scope.launch {
                            try {
                                val result=AiClient(db).outline(plan.studyText("name"),original,minutes,date)
                                if(outline==original) outline=result else error="你已修改草稿，已保留手动输入"
                            } catch(e:CancellationException){throw e}
                            catch(e:Exception){error=e.localizedMessage?:"AI 暂时不可用，可以继续手动排期"}
                            finally{busy=false}
                        }
                    }){Text(if(busy)"正在生成…" else "AI 辅助拆分")}
                }
                StudyField(if(numeric)"每单位预计分钟数" else "每项预计分钟数",duration){duration=it}
                Text("确认后从 $firstDay 起排入可学习日，原有任务会保留。",fontSize=12.sp,color=JournalPalette.muted)
            } else {
                val end=preview.last().day
                Text("${preview.size} 项 · 预计 $end 完成")
                if(date.isNotBlank() && end>LocalDate.parse(date)) Text("按当前节奏会超过截止日。可以返回调整，或保留节奏。",color=JournalPalette.coral)
                LazyColumn(Modifier.weight(1f,false),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(preview){i,item->
                        Text("${item.day} · ${item.stage} · ${item.minutes} 分钟",fontSize=12.sp,color=JournalPalette.muted)
                        StudyField("具体任务",item.title) { value ->
                            preview=preview.toMutableList().also{it[i]=item.copy(title=value)}
                        }
                    }
                }
            }
            if(error.isNotEmpty()) Text(error,color=JournalPalette.coral)
        }
    },confirmButton={Button(enabled=!busy,onClick={
        error=""
        try {
            if(preview.isNotEmpty()){
                require(preview.all{it.title.isNotBlank()}){"请补全任务内容"}
                db.tx {
                    db.addSteps(pid,preview,mask,budget.toInt())
                    if(date!=plan.studyText("deadline_date") || budget!=plan.studyText("daily_target_minutes"))
                        db.update("study_plans",pid,mapOf("deadline_date" to date.ifBlank{null},"daily_target_minutes" to budget.toInt()))
                }
                saved()
            } else {
                val deadline=if(date.isBlank()) null else runCatching{LocalDate.parse(date)}.getOrNull()?:error("截止日请写成 YYYY-MM-DD")
                require(deadline==null || deadline>=firstDay){"可追加日期从 $firstDay 开始，请调整截止日或留空"}
                val n=if(numeric)total.toIntOrNull()?.takeIf{it>0}?:error("请填写正整数总量") else 0
                preview=scheduleSteps(firstDay,deadline,mask,budget.toIntOrNull()?:0,duration.toIntOrNull()?:0,
                    if(numeric)listOf(plan.studyText("name")) else outline.lines().map{it.trim()}.filter{it.isNotEmpty()},n,unit)
            }
        }catch(e:Exception){error=e.localizedMessage?:"无法生成安排"}
    }){Text(if(preview.isEmpty())"预览安排" else "确认排期")}},
        dismissButton={TextButton(onClick={if(preview.isNotEmpty())preview=emptyList() else close()}){Text(if(preview.isEmpty())"取消" else "返回调整")}})
}

@Composable
internal fun PlanRoute(db:AppDb,plan:Row,changed:()->Unit,start:(TrailStep)->Unit) {
    val id=plan.studyText("id")
    val today=LocalDate.now()
    val rev=LocalRevision.current
    val tasks=remember(id,rev){db.openSteps(id)}
    val options=remember(id,rev){db.planOptions(id)}
    val mask=(options["weekdays"] as? Number)?.toInt()?:127
    var dialog by rememberSaveable(id){mutableStateOf("")}
    var expanded by rememberSaveable(id){mutableStateOf(false)}
    val overdue=tasks.firstOrNull()?.day?.isBefore(today)==true
    StudyWrap {
        StudyControl("edit_road_outlined","拆到每天",{dialog="plan"},"outlined")
        if(tasks.isNotEmpty()) TextButton({expanded=!expanded}){Text(if(expanded)"收起" else "剩余 ${tasks.size} 项")}
        if(overdue) TextButton({dialog="shift"}){Text("预览顺延")}
    }
    if(expanded) {
        var limit by remember(id){mutableIntStateOf(7)}
        tasks.take(limit).forEach { task ->
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)){
                    Text("${task.day} · ${task.stage} · ${task.minutes} 分钟",fontSize=12.sp,color=JournalPalette.muted)
                    Text(task.title)
                }
                TextButton({start(task)}){Text("开始")}
                TextButton({dialog=task.id}){Text("完成")}
            }
        }
        if(tasks.size>limit)TextButton({limit+=10}){Text("再看十项")}
    }
    if(dialog=="plan") PlannerDialog(db,plan,close={dialog=""}){dialog="";expanded=true;changed()}
    else if(dialog=="shift" && tasks.isNotEmpty()) {
        val shifted=remember(tasks,today,mask){shiftSteps(tasks,today,mask)}
        AlertDialog(onDismissRequest={dialog=""},title={Text("从今天重新出发")},text={
            Column(Modifier.verticalScroll(rememberScrollState())){
                Text("保持每天的工作量，预计完成日 ${tasks.last().day} → ${shifted.last().day}。原截止日保留。")
                shifted.take(7).forEach{Text("${it.day}  ${it.title}",Modifier.padding(top=6.dp))}
            }
        },confirmButton={Button({db.tx {
            shifted.forEach { db.db.execSQL("UPDATE trail_tasks SET day=? WHERE id=? AND done=0",arrayOf(it.day.toString(),it.id)) }
        };dialog="";changed()}){Text("接受顺延")}},dismissButton={TextButton({dialog=""}){Text("不改动")}})
    } else tasks.find{it.id==dialog}?.let{task->
        AlertDialog(onDismissRequest={dialog=""},title={Text("完成这项任务？")},text={Text(task.title)},
            confirmButton={Button({db.db.execSQL("UPDATE trail_tasks SET done=1 WHERE id=?",arrayOf(task.id));dialog="";changed()}){Text("确认完成")}},
            dismissButton={TextButton({dialog=""}){Text("再等等")}})
    }
}
