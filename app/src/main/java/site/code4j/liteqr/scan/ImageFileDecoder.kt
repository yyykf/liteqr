package site.code4j.liteqr.scan

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.sqrt

sealed interface ImageDecodeResult {
    data class Success(
        val text: String,
        val totalDetectedCount: Int,
    ) : ImageDecodeResult

    data object NoQrFound : ImageDecodeResult
    data object Unreadable : ImageDecodeResult
}

/**
 * Decodes a QR code from a gallery or shared content:// image URI safely:
 * - Enforces byte & pixel budgets to prevent OOM on giant screenshots or camera photos.
 * - Normalizes wide-gamut / UltraHDR / 10-bit bitmaps to software ARGB_8888 (sRGB) required by native ZXing-C++.
 * - Handles EXIF rotation exactly once (via ImageDecoder on API 28+, ExifInterface on API 26-27).
 * - Selects the QR code with the largest bounding area if multiple codes exist in one image.
 */
class ImageFileDecoder(
    private val decoder: QrDecoder,
) {
    suspend fun decodeUri(contentResolver: ContentResolver, uri: Uri): ImageDecodeResult =
        withContext(Dispatchers.IO) {
            val rawBitmap = runCatching {
                val bytes = readBoundedBytes(contentResolver, uri) ?: return@runCatching null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    decodeWithImageDecoder(bytes)
                } else {
                    decodeLegacyWithExif(bytes)
                }
            }.getOrNull() ?: return@withContext ImageDecodeResult.Unreadable

            var bitmap: Bitmap = rawBitmap
            try {
                bitmap = runCatching { ensureArgb8888(rawBitmap) }.getOrNull()
                    ?: return@withContext ImageDecodeResult.Unreadable
                val results = runCatching { decoder.decodeBitmap(bitmap) }.getOrElse { emptyList() }
                if (results.isEmpty()) {
                    ImageDecodeResult.NoQrFound
                } else {
                    val largest = results.maxBy { it.area }
                    ImageDecodeResult.Success(
                        text = largest.text,
                        totalDetectedCount = results.size,
                    )
                }
            } finally {
                if (!rawBitmap.isRecycled) {
                    rawBitmap.recycle()
                }
                if (bitmap !== rawBitmap && !bitmap.isRecycled) {
                    bitmap.recycle()
                }
            }
        }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
    private fun decodeWithImageDecoder(bytes: ByteArray): Bitmap? {
        val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        return ImageDecoder.decodeBitmap(source) { imageDecoder, info, _ ->
            // Software sRGB bitmap avoids HARDWARE / RGBA_F16 / RGBA_1010102 UltraHDR incompatibilities in JNI
            imageDecoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            imageDecoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val srcW = info.size.width
            val srcH = info.size.height
            if (srcW > 0 && srcH > 0) {
                val scale = computeTargetScale(srcW, srcH)
                if (scale < 1f) {
                    val targetW = max(1, (srcW * scale).toInt())
                    val targetH = max(1, (srcH * scale).toInt())
                    imageDecoder.setTargetSize(targetW, targetH)
                }
            }
        }
    }

    private fun decodeLegacyWithExif(bytes: ByteArray): Bitmap? {

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return null

        val sampleSize = computeInSampleSize(srcW, srcH)
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions) ?: return null

        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        return applyExifTransform(decoded, orientation)
    }

    private fun ensureArgb8888(source: Bitmap): Bitmap {
        if (source.config == Bitmap.Config.ARGB_8888) return source
        val converted = source.copy(Bitmap.Config.ARGB_8888, false)
            ?: Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).also { target ->
                Canvas(target).drawBitmap(source, 0f, 0f, null)
            }
        if (converted !== source && !source.isRecycled) {
            source.recycle()
        }
        return converted
    }

    private fun readBoundedBytes(contentResolver: ContentResolver, uri: Uri): ByteArray? {
        contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_IMAGE_BYTES) return null
                out.write(buffer, 0, read)
            }
            return if (total > 0) out.toByteArray() else null
        }
        return null
    }

    private fun applyExifTransform(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return bitmap
        }
        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (transformed !== bitmap && !bitmap.isRecycled) {
            bitmap.recycle()
        }
        return transformed
    }

    companion object {
        private const val MAX_IMAGE_BYTES = 25 * 1024 * 1024 // 25 MiB cap
        private const val MAX_DIMENSION = 2560
        private const val MAX_PIXELS = 6_000_000L

        internal fun computeTargetScale(width: Int, height: Int): Float {
            var scale = 1f
            val longest = max(width, height)
            if (longest > MAX_DIMENSION) {
                scale = minOf(scale, MAX_DIMENSION.toFloat() / longest.toFloat())
            }
            val pixels = width.toLong() * height.toLong()
            if (pixels > MAX_PIXELS) {
                scale = minOf(scale, sqrt(MAX_PIXELS.toDouble() / pixels.toDouble()).toFloat())
            }
            return scale
        }

        internal fun computeInSampleSize(width: Int, height: Int): Int {
            var sample = 1
            while ((width / sample) > MAX_DIMENSION ||
                (height / sample) > MAX_DIMENSION ||
                (width.toLong() / sample) * (height.toLong() / sample) > MAX_PIXELS
            ) {
                sample *= 2
            }
            return sample
        }
    }
}
