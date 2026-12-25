package app.mangalens.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import app.mangalens.R
import kotlin.math.abs

/**
 * Owns the three overlay windows: the untouchable full-screen result layer, the
 * draggable floating button with its status pill, and the long-press quick menu.
 * The result layer goes through [LetteringHost] when it is connected, so it is
 * drawn at full strength; see [placeLettering].
 * All methods must be called from the main thread.
 */
class OverlayController(private val context: Context, private val listener: Listener) {

    interface Listener {
        fun onTranslateNow()
        fun onTogglePause()
        fun onToggleMode()
        fun onPeek()
        /** Forget this series' glossary, cast and story so far, and start fresh. */
        fun onNewSeries()
        fun onOpenSettings()
        fun onStopRequested()
        fun isPaused(): Boolean
        fun isAutoMode(): Boolean

        /** Starts auto-scroll, or stops it. */
        fun onToggleAutoScroll() {}

        /** Auto-scroll [step] levels faster (or slower, below zero). */
        fun onScrollSpeed(step: Int) {}

        fun isAutoScrolling(): Boolean = false

        /** Turn the manhwa night mode — dark gaps between panels — on or off. */
        fun onToggleDarkGaps() {}

        fun isDarkGapsOn(): Boolean = false
    }

    private val wm = context.getSystemService(WindowManager::class.java)
    // A live translation should already be legible on its first frame.
    // This also avoids feeding a fade's redraws back through capture.
    val bubbleView = BubbleOverlayView(context).apply { animates = { false } }

    /**
     * The dark gaps: drawn under the lettering, in the lettering's own window. A window of their
     * own would stack on top of the lettering's and take MangaLens past the opacity Android lets
     * touches through, and the page could not be scrolled.
     */
    val shadeLayer = GapShadeLayer().also { layer ->
        layer.host = bubbleView
        bubbleView.underlay = layer
    }
    private var touchWatcher: View? = null

    private var controls: LinearLayout? = null
    private var button: FloatingButtonView? = null
    private var scrollButton: ScrollButtonView? = null
    private var slower: ScrollButtonView? = null
    private var faster: ScrollButtonView? = null
    private var scrollShown = true
    private var scrolling = false
    private var pill: TextView? = null
    private var menu: LinearLayout? = null
    private var menuLp: WindowManager.LayoutParams? = null
    private var controlsLp: WindowManager.LayoutParams? = null
    private var attached = false
    private val hidePill = Runnable { pill?.visibility = View.GONE }

    /** The window manager [bubbleView] is in, [LetteringHost]'s or [wm]; null while it is in neither. */
    private var letteringWm: WindowManager? = null

    /**
     * Whether the lettering is drawn over the controls: always from the
     * accessibility layer, which sits above every app overlay, and from ours
     * once it has been added again after them. It then keeps their
     * footprint bare (see [BubbleOverlayView.keepClear]).
     */
    private var letteringOverControls = false

    private val hostChanged: () -> Unit = { if (attached) placeLettering() }

    /**
     * Called on the main thread whenever the screen area the controls
     * occupy changes: the pill comes or goes or is re-measured, the button
     * is dragged, the menu opens, is laid out or closes. The capture loop
     * masks that area out of its comparisons and must learn of every change
     * before the frame that shows it is drawn — which is why the row's and
     * the menu's own layout passes report it, ahead of that frame's draw.
     */
    var onFootprintChanged: (() -> Unit)? = null

    /**
     * Whether the quick menu is open. Auto-scroll waits while it is: any
     * touch outside the menu closes it, the drag's own strokes included.
     */
    val menuOpen: Boolean get() = menu != null

    private fun dp(v: Float): Int = (v * context.resources.displayMetrics.density).toInt()

    fun attach() {
        if (attached) return
        placeLettering()
        buildControls()
        LetteringHost.addListener(hostChanged)
        attached = true
    }

    fun detach() {
        if (!attached) return
        LetteringHost.removeListener(hostChanged)
        dismissMenu()
        watchTouches(false) {}
        letteringWm?.let { w -> runCatching { w.removeView(bubbleView) } }
        letteringWm = null
        controls?.let { runCatching { wm.removeView(it) } }
        controls = null
        onFootprintChanged = null
        attached = false
    }

