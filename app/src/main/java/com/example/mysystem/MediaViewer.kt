package com.example.mysystem

import android.graphics.BitmapFactory
import android.Manifest
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun MediaViewer(db: AppDb, hostType: String, hostId: String) {
    var opened by rememberSaveable(hostId) { mutableStateOf<String?>(null) }
    val rows = remember(db, hostType, hostId, LocalRevision.current) { db.query("SELECT * FROM media_attachments WHERE host_type=? AND host_id=? AND deleted_at IS NULL ORDER BY created_at,id",
        arrayOf(hostType, hostId)) }
    if(rows.isEmpty())return
    val photos = rows.filter { it["type"]=="photo" }
    if (photos.isNotEmpty()) PhotoGrid(db,photos) { opened=it }
    val selected = photos.indexOfFirst { it["id"]==opened }
    if (selected>=0) PhotoPreview(db,photos,selected) { opened=null }
    val audio = rows.filter { it["type"]=="audio" }
    if(audio.isEmpty()) return
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        for (row in audio) key(row["id"]) {
            val file = MediaFiles.locate(db.filesDir,row)
            if (!file.isFile) {
                val text=(row["edited_transcript"] ?: row["machine_transcript"]) as? String
                StatusPill(if(text.isNullOrBlank()) "原声录音已存档" else "录音 · $text",JournalPalette.ink,JournalPalette.surfaceWarm)
            } else {
                AssistChip(onClick = { opened = row["id"] as String },label={Text("原声与文字")},
                    leadingIcon={JournalIcon("play_arrow",18.dp,JournalPalette.pine)})
                if (opened==row["id"]) AudioPreview(db,row,file){opened=null}
            }
        }
    }
}

@Composable
private fun PhotoGrid(db:AppDb, rows:List<Row>, select:(String)->Unit) {
    val columns = when (rows.size) { 1 -> 1; 2,4 -> 2; else -> 3 }
    Column(Modifier.widthIn(max=560.dp).fillMaxWidth(), verticalArrangement=Arrangement.spacedBy(4.dp)) {
        rows.take(9).chunked(columns).forEachIndexed { group, part ->
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                part.forEachIndexed { col, row ->
                    val index = group*columns+col
                    val file = MediaFiles.locate(db.filesDir,row)
                    val loaded = file.isFile
                    val bitmap = if(loaded) key(file) { mediaBitmap(file, if(columns==1) 1024 else 384) } else null
                    val shape = if(columns==1) 1.45f else 1f
                    Box(Modifier.weight(1f).aspectRatio(shape).clip(RoundedCornerShape(if(columns==1) 14.dp else 8.dp))
                        .background(JournalPalette.surfaceWarm).testTag("photo-${index+1}")
                        .clickable { select(row["id"] as String) }, contentAlignment=Alignment.Center) {
                        if(bitmap!=null) Image(bitmap.asImageBitmap(), "照片 ${index+1}", Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                        else Text(if(loaded) "预览" else "已归档",fontSize=12.sp,color=JournalPalette.muted)
                        if(index==8 && rows.size>9) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.49f)),
                            contentAlignment=Alignment.Center) { Text("+${rows.size-9}",fontSize=22.sp,color=Color.White) }
                    }
                }
                repeat(columns-part.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun mediaBitmap(file:File,pixels:Int):android.graphics.Bitmap? {
    val bitmap by produceState<android.graphics.Bitmap?>(null,file,pixels) {
        value = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > pixels) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
    return bitmap
}

@Composable
private fun PhotoPreview(db:AppDb,rows:List<Row>,initial:Int,close:()->Unit) {
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        val pager = rememberPagerState(initialPage=initial) { rows.size }
        var zoomed by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state=pager,modifier=Modifier.fillMaxSize().testTag("photo-pager"),
                userScrollEnabled=!zoomed,key={rows[it]["id"]!!}) { i ->
                val file = MediaFiles.locate(db.filesDir,rows[i])
                val bitmap = mediaBitmap(file,2048)
                var zoom by remember { mutableFloatStateOf(1f) }
                var offset by remember { mutableStateOf(Offset.Zero) }
                var size by remember { mutableStateOf(IntSize.Zero) }
                val gesture = rememberTransformableState { factor, pan, _ ->
                    zoom = (zoom*factor).coerceIn(1f,5f)
                    if (zoom<1.02f) zoom=1f
                    val dx = size.width * (zoom-1)/2
                    val dy = size.height * (zoom-1)/2
                    offset = Offset((offset.x+pan.x).coerceIn(-dx,dx),(offset.y+pan.y).coerceIn(-dy,dy))
                    zoomed = zoom>1f
                }
                Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged{size=it}
                    .transformable(state=gesture,canPan={ zoom>1f }),contentAlignment=Alignment.Center) {
                    if(bitmap!=null) Image(bitmap.asImageBitmap(),"查看照片 ${i+1}",Modifier.fillMaxSize()
                        .graphicsLayer { scaleX=zoom;scaleY=zoom;translationX=offset.x;translationY=offset.y },
                        contentScale=ContentScale.Fit)
                    else Text(if(file.isFile) "暂时无法预览照片" else "原图尚未下载",color=Color.White)
                }
            }
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha=.45f)).safeDrawingPadding()
                .padding(horizontal=20.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("${pager.currentPage+1} / ${rows.size}",Modifier.weight(1f),color=Color.White)
                TextButton(onClick=close){Text("关闭预览",color=Color.White)}
            }
        }
    }
}

