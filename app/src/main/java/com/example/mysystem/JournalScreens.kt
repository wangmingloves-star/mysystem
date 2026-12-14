package com.example.mysystem

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*
import java.util.Locale
import kotlinx.coroutines.*

internal fun journalPickDay(context: Context, day: LocalDate, min: LocalDate, max: LocalDate, picked: (LocalDate) -> Unit) {
    val zone=ZoneId.systemDefault()
    DatePickerDialog(context, { _,y,m,d -> picked(LocalDate.of(y,m+1,d)) }, day.year, day.monthValue-1, day.dayOfMonth).apply {
        datePicker.minDate=min.atStartOfDay(zone).toInstant().toEpochMilli()
        datePicker.maxDate=max.atStartOfDay(zone).toInstant().toEpochMilli()
    }.show()
}

internal fun pickAppointment(ctx:Context, at:LocalDateTime, picked:(LocalDateTime)->Unit) {
    val min=LocalDate.now().minusDays(1)
    val max=LocalDate.of(2100,12,31)
    journalPickDay(ctx, at.toLocalDate().coerceIn(min,max), min,max) { day ->
        TimePickerDialog(ctx,{_,h,m->picked(day.atTime(h,m))},at.hour,at.minute,true).show()
    }
}

internal fun copyJournalText(ctx:Context,text:String) {
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("我的系统",text))
}
internal fun weekdayZh(d:LocalDate) = "周"+"一二三四五六日"[d.dayOfWeek.value-1]
internal fun fixedMinutes(n:Number,digits:Int) = String.format(Locale.ROOT,"%." + digits + "f",n.toDouble())

@Composable
internal fun JournalCard(modifier:Modifier=Modifier, color:Color=JournalPalette.surface, content:@Composable ColumnScope.()->Unit) {
    Surface(modifier.fillMaxWidth(), shape=RoundedCornerShape(18.dp), color=color, border=BorderStroke(1.dp,JournalPalette.line)) {
        Column(Modifier.padding(20.dp), content=content)
    }
}

@Composable
internal fun JournalAction(text:String, icon:String, click:()->Unit, filled:Boolean=false, tonal:Boolean=false, enabled:Boolean=true) {
    val body:@Composable RowScope.()->Unit = { JournalIcon(icon,17.dp); Spacer(Modifier.width(6.dp)); Text(text,fontSize=14.sp,fontWeight=FontWeight.SemiBold) }
    val shape=RoundedCornerShape(12.dp)
    when {
        filled->Button(onClick=click,enabled=enabled,shape=shape,contentPadding=PaddingValues(horizontal=16.dp,vertical=9.dp),content=body)
        tonal->FilledTonalButton(onClick=click,enabled=enabled,shape=shape,colors=ButtonDefaults.filledTonalButtonColors(
            containerColor=JournalPalette.pine,contentColor=JournalPalette.onAccent),contentPadding=PaddingValues(horizontal=18.dp,vertical=12.dp),content=body)
        else->OutlinedButton(onClick=click,enabled=enabled,shape=shape,colors=ButtonDefaults.outlinedButtonColors(contentColor=JournalPalette.ink),
            border=BorderStroke(1.dp,JournalPalette.line),contentPadding=PaddingValues(horizontal=13.dp,vertical=8.dp),content=body)
    }
}

