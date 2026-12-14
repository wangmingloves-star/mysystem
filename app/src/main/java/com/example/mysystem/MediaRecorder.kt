package com.example.mysystem

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder.AudioSource
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.FutureTask

/** Writes mono 16 kHz PCM for the legacy desktop player and the on-device speech recognizer. */
internal class PcmRecording private constructor(private val audio: AudioRecord, val file: File, bufferSize: Int) {
    @Volatile private var active = true
    private val capture = FutureTask<Long> {
        val buffer = ByteArray(bufferSize)
        RandomAccessFile(file, "rw").use { out ->
            out.write(ByteArray(44))
            var size = 0L
            while (active) {
                val n = audio.read(buffer, 0, buffer.size)
                if (n < 0 && active) error("无法读取麦克风 · $n")
                if (n > 0) {
                    size += n
                    check(size < 0xffff_ffffL - 36) { "录音已达到 WAV 长度上限" }
                    out.write(buffer, 0, n)
                }
            }
            out.seek(0)
            out.write(wavHeader(size.toInt()))
            size * 1000 / 32_000
        }
    }

    private val thread = Thread(capture, "my-system-recording")
    private fun start() {
        audio.startRecording()
        check(audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "麦克风未开始录音" }
        thread.start()
    }

    fun finish(): Long {
        active = false
        runCatching { audio.stop() }
        return try { capture.get() } finally { audio.release() }
    }

    companion object {
        @SuppressLint("MissingPermission")
        fun begin(cache: File): PcmRecording {
            val min = AudioRecord.getMinBufferSize(16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            require(min > 0) { "麦克风不支持 16 kHz 单声道录音" }
            val size = maxOf(4096, min * 2)
            val device = AudioRecord(AudioSource.MIC, 16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            var file: File? = null
            try {
                check(device.state == AudioRecord.STATE_INITIALIZED) { "麦克风不可用" }
                file = File.createTempFile("voice-", ".wav", cache)
                return PcmRecording(device, file, size).also { it.start() }
            } catch (e: Exception) {
                device.release()
                file?.delete()
                throw e
            }
        }

        fun recover(file: File): Long = RandomAccessFile(file, "rw").use { out ->
            val size = (out.length() - 44).coerceAtLeast(0) / 2 * 2
            require(size > 0 && size < 0xffff_ffffL - 36) { "没有可恢复的录音" }
            out.setLength(44 + size)
            out.seek(0)
            out.write(wavHeader(size.toInt()))
            size * 1000 / 32_000
        }

        private fun wavHeader(size: Int) = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + size); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(1); putInt(16_000); putInt(32_000)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(size)
        }.array()
    }
}
