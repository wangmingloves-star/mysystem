package com.example.mysystem

import android.Manifest
import android.content.pm.PackageManager
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.saveable.listSaver
import androidx.lifecycle.ViewModelProvider
import java.util.UUID
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.io.File

// The host keys this editor by the current draft and resets it after committing its attachment rows.
@Composable
fun JournalMediaEditor(db: AppDb, onAttachments:(List<com.example.mysystem.Row>)->Unit, save:@Composable (Boolean)->Unit) =
    AttachmentEditor(db,true,onAttachments,save)

@Composable
internal fun AdventureMediaEditor(db: AppDb, onAttachments:(List<com.example.mysystem.Row>)->Unit, stamp:@Composable (Boolean)->Unit) =
    AttachmentEditor(db,false,onAttachments,stamp)

@Composable
fun MediaEditor(db: AppDb,onAttachments:(List<com.example.mysystem.Row>)->Unit) =
    JournalMediaEditor(db,onAttachments){}

@Composable
private fun AttachmentEditor(db: AppDb,journal:Boolean,onAttachments:(List<com.example.mysystem.Row>)->Unit, action:@Composable (Boolean)->Unit) {
    val context = LocalContext.current
    val activity = remember(context) {
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<ComponentActivity>().first()
    }
    val drafts = remember(activity) { ViewModelProvider(activity)[MediaDrafts::class.java] }
    val token = rememberSaveable { UUID.randomUUID().toString() }
    val draft = rememberSaveable(token, saver = listSaver(
        save = { state: MediaDraft -> listOf(state.encoded, state.cameraFile.orEmpty(), state.recording?.file?.path.orEmpty()) },
        restore = { saved ->
            drafts.obtain(token, saved[0]).also { state ->
                if (state.cameraFile == null) state.cameraFile = saved[1].ifBlank { null }
                val file = File(saved[2])
                if (state.recording == null && !state.busy && file.parentFile == context.cacheDir && file.name.startsWith("voice-") && file.isFile)
                    state.stage {
                        try {
                            val duration = PcmRecording.recover(file)
                            file.inputStream().use { MediaFiles.stage(db.filesDir, it, "audio", duration) }
                        } finally { file.delete() }
                    }
            }
        }
    )) { drafts.obtain(token) }
    val callback by rememberUpdatedState(onAttachments)
    val attachments = remember(draft.encoded) { draft.attachments }
    SideEffect { callback(attachments) }
    DisposableEffect(activity, token) {
        onDispose { if (!activity.isChangingConfigurations) drafts.forget(token) }
    }
    val busy = draft.busy
    var menu by rememberSaveable { mutableStateOf("") }
    val resolver = context.applicationContext.contentResolver
    val choosePhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        draft.stageBatch(uris.size) { i ->
            requireNotNull(resolver.openInputStream(uris[i])) { "无法打开照片" }
                .use { MediaFiles.stage(db.filesDir, it, "photo") }
        }
    }
    val chooseAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) draft.stage {
            requireNotNull(resolver.openInputStream(uri)).use { MediaFiles.stage(db.filesDir, it, "audio") }
        }
    }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = draft.cameraFile?.let(::File)
        draft.cameraFile = null
        if (success && file != null) draft.stage {
            try { file.inputStream().use { MediaFiles.stage(db.filesDir, it, "photo") } } finally { file.delete() }
        } else file?.delete()
    }
    fun launchCamera() {
        try {
            val dir = File(context.cacheDir, "captures").apply { mkdirs() }
            val file = File.createTempFile("capture-", ".jpg", dir)
            draft.cameraFile = file.absolutePath
            take.launch(FileProvider.getUriForFile(context, context.packageName + ".media", file))
        } catch (e: Exception) {
            draft.cameraFile?.let { File(it).delete() }
            draft.cameraFile = null
            draft.error = e.localizedMessage ?: "无法打开相机"
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) launchCamera() else draft.error = "拍摄需要相机权限"
    }
    fun startRecording() {
        try { draft.recording = PcmRecording.begin(context.cacheDir); draft.error = "" }
        catch (e: Exception) { draft.error = e.localizedMessage ?: "无法开始录音" }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startRecording() else draft.error = "请在系统设置中允许使用麦克风"
    }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        val ready = !busy && draft.recording == null
        if (busy) {
            Text("正在添加附件  ${draft.completed} / ${draft.total}", color=JournalPalette.pine, fontSize=13.sp)
            LinearProgressIndicator(progress={draft.completed.toFloat()/draft.total.coerceAtLeast(1)},Modifier.fillMaxWidth())
        }
        if (attachments.isNotEmpty()) {
            val pictures = attachments.count { it["type"]=="photo" }
            Text(listOfNotNull(if(pictures>0) "$pictures 张照片" else null,
                if(attachments.size>pictures) "${attachments.size-pictures} 段原声" else null,
                if(draft.duplicates>0) "已跳过 ${draft.duplicates} 张重复照片" else null).joinToString(" · "),
                color=JournalPalette.muted, fontSize=13.sp)
            LazyRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                itemsIndexed(attachments) { i, row ->
                    val photo = row["type"]=="photo"
                    if(photo) {
                        val image = mediaBitmap(MediaFiles.locate(db.filesDir,row),200)
                        Box(Modifier.size(82.dp).clip(RoundedCornerShape(12.dp)).background(JournalPalette.surfaceWarm)) {
                            if(image!=null) Image(image.asImageBitmap(),"待存照片 ${i+1}", Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                            IconButton({draft.update(attachments.filterIndexed{index,_->index!=i})},
                                modifier=Modifier.align(Alignment.TopEnd).size(40.dp).journalDescription("移除照片 ${i+1}"), enabled=ready) {
                                Box(Modifier.size(24.dp).background(Color.Black.copy(alpha=.67f),CircleShape),contentAlignment=Alignment.Center) {
                                    JournalIcon("close",16.dp,Color.White)
                                }
                            }
                        }
                    } else InputChip(false,{draft.update(attachments.filterIndexed{index,_->index!=i})},
                        label={Text("原声 ${i+1}")},enabled=ready,trailingIcon={JournalIcon("close",16.dp,LocalContentColor.current)})
                }
            }
        }
        if(journal) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){
            OutlinedIconButton({menu="photo"},Modifier.semantics{contentDescription="附照片"},enabled=!busy && draft.recording==null){
                JournalIcon("add_photo_alternate_outlined",19.dp,JournalPalette.pine)
            }
            OutlinedIconButton({menu="audio"},Modifier.semantics{contentDescription="录音或选择音频"},enabled=!busy && draft.recording==null){
                JournalIcon("graphic_eq",19.dp,JournalPalette.pine)
            }
            Spacer(Modifier.weight(1f));action(ready)
        } else FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            PanelButton("附照片","photo_camera_outlined",!busy){menu="photo"}
            PanelButton("附录音","mic_none",!busy){menu="audio"}
            action(ready)
        }
        if(draft.error.isNotBlank()) Text(draft.error,color=JournalPalette.coral)
    }
    if(menu.isNotEmpty()) {
        val audio=menu=="audio"
        AlertDialog(onDismissRequest={menu=""},title={Text(if(audio)"添加原声" else "添加照片")},text={
            Column {
                TextButton(onClick={
                    menu=""
                    if(audio) {
                        if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) startRecording()
                        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        if(context.checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) launchCamera()
                        else cameraPermission.launch(Manifest.permission.CAMERA)
                    }
                }){Text(if(audio)"现场录音" else "相机直拍")}
                TextButton(onClick={
                    menu=""
                    if(audio)chooseAudio.launch(arrayOf("audio/*")) else choosePhoto.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }){Text(if(audio)"选择音频文件" else "从相册选择（可多选）")}
            }
        },confirmButton={})
    }
    draft.recording?.let { current ->
        AlertDialog(onDismissRequest = {}, title = { Text("正在录音") },
            confirmButton = { PanelButton("结束并添加",filled=true,onClick = {
                draft.recording = null
                draft.stage {
                    try {
                        val duration = current.finish()
                        require(duration > 0) { "录音过短" }
                        current.file.inputStream().use { MediaFiles.stage(db.filesDir, it, "audio", duration) }
                    } finally { current.file.delete() }
                }
            }) },
            dismissButton = { TextButton(onClick = { draft.discardRecording() }) { Text("放弃") } })
    }
}