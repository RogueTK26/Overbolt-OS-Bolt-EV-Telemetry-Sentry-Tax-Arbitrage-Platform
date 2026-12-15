package com.example.overbolt.sentry

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * =========================================================================================
 * OVERBOLT OS — OFFLINE QR CODE GENERATOR (ZXING CORE)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Why do we generate QR codes locally instead of calling a web QR API?
 *   1. Privacy & reliability: When Police Traffic Stop Mode activates, or when a passenger
 *      opens Guest Speaker Mode in an underground garage, the QR code renders instantly in
 *      milliseconds with ZERO external internet calls.
 *   2. How it works: ZXing (`com.google.zxing:core`) turns any URL string into a 2D boolean
 *      grid (`BitMatrix`). We paint every `true` square pure black and every `false` square
 *      pure white into an Android `Bitmap`, then convert it to a Jetpack Compose `ImageBitmap`.
 */
object OverBoltQrCodeGenerator {

    /**
     * Converts any non-empty URL or text string into a square Compose [ImageBitmap] QR code.
     * Uses Medium (`ErrorCorrectionLevel.M`) error correction so the QR remains scannable even
     * through car window glare or slight phone-camera tilt.
     */
    fun generateQrImageBitmap(
        content: String,
        sizePx: Int = 512
    ): ImageBitmap? {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = QRCodeWriter().encode(
                trimmed,
                BarcodeFormat.QR_CODE,
                sizePx,
                sizePx,
                hints
            )
            val width = matrix.width
            val height = matrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }.asImageBitmap()
        }.getOrNull()
    }
}
