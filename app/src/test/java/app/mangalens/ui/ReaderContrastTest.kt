package app.mangalens.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.mangalens.overlay.FloatingButtonView
import app.mangalens.overlay.OverlayStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every colour pair the design puts text or a boundary on, held to WCAG in
 * both palettes: 4.5 for text, 3.0 for shapes. The overlay's colours are
 * checked against both a white and a black page, since it floats over
 * whatever the reader has open.
 */
class ReaderContrastTest {

    private fun argb(c: Color) = c.toArgb()

    /** [top] (with alpha) laid over opaque [bottom]. */
    private fun over(top: Int, bottom: Int): Int {
        val a = (top ushr 24) / 255.0
        fun ch(shift: Int): Int {
            val t = (top shr shift) and 0xFF
            val b = (bottom shr shift) and 0xFF
            return (t * a + b * (1 - a) + 0.5).toInt()
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun check(name: String, fg: Int, bg: Int, min: Double) {
        val r = contrastRatio(fg, bg)
        assertTrue("$name is %.2f:1, needs %.1f:1".format(r, min), r >= min)
    }

    private fun textPairs(p: ReaderPalette) = listOf(
        "ink/paper" to (p.ink to p.paper),
        "ink/surface" to (p.ink to p.surface),
        "inkSoft/paper" to (p.inkSoft to p.paper),
        "inkSoft/surface" to (p.inkSoft to p.surface),
        "inkSoft/surfaceHi" to (p.inkSoft to p.surfaceHi),
        "onAccent/accent" to (p.onAccent to p.accent),
        "onPeach/peach" to (p.onPeach to p.peach),
        "danger/paper" to (p.danger to p.paper),
        "danger/surface" to (p.danger to p.surface),
        "danger/indigoWash" to (p.danger to p.indigoWash),
        "ink/indigoWash" to (p.ink to p.indigoWash),
        "sunset/sunsetWash" to (p.sunset to p.sunsetWash),
        "sea/seaWash" to (p.sea to p.seaWash),
        "indigo/indigoWash" to (p.indigo to p.indigoWash),
        "accent/surface" to (p.accent to p.surface),
        "error/sunsetWash" to (p.danger to p.sunsetWash),
    )

    private fun shapePairs(p: ReaderPalette) = listOf(
        "stroke/paper" to (p.stroke to p.paper),
        "stroke/surface" to (p.stroke to p.surface),
        "indigo/indigoWash" to (p.indigo to p.indigoWash),
        "indigo/paper" to (p.indigo to p.paper),
    )

    @Test
    fun `text pairs reach 4·5 to 1 in both themes`() {
        for ((theme, p) in listOf("light" to LightPalette, "dark" to DarkPalette)) {
            for ((name, pair) in textPairs(p)) check("$theme $name", argb(pair.first), argb(pair.second), 4.5)
        }
    }

    @Test
    fun `control borders and selected states reach 3 to 1 in both themes`() {
        for ((theme, p) in listOf("light" to LightPalette, "dark" to DarkPalette)) {
            for ((name, pair) in shapePairs(p)) check("$theme $name", argb(pair.first), argb(pair.second), 3.0)
        }
    }

    @Test
    fun `the floating menu has a high contrast primary action`() {
        check("primary action", OverlayStyle.MENU_PAPER, OverlayStyle.MENU_PRIMARY, 4.5)
    }

    @Test
    fun `the status pill reads over white pages and black ones`() {
        for (page in listOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt())) {
            val bg = over(OverlayStyle.PILL_BG, page)
            check("pill text", OverlayStyle.PILL_TEXT, bg, 4.5)
            check("pill alert", OverlayStyle.PILL_ALERT, bg, 4.5)
        }
    }

    @Test
    fun `menu items and the stop item read on the menu's paper`() {
        check("menu ink", OverlayStyle.MENU_INK, OverlayStyle.MENU_PAPER, 4.5)
        check("menu stop", OverlayStyle.MENU_STOP, OverlayStyle.MENU_PAPER, 4.5)
        check("menu ink pressed", OverlayStyle.MENU_INK, OverlayStyle.MENU_PRESSED, 4.5)
    }

    @Test
    fun `the button's glyph and disc read in both states over any page`() {
        for (page in listOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt())) {
            val live = over(FloatingButtonView.LIVE_FILL, page)
            val paused = over(FloatingButtonView.PAUSED_FILL, page)
            check("live glyph", FloatingButtonView.LIVE_GLYPH, live, 4.5)
            check("paused glyph", FloatingButtonView.PAUSED_GLYPH, paused, 4.5)
        }
        check("live rim on white", FloatingButtonView.LIVE_STROKE, 0xFFFFFFFF.toInt(), 3.0)
        check("live disc on black", over(FloatingButtonView.LIVE_FILL, 0xFF000000.toInt()), 0xFF000000.toInt(), 3.0)
        check("paused disc on white", over(FloatingButtonView.PAUSED_FILL, 0xFFFFFFFF.toInt()), 0xFFFFFFFF.toInt(), 3.0)
        check("paused rim on black", FloatingButtonView.PAUSED_STROKE, 0xFF000000.toInt(), 3.0)
    }

    @Test
    fun `the contrast formula matches WCAG's anchors`() {
        assertEquals(21.0, contrastRatio(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01)
        assertEquals(1.0, contrastRatio(0xFF777777.toInt(), 0xFF777777.toInt()), 0.0001)
        assertEquals(4.54, contrastRatio(0xFF767676.toInt(), 0xFFFFFFFF.toInt()), 0.01)
    }
}
