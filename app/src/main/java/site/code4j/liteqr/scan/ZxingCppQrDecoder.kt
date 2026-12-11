package site.code4j.liteqr.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import androidx.camera.core.ImageProxy
import zxingcpp.BarcodeReader
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Offline native C++ QR decoder powered by io.github.zxing-cpp:android (16 KB page aligned,
 * zero Google telemetry/network dependencies, restricted strictly to QR_CODE).
 *
 * Static-image decoding uses a progressive multi-pass cascade (denoise, alternative binarizers,
 * bilinear smoothing scale pyramid, and center/upper-center crops) to reliably decode stylized
 * round-dot Passkey QR codes and photographed monitor screens with moire patterns.
 */
class ZxingCppQrDecoder : QrDecoder {

    private val frameReader = BarcodeReader(
        BarcodeReader.Options(
            formats = setOf(BarcodeReader.Format.QR_CODE),
            tryHarder = true,
            tryRotate = true,
            tryInvert = true,
            tryDownscale = true,
            downscaleFactor = 2,
            maxNumberOfSymbols = 4,
        ),
    )

    private val imageLocalReader = BarcodeReader(
        BarcodeReader.Options(
            formats = setOf(BarcodeReader.Format.QR_CODE),
            tryHarder = true,
            tryRotate = true,
            tryInvert = true,
            tryDownscale = true,
            tryDenoise = true,
            binarizer = BarcodeReader.Binarizer.LOCAL_AVERAGE,
            downscaleFactor = 2,
            maxNumberOfSymbols = 8,
        ),
    )

    private val imageGlobalReader = BarcodeReader(
        BarcodeReader.Options(
            formats = setOf(BarcodeReader.Format.QR_CODE),
            tryHarder = true,
            tryRotate = true,
            tryInvert = true,
            tryDownscale = true,
            tryDenoise = true,
            binarizer = BarcodeReader.Binarizer.GLOBAL_HISTOGRAM,
            downscaleFactor = 2,
            maxNumberOfSymbols = 8,
        ),
    )

    private val imageFixedReader = BarcodeReader(
        BarcodeReader.Options(
            formats = setOf(BarcodeReader.Format.QR_CODE),
            tryHarder = true,
            tryRotate = true,
            tryInvert = true,
            tryDownscale = true,
            tryDenoise = true,
            binarizer = BarcodeReader.Binarizer.FIXED_THRESHOLD,
            downscaleFactor = 2,
            maxNumberOfSymbols = 8,
        ),
    )

    override fun decodeFrame(imageProxy: ImageProxy): List<DecodedQr> {
        return frameReader.read(imageProxy).mapNotNull { toDecodedQr(it) }
    }

    override fun decodeBitmap(bitmap: Bitmap): List<DecodedQr> {
        val ownsCopy = bitmap.config != Bitmap.Config.ARGB_8888
        val safeBitmap = if (ownsCopy) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
                ?: Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also { target ->
                    Canvas(target).drawBitmap(bitmap, 0f, 0f, null)
                }
        } else {
            bitmap
        }