@Composable
internal fun JournalChip(text:String,click:()->Unit) {
    Surface(onClick=click, shape=RoundedCornerShape(8.dp),color=JournalPalette.surfaceWarm,
        border=BorderStroke(1.dp,JournalPalette.line)) {
        Text(text, Modifier.padding(horizontal=10.dp,vertical=6.dp),fontSize=12.sp,lineHeight=16.sp,color=JournalPalette.ink)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteEditor(db:AppDb,day:LocalDate,changed:()->Unit) {
    val rev=LocalRevision.current
    val notice=LocalNotice.current
    val ctx=LocalContext.current
    val focus=remember{FocusRequester()}
    val scope=rememberCoroutineScope()
    val keyboard=LocalFocusManager.current
    var field by rememberSaveable(stateSaver=TextFieldValue.Saver){mutableStateOf(TextFieldValue(""))}
    var manual by rememberSaveable{mutableStateOf("")}
    val hint=when(LocalTime.now().hour){in 5..11->"今天想为自己留一点什么时间？";in 12..17->"刚才，有什么让你停了一下？";else->"今天哪一刻，你希望时间慢一点？"}
    var enabled by rememberSaveable{mutableStateOf(true)}
    var media by remember {mutableStateOf<List<Row>>(emptyList())}
    var epoch by rememberSaveable{mutableIntStateOf(0)}
    var ideas by rememberSaveable{mutableStateOf(false)}
    val defaultTime=remember(rev){db.list("user_profile_settings").single()["default_reminder_time"].toString()}
    fun parse(value:String)=ChineseDate.parse(value,day.atTime(LocalTime.now()),defaultTime)
    val parsed=remember(field.text,day,defaultTime){parse(field.text)}
    val candidate=if(manual.isEmpty()) parsed else Appointment(LocalDateTime.parse(manual))
    fun edit(next:TextFieldValue) {
        if(next.text!=field.text) {
            val detected=parse(next.text)
            if(manual.isEmpty() && detected!=parsed) enabled=true
        }
        field=next
    }
    fun chooseTime() = pickAppointment(ctx,candidate?.at ?: LocalDateTime.now().plusHours(1)) { manual=it.toString();enabled=true }
    JournalCard {
        Row(verticalAlignment=Alignment.CenterVertically) {
            JournalIcon("auto_awesome_outlined",18.dp,JournalPalette.pine);Spacer(Modifier.width(6.dp))
            Text("随手记",Modifier.weight(1f),fontSize=16.sp,fontWeight=FontWeight.Bold)
            TextButton(onClick={ideas=!ideas}){Text(if(ideas)"收起" else "起个头")}
            TextButton(onClick=::chooseTime) { JournalIcon("alarm_add_outlined",17.dp);Spacer(Modifier.width(4.dp));Text("自选提醒") }
        }
        Spacer(Modifier.height(8.dp))
        if(ideas)StudyWrap{
            listOf("闪念" to "突然想到，","今日发现" to "今天我留意到，","定个约定" to "明天晚上8点 ",
                "小成就" to "我今天做得不错的一件事是","卡点" to "我卡在了","想试试" to "我想试试").forEach{(label,starter)->
                AssistChip(onClick={
                    val text=field.text+if(field.text.isBlank())starter else "\n$starter"
                    edit(TextFieldValue(text,TextRange(text.length)))
                    ideas=false;focus.requestFocus()
                },label={Text(label)})
            }
        }
        OutlinedTextField(field,::edit,Modifier.testTag("journal-input").fillMaxWidth().focusRequester(focus),minLines=2,maxLines=5,
            placeholder={Text(hint,fontSize=13.5.sp,lineHeight=20.sp,color=JournalPalette.muted)},
            shape=RoundedCornerShape(12.dp), colors=journalFieldColors())
        if(candidate!=null) {
            Spacer(Modifier.height(10.dp))
            val tint=if(enabled) JournalPalette.pine else JournalPalette.muted
            Surface(shape=RoundedCornerShape(12.dp),color=if(enabled) JournalPalette.pineSoft else JournalPalette.surfaceWarm,
                border=BorderStroke(1.dp,if(enabled)tint.copy(alpha=.3f) else JournalPalette.line)) {
                FlowRow(Modifier.padding(horizontal=12.dp,vertical=8.dp), horizontalArrangement=Arrangement.spacedBy(8.dp),
                    verticalArrangement=Arrangement.spacedBy(6.dp), itemVerticalAlignment=Alignment.CenterVertically) {
                    JournalIcon(if(enabled)"notifications_active_outlined" else "notifications_off_outlined",17.dp,tint)
                    val repeat=when(candidate.repeat){"daily"->"每天重复";"weekly"->"每周重复";else->"单次提醒"}
                    Text(if(enabled)"设为 ${candidate.at.format(minuteFormat)} 提醒（$repeat）" else "已关闭本次日期提醒（仅保存文字原话）",
                        color=tint,fontSize=12.5.sp,fontWeight=FontWeight.SemiBold)
                    TextButton(onClick={ideas=!ideas}){Text(if(ideas)"收起" else "起个头")}
            TextButton(onClick=::chooseTime){Text("改时间")}
                    TextButton(onClick={enabled=!enabled}){Text(if(enabled)"不设提醒" else "恢复提醒")}
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        key(epoch) { JournalMediaEditor(db,{media=it}) { ready ->
            JournalAction("保存","check_rounded",{
                if(field.text.isBlank() && media.isEmpty()){
                    focus.requestFocus();notice("先写下一句话或选一张照片再保存吧")
                } else {
                    val alarm=candidate.takeIf { enabled }
                    val noteId=db.saveNote(field.text,day,alarm,media)
                    field=TextFieldValue("");manual="";enabled=true
                    media=emptyList();epoch++;keyboard.clearFocus();changed()
                    if(alarm==null)notice("已保存到今天的足迹")
                    else{
                        if(alarm.at<=LocalDateTime.now() && alarm.repeat=="none")notice("已保存，提醒时间已过")
                        else scope.launch {
                            try {
                                val scheduled=withContext(Dispatchers.IO){
                                    reconcileAlarms(db)
                                    db.query("SELECT alarm_status FROM reminders WHERE note_id=?",arrayOf(noteId)).firstOrNull()?.get("alarm_status")
                                }
                                changed()
                                notice(if(scheduled=="local_scheduled") "已保存，提醒已安排在 ${alarm.at.format(minuteFormat)}" else "已保存，提醒待授权，请检查设置")
                            }catch(e:CancellationException){throw e}
                            catch(e:Exception){notice("已保存，提醒安排失败 · ${e.localizedMessage}")}
                        }
                    }
                }
            },filled=true, enabled=ready)
        } }
    }
}

@Composable
internal fun journalFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor=JournalPalette.surface,unfocusedContainerColor=JournalPalette.surface,
    focusedBorderColor=JournalPalette.pine,unfocusedBorderColor=JournalPalette.line)

