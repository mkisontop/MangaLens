package app.mangalens.overlay

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import app.mangalens.R

/** Fixed dark controls with a light keyline remain visible on both black and white artwork. */
internal object OverlayStyle {
    const val PILL_BG = 0xF218213F.toInt()
    const val PILL_EDGE = 0x708896C7
    const val PILL_TEXT = 0xFFF6F7FF.toInt()
    const val PILL_ALERT = 0xFFFFB695.toInt()
    const val MENU_PAPER = 0xFF171F3B.toInt()
    const val MENU_INK = 0xFFF6F7FF.toInt()
    const val MENU_PRESSED = 0xFF344269.toInt()
    const val MENU_STOP = 0xFFFFAA99.toInt()
    const val MENU_PRIMARY = 0xFFB7C6FF.toInt()
    private const val TILE = 0xFF283456.toInt()

    private fun View.dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun View.rounded(color: Int, radius: Int, edge: Boolean = false) =
        GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setColor(color)
            if (edge) setStroke(dp(1), PILL_EDGE)
        }

    fun statusPill(context: Context): TextView = TextView(context).apply {
        typeface = ResourcesCompat.getFont(context, R.font.jakarta_semibold)
        textSize = 12f
        setTextColor(PILL_TEXT)
        maxLines = 2
        maxWidth = dp(222)
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(13), dp(7), dp(13), dp(7))
        background = rounded(PILL_BG, 17, edge = true)
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(5) }
    }

    fun showStatus(pill: TextView, text: String) {
        pill.text = text
        pill.setTextColor(if (text.startsWith("⚠")) PILL_ALERT else PILL_TEXT)
    }

    /** Keep every command reachable in landscape and at large system font sizes. */
    fun menuPanel(context: Context, content: LinearLayout): LinearLayout =
        object : LinearLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val width = resolveSize(dp(270), widthMeasureSpec)
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(MENU_PAPER, 22, edge = true)
            setPadding(dp(9), dp(9), dp(9), dp(9))
            addView(ScrollView(context).apply {
                addView(content, -1, -2)
            }, -1, -2)
        }

    /** Row of three frequent actions between the primary action and less-used settings. */
    fun shortcuts(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(7), 0, dp(5))
    }

    fun menuRow(
        context: Context,
        label: String,
        icon: Int,
        color: Int = MENU_INK,
        primary: Boolean = false,
        tile: Boolean = false,
    ): TextView = TextView(context).apply {
        text = label
        setTextColor(color)
        typeface = ResourcesCompat.getFont(context, if (primary) R.font.jakarta_bold else R.font.jakarta_semibold)
        textSize = if (tile) 12f else 15f
        minHeight = dp(if (tile) 68 else 48)
        gravity = if (tile || primary) Gravity.CENTER else Gravity.CENTER_VERTICAL or Gravity.START
        val side = dp(if (tile) 2 else 13)
        setPadding(side, dp(7), side, dp(7))
        val iconColor = if (color == MENU_INK) MENU_PRIMARY else color
        ContextCompat.getDrawable(context, icon)?.mutate()?.let { d ->
            d.setTint(iconColor)
            val size = dp(20)
            d.setBounds(0, 0, size, size)
            if (tile) setCompoundDrawables(null, d, null, null)
            else if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                setCompoundDrawables(null, null, d, null)
            } else setCompoundDrawables(d, null, null, null)
            compoundDrawablePadding = dp(if (tile) 5 else 11)
        }
        val fill = when {
            primary -> MENU_PRIMARY
            tile -> TILE
            else -> 0
        }
        val pressed = if (primary) 0xFF9FB3FF.toInt() else MENU_PRESSED
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), rounded(pressed, 14))
            addState(intArrayOf(android.R.attr.state_focused), rounded(pressed, 14))
            addState(intArrayOf(), rounded(fill, 14))
        }
        isClickable = true
        isFocusable = true
    }

    fun menuDivider(context: Context): View = View(context).apply {
        setBackgroundColor(0x334A6FAF)
        layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {
            setMargins(dp(10), dp(2), dp(10), dp(2))
        }
    }
}