        try {
            if (Thread.currentThread().isInterrupted) return emptyList()

            // Stage 1: Full-frame LOCAL_AVERAGE + denoise
            readWith(imageLocalReader, safeBitmap).takeIf { it.isNotEmpty() }?.let { return it }
            if (Thread.currentThread().isInterrupted) return emptyList()

            // Stage 2: Full-frame GLOBAL_HISTOGRAM + FIXED_THRESHOLD (bright modal dialog on dark backdrop)
            readWith(imageGlobalReader, safeBitmap).takeIf { it.isNotEmpty() }?.let { return it }
            readWith(imageFixedReader, safeBitmap).takeIf { it.isNotEmpty() }?.let { return it }

            // Stage 3: Bilinear smoothing pyramid — blends round-dot modules & suppresses LCD moire
            val longestEdge = max(safeBitmap.width, safeBitmap.height)
            for (targetLongEdge in PYRAMID_LONG_EDGES) {
                if (Thread.currentThread().isInterrupted) return emptyList()
                if (longestEdge <= targetLongEdge + 80) continue
                val scale = targetLongEdge.toFloat() / longestEdge.toFloat()
                val scaledW = max(1, (safeBitmap.width * scale).roundToInt())
                val scaledH = max(1, (safeBitmap.height * scale).roundToInt())
                val scaled = Bitmap.createScaledBitmap(safeBitmap, scaledW, scaledH, true)
                try {
                    readWith(imageLocalReader, scaled, invScale = 1f / scale)
                        .takeIf { it.isNotEmpty() }?.let { return it }
                    readWith(imageGlobalReader, scaled, invScale = 1f / scale)
                        .takeIf { it.isNotEmpty() }?.let { return it }
                } finally {
                    if (scaled !== safeBitmap && !scaled.isRecycled) {
                        scaled.recycle()
                    }
                }
            }

            // Stage 4: Focused crops (center & upper-center where desktop QR dialogs usually sit)
            val w = safeBitmap.width
            val h = safeBitmap.height
            val crops = listOf(
                Rect((w * 0.15f).toInt(), (h * 0.08f).toInt(), (w * 0.85f).toInt(), (h * 0.68f).toInt()),
                Rect((w * 0.20f).toInt(), (h * 0.20f).toInt(), (w * 0.80f).toInt(), (h * 0.80f).toInt()),
            )
            for (crop in crops) {
                if (Thread.currentThread().isInterrupted) return emptyList()
                if (crop.width() < 64 || crop.height() < 64) continue
                readWith(imageLocalReader, safeBitmap, cropRect = crop)
                    .takeIf { it.isNotEmpty() }?.let { return it }
                readWith(imageGlobalReader, safeBitmap, cropRect = crop)
                    .takeIf { it.isNotEmpty() }?.let { return it }

                // Also try a smoothed downscale of the focused crop for dense round-dot QR codes
                val cropLongest = max(crop.width(), crop.height())
                if (cropLongest > 520) {
                    val cropBmp = Bitmap.createBitmap(
                        safeBitmap,
                        crop.left,
                        crop.top,
                        crop.width(),
                        crop.height(),
                    )
                    try {
                        for (cropTarget in CROP_PYRAMID_EDGES) {
                            if (cropLongest <= cropTarget + 40) continue
                            val scale = cropTarget.toFloat() / cropLongest.toFloat()
                            val sw = max(1, (cropBmp.width * scale).roundToInt())
                            val sh = max(1, (cropBmp.height * scale).roundToInt())
                            val scaledCrop = Bitmap.createScaledBitmap(cropBmp, sw, sh, true)
                            try {
                                readWith(imageLocalReader, scaledCrop, invScale = 1f / scale)
                                    .takeIf { it.isNotEmpty() }?.let { return it }
                                readWith(imageGlobalReader, scaledCrop, invScale = 1f / scale)
                                    .takeIf { it.isNotEmpty() }?.let { return it }
                            } finally {
                                if (scaledCrop !== cropBmp && !scaledCrop.isRecycled) {
                                    scaledCrop.recycle()
                                }
                            }
                        }
                    } finally {
                        if (!cropBmp.isRecycled) {
                            cropBmp.recycle()
                        }
                    }
                }
            }

            return emptyList()
        } finally {
            if (ownsCopy && !safeBitmap.isRecycled) {
                safeBitmap.recycle()
            }
        }
    }

    private fun readWith(
        reader: BarcodeReader,
        bitmap: Bitmap,
        cropRect: Rect = Rect(),
        invScale: Float = 1f,
    ): List<DecodedQr> {
        return reader.read(bitmap, cropRect, 0).mapNotNull { result ->
            toDecodedQr(result, invScale)
        }
    }

    private fun toDecodedQr(result: BarcodeReader.Result, invScale: Float = 1f): DecodedQr? {
        val text = result.text?.takeIf { it.isNotEmpty() } ?: return null
        val pos = result.position
        val tl = pos.topLeft
        val tr = pos.topRight
        val br = pos.bottomRight
        val bl = pos.bottomLeft

        val centerX = ((tl.x + tr.x + br.x + bl.x) / 4f) * invScale
        val centerY = ((tl.y + tr.y + br.y + bl.y) / 4f) * invScale
        val area = 0.5f * abs(
            (tl.x * tr.y - tr.x * tl.y) +
                (tr.x * br.y - br.x * tr.y) +
                (br.x * bl.y - bl.x * br.y) +
                (bl.x * tl.y - tl.x * bl.y),
        ).toFloat() * invScale * invScale

        return DecodedQr(
            text = text,
            centerX = centerX,
            centerY = centerY,
            area = area,
        )
    }

    companion object {
        private val PYRAMID_LONG_EDGES = intArrayOf(1280, 960, 720, 520, 380)
        private val CROP_PYRAMID_EDGES = intArrayOf(640, 440, 320)
    }
}
