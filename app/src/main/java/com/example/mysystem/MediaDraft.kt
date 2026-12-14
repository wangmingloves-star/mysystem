package com.example.mysystem

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A live recording or a large file copy belongs to the draft across Activity recreation. */
class MediaDrafts : ViewModel() {
    private val drafts = mutableMapOf<String, MediaDraft>()

    internal fun obtain(key: String, rows: String = "[]") = drafts.getOrPut(key) { MediaDraft(rows) }
    internal fun forget(key: String) { drafts.remove(key)?.close() }
    private val playbacks = mutableMapOf<String, MediaPlayback>()
    internal fun playback(id: String, create: () -> MediaPlayback) = playbacks.getOrPut(id, create)
    internal fun endPlayback(id: String) { playbacks.remove(id)?.close() }
    override fun onCleared() {
        drafts.values.forEach { it.close() }
        playbacks.values.forEach { it.close() }
        drafts.clear()
        playbacks.clear()
    }
}

internal class MediaDraft(initialRows: String) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var encoded by mutableStateOf(initialRows)
        private set
    var busy by mutableStateOf(false)
        private set
    var completed by mutableIntStateOf(0)
        private set
    var total by mutableIntStateOf(0)
        private set
    var duplicates by mutableIntStateOf(0)
        private set
    var error by mutableStateOf("")
    var recording by mutableStateOf<PcmRecording?>(null)
    var cameraFile by mutableStateOf<String?>(null)
    val attachments: List<Row> get() {
        val array = JSONArray(encoded)
        return (0 until array.length()).map { i ->
            val obj = array.getJSONObject(i)
            obj.keys().asSequence().associateWith { key -> obj.opt(key).takeUnless { it === JSONObject.NULL } }
        }
    }
    fun update(rows: List<Row>) {
        encoded = JSONArray().apply { rows.forEach { put(JSONObject(it)) } }.toString()
    }
    fun stage(task: () -> Row) = stageBatch(1) { task() }

    /** One job per picker result. Rotation keeps the job and the accumulated draft. */
    fun stageBatch(count: Int, read: (Int) -> Row) {
        if (count <= 0 || busy) return
        total = count
        completed = 0
        duplicates = 0
        busy = true
        error = ""
        scope.launch {
            val hashes = attachments.filter { it["type"] == "photo" }.map { it["sha256"] }.toMutableSet()
            val failures = mutableListOf<Int>()
            var reason = ""
            try {
                repeat(count) { index ->
                    ensureActive()
                    try {
                        val row = withContext(Dispatchers.IO + NonCancellable) { read(index) }
                        ensureActive()
                        if (row["type"] == "photo" && !hashes.add(row["sha256"])) duplicates++
                        else update(attachments + row)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failures += index + 1
                        if (reason.isEmpty()) reason = e.localizedMessage ?: "无法读取附件"
                    }
                    completed = index + 1
                }
                if (failures.isNotEmpty()) error = if (count == 1) reason else
                    "有 ${failures.size} 张未添加（第 ${failures.joinToString("、", limit=5)} 张）· $reason"
            } finally { busy = false }
        }
    }
    fun discardRecording() {
        val current = recording ?: return
        recording = null
        Thread({
            try { current.finish() } catch (_: Exception) { } finally { current.file.delete() }
        }, "discard-recording").start()
    }
    fun close() {
        discardRecording()
        cameraFile?.let { File(it).delete() }
        scope.cancel()
    }
}
