@file:Suppress("DEPRECATION")
package com.example.mysystem

import android.content.Context
import android.hardware.Camera
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

@Composable
internal fun SyncCamera(onCode: (String) -> Unit, onError: () -> Unit) {
    val result = rememberUpdatedState(onCode)
    val fail = rememberUpdatedState(onError)
    AndroidView(modifier = Modifier.fillMaxWidth().aspectRatio(0.85f), factory = { context ->
        SurfaceView(context).also { view ->
            view.holder.addCallback(QrPreview(context, { result.value(it) }, { fail.value() }))
        }
    })
}

private class QrPreview(
    private val context: Context, private val code: (String) -> Unit, private val error: () -> Unit
) : SurfaceHolder.Callback {
    private val main = Handler(Looper.getMainLooper())
    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private var closeSession: (() -> Unit)? = null
    @Volatile private var generation = 0

    override fun surfaceCreated(holder: SurfaceHolder) {
        val active = ++generation
        val thread = HandlerThread("WindowsQrCamera").also { it.start() }
        val queue = Handler(thread.looper)
        worker = thread
        handler = queue
        var camera: Camera? = null
        closeSession = { camera?.release() }
        queue.post {
            try {
                if (generation != active) return@post
                val info = Camera.CameraInfo()
                val id = (0 until Camera.getNumberOfCameras()).firstOrNull {
                    Camera.getCameraInfo(it, info)
                    info.facing == Camera.CameraInfo.CAMERA_FACING_BACK
                } ?: 0
                Camera.getCameraInfo(id, info)
                val opened = Camera.open(id)
                camera = opened
                val parameters = opened.parameters
                val size = parameters.supportedPreviewSizes.minByOrNull { kotlin.math.abs(it.width - 1280) }
                    ?: parameters.previewSize
                parameters.setPreviewSize(size.width, size.height)
                if (Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in parameters.supportedFocusModes.orEmpty())
                    parameters.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                opened.parameters = parameters
                val rotation = when (context.getSystemService(WindowManager::class.java).defaultDisplay.rotation) {
                    Surface.ROTATION_90 -> 90
                    Surface.ROTATION_180 -> 180
                    Surface.ROTATION_270 -> 270
                    else -> 0
                }
                opened.setDisplayOrientation((info.orientation - rotation + 360) % 360)
                opened.setPreviewDisplay(holder)
                val reader = QRCodeReader()
                val callback = object : Camera.PreviewCallback {
                    override fun onPreviewFrame(data: ByteArray?, source: Camera) {
                        if (generation != active || data == null) return
                        val frame = PlanarYUVLuminanceSource(data, size.width, size.height, 0, 0, size.width, size.height, false)
                        val text = try { reader.decode(BinaryBitmap(HybridBinarizer(frame))).text }
                            catch (_: ReaderException) { null }
                            finally { reader.reset() }
                        if (text != null) main.post { if (generation == active) code(text) }
                        else queue.postDelayed({ if (generation == active) source.setOneShotPreviewCallback(this) }, 100)
                    }
                }
                opened.startPreview()
                opened.setOneShotPreviewCallback(callback)
            } catch (_: Exception) {
                main.post { if (generation == active) error() }
            }
        }
    }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        generation++
        val thread = worker
        val close = closeSession
        handler?.post {
            close?.invoke()
            thread?.quitSafely()
        }
        closeSession = null
        handler = null
        worker = null
    }
}
