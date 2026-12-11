package site.code4j.liteqr.scan

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.hypot

/**
 * CameraX ImageAnalysis.Analyzer:
 * - Always closes ImageProxy in use/finally even on pause or exception.
 * - Reports all visible QR payloads per frame so the ViewModel can enforce the
 *   "must leave viewfinder for 1s before re-triggering the same code" rule.
 * - Picks the QR code closest to the frame center when multiple codes appear.
 */
class CameraQrAnalyzer(
    private val decoder: QrDecoder,
    private val onFrameResult: (primaryText: String?, allVisibleTexts: Set<String>) -> Unit,
) : ImageAnalysis.Analyzer {

    private val paused = AtomicBoolean(false)

    fun setPaused(isPaused: Boolean) {
        paused.set(isPaused)
    }

    override fun analyze(imageProxy: ImageProxy) {
        imageProxy.use { proxy ->
            if (paused.get()) return

            val decodedList = runCatching { decoder.decodeFrame(proxy) }.getOrElse { emptyList() }
            if (decodedList.isEmpty()) {
                onFrameResult(null, emptySet())
                return
            }

            val rotated = proxy.imageInfo.rotationDegrees % 180 != 0
            val frameCenterX = (if (rotated) proxy.height else proxy.width) / 2f
            val frameCenterY = (if (rotated) proxy.width else proxy.height) / 2f
            val best = decodedList.minByOrNull { qr ->
                hypot((qr.centerX - frameCenterX).toDouble(), (qr.centerY - frameCenterY).toDouble())
            }
            val visibleTexts = decodedList.mapTo(mutableSetOf()) { it.text }
            onFrameResult(best?.text, visibleTexts)
        }
    }
}
