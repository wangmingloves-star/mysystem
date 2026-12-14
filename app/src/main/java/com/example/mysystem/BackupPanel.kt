package com.example.mysystem

import android.net.Uri
import android.util.JsonReader
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.Reader
import java.time.LocalDate

private class RestoreSelection(val uri: String?, val text: String?, val preview: BackupPreview)

@Composable
fun BackupPanel(db: AppDb, changed: () -> Unit) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf("") }
    var pasteDialog by rememberSaveable { mutableStateOf(false) }
    var paste by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<RestoreSelection?>(null) }
    var confirming by remember { mutableStateOf(false) }

    fun work(task: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try { task() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = "操作未完成 · " + (e.localizedMessage ?: e.javaClass.simpleName) }
            finally { busy = false }
        }
    }
    fun reader(uri: String?, text: String?): Reader {
        val raw = if (uri == null) requireNotNull(text).reader().buffered() else
            requireNotNull(resolver.openInputStream(Uri.parse(uri))) { "无法打开文件" }.bufferedReader()
        raw.mark(1)
        if (raw.read() != 0xfeff) raw.reset()
        return raw
    }
    fun inspect(uri: String?, text: String?) = work {
        val format = withContext(Dispatchers.IO) {
            reader(uri, text).use { source ->
                val json = JsonReader(BackupMediaReader(source))
                json.beginObject()
                var format: String? = null
                while (json.hasNext()) {
                    if (json.nextName() == "format") { format = json.nextString(); break }
                    json.skipValue()
                }
                format
            }
        }
        when (format) {
            "my-system-backup" -> {
                val preview = withContext(Dispatchers.IO) {
                    reader(uri, text).use { BackupArchive(db).preview(it) }
                }
                confirming = false
                selected = RestoreSelection(uri, text, preview)
            }
            "microhabit-demo-backup" -> {
                val count = withContext(Dispatchers.IO) { reader(uri, text).use { LegacyBackup(db).importText(it.readText()) } }
                changed()
                message = if(count>0) "✓ 已无损导入旧版微习惯实验记录 $count 条（原稿与反馈已保留）" else "✓ 备份已核对完成（无新增条目，幂等去重未产生重复）"
            }
            else -> error("无法识别此备份格式")
        }
    }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) inspect(it.toString(), null)
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) work {
            require(uri.toString() != selected?.uri) { "请另选文件保存，不能覆盖待恢复的备份" }
            withContext(Dispatchers.IO) {
                val staged = File.createTempFile("backup-", ".json", context.cacheDir)
                try {
                    staged.bufferedWriter().use { BackupArchive(db).export(it) }
                    requireNotNull(resolver.openOutputStream(uri, "wt")) { "无法写入文件" }.use { out ->
                        staged.inputStream().use { it.copyTo(out) }
                    }
                } finally { staged.delete() }
            }
            message = if (selected == null) "✓ 完整备份已保存至 "+uri.lastPathSegment.orEmpty()
                else "已备份当前手机。请继续核对，尚未恢复。"
        }
    }
    Section("本地备份与旧版微习惯 Demo 迁移") {
        Text("手机完整备份包含手记、照片、录音、学习与冒险记录，以及排期、心情、好奇线索、关联、世界设置和小屋布置。电脑同步不含手机专属资料。恢复前可先核对数量并另存当前手机。\n选择旧版微习惯 Demo 文件后将直接导入学习记录与草稿，并更新默认锚点、最低行动和认可语。重复记录会自动去重。",
            fontSize=12.5.sp,lineHeight=19.4.sp,color=JournalPalette.muted)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            PanelButton("导出完整备份","download_outlined",!busy,filled=true){save.launch("我的系统-${LocalDate.now()}.json")}
            PanelButton("从文件导入","upload_file_outlined",!busy){open.launch(arrayOf("*/*"))}
            PanelButton("粘贴 JSON","content_paste_outlined",!busy){pasteDialog=true}
        }
        if (busy) Text("正在处理备份…")
        if (message.isNotEmpty()) Text(message)
    }
    if (pasteDialog) AlertDialog(onDismissRequest = { pasteDialog = false }, title = { Text("粘贴备份 JSON") },
        text = { OutlinedTextField(value = paste, onValueChange = { paste = it }, shape=panelShape, colors=panelInputColors(),label={Text("JSON 文本（支持「我的系统」备份或旧版微习惯 Demo 备份）")}, maxLines = 8) },
        confirmButton = { PanelButton("读取", filled=true, enabled=paste.isNotBlank(),onClick = {
            pasteDialog = false
            val value = paste.trim().removePrefix("\uFEFF")
            paste = ""
            inspect(null, value)
        }) },
        dismissButton = { TextButton(onClick = { pasteDialog = false; paste = "" }) { Text("取消") } })
    selected?.let { selection ->
        val preview = selection.preview
        fun back() {
            if (busy) return
            if (confirming) confirming = false else selected = null
        }
        AlertDialog(onDismissRequest = { back() },
            title = { Text(if (confirming) "替换本机资料？" else "恢复前核对") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("整机恢复将替换本机记录、附件和设置。数量相同的记录也会被替换。", fontSize = 14.sp)
                    if (preview.warning.isNotEmpty()) Text(preview.warning, color = JournalPalette.coral, fontSize = 14.sp)
                    if (!confirming) {
                        if (message.isNotEmpty()) Text(message, fontSize = 14.sp)
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        PanelButton("先备份当前手机", "download_outlined", enabled = !busy) {
                            save.launch("我的系统-恢复前-" + LocalDate.now() + ".json")
                        }
                        BackupCountTable(preview)
                    }
                }
            },
            confirmButton = {
                if (!confirming) PanelButton("继续恢复", enabled = !busy) { confirming = true }
                else PanelButton("确认替换", enabled = !busy, filled = true, color = JournalPalette.coral) {
                    selected = null
                    confirming = false
                    work {
                        withContext(Dispatchers.IO) {
                            reader(selection.uri, selection.text).use { BackupArchive(db).restore(it, preview) }
                        }
                        changed()
                        message = "✓ 整机备份已完整恢复"
                    }
                }
            },
            dismissButton = { TextButton(onClick = { back() }, enabled = !busy) {
                Text(if (confirming) "返回核对" else "取消")
            } })
    }
}

@Composable
private fun BackupCountTable(preview: BackupPreview) {
    for (phoneOnly in listOf(false, true)) {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth()) {
            Text(if (phoneOnly) "手机专属" else "记录", Modifier.weight(3f), fontWeight = FontWeight.Bold)
            Text("本机", Modifier.weight(1f), textAlign = TextAlign.End)
            Text("备份", Modifier.weight(1f), textAlign = TextAlign.End)
        }
        for (category in BackupCategory.entries.filter { it.phoneOnly == phoneOnly }) {
            val local = preview.phone.getValue(category)
            val saved = preview.incoming.getValue(category)
            Row(Modifier.fillMaxWidth()) {
                Text(category.label, Modifier.weight(3f), fontSize = 13.sp, lineHeight = 18.sp)
                Text(local.toString(), Modifier.weight(1f), textAlign = TextAlign.End, fontSize = 13.sp)
                Text(saved.toString(), Modifier.weight(1f), textAlign = TextAlign.End, fontSize = 13.sp,
                    color = if (saved < local) JournalPalette.coral else JournalPalette.ink)
            }
        }
    }
}
