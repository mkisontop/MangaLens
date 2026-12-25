package app.mangalens.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AnimationUtils
import app.mangalens.R

/**
 * A draggable cat with a scarf, a sleeping face for pause, and a bolt for
 * manual mode. Only an active translation requests animation frames. The
 * static capture check uses the same ring without a running animator.
 */
class FloatingButtonView(context: Context) : View(context) {

    private var paused = false
    private var busy = false
    private var sweep = false
    private var manual = false

    /** 1 = live colors, 0 = paused; the one value every paint derives from. */
    private var liveness = 1f
    private var pulseScale = 1f

    private var stateAnim: ValueAnimator? = null
    private var pulseAnim: ValueAnimator? = null

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SHADOW }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
    }
    private val awake = requireNotNull(context.getDrawable(R.drawable.ic_fuki)).mutate()
    private val asleep = requireNotNull(context.getDrawable(R.drawable.ic_fuki_asleep)).mutate()
    private val badge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bolt = Path()
    private val keyline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE5EBFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(1.25f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val r = (minOf(w, h) * .38f).toInt()
        awake.setBounds(w/2 - r, h/2 - r, w/2 + r, h/2 + r)
        asleep.bounds = awake.bounds
        val x = w * .78f
        val y = h * .76f
        val u = dp(1f)
        bolt.reset()
        bolt.moveTo(x + u, y - 5*u)
        bolt.lineTo(x - 3.5f*u, y + .5f*u)
        bolt.lineTo(x - .5f*u, y + .5f*u)
        bolt.lineTo(x - u, y + 5*u)
        bolt.lineTo(x + 3.5f*u, y - .5f*u)
        bolt.lineTo(x + .5f*u, y - .5f*u)
        bolt.close()
    }

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(4.5f)
        strokeCap = Paint.Cap.ROUND
        color = RING_HALO
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
        strokeCap = Paint.Cap.ROUND
        color = RING
    }

    init {
        updateDescription()
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    private fun updateDescription() {
        contentDescription = when {
            paused -> "Translation paused: tap to resume"
            manual -> "Tap to translate this page"
            else -> "Translation on: tap to pause"
        }
    }

    /**
     * Cross-fades to the [paused] look. Restarting from the current mix, not
     * from an endpoint, keeps a quick double-tap from flashing back to a color
     * the fade had already left behind.
     */
    fun setPaused(paused: Boolean) {
        if (this.paused == paused) return
        this.paused = paused
        updateDescription()
        stateAnim?.cancel()
        stateAnim = ValueAnimator.ofFloat(liveness, if (paused) 0f else 1f).apply {
            duration = 260L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { a ->
                liveness = a.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    /**
     * In tap-to-translate mode a tap translates the page rather than
     * pausing, so the button says so to screen readers too.
     */
    fun setManual(manual: Boolean) {
        if (this.manual == manual) return
        this.manual = manual
        updateDescription()
        invalidate()
    }

    /** Keep the arc still while capture is waiting for a checked frame. */
    fun setBusy(busy: Boolean, sweep: Boolean = busy) {
        if (this.busy == busy && this.sweep == sweep) return
        this.busy = busy
        this.sweep = sweep
        invalidate()
    }

    /** The press acknowledgment: a dip and a small overshoot back to rest. */
    fun playTapPulse() {
        pulseAnim?.cancel()
        pulseAnim = ValueAnimator.ofFloat(1f, 0.88f, 1.06f, 1f).apply {
            duration = 280L
            addUpdateListener { a ->
                pulseScale = a.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        // The overlay window can be torn down mid-animation; a running
        // animator would keep invalidating a view no window will ever draw.
        stateAnim?.cancel()
        pulseAnim?.cancel()
        pulseScale = 1f
        liveness = if (paused) 0f else 1f
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val ringR = minOf(cx, cy) - dp(2.5f)
        val discR = ringR - dp(3.5f)

        canvas.save()
        canvas.scale(pulseScale, pulseScale, cx, cy)
        canvas.drawCircle(cx, cy + dp(2f), discR, shadowPaint)
        fillPaint.color = blendArgb(PAUSED_FILL, LIVE_FILL, liveness)
        canvas.drawCircle(cx, cy, discR, fillPaint)
        rimPaint.color = blendArgb(PAUSED_STROKE, LIVE_STROKE, liveness)
        canvas.drawCircle(cx, cy, discR, rimPaint)
        canvas.drawCircle(cx, cy, discR - dp(1.25f), keyline)
        awake.alpha = (liveness * 255).toInt()
        asleep.alpha = 255 - awake.alpha
        if (awake.alpha > 0) awake.draw(canvas)
        if (asleep.alpha > 0) asleep.draw(canvas)
        if (manual && !paused) {
            badge.color = LIVE_STROKE
            canvas.drawCircle(width * .78f, height * .76f, dp(7.7f), badge)
            badge.color = 0xFFFFB38E.toInt()
            canvas.drawCircle(width * .78f, height * .76f, dp(6.5f), badge)
            badge.color = LIVE_STROKE
            canvas.drawPath(bolt, badge)
        }
        canvas.restore()

        // The ring stays outside the pulse transform: it reports pipeline
        // progress, and progress does not flinch when the button is pressed.
        // With animations off it holds still rather than spinning.
        if (busy) {
            val animate = sweep && ValueAnimator.areAnimatorsEnabled()
            val start = if (animate) (AnimationUtils.currentAnimationTimeMillis() % 1000L) * 0.36f else -90f
            canvas.drawArc(cx - ringR, cy - ringR, cx + ringR, cy + ringR, start, 270f, false, haloPaint)
            canvas.drawArc(cx - ringR, cy - ringR, cx + ringR, cy + ringR, start, 270f, false, ringPaint)
            if (animate) postInvalidateOnAnimation()
        }
    }

    companion object {
        internal const val LIVE_FILL = 0xFF435ABB.toInt()
        internal const val LIVE_STROKE = 0xFF15234A.toInt()
        internal const val LIVE_GLYPH = 0xFFFFFAF1.toInt()
        internal const val PAUSED_FILL = 0xFF1B2240.toInt()
        internal const val PAUSED_STROKE = 0xFFABB8FC.toInt()
        internal const val PAUSED_GLYPH = 0xFFE3E9FF.toInt()
        private const val SHADOW = 0x58101939
        private const val RING_HALO = 0xA6121E44.toInt()
        private const val RING = 0xFFFF7659.toInt()

        fun blendArgb(from: Int, to: Int, t: Float): Int {
            val f = t.coerceIn(0f, 1f)
            fun ch(shift: Int): Int {
                val a = (from ushr shift) and 0xFF
                val b = (to ushr shift) and 0xFF
                return (a + (b - a) * f + 0.5f).toInt()
            }
            return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
}
