package app.mangalens.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Compact, independent auto-scroll controls. The visible faces sit inside larger touch targets. */
internal class ScrollButtonView(context: Context, glyph: Glyph) : View(context) {

    enum class Glyph { SCROLL, PAUSE, SLOWER, FASTER }

    var glyph: Glyph = glyph
        set(v) {
            if (field == v) return
            field = v
            describe()
            invalidate()
        }

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SHADOW }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = INK
    }
    private val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.6f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = INK
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK }
    private val path = Path()

    init {
        describe()
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    private fun describe() {
        contentDescription = when (glyph) {
            Glyph.SCROLL -> "Start auto-scroll"
            Glyph.PAUSE -> "Stop auto-scroll"
            Glyph.SLOWER -> "Scroll slower"
            Glyph.FASTER -> "Scroll faster"
        }
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val small = glyph == Glyph.SLOWER || glyph == Glyph.FASTER
        val r = minOf(cx, cy) - dp(if (small) 8f else 6f)
        val corner = r * .78f
        val running = glyph == Glyph.PAUSE
        val fg = if (running) INK else CREAM
        inkPaint.color = fg
        barPaint.color = fg
        inkPaint.strokeWidth = dp(if (small) 1.9f else 2.2f)
        rimPaint.color = if (running) INK else 0xFFD8E1FF.toInt()
        rimPaint.strokeWidth = dp(1.25f)
        fillPaint.color = if (isPressed) PRESSED else if (running) PEACH else INK
        canvas.drawRoundRect(cx-r, cy-r + dp(1.5f), cx+r, cy+r + dp(1.5f), corner, corner, shadowPaint)
        canvas.drawRoundRect(cx-r, cy-r, cx+r, cy+r, corner, corner, fillPaint)
        canvas.drawRoundRect(cx-r, cy-r, cx+r, cy+r, corner, corner, rimPaint)
        val u = r * .39f
        when (glyph) {
            Glyph.SCROLL -> {
                // Two chevrons pointing down: the page moving on.
                path.reset()
                path.moveTo(cx - u, cy - u * 0.85f)
                path.lineTo(cx, cy - u * 0.15f)
                path.lineTo(cx + u, cy - u * 0.85f)
                path.moveTo(cx - u, cy + u * 0.05f)
                path.lineTo(cx, cy + u * 0.75f)
                path.lineTo(cx + u, cy + u * 0.05f)
                canvas.drawPath(path, inkPaint)
            }
            Glyph.PAUSE -> {
                val w = u * 0.42f
                canvas.drawRoundRect(cx - u * 0.75f, cy - u, cx - u * 0.75f + w, cy + u, w / 3, w / 3, barPaint)
                canvas.drawRoundRect(cx + u * 0.75f - w, cy - u, cx + u * 0.75f, cy + u, w / 3, w / 3, barPaint)
            }
            Glyph.SLOWER -> canvas.drawLine(cx - u, cy, cx + u, cy, inkPaint)
            Glyph.FASTER -> {
                canvas.drawLine(cx - u, cy, cx + u, cy, inkPaint)
                canvas.drawLine(cx, cy - u, cx, cy + u, inkPaint)
            }
        }
    }

    companion object {
        private const val PEACH = 0xFFFFAB89.toInt()
        private const val PRESSED = 0xFF697AC4.toInt()
        private const val CREAM = 0xFFF4F6FF.toInt()
        private const val INK = 0xF51A2446.toInt()
        private const val SHADOW = 0x58101939
    }
}
