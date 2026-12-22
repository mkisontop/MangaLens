package app.mangalens.pipeline

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OcrCropsTest {
    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }

    @Test
    fun `offset crops preserve every scaled pixel in both polarities`() {
        val rng = Random(774)
        val frame = Bitmap.createBitmap(401, 469, Bitmap.Config.ARGB_8888)
        val colors = IntArray(frame.width * frame.height) {
            if (it % 5 == 0) rng.nextInt() else rng.nextInt() or Color.BLACK
        }
        frame.setPixels(colors, 0, frame.width, 0, 0, frame.width, frame.height)
        val original = frame.pixels()
        for (crop in listOf(Rect(31, 50, 77, 117), Rect(0, 143, 157, 326), Rect(130, 240, 401, 469))) {
            val scale = (320f / minOf(crop.width(), crop.height())).coerceIn(1.5f, 3f)
            val width = (crop.width() * scale).toInt()
            val height = (crop.height() * scale).toInt()
            // The previous two-stage scaler plus its full RGB-array inversion.
            val src = Bitmap.createBitmap(frame, crop.left, crop.top, crop.width(), crop.height())
            val scaled = Bitmap.createScaledBitmap(src, width, height, true)
            val px = scaled.pixels()
            val inverse = Bitmap.createBitmap(
                IntArray(px.size) { px[it] xor 0x00FFFFFF }, width, height, Bitmap.Config.ARGB_8888,
            )
            for (inverted in listOf(false, true)) {
                val actual = OcrCrops.scaled(frame, crop, width, height, inverted)
                assertEquals(width, actual.width)
                assertEquals(height, actual.height)
                assertArrayEquals("crop=$crop inverted=$inverted", if (inverted) inverse.pixels() else px, actual.pixels())
                actual.recycle()
            }
            src.recycle()
            scaled.recycle()
            inverse.recycle()
        }
        assertArrayEquals(original, frame.pixels())
    }

    @Test
    fun `native inversion matches straight RGB inversion for every channel and alpha`() {
        val colors = IntArray(256 * 256) { i -> Color.argb(i / 256, i % 256, 255 - i % 256, i % 256) }
        val frame = Bitmap.createBitmap(colors, 256, 256, Bitmap.Config.ARGB_8888)
        val px = frame.pixels()
        val expected = Bitmap.createBitmap(
            IntArray(px.size) { px[it] xor 0x00FFFFFF }, 256, 256, Bitmap.Config.ARGB_8888,
        )
        val actual = OcrCrops.scaled(frame, Rect(0, 0, 256, 256), 256, 256, inverted = true)
        assertArrayEquals(expected.pixels(), actual.pixels())
    }

    @Test
    fun `a full-frame crop never recycles or changes its source`() {
        val frame = Bitmap.createBitmap(IntArray(40 * 30) { Color.BLUE }, 40, 30, Bitmap.Config.ARGB_8888)
        for (scale in listOf(1, 2)) {
            val crop = OcrCrops.scaled(frame, Rect(0, 0, 40, 30), 40 * scale, 30 * scale, inverted = true)
            assertNotSame(frame, crop)
            assertEquals(Color.YELLOW, crop.getPixel(0, 0))
            crop.recycle()
            assertFalse(frame.isRecycled)
            assertEquals(Color.BLUE, frame.getPixel(0, 0))
        }
    }
}