    /**
     * Puts the lettering in the best window there is, and moves it there
     * whenever [LetteringHost] comes or goes. Since Android 12 an ordinary
     * overlay that lets touches through is drawn at no more than 80%
     * opacity, which leaves a grey ghost of the original in every cleaned
     * balloon and turns black ink dark grey. An accessibility overlay is a
     * trusted window, drawn exactly as painted, so while the host is
     * connected the lettering goes there; otherwise, or if the host turns
     * the window down, it is an ordinary overlay as before.
     *
     * On a move the view leaves its window at once, so it is gone from the
     * old window before it joins the new one; the system may already have
     * taken that window down along with an unbound service. Added after the
     * controls, or from the host's layer, the lettering is drawn over them.
     */
    private fun placeLettering() {
        val host = LetteringHost.windowManager
        val current = letteringWm
        if (current != null && current === (host ?: wm)) return
        current?.let { old -> runCatching { old.removeViewImmediate(bubbleView) } }
        val strength = OverlayStrength.of(context)
        val placed = when {
            host != null && runCatching {
                host.addView(bubbleView, letteringParams(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, 1f))
            }.isSuccess -> host
            runCatching {
                wm.addView(bubbleView, letteringParams(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, strength))
            }.isSuccess -> wm
            else -> null
        }
        bubbleView.windowAlpha = if (placed != null && placed === host) 1f else strength
        letteringWm = placed
        letteringOverControls = (host != null && placed === host) || controls != null
        footprintChanged()
    }

