package com.example.mysystem

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime

internal val panelShape = RoundedCornerShape(12.dp)

@Composable
internal fun panelInputColors()=OutlinedTextFieldDefaults.colors(focusedContainerColor=JournalPalette.surface,unfocusedContainerColor=JournalPalette.surface,
    focusedBorderColor=JournalPalette.pine,unfocusedBorderColor=JournalPalette.line)

@Composable
internal fun PanelButton(label:String, icon:String?=null, enabled:Boolean=true, filled:Boolean=false,
    color:Color=JournalPalette.pine, onClick:()->Unit) {
    val body:@Composable RowScope.()->Unit = {
        if(icon!=null){JournalIcon(icon,18.dp,LocalContentColor.current);Spacer(Modifier.width(8.dp))}
        Text(label,fontWeight=FontWeight.SemiBold)
    }
    if(filled) Button(onClick,enabled=enabled,shape=panelShape,contentPadding=PaddingValues(horizontal=18.dp,vertical=12.dp),
        colors=ButtonDefaults.buttonColors(containerColor=color,contentColor=JournalPalette.onAccent),content=body)
    else OutlinedButton(onClick,enabled=enabled,shape=panelShape,contentPadding=PaddingValues(horizontal=15.dp,vertical=11.dp),
        border=BorderStroke(1.dp,JournalPalette.line),colors=ButtonDefaults.outlinedButtonColors(containerColor=JournalPalette.surface,
            contentColor=JournalPalette.ink),content=body)
}

@Composable
internal fun PanelDialog(title:String,action:String,onDismiss:()->Unit,onSubmit:()->Unit,content:@Composable ColumnScope.()->Unit) {
    AlertDialog(onDismissRequest=onDismiss,title={Text(title)},text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    },dismissButton={TextButton(onDismiss){Text("取消")}},confirmButton={PanelButton(action,filled=true,onClick=onSubmit)})
}

@Composable
internal fun DetailLine(label:String,value:String) {
    Text(buildAnnotatedString {
        withStyle(SpanStyle(color=JournalPalette.muted,fontWeight=FontWeight.SemiBold)){append("$label：")}
        append(value)
    },fontSize=13.5.sp,lineHeight=19.5.sp,color=JournalPalette.ink)
}

@Composable
internal fun SettingsScreen(db:AppDb,changed:()->Unit,openThemes:()->Unit) {
    val revision=LocalRevision.current
    val profile=remember(db,revision){db.list("user_profile_settings").single()}
    val counts=remember(db,revision){
        db.query("""SELECT
            (SELECT count(*) FROM notes WHERE deleted_at IS NULL) AS notes,
            (SELECT count(*) FROM study_sessions WHERE record_state='saved' AND deleted_at IS NULL) AS study,
            (SELECT count(*) FROM adventure_logs WHERE status='completed' AND deleted_at IS NULL) AS stamps,
            (SELECT count(*) FROM adventure_templates WHERE deleted_at IS NULL) AS cards""").single()
    }
    val ctx=LocalContext.current
    val allowNotifications=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){changed()}
    var editing by rememberSaveable {mutableStateOf(false)}
    PageColumn {
        PageHeading("设置与备份","数据归你本人所有 · 本机偏好与无损备份中心")
        AppearanceEntry(openThemes)
        Section("我的收藏") {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                StatusPill("随手记 ${counts["notes"]} 条",JournalPalette.pine,JournalPalette.pineSoft)
                StatusPill("学习记录 ${counts["study"]} 篇",JournalPalette.pine,JournalPalette.pineSoft)
                StatusPill("冒险印章 ${counts["stamps"]} 枚",JournalPalette.amber,JournalPalette.amberSoft)
                StatusPill("本地卡池 ${counts["cards"]} 张",JournalPalette.ink,JournalPalette.surfaceWarm)
            }
            val ready=remember(revision){SystemAlarms(ctx).ready()}
            PanelButton("设置通知与精确闹钟权限"){
                if (Build.VERSION.SDK_INT>=33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                    allowNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                else {
                    val action=if(Build.VERSION.SDK_INT>=31 && !ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms())
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM else Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                    ctx.startActivity(Intent(action,Uri.parse("package:"+ctx.packageName)))
                }
            }
            StatusPill(if(ready)"本机通知与精确闹钟权限已开启" else "安卓端精确闹钟权限待开启 · 请在系统设置允许通知与闹钟",
                if(ready) JournalPalette.pine else JournalPalette.coral, if(ready) JournalPalette.pineSoft else JournalPalette.coralSoft)
        }
        Section("本机偏好与福格微习惯默认项") {
            DetailLine("默认常用提醒时间","${profile["default_reminder_time"]}（只写日期时自动沿用）")
            DetailLine("默认情境锚点",profile["default_anchor"].toString())
            DetailLine("默认 2 分钟最低行动",profile["default_minimum_action"].toString())
            DetailLine("默认完成认可语",profile["default_recognition"].toString())
            PanelButton("编辑偏好","tune_outlined"){editing=true}
        }
        AiSettings(db)
        Text("排期、任务状态、心情、好奇清单、手记关联和成长世界的布置仅保存在手机上。导出 Android 完整备份时会一起保存。",fontSize=13.sp,color=JournalPalette.muted)
        SyncPanel(db,changed)
        BackupPanel(db,changed)
    }
    if(editing) PreferencesDialog(profile,{editing=false}){fields->
        db.update("user_profile_settings",profile["id"].toString(),fields)
        editing=false;changed()
    }
}

@Composable
private fun PreferencesDialog(profile:Row,close:()->Unit,save:(Row)->Unit){
    val labels=linkedMapOf("default_reminder_time" to "默认提醒时间 (HH:mm)","default_anchor" to "默认福格情境锚点",
        "default_minimum_action" to "默认 2 分钟最低行动","default_recognition" to "完成最低行动后的默认认可语",
        "model" to "DeepSeek 模型名","base_url" to "API Base URL")
    var values by rememberSaveable{mutableStateOf(ArrayList(labels.keys.map{profile[it].toString()}))}
    var error by rememberSaveable{mutableStateOf("")}
    PanelDialog("本机偏好与福格默认项","保存",close,{
        if(values[0].length!=5 || runCatching{LocalTime.parse(values[0]);AiClient.endpoint(values[5],values[4])}.isFailure)
            error="请检查 HH:mm 时间、模型名与 HTTPS 地址"
        else save(labels.keys.zip(values).toMap())
    }){
        labels.values.forEachIndexed { i,label->Entry(label,values[i]){v->values=ArrayList(values).also{it[i]=v}} }
        if(error.isNotEmpty())Text(error,color=JournalPalette.coral)
    }
}