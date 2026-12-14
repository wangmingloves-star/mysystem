package com.example.mysystem

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val lanPermission = "android.permission.ACCESS_LOCAL_NETWORK"
private fun allowed(context: Context, permission: String) =
    context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
private fun lanAllowed(context: Context) = Build.VERSION.SDK_INT < 37 ||
    context.applicationInfo.targetSdkVersion < 37 || allowed(context, lanPermission)

@Composable
fun SyncForeground(db: AppDb, changed: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val notify by rememberUpdatedState(changed)
    val client = remember(db) { SyncClient.forDb(db, context) }
    LaunchedEffect(client, view) {
        view.findViewTreeLifecycleOwner()?.lifecycle?.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    val updated = withContext(Dispatchers.IO) {
                        when {
                            client.saved() == null -> false
                            !lanAllowed(context) -> {
                                client.status.value = "待授权访问局域网"
                                false
                            }
                            else -> client.synchronize()
                        }
                    }
                    if (updated) notify()
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { client.status.value = "等待在同一局域网重连" }
                delay(30_000)
            }
        }
    }
}

@Composable
fun SyncPanel(db: AppDb, changed: () -> Unit) {
    val context = LocalContext.current
    val client = remember(db) { SyncClient.forDb(db, context) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var peerId by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(emptyList<Row>()) }
    var scan by remember { mutableStateOf(false) }
    var paste by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf<SyncReview?>(null) }
    var nextAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val state by client.status.collectAsState()
    val revision by client.uiRevision.collectAsState()
    LaunchedEffect(client, revision) {
        try {
            peerId = withContext(Dispatchers.IO) { client.saved()?.id }
            pending = withContext(Dispatchers.IO) { client.repo.conflicts() }
        } catch (e: Exception) { message = e.localizedMessage ?: "无法读取配对信息" }
    }
    fun runAction(action: () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                changed()
            } catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { message = "操作未完成 · ${e.localizedMessage ?: "请检查局域网连接"}" }
            finally {
                busy = false
                client.uiRevision.value++
            }
        }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.all { it }) nextAction?.invoke() else message = "开启所需权限后可继续配对或同步"
        nextAction = null
    }
    fun permissionGate(camera: Boolean = false, action: () -> Unit) {
        val needed = buildList {
            if (!lanAllowed(context)) add(lanPermission)
            if (camera && !allowed(context, Manifest.permission.CAMERA)) add(Manifest.permission.CAMERA)
        }
        if (needed.isEmpty()) action() else {
            nextAction = action
            permissions.launch(needed.toTypedArray())
        }
    }
    Section("局域网同步") {
        Text(if (message.isEmpty()) state else message)
        PanelButton("扫描电脑配对码",enabled=!busy){permissionGate(true){scan=true}}

        if (peerId != null) {
            PanelButton("立即同步",enabled=!busy){permissionGate { runAction { client.synchronize() } }}
            pending.forEach { conflict ->
                TextButton(enabled = !busy, onClick = {
                    val table = conflict["entity_type"] as String
                    checking = SyncReview(conflict, client.repo.live(table, conflict["entity_id"] as String))
                }) { Text("核对冲突 · ${conflict["entity_type"]} · ${conflict["entity_id"]}") }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (scan) Dialog(onDismissRequest = { scan = false },properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(modifier=Modifier.fillMaxSize(),color=JournalPalette.paper) {
            Column(Modifier.fillMaxSize(), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    TextButton(onClick={scan=false}){Text("返回")}
                    Text("扫描电脑配对码",style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                    TextButton(onClick={scan=false;paste=true}){Text("输入配对码")}
                }
                SyncCamera(onCode = { code -> scan = false; runAction { client.pair(code) } },
                    onError = { scan = false; paste=true; message = "无法打开相机，可输入电脑配对码" })
            }
        }
    }
    if (paste) {
        var input by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { paste = false }, title = { Text("输入电脑配对码") },
            text = { OutlinedTextField(input, { input = it.take(8192) }, shape=panelShape,colors=panelInputColors(),label = { Text("二维码中的完整内容") }) },
            confirmButton = { TextButton(enabled = input.isNotBlank(), onClick = {
                paste = false
                runAction { client.pair(input.trim()) }
            }) { Text("配对") } }, dismissButton = { TextButton(onClick = { paste = false }) { Text("取消") } })
    }
    checking?.let { review -> ReviewConflict(review, { checking = null }) { remote, merged ->
        checking = null
        runAction {
            val paired = requireNotNull(client.saved())
            client.repo.resolve(review.conflict, paired.id, review.hash, remote, merged)
        }
    } }
}

private data class SyncReview(val conflict: Row, val live: Row?) {
    val hash = live?.let { syncDigest(conflict["entity_type"] as String, it) }
    val remote = JSONObject(conflict["remote_json"] as String)
}

@Composable
private fun ReviewConflict(review: SyncReview, dismiss: () -> Unit, resolve: (Boolean, String?) -> Unit) {
    val textNote = review.conflict["entity_type"] == "notes" && review.live != null
    var merge by remember(review) { mutableStateOf(false) }
    var text by remember(review) { mutableStateOf("${review.live?.get("content").orEmptyText()}\n${review.remote.optString("content")}") }
    if (merge) {
        PanelDialog("合并随手记","保存",dismiss,{resolve(false,text)}){Entry("合并后的文字",text){text=it}}
    } else AlertDialog(onDismissRequest=dismiss,title={Text("选择要继续使用的版本")},text={
        SelectionContainer {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text("本机版本\n"+(review.live?.let {JSONObject(syncJson(it)).toString(2)} ?: "null"))
                Text("另一端版本\n"+review.remote.toString(2))
            }
        }
    },confirmButton={
        FlowRow { TextButton(dismiss){Text("取消")}
            TextButton(onClick={resolve(false,null)}){Text("保留本机")}
            TextButton(onClick={resolve(true,null)}){Text("使用另一端")}
            if(textNote) TextButton(onClick={merge=true}){Text("合并文字")}
        }
    })
}

private fun Any?.orEmptyText() = this?.toString().orEmpty()