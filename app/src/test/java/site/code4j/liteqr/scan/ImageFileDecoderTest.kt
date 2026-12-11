package site.code4j.liteqr.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageFileDecoderTest {

    @Test
    fun `keeps normal screenshots at full scale`() {
        assertEquals(1f, ImageFileDecoder.computeTargetScale(1080, 2400), 0.0001f)
        assertEquals(1, ImageFileDecoder.computeInSampleSize(1080, 2400))
    }

    @Test
    fun `downscales giant camera photos within memory budget`() {
        val scale = ImageFileDecoder.computeTargetScale(8000, 6000)
        assertTrue(scale < 0.40f)
        val scaledPixels = (8000 * scale).toLong() * (6000 * scale).toLong()
        assertTrue("Scaled pixels should stay bounded, got $scaledPixels", scaledPixels <= 6_100_000L)

        val sample = ImageFileDecoder.computeInSampleSize(8000, 6000)
        assertTrue("Expected power-of-two sample >= 4, got $sample", sample >= 4)
    }
}
