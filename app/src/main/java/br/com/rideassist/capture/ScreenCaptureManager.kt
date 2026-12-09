package br.com.rideassist.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock

/**
 * Encapsula MediaProjection + VirtualDisplay + ImageReader.
 * Android 14+: o callback é registrado ANTES de criar o VirtualDisplay e o token de consentimento
 * só pode ser usado uma vez (por isso retomar exige novo consentimento).
 * Limitação: não trata rotação de tela (uso previsto em retrato).
 */
class ScreenCaptureManager(
    private val context: Context,
    private val projection: MediaProjection,
) {
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null
    private var thread: HandlerThread? = null
    private var callback: MediaProjection.Callback? = null
    private var lastFrameAt = 0L

    /** [onFrame] roda na thread de captura; quem recebe é dono do Bitmap (deve reciclar). */
    fun start(
        scalePercent: Int,
        intervalMs: () -> Long,
        onFrame: (Bitmap, Long) -> Unit,
        onStopped: () -> Unit,
    ) {
        val dm = context.resources.displayMetrics
        val scale = scalePercent.coerceIn(30, 100) / 100f
        val w = (dm.widthPixels * scale).toInt().coerceAtLeast(2)
        val h = (dm.heightPixels * scale).toInt().coerceAtLeast(2)

        val t = HandlerThread("ride-capture").also { it.start() }
        thread = t
        val handler = Handler(t.looper)

        val cb = object : MediaProjection.Callback() {
            override fun onStop() = onStopped()
        }
        callback = cb
        projection.registerCallback(cb, handler)

        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader = r
        display = projection.createVirtualDisplay(
            "ride-assist", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler,
        )

        r.setOnImageAvailableListener({ ir ->
            val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = SystemClock.elapsedRealtime()
                if (now - lastFrameAt < intervalMs()) return@setOnImageAvailableListener
                lastFrameAt = now
                val plane = img.planes[0]
                val rowPadding = plane.rowStride - plane.pixelStride * img.width
                val padded = Bitmap.createBitmap(
                    img.width + rowPadding / plane.pixelStride, img.height, Bitmap.Config.ARGB_8888,
                )
                padded.copyPixelsFromBuffer(plane.buffer)
                val bmp = if (rowPadding == 0) padded else
                    Bitmap.createBitmap(padded, 0, 0, img.width, img.height).also { padded.recycle() }
                onFrame(bmp, now)
            } finally {
                img.close()
            }
        }, handler)
    }

    fun stop() {
        callback?.let { runCatching { projection.unregisterCallback(it) } } // evita onStop() recursivo
        runCatching { reader?.setOnImageAvailableListener(null, null) }
        runCatching { display?.release() }
        runCatching { reader?.close() }
        runCatching { projection.stop() }
        thread?.quitSafely()
        reader = null; display = null; thread = null
    }
}
