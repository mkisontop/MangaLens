package app.mangalens.capture

import android.graphics.Color
import android.graphics.Rect
import app.mangalens.overlay.RenderBubble
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PassDrawsTest {
    private val old = RenderBubble(Rect(110, 150, 610, 350), "Here!", "여기", Color.WHITE, Color.BLACK, false)
    private val preview = old.shiftedBy(500)
    private val ai = preview.copy(translated = "Over here!")
    private val times = PassDraws()

    @Test
    fun carriedTextCannotWinThePreviewOrProviderTiming() {
        times.stage(listOf(old), emptyList(), containsFresh = false)
        times.drawn(listOf(old), 135)
        assertEquals(135L, times.firstMs)
        assertEquals("", times.details())

        times.stage(listOf(old), listOf(preview), containsFresh = false)
        times.drawn(listOf(old), 202) // preview fully clipped
        assertTrue(times.pending)
        times.drawn(listOf(old, preview), 240)
        val recalled = old.shiftedBy(2)
        times.stage(listOf(recalled, ai), emptyList(), containsFresh = true)
        times.drawn(listOf(recalled), 1000)
        assertEquals("preview 240ms · AI unmeasured · ", times.details())
        times.drawn(listOf(recalled, ai), 1300)
        times.drawn(listOf(recalled, ai), 1400)
        assertFalse(times.pending)
        assertEquals(135L, times.firstMs)
        assertEquals("preview 240ms · AI 1300ms · ", times.details())
    }

    @Test
    fun aPreviewSupersededBeforeDrawDoesNotCount() {
        times.stage(emptyList(), listOf(preview), containsFresh = false)
        assertNull(times.firstMs)
        val identicalWords = preview.copy()
        times.stage(listOf(identicalWords), emptyList(), containsFresh = true)
        times.drawn(listOf(identicalWords), 405)
        assertEquals(405L, times.firstMs)
        assertEquals("AI 405ms · ", times.details())
    }

    @Test
    fun aSingleFrameCanShowSeveralSources() {
        times.stage(listOf(old), listOf(preview), containsFresh = true)
        times.drawn(listOf(preview, old), 480)
        assertEquals("preview 480ms · AI 480ms · ", times.details())
        assertFalse(times.pending)
    }

    @Test
    fun anEarlyGeminiLineWinsOverTheDraftOnlyWhenItDraws() {
        val carried = listOf(old)
        times.stage(carried, emptyList(), containsFresh = false)
        val early = CardCarry.withPreviews(carried, listOf(old.copy(translated = "Stale"), ai))
        val visible = CardCarry.withPreviews(early, listOf(preview))
        assertEquals(listOf(old, ai), visible)
        assertEquals(listOf(old), carried)

        times.stage(early, emptyList(), containsFresh = true)
        times.drawn(carried, 180)
        assertTrue(times.pending)
        times.drawn(visible, 410)
        val final = ai.copy(translated = "Here I am!")
        times.stage(listOf(old, final), emptyList(), containsFresh = true)
        times.drawn(listOf(final), 1650)
        assertEquals("AI 410ms · ", times.details())
    }
}