@Composable
private fun AudioPreview(db: AppDb, row: Row, file: File, close: () -> Unit) {
    val context = LocalContext.current
    val id = row["id"] as String
    val activity = remember(context) {
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<ComponentActivity>().first()
    }
    val sessions = remember(activity) { ViewModelProvider(activity)[MediaDrafts::class.java] }
    val audio = remember(activity, id) { sessions.playback(id) { MediaPlayback(db, row, file) } }
    var edited by rememberSaveable(id) { mutableStateOf(row["edited_transcript"] as? String ?: audio.machine.orEmpty()) }
    var editing by rememberSaveable(id){mutableStateOf(false)}
    var saved by rememberSaveable(id){mutableStateOf(row["edited_transcript"] as? String)}
    DisposableEffect(activity, id) {
        onDispose { if (!activity.isChangingConfigurations) sessions.endPlayback(id) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) audio.transcribe() else audio.message = "系统语音识别服务需要麦克风权限"
    }
    AlertDialog(onDismissRequest = close, title = { Text("原声与文字") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row {
                TextButton(onClick={if(audio.player!=null)audio.toggle();audio.toggle()},enabled=!audio.transcribing){
                    JournalIcon("play_arrow",18.dp,LocalContentColor.current);Text("播放原声")
                }
                TextButton(onClick={if(audio.player!=null)audio.toggle()},enabled=!audio.transcribing){Text("停止")}
            }
            audio.machine?.let { SelectionContainer{Text("机器转写\n"+it)} }
            saved?.let { SelectionContainer{Text("本人校订\n"+it)} }
            if (audio.machine == null) TextButton(onClick = {
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    audio.transcribe()
                else permission.launch(Manifest.permission.RECORD_AUDIO)
            }, enabled = !audio.transcribing) { Text(if (audio.transcribing) "正在本机转写…" else "本机中文转写") }
            TextButton(onClick={edited=saved ?: audio.machine.orEmpty();editing=true},enabled=!audio.transcribing){Text("编辑本人校订")}
            if (audio.message.isNotBlank()) Text(audio.message)
        }
    }, confirmButton = { TextButton(onClick = close) { Text("关闭") } })
    if(editing)PanelDialog("校订录音文字","保存",{editing=false},{
        runCatching{db.update("media_attachments",id,mapOf("edited_transcript" to edited))}
            .onSuccess{saved=edited;editing=false}.onFailure{audio.message="操作未完成 · 校订保存失败";editing=false}
    }){Entry("本人校订",edited){edited=it}}
}