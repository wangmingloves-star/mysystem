package com.example.mysystem

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
internal fun StudyHistory(db: AppDb, service: StudyStore, row: Row, changed: () -> Unit) {
    val id = row.studyText("id")
    var expanded by rememberSaveable { mutableStateOf(false) }
    var original by rememberSaveable { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf("") }

    var waiting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val notice=LocalNotice.current
    val rev=LocalRevision.current
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),border=BorderStroke(1.dp,JournalPalette.line),color=JournalPalette.surface){
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth().clickable {expanded=!expanded},verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    StudyWrap {
                        Text(row.studyText("date")+" · "+studyMinutes(row.studyNumber("actual_minutes"))+" 分钟",fontSize=14.5.sp,fontWeight=FontWeight.Bold)
                        if(row.studyFlag("minimum_done"))StatusPill("✓ 最低行动")
                        if(row.studyFlag("actual_minutes_manual"))StatusPill("本人校正（计时 "+studyMinutes(row.studyNumber("timer_elapsed_ms").toDouble()/60000)+" 分）",
                            JournalPalette.muted,JournalPalette.surfaceWarm)
                    }
                    Text(row.studyText("product").ifBlank {row.studyText("blocker").takeIf{it.isNotBlank()}?.let{"阻塞：$it"} ?: "未填写产物"},
                        fontSize=13.sp,maxLines=2,overflow=TextOverflow.Ellipsis,color=JournalPalette.muted)
                }
                JournalIcon(if(expanded)"expand_less" else "expand_more")
            }
            if(expanded){
                HorizontalDivider()
                val facts=buildList {
                    add("情境锚点 / 最低行动" to (row.studyText("anchor")+" · "+row.studyText("minimum_action")))
                    add("实际产物" to row.studyText("product").ifEmpty{"暂无产物"})
                    for((key,label) in listOf("blocker" to "阻塞原因","next_step" to "下一步动作","reflection" to "本人复盘")){
                        row.studyText(key).takeIf{it.isNotBlank()}?.let{add(label to it)}
                    }
                }
                for((label,value) in facts){
                    Column {
                        Text(label,fontSize=12.sp,color=JournalPalette.muted,fontWeight=FontWeight.SemiBold)
                        Text(value,fontSize=13.5.sp,lineHeight=19.sp)
                    }
                }
                val snap=remember(row["original_snapshot_json"]){runCatching{JSONObject(row.studyText("original_snapshot_json"))}.getOrNull()}
                if(snap!=null){
                    TextButton(onClick={original=!original}){Text("查看首次保存的原稿")}
                    if(original)Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(10.dp),color=JournalPalette.surfaceWarm){
                        Text(listOf("首次记录产物："+snap.optString("product"),"首次记录阻塞："+snap.optString("blocker"),
                            "首次记录下一步："+snap.optString("next_step",snap.optString("nextStep")),"首次本人复盘："+snap.optString("reflection")).joinToString("\n"),
                            Modifier.padding(12.dp),fontSize=13.sp,lineHeight=19.sp)
                    }
                }
                StudyWrap {
                    StudyControl("edit_outlined","编辑",{dialog="edit"},"outlined")
                    StudyCopy(row,true)
                    StudyControl("post_add","粘贴反馈",{dialog="feedback"},"outlined")
                    StudyControl("auto_awesome_outlined","AI 反馈",{
                        waiting=true
                        scope.launch{
                            try {
                                service.append(id,AiClient(db).feedback(row),"deepseek_ai")
                                notice("✨ DeepSeek 已追加客观复盘建议");changed()
                            }catch(e:CancellationException){throw e}
                            catch(e:Exception){notice("操作未完成 · AI 反馈暂不可用（请检查设置中的 DeepSeek API Key 或网络），也可手动粘贴")}
                            finally{waiting=false}
                        }
                    },"outlined",enabled=!waiting)
                }
                val feedback=remember(rev,id){db.query("SELECT source,content FROM session_feedbacks WHERE session_id=? AND deleted_at IS NULL ORDER BY position",arrayOf(id))}
                for(fb in feedback){
                    val ai=fb["source"]=="deepseek_ai"
                    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),color=if(ai)JournalPalette.pineSoft else JournalPalette.surfaceWarm){
                        Column(Modifier.padding(12.dp)){
                            Text(if(ai)"✨ DeepSeek 复盘建议" else "💬 追加反馈",fontSize=12.sp,color=JournalPalette.pine,fontWeight=FontWeight.Bold)
                            Text(fb.studyText("content"),fontSize=13.sp,lineHeight=19.sp)
                        }
                    }
                }
            }
        }
    }
    if (dialog == "feedback") {
        var pasted by rememberSaveable { mutableStateOf("") }
        AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("追加规划聊天反馈") },
            text = { StudyField("反馈正文", pasted) { pasted = it } },
            confirmButton = { Button(enabled = pasted.isNotBlank(), onClick = {
                service.append(id, pasted, "manual_paste"); dialog = ""; changed()
            }) { Text("保存") } }, dismissButton = { TextButton(onClick = { dialog = "" }) { Text("取消") } })
    }
    if (dialog == "edit") {
        var product by rememberSaveable { mutableStateOf(row.studyText("product")) }
        var blocker by rememberSaveable { mutableStateOf(row.studyText("blocker")) }
        var next by rememberSaveable { mutableStateOf(row.studyText("next_step")) }
        var reflection by rememberSaveable { mutableStateOf(row.studyText("reflection")) }
        var minutes by rememberSaveable { mutableStateOf(if (row.studyFlag("actual_minutes_manual")) row.studyText("actual_minutes") else "") }
        var error by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("修订已保存记录（首次本人原稿将受保护保留）") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                StudyField("实际产物", product) { product = it }
                StudyField("阻塞原因", blocker) { blocker = it }
                StudyField("下一步", next) { next = it }
                StudyField("本人复盘", reflection) { reflection = it }
                StudyField("实做分钟（留空采用计时）", minutes) { minutes = it }
                if (error.isNotEmpty()) Text(error)
            } },
            confirmButton = { Button(onClick = {
                try {
                    service.save(id, mapOf("product" to product, "blocker" to blocker, "next_step" to next, "reflection" to reflection), minutes, true)
                    dialog = ""; changed()
                } catch (e: IllegalArgumentException) { error = e.message.orEmpty() }
            }) { Text("保存") } }, dismissButton = { TextButton(onClick = { dialog = "" }) { Text("取消") } })
    }
}
