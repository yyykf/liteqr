package site.code4j.liteqr.scan

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy

data class DecodedQr(
    val text: String,
    val centerX: Float,
    val centerY: Float,
    val area: Float,
)

interface QrDecoder {
    fun decodeFrame(imageProxy: ImageProxy): List<DecodedQr>
    fun decodeBitmap(bitmap: Bitmap): List<DecodedQr>
}
