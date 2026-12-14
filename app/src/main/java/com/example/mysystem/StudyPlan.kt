package com.example.mysystem

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.LocalTime

internal data class Preset(val label: String, val name: String, val daily: Int, val focus: Int, val prompt: String,
    val anchor: String, val minimum: String, val recognition: String)

internal val presets = listOf(
    Preset("论文 / 写作","论文与写作推进",45,25,"09:30","洗脸或接好水回到书桌前",
        "打开文档，标出 1 个待补点，并写一句需要补什么。","你已经留下了可以接着写的一笔。"),
    Preset("备考 / 啃书","专业课与备考攻坚",60,30,"19:30","晚饭收拾完坐到台灯下",
        "翻开当前章节只读 1 页，用笔划出 1 个核心概念或错题。","书已经翻开了。接下来，试着用自己的话说一遍。"),
    Preset("编程 / 技能","实战技能修炼",45,25,"20:00","打开电脑关掉无关网页标签后",
        "运行一次工程或写下今天要验证的那 1 个最小改动预测。","一个小实验已经开始了。"),
    Preset("外语 / 积累","每日语言精进",25,20,"08:30","早上戴上耳机的那一刻",
        "认真跟读或精听 3 个完整句子，查清 1 个生词用法。","今天多了几个可以用上的句子。")
)

@Composable
internal fun StudyPlanDialog(db: AppDb, plan: Row?, preset:Preset?, close: () -> Unit, saved: (String) -> Unit) {
    val profile = remember(db) { db.list("user_profile_settings").first() }
    var name by rememberSaveable { mutableStateOf(preset?.name?.toString() ?: plan?.studyText("name").orEmpty()) }
    var daily by rememberSaveable { mutableStateOf(preset?.daily?.toString() ?: plan?.studyText("daily_target_minutes") ?: "45") }
    var focus by rememberSaveable { mutableStateOf(preset?.focus?.toString() ?: plan?.studyText("default_focus_minutes") ?: "25") }
    var prompt by rememberSaveable { mutableStateOf(preset?.prompt?.toString() ?: plan?.studyText("prompt_time") ?: "09:30") }
    var deadline by rememberSaveable { mutableStateOf(plan?.studyText("deadline_date").orEmpty()) }
    var anchor by rememberSaveable { mutableStateOf(preset?.anchor?.toString() ?: plan?.studyText("anchor") ?: profile.studyText("default_anchor")) }
    var minimum by rememberSaveable { mutableStateOf(preset?.minimum?.toString() ?: plan?.studyText("minimum_action") ?: profile.studyText("default_minimum_action")) }
    var recognition by rememberSaveable { mutableStateOf(preset?.recognition?.toString() ?: plan?.studyText("recognition") ?: profile.studyText("default_recognition")) }
    val options=remember(plan){plan?.let{db.planOptions(it.studyText("id"))}}
    var mode by rememberSaveable { mutableStateOf(when {
        plan?.studyFlag("strict_mode")==true -> "strict"
        plan==null || options?.studyFlag("gentle")==true -> "once"
        else -> "off"
    }) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text(if (plan == null) "新建学习计划" else "编辑学习计划") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (plan == null) {
                    Text("从一个示例开始，内容都能改。",fontSize=12.sp,color=JournalPalette.muted)
                    StudyWrap {
                    presets.forEach { p -> AssistChip(onClick = {
                        name = p.name; daily = p.daily.toString(); focus = p.focus.toString(); prompt = p.prompt
                        anchor = p.anchor; minimum = p.minimum; recognition = p.recognition
                    },label={ Text(p.label) }) }
                    }
                }
                StudyField("计划名称", name) { name = it }
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    StudyField("每日目标（分钟）",daily,Modifier.weight(1f),keyboard=androidx.compose.ui.text.input.KeyboardType.Number){daily=it}
                    StudyField("单次倒计时（分钟）",focus,Modifier.weight(1f),keyboard=androidx.compose.ui.text.input.KeyboardType.Number){focus=it}
                }
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    StudyField("提醒时间 (HH:mm)",prompt,Modifier.weight(1f)){prompt=it}
                    OutlinedTextField(deadline,{deadline=it},Modifier.weight(1f),label={Text("目标截止日 (可选)")},placeholder={Text("YYYY-MM-DD")},
                        trailingIcon={IconButton(onClick={
                            val initial=runCatching{LocalDate.parse(deadline)}.getOrDefault(LocalDate.now().plusDays(14))
                            android.app.DatePickerDialog(ctx,{_,y,m,d->deadline=LocalDate.of(y,m+1,d).toString()},initial.year,initial.monthValue-1,initial.dayOfMonth).apply {
                                datePicker.minDate=LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                                datePicker.maxDate=LocalDate.of(2100,12,31).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                            }.show()
                        }) { JournalIcon("event",18.dp) }})
                }
                Choice("提醒方式", mode, mapOf("once" to "提醒一次","strict" to "三次督促","off" to "不提醒")){mode=it}
                StudyField("开始学习的时机",anchor){anchor=it}
                StudyField("两分钟内可以开始的动作",minimum,lines=2){minimum=it}
                StudyField("做完第一步后，想对自己说的话",recognition,lines=2){recognition=it}
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        }, confirmButton = { Button(onClick = {
            val dailyMinutes = daily.trim().toIntOrNull()
            val focusMinutes = focus.trim().toIntOrNull()
            val hasDate = deadline.trim().isNotEmpty()
            if (name.isBlank() || dailyMinutes == null || dailyMinutes !in 1..1440 || focusMinutes == null || focusMinutes !in 1..1440 ||
                !prompt.trim().matches(Regex("[0-2][0-9]:[0-5][0-9]")) ||
                runCatching { LocalTime.parse(prompt.trim()) }.isFailure ||
                (hasDate && runCatching { LocalDate.parse(deadline.trim()) }.isFailure)) {
                error = if(hasDate && runCatching{LocalDate.parse(deadline.trim())}.isFailure) "截止日请使用 YYYY-MM-DD 格式或留空" else "请检查计划名、1 到 1440 分钟的时长和 HH:mm 时间格式"
            } else {
                val values = mapOf("name" to name.trim(), "daily_target_minutes" to dailyMinutes,
                    "default_focus_minutes" to focusMinutes, "prompt_time" to prompt.trim(), "deadline_date" to deadline.trim().ifEmpty { null },
                    "anchor" to anchor.trim(), "minimum_action" to minimum.trim(), "recognition" to recognition.trim(),
                    "strict_mode" to if (mode=="strict") 1 else 0)
                val id = plan?.studyText("id")
                val pid = db.tx {
                    val key = if (id==null) db.insert("study_plans",values) else { db.update("study_plans",id,values); id }
                    db.ensureOptions(key)
                    db.db.execSQL("UPDATE trail_plans SET gentle=?,snooze_ms=NULL WHERE plan_id=?",arrayOf(if(mode=="once")1 else 0,key))
                    key
                }
                saved(pid)
            }
        }) { Text("保存计划") } },
        dismissButton = { TextButton(onClick = close) { Text("取消") } })
}

