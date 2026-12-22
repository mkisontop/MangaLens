package app.mangalens.pipeline

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import app.mangalens.ocr.Balloon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BalloonFillTest {
    @Test
    fun oneVisibleColumnKeepsTheOriginalPaperColour() {
        for (inverted in listOf(false, true)) {
            val ink = if (inverted) 50 else 170
            val color = Color.rgb(ink, ink, ink)
            val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
            for (box in listOf(Rect(-15, 0, 1, 16), Rect(0, 15, 16, 31), Rect(-18, 0, -2, 16))) {
                val paper = BalloonFill.prepare(bitmap, Balloon(box, 12, 12, BooleanArray(144) { true }, inverted))
                assertEquals(color, paper.color)
                assertNull(paper.fill)
            }
            bitmap.recycle()
        }
    }

    @Test
    fun opposingColoursReachTheCentreOfALetteringHoleOnTheSameStep() {
        val n = 21
        val pixels = IntArray(n * n) { i ->
            when (i % n) {
                in 0..7 -> Color.rgb(160, 180, 200)
                in 13..20 -> Color.rgb(200, 180, 160)
                else -> Color.BLACK
            }
        }
        val bitmap = Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
        val balloon = Balloon(Rect(0, 0, n, n), n, n, BooleanArray(n * n) { true }, false)
        val paper = BalloonFill.prepare(bitmap, balloon)
        assertEquals(Color.rgb(180, 180, 180), paper.color)
        val fill = checkNotNull(paper.fill)
        for (y in 0 until n) {
            assertEquals(Color.rgb(160, 180, 200), fill.getPixel(9, y))
            assertEquals(paper.color, fill.getPixel(10, y))
            assertEquals(Color.rgb(200, 180, 160), fill.getPixel(11, y))
        }
    }

    @Test
    fun clippedInvertedPaperMatchesTheOriginalGridAcrossPixelBands() {
        val w = 720
        val h = 900
        val pixels = IntArray(w * h) { i ->
            val shade = (i / w + i % w) % 9
            if (i % 7 == 0) Color.WHITE else Color.rgb(45 + shade, 27 + shade, 11 + shade)
        }
        val bitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        val box = Rect(-32, -40, 750, 961)
        val mw = 199
        val mh = 227
        val mask = BooleanArray(mw * mh) { it % 9 != 0 }
        val paper = BalloonFill.prepare(bitmap, Balloon(box, mw, mh, mask, inverted = true))
        val grid = mutableListOf<Int>()
        for (cy in 0 until mh step (mh / 48)) for (cx in 0 until mw step (mw / 48)) {
            if (!mask[cy * mw + cx]) continue
            val x = (box.left + (2 * cx + 1) * box.width() / (2 * mw)).coerceIn(0, w - 1)
            val y = (box.top + (2 * cy + 1) * box.height() / (2 * mh)).coerceIn(0, h - 1)
            val p = bitmap.getPixel(x, y)
            if (p != Color.WHITE) grid.add(p)
        }
        val expected = Color.rgb(
            grid.sumOf { Color.red(it) } / grid.size,
            grid.sumOf { Color.green(it) } / grid.size,
            grid.sumOf { Color.blue(it) } / grid.size,
        )
        assertEquals(expected, paper.color)
        assertNull(paper.fill)
    }
}
