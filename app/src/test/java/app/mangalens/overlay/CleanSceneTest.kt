package app.mangalens.overlay

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import app.mangalens.ocr.Balloon
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native canvas checks with independent art, source lettering and expected ink regions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CleanSceneTest {
    private val width = 800
    private val height = 1080
    private val paper = Color.rgb(255, 253, 245)
    private val dark = Color.rgb(19, 32, 48)

    private fun view() = BubbleOverlayView(RuntimeEnvironment.getApplication()).also {
        it.layout(0, 0, width, height)
    }

    private fun bitmap() = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
    private fun Bitmap.save(name: String) {
        val dir = File("build/render-preview").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun bubble(box: Rect, original: String, english: String, inverted: Boolean = false): RenderBubble {
        val w = box.width() / 3
        val h = box.height() / 3
        val mask = BooleanArray(w * h) { i ->
            val x = (i % w + .5f) * 2f / w - 1f
            val y = (i / w + .5f) * 2f / h - 1f
            x * x + y * y < .92f
        }
        return RenderBubble(
            box, english, original, if (inverted) dark else paper, if (inverted) paper else dark,
            false, balloon = Balloon(box, w, h, mask, inverted),
        )
    }

    /** A lighthouse above a storm, followed by a close-up of the receiver. */
    private fun scene(lines: List<RenderBubble>): Bitmap = bitmap().apply {
        val c = Canvas(this)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun ink(rgb: Int) = p.apply { color = rgb or Color.BLACK }
        fun poly(rgb: Int, vararg xy: Float) {
            val path = Path().apply {
                moveTo(xy[0], xy[1])
                for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
                close()
            }
            c.drawPath(path, ink(rgb))
        }
        fun stroke(rgb: Int, thickness: Float) = ink(rgb).apply { strokeWidth = thickness }
        fun oval(box: Rect, color: Int) {
            c.drawOval(RectF(box), ink(color))
            p.style = Paint.Style.STROKE
            c.drawOval(RectF(box), stroke(if (color == dark) paper else dark, 4f))
            p.style = Paint.Style.FILL
        }

        c.drawColor(paper)
        c.save()
        c.clipRect(22, 22, 778, 598)
        p.shader = LinearGradient(0f, 20f, 0f, 510f, dark, 0xff569ba5.toInt(), Shader.TileMode.CLAMP)
        c.drawPaint(p)
        p.shader = null
        val r = Random(23)
        repeat(155) {
            c.drawCircle(r.nextInt(20, 780).toFloat(), r.nextInt(20, 405).toFloat(), r.nextFloat() + .6f, ink(0xbde9df))
        }
        c.drawCircle(119f, 122f, 48f, ink(0xffdf96))
        c.drawCircle(137f, 105f, 43f, ink(0x203749))
        poly(0xb4d5ba, 251f, 245f, 778f, 149f, 778f, 316f)
        poly(0x274457, 22f, 377f, 63f, 363f, 143f, 392f, 608f, 386f, 687f, 342f, 778f, 316f, 778f, 525f, 22f, 525f)
        c.drawRect(22f, 409f, 778f, 600f, ink(0x163248))
        repeat(125) {
            val x = r.nextInt(20, 780).toFloat()
            val y = r.nextInt(410, 595).toFloat()
            c.drawLine(x, y, x + r.nextInt(5, 68), y - 2f, stroke(if (it % 4 == 0) 0x7cc6bd else 0x316475, 2f))
        }
        poly(dark, 22f, 490f, 94f, 475f, 143f, 418f, 294f, 404f, 359f, 457f, 375f, 491f, 500f, 541f, 517f, 566f, 620f, 598f, 22f, 598f)
        poly(dark, 168f, 435f, 196f, 272f, 266f, 272f, 294f, 435f)
        poly(0xffebce, 175f, 429f, 201f, 275f, 261f, 275f, 286f, 429f)
        poly(0x9cadb8, 177f, 429f, 201f, 275f, 224f, 275f, 212f, 429f)
        poly(0xc25447, 186f, 364f, 193f, 321f, 268f, 321f, 275f, 364f)
        c.drawRect(178f, 267f, 283f, 279f, ink(dark))
        c.drawRect(195f, 222f, 266f, 268f, ink(dark))
        c.drawRect(201f, 226f, 260f, 262f, ink(0xffd671))
        c.drawCircle(231f, 244f, 16f, ink(paper))
        for (x in listOf(215f, 247f)) c.drawLine(x, 222f, x, 266f, stroke(dark, 3f))
        c.drawLine(231f, 138f, 231f, 214f, stroke(dark, 4f))
        poly(0xce5942, 231f, 139f, 275f, 151f, 231f, 164f)
        poly(dark, 177f, 224f, 231f, 184f, 284f, 224f)
        for (y in listOf(291f, 335f, 379f)) c.drawRect(227f, y, 237f, y + 17f, ink(dark))
        c.restore()

        c.drawRect(22f, 618f, 778f, 1058f, ink(0x28485b))
        c.drawRoundRect(63f, 664f, 738f, 1019f, 20f, 20f, ink(dark))
        c.drawRoundRect(72f, 673f, 729f, 1010f, 16f, 16f, ink(0x416578))
        c.drawRect(104f, 708f, 700f, 839f, ink(dark))
        for (x in 110..695 step 18) c.drawLine(x.toFloat(), 725f, x.toFloat(), 742f, stroke(0x81b3ac, 2f))
        for (i in 0..29) {
            val x = 119f + i * 19f
            val h = if (i % 7 == 0) 32f else r.nextInt(2, 18).toFloat()
            c.drawLine(x, 784f - h, x, 784f + h, stroke(0x86efd6, 6f))
        }
        for (x in listOf(187f, 334f, 481f, 628f)) {
            c.drawCircle(x, 927f, 60f, ink(dark))
            c.drawCircle(x, 927f, 48f, ink(0x8db3b5))
            c.drawCircle(x, 927f, 39f, ink(0x354558))
            c.drawLine(x, 927f, x + 23f, 901f, stroke(0xffc763, 6f))
        }
        poly(dark, 522f, 236f, 578f, 274f, 365f, 334f)
        poly(paper, 524f, 239f, 571f, 272f, 391f, 323f)
        lines.forEach { oval(it.box, it.bgColor) }
    }

    private fun lettering(blank: Bitmap, lines: List<RenderBubble>): Bitmap = blank.copy(Bitmap.Config.ARGB_8888, true).apply {
        val c = Canvas(this)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = 34f
            textAlign = Paint.Align.CENTER
        }
        assertTrue("Japanese glyphs are available", p.hasGlyph("光"))
        lines.forEach { line ->
            p.color = line.textColor
            line.original.lines().forEachIndexed { i, text ->
                c.drawText(text, line.box.exactCenterX(), line.box.exactCenterY() - 10f + i * 44, p)
            }
        }
    }

    @Test
    fun `first and full paints erase real source glyphs without moving the first answer or touching the art`() {
        val lines = listOf(
            bubble(Rect(438, 71, 746, 289), "あの光が\n見える？", "Can you see that light?"),
            bubble(Rect(48, 651, 359, 859), "見えない。\n霧が濃い。", "Not yet. The fog's too thick.", true),
            bubble(Rect(437, 821, 748, 1028), "待って、\n信号だ！", "Wait! A signal!"),
        )
        val blank = scene(lines)
        val source = lettering(blank, lines)
        source.save("before")
        val v = view()
        fun render(base: Bitmap) = base.copy(Bitmap.Config.ARGB_8888, true).apply { v.draw(Canvas(this)) }
        val original = source.pixels()
        val background = blank.pixels()
        v.setBubbles(lines.take(1))
        val first = render(source).also { it.save("first") }.pixels()
        v.setBubbles(lines)
        val full = render(source).also { it.save("full") }
        // A leaked source glyph, including a faint antialiased edge, would
        // change at least one pixel compared with painting on empty balloons.
        assertTrue("visible source lettering", render(blank).sameAs(full))
        val final = full.pixels()
        val sourceInk = IntArray(lines.size)
        val newInk = IntArray(lines.size)
        var moved = 0
        var spill = 0
        for (i in final.indices) {
            val x = i % width + 0.5f
            val y = i / width + 0.5f
            val region = lines.indexOfFirst { line ->
                val box = line.box
                val dx = 2 * (x - box.exactCenterX()) / box.width()
                val dy = 2 * (y - box.exactCenterY()) / box.height()
                dx * dx + dy * dy < .95f
            }
            if (first[i] != (if (region == 0) final[i] else original[i])) moved++
            if (region < 0) {
                if (original[i] != final[i]) spill++
            } else {
                if (original[i] != background[i]) sourceInk[region]++
                val light = Color.green(final[i]) > 120
                if (light == lines[region].balloon!!.inverted) newInk[region]++
            }
        }
        assertEquals("first answer shifted or painted a later region", 0, moved)
        assertEquals("changed art or outline pixels", 0, spill)
        for (i in lines.indices) {
            assertTrue("missing source glyphs in region $i", sourceInk[i] > 600)
            assertTrue("missing English ink in region $i", newInk[i] > 500)
        }
    }

    @Test
    fun `a long token in a small edge balloon stays inside and wraps`() {
        val box = Rect(6, 80, 146, 269)
        val line = bubble(box, "合図", "1234567890123456789012345678901234567890")
        val v = view()
        v.setBubbles(listOf(line))
        val frame = bitmap().apply { eraseColor(paper) }
        v.draw(Canvas(frame))
        val image = frame.pixels()
        var escaped = 0
        var bands = 0
        var last = false
        for (y in 0 until height) {
            var ink = false
            for (x in 0 until width) {
                if (Color.green(image[y * width + x]) >= 155) continue
                ink = true
                if (!box.contains(x, y)) escaped++
            }
            if (ink && !last) bands++
            last = ink
        }
        assertEquals("ink outside the balloon", 0, escaped)
        assertTrue("expected a complete multi-line inscription, found $bands bands", bands >= 2)
    }

    @Test
    fun `fixed balloons reserve their art even when a nearby caption arrives first`() {
        val line = bubble(Rect(346, 335, 684, 583), "合図", "Are you there?")
        val caption = RenderBubble(Rect(308, 350, 342, 570), "EMERGENCY CHANNEL 08", "無線", paper, dark, true)
        val v = view()
        fun render(vararg content: RenderBubble): Bitmap {
            v.setBubbles(content.toList())
            return bitmap().apply {
                eraseColor(paper)
                v.draw(Canvas(this))
            }
        }
        val first = render(caption, line)
        assertTrue("the balloon covered an earlier caption", render(line, caption).sameAs(first))
    }

    @Test
    fun `three adjacent vertical captions keep all their translated ink`() {
        val cards = List(3) { i ->
            val x = 278 + 42 * i
            RenderBubble(Rect(x, 670, x + 34, 1020), "NO SIGNAL RECEIVED", "無線信号なし", paper, dark, true)
        }
        checkInk(cards)
    }

    @Test
    fun `three captions at the bottom find open rows above the first`() {
        val cards = List(3) { i ->
            val x = 278 + 22 * i
            RenderBubble(Rect(x, 950, x + 20, 1070), "KEEP OUT", "危険", paper, dark, true)
        }
        checkInk(cards)
    }

    private fun checkInk(cards: List<RenderBubble>) {
        fun lettering(cards: List<RenderBubble>): Int {
            val v = view()
            v.setBubbles(cards)
            val frame = bitmap().apply { eraseColor(paper) }
            v.draw(Canvas(frame))
            return frame.pixels().count { Color.green(it) < 110 }
        }
        val expected = cards.sumOf { lettering(listOf(it)) }
        val actual = lettering(cards)
        assertTrue("no visible glyphs", expected > 150)
        assertEquals("some caption ink was covered", expected, actual)
    }
}
