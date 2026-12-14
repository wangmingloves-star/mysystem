package com.example.mysystem

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.*
import android.speech.*

import java.io.File
import java.io.RandomAccessFile

/** Recorded PCM is passed to the on-device engine. No network recognizer is selected. */
internal class MediaSpeech(private val context: Context) : RecognitionListener {
    private var engine: SpeechRecognizer? = null
    private var fd: ParcelFileDescriptor? = null
    private var answer: ((String?) -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { close() }

    fun start(path: String, reply: (String?) -> Unit) {
        if (answer != null || Build.VERSION.SDK_INT < 33) {
            reply(null); return
        }
        answer = reply
        try {
            if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return close()
            val input = File(path)
            val offset = pcmOffset(input) ?: return close()
            val descriptor = ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY)
            fd = descriptor
            android.system.Os.lseek(descriptor.fileDescriptor, offset, android.system.OsConstants.SEEK_SET)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, descriptor)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            engine = recognizer
            recognizer.setRecognitionListener(this)
            handler.postDelayed(timeout, 120000L)
            recognizer.startListening(intent)
        } catch (_: Exception) { close() }
    }

    internal fun pcmOffset(file: File): Long? = RandomAccessFile(file, "r").use { r ->
        if (r.length() < 44 || r.readInt() != 0x52494646) return@use null
        r.seek(8)
        if (r.readInt() != 0x57415645) return@use null
        var compatible = false
        while (r.filePointer + 8 <= r.length()) {
            val kind = r.readInt()
            val size = Integer.reverseBytes(r.readInt()).toLong() and 0xffffffffL
            val start = r.filePointer
            if (size > r.length() - start) return@use null
            if (kind == 0x666d7420 && size >= 16) {
                val pcm = java.lang.Short.reverseBytes(r.readShort()).toInt()
                val channels = java.lang.Short.reverseBytes(r.readShort()).toInt()
                val rate = Integer.reverseBytes(r.readInt())
                r.seek(start + 14)
                compatible = pcm == 1 && channels == 1 && rate == 16000 && java.lang.Short.reverseBytes(r.readShort()).toInt() == 16
            }
            if (kind == 0x64617461 && compatible && size > 0) return@use start
            r.seek(start + size + (size and 1L))
        }
        null
    }

    fun close(text: String? = null) {
        val pending = answer
        answer = null
        handler.removeCallbacks(timeout)
        runCatching { engine?.destroy() }; engine = null
        runCatching { fd?.close() }; fd = null
        pending?.invoke(text)
    }
    override fun onResults(results: Bundle?) = close(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
    override fun onError(error: Int) = close()
    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}
}
