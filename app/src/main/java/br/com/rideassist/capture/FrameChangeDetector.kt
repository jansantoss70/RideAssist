package br.com.rideassist.capture

import android.graphics.Bitmap
import kotlin.math.abs

/** Compara miniaturas em tons de cinza (barato) para decidir se vale rodar OCR. */
class FrameChangeDetector(private val gridW: Int = 24, private val gridH: Int = 48) {

    data class Result(val changed: Boolean, val isBlack: Boolean, val diff: Double)

    private var previous: IntArray? = null
    private val pixels = IntArray(gridW * gridH)

    fun analyze(bitmap: Bitmap, threshold: Double): Result {
        val small = Bitmap.createScaledBitmap(bitmap, gridW, gridH, true)
        small.getPixels(pixels, 0, gridW, 0, 0, gridW, gridH)
        if (small !== bitmap) small.recycle()
        val luma = IntArray(pixels.size) { i ->
            val p = pixels[i]
            (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
        }
        val black = luma.all { it <= 3 }
        val prev = previous
        previous = luma
        if (prev == null) return Result(true, black, 1.0)
        var sum = 0L
        for (i in luma.indices) sum += abs(luma[i] - prev[i])
        val diff = sum.toDouble() / (luma.size * 255.0)
        return Result(diff > threshold, black, diff)
    }
}