    /**
     * The lettering's window: full screen in screen coordinates, never
     * focused or touched, drawn at [alpha]. An app overlay is asked for
     * exactly the strength Android allows one that lets touches through
     * ([OverlayStrength]) rather than left for the system to cut back, so
     * the view knows the strength it is drawn at. New each time, since
     * adding a window writes the token of the window manager it goes
     * through into its parameters.
     */
    private fun letteringParams(type: Int, alpha: Float): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.alpha = alpha
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        return lp
    }

    /**
     * The controls moved, grew, shrank, or opened or closed the menu. The
     * lettering keeps off them if it is drawn over them, and the capture
     * loop hears of it (see [onFootprintChanged]).
     */
    private fun footprintChanged() {
        bubbleView.keepClear = if (letteringOverControls) overlayExclusions() else emptyList()
        onFootprintChanged?.invoke()
    }

    /**
     * Screen regions occupied by MangaLens's own floating controls. Excluded
     * from OCR so the app never translates its own status or menu.
     */
    fun overlayExclusions(): List<android.graphics.Rect> {
        val out = ArrayList<android.graphics.Rect>(2)
        val lp = controlsLp
        val row = controls
        if (lp != null && row != null) {
            val w = if (row.width > 0) row.width else dp(260f)
            val h = if (row.height > 0) row.height else dp(52f)
            val m = dp(6f)
            out.add(android.graphics.Rect(lp.x - m, lp.y - m, lp.x + w + m, lp.y + h + m))
            val popup = menu
            val position = menuLp
            if (popup != null && position != null) {
                val right = position.x + popup.measuredWidth
                val bottom = position.y + popup.measuredHeight
                out.add(android.graphics.Rect(position.x - m, position.y - m, right + m, bottom + m))
            }
        }
        return out
    }

    /**
     * Calls [onTouchDown] whenever a finger goes down anywhere on the screen, while [on].
     *
     * A scroll begins with a touch, and the touch comes before the page moves. The dark gaps
     * cannot react to the first rows of movement for a few frames, so they are told in
     * advance and hold back from the panels' edges. The window that hears it is one pixel in
     * the corner of the screen: Android reports a touch elsewhere to a window that asks to
     * watch for them, as a single event with no position, and that is all that is needed.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun watchTouches(on: Boolean, onTouchDown: () -> Unit) {
        if (!attached) return
        if (!on) {
            touchWatcher?.let { runCatching { wm.removeView(it) } }
            touchWatcher = null
            return
        }
        if (touchWatcher != null) return
        val v = View(context)
        v.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) onTouchDown()
            false
        }
        val lp = WindowManager.LayoutParams(
            1, 1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        runCatching { wm.addView(v, lp) }.onSuccess { touchWatcher = v }
    }

    fun setStatus(text: String?, autoHideMs: Long = 0) {
        val p = pill ?: return
        p.removeCallbacks(hidePill)
        if (text == null) {
            p.visibility = View.GONE
            return
        }
        OverlayStyle.showStatus(p, text)
        p.visibility = View.VISIBLE
        if (autoHideMs > 0) p.postDelayed(hidePill, autoHideMs)
    }

    fun setPaused(paused: Boolean) {
        button?.setPaused(paused)
    }

    /** Tap-to-translate mode: a tap on the button then translates the page. */
    fun setManual(manual: Boolean) {
        button?.setManual(manual)
    }

    /** Sweeps the busy ring on the button while a translation pass runs. */
    fun setBusy(busy: Boolean, sweep: Boolean = busy) {
        button?.setBusy(busy, sweep)
    }

    /**
     * Whether auto-scroll's button is offered beside the cat. It stays while
     * the page is moving, whatever the setting says: it is how the page is
     * stopped.
     */
    fun setScrollButtonShown(shown: Boolean) {
        scrollShown = shown
        showScroll()
    }

    /** Auto-scroll started or stopped: the button says which, and the speed buttons come and go. */
    fun setAutoScrolling(running: Boolean) {
        scrolling = running
        showScroll()
    }

    private fun showScroll() {
        scrollButton?.let {
            it.glyph = if (scrolling) ScrollButtonView.Glyph.PAUSE else ScrollButtonView.Glyph.SCROLL
            it.visibility = if (scrollShown || scrolling) View.VISIBLE else View.GONE
        }
        val speed = if (scrolling) View.VISIBLE else View.GONE
        slower?.visibility = speed
        faster?.visibility = speed
    }

    /**
     * What a tap on the button does. Paused, it wakes translation up. In
     * hands-free mode it pauses; in tap-to-translate mode it translates the
     * page, because there a pause would do nothing the reader can see and
     * the home screen tells them the tap translates.
     */
    private fun onTap() {
        when {
            listener.isPaused() -> listener.onTogglePause()
            listener.isAutoMode() -> listener.onTogglePause()
            else -> listener.onTranslateNow()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildControls() {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val btn = FloatingButtonView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(52f), dp(52f))
        }
        btn.setOnClickListener { v ->
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            btn.playTapPulse()
            onTap()
        }
        // Long-press is a touch gesture only; screen readers get the menu as an action.
        ViewCompat.addAccessibilityAction(btn, "Open quick menu") { _, _ ->
            showMenu()
            true
        }
        val status = OverlayStyle.statusPill(context).apply { visibility = View.GONE }
        row.addView(btn)
        for (v in buildScrollButtons()) row.addView(v)
        row.addView(status)
        row.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (l != oldL || t != oldT || r != oldR || b != oldB) footprintChanged()
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                // Screen-space coords so overlayExclusions() matches the capture.
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = dp(8f)
        lp.y = dp(170f)

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        val longPress = Runnable {
            moved = true
            showMenu()
        }
        btn.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    moved = false
                    v.postDelayed(longPress, 480)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!menuOpen && (moved || abs(dx) > dp(6f) || abs(dy) > dp(6f))) {
                        if (!moved) {
                            moved = true
                            v.removeCallbacks(longPress)
                        }
                        val display = context.resources.displayMetrics
                        lp.x = (startX + dx.toInt()).coerceIn(0, (display.widthPixels - row.width).coerceAtLeast(0))
                        lp.y = (startY + dy.toInt()).coerceIn(0, (display.heightPixels - row.height).coerceAtLeast(0))
                        controls?.let { c -> runCatching { wm.updateViewLayout(c, lp) } }
                        footprintChanged()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(longPress)
                    if (!moved) v.performClick()
                }
                MotionEvent.ACTION_CANCEL -> v.removeCallbacks(longPress)
            }
            true
        }

        wm.addView(row, lp)
        controls = row
        button = btn
        pill = status
        controlsLp = lp
    }

    /** Auto-scroll's start/stop button and its speed buttons, which show only while the page moves. */
    private fun buildScrollButtons(): List<View> {
        fun button(glyph: ScrollButtonView.Glyph, action: () -> Unit) =
            ScrollButtonView(context, glyph).apply {
                layoutParams = LinearLayout.LayoutParams(dp(48f), dp(48f)).apply { marginStart = dp(2f) }
                setOnClickListener { v ->
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    action()
                }
            }
        val go = button(ScrollButtonView.Glyph.SCROLL) { listener.onToggleAutoScroll() }
        val down = button(ScrollButtonView.Glyph.SLOWER) { listener.onScrollSpeed(-1) }
        val up = button(ScrollButtonView.Glyph.FASTER) { listener.onScrollSpeed(+1) }
        scrollButton = go
        slower = down
        faster = up
        scrolling = listener.isAutoScrolling()
        showScroll()
        return listOf(go, down, up)
    }

    private fun showMenu() {
        if (menu != null) return
        val lpControls = controlsLp ?: return
        val col = buildQuickMenu(context, listener) { dismissMenu() }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        val display = context.resources.displayMetrics
        val edge = dp(8f)
        val top = dp(28f)
        val bottom = display.heightPixels - dp(36f)
        col.measure(
            View.MeasureSpec.makeMeasureSpec((display.widthPixels - edge * 2).coerceAtLeast(1), View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec((bottom - top).coerceAtLeast(1), View.MeasureSpec.AT_MOST),
        )
        lp.width = col.measuredWidth
        lp.height = col.measuredHeight
        val below = lpControls.y + maxOf(dp(52f), controls?.height ?: 0) + dp(6f)
        val above = lpControls.y - col.measuredHeight - dp(6f)
        val y = if (below + col.measuredHeight <= bottom || above < top) below else above
        lp.x = lpControls.x.coerceIn(edge, (display.widthPixels - edge - lp.width).coerceAtLeast(edge))
        lp.y = y.coerceIn(top, (bottom - lp.height).coerceAtLeast(top))

        col.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                dismissMenu()
                true
            } else false
        }
        // Until its first layout the menu's footprint is an estimate; report the real one.
        col.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (menu === col && (l != oldL || t != oldT || r != oldR || b != oldB)) footprintChanged()
        }

        wm.addView(col, lp)
        menu = col
        menuLp = lp
        footprintChanged()
    }

    companion object {
        /**
         * The quick menu's panel with every item wired to [listener]; a
         * picked item first calls [dismiss]. Built apart from the window so
         * it can be drawn on its own.
         */
        internal fun buildQuickMenu(context: Context, listener: Listener, dismiss: () -> Unit): LinearLayout {
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val shortcuts = OverlayStyle.shortcuts(context)
            fun item(
                label: String,
                icon: Int,
                description: String = label,
                color: Int = OverlayStyle.MENU_INK,
                primary: Boolean = false,
                tile: Boolean = false,
                action: () -> Unit,
            ) {
                val compact = tile && context.resources.configuration.fontScale <= 1.3f
                val view = OverlayStyle.menuRow(context, label, icon, color, primary, compact).apply {
                    if (description != label) contentDescription = description
                    setOnClickListener {
                        dismiss()
                        action()
                    }
                }
                if (compact) {
                    shortcuts.addView(view, LinearLayout.LayoutParams(0, -1, 1f).apply {
                        if (shortcuts.childCount > 0) marginStart = (6 * context.resources.displayMetrics.density).toInt()
                    })
                } else col.addView(view, -1, -2)
            }
            item("Translate page", R.drawable.ic_menu_bolt, color = OverlayStyle.MENU_PAPER, primary = true) {
                listener.onTranslateNow()
            }
            if (context.resources.configuration.fontScale <= 1.3f) col.addView(shortcuts, -1, -2)
            if (listener.isPaused()) {
                item("Resume", R.drawable.ic_menu_play, tile = true) { listener.onTogglePause() }
            } else {
                item("Pause", R.drawable.ic_menu_pause, tile = true) { listener.onTogglePause() }
            }
            item("Peek 4s", R.drawable.ic_menu_peek, "Show original for four seconds", tile = true) { listener.onPeek() }
            if (listener.isAutoScrolling()) {
                item("Stop scroll", R.drawable.ic_menu_pause, "Stop auto-scroll", tile = true) { listener.onToggleAutoScroll() }
            } else {
                item("Scroll", R.drawable.ic_menu_scroll, "Start auto-scroll", tile = true) { listener.onToggleAutoScroll() }
            }
            if (listener.isAutoMode()) {
                item("Switch to tap mode", R.drawable.ic_menu_tap) { listener.onToggleMode() }
            } else {
                item("Switch to hands-free", R.drawable.ic_menu_hands_free) { listener.onToggleMode() }
            }
            val gaps = if (listener.isDarkGapsOn()) "Turn off dark gaps" else "Turn on dark gaps"
            item(gaps, R.drawable.ic_menu_moon) { listener.onToggleDarkGaps() }
            item("New series · reset names", R.drawable.ic_menu_book) { listener.onNewSeries() }
            item("Tweaks", R.drawable.ic_menu_tweaks) { listener.onOpenSettings() }
            col.addView(OverlayStyle.menuDivider(context))
            item("Stop translating", R.drawable.ic_menu_stop, color = OverlayStyle.MENU_STOP) { listener.onStopRequested() }
            return OverlayStyle.menuPanel(context, col)
        }
    }

    fun dismissMenu() {
        val open = menu ?: return
        runCatching { wm.removeView(open) }
        menu = null
        menuLp = null
        footprintChanged()
    }
}
