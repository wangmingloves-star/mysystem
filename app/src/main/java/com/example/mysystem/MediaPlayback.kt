package com.example.mysystem

import android.media.MediaPlayer
import androidx.compose.runtime.*
import java.io.File

internal class MediaPlayback(private val db: AppDb, row: Row, private val file: File) {
    private val id = row["id"] as String
    private val speech = MediaSpeech(db.context.applicationContext)
    var player by mutableStateOf<MediaPlayer?>(null)
        private set
    var message by mutableStateOf("")
    var transcribing by mutableStateOf(false)
        private set
    var machine by mutableStateOf(row["machine_transcript"] as? String)
        private set

    fun toggle() {
        if (player != null) { stop(); return }
        runCatching {
            val current = MediaPlayer()
            player = current
            current.setDataSource(file.path)
            current.setOnCompletionListener { if (player === it) stop() }
            current.setOnErrorListener { mp, _, _ ->
                if (player === mp) { message = "设备无法播放此音频"; stop() }
                true
            }
            current.setOnPreparedListener { if (player === it) it.start() }
            current.prepareAsync()
        }.onFailure { stop(); message = "无法播放原声" }
    }

    fun transcribe() {
        if (transcribing) return
        transcribing = true
        speech.start(file.path) { text ->
            transcribing = false
            if (text.isNullOrBlank()) message = "此设备或音频格式暂不支持本机中文转写"
            else runCatching { db.update("media_attachments", id, mapOf("machine_transcript" to text)) }
                .onSuccess { machine = text; message = "已保存机器转写" }
                .onFailure { message = "转写保存失败" }
        }
    }

    private fun stop() {
        player?.release()
        player = null
    }

    fun close() { stop(); speech.close() }
}
