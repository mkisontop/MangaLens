package app.mangalens.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import java.time.Duration
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The button actually draws its states: an indigo cat button when live and a sleeping cat when paused. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FloatingButtonDrawTest {

    private fun render(setup: FloatingButtonView.() -> Unit): Bitmap {
        val v = FloatingButtonView(RuntimeEnvironment.getApplication())
        v.setup()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        val size = (52 * v.resources.displayMetrics.density).toInt()
        v.measure(
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY),
        )
        v.layout(0, 0, size, size)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        return bmp
    }

    private fun Bitmap.countColor(color: Int): Int {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return pixels.count { it == color }
    }

    @Test
    fun `live shows the cream cat on indigo`() {
        val live = render { }
        assertTrue(live.countColor(FloatingButtonView.LIVE_FILL) > live.width * live.height / 10)
        assertTrue(live.countColor(FloatingButtonView.LIVE_GLYPH) > live.width * live.height / 10)
    }

    @Test
    fun `paused shows the sleeping cat and hides the manual bolt`() {
        val paused = render { setPaused(true) }
        assertTrue(paused.countColor(FloatingButtonView.PAUSED_FILL) > paused.width * paused.height / 10)
        assertTrue(paused.countColor(FloatingButtonView.PAUSED_GLYPH) > paused.width * paused.height / 10)
        assertTrue(paused.sameAs(render { setManual(true); setPaused(true) }))
        assertTrue(!render { }.sameAs(render { setManual(true) }))
    }

    @Test
    fun `the capture check has a visible stationary ring`() {
        val idle = render {}
        val checking = render { setBusy(true, sweep = false) }
        val later = render { setBusy(true, sweep = false) }
        assertTrue("the busy arc is already visible", !checking.sameAs(idle))
        assertTrue("waiting does not cause new animation frames", checking.sameAs(later))
    }

    @Test
    fun `busy draws its ring without trouble in either state`() {
        for (paused in listOf(false, true)) {
            val bmp = render {
                setPaused(paused)
                setBusy(true)
            }
            assertTrue("coral activity arc", bmp.countColor(0xFFFF7659.toInt()) > 50)
        }
    }
}
