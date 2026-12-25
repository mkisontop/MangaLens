package app.mangalens.capture

import android.graphics.Rect
import app.mangalens.overlay.RenderBubble

/**
 * Per-pass diagnostics, main thread only. A single Canvas frame can show
 * carried cards, an on-device preview and a provider answer. Only count
 * text actually drawn, even if two batches arrived before one vsync.
 * Only the first duration ever enters the longer-lived [DrawWindow].
 */
internal class PassDraws {
    private var replay = emptyList<RenderBubble>()
    private var previews = emptyList<RenderBubble>()
    private var fresh = emptyList<RenderBubble>()
    private var previewMs: Long? = null
    private var aiMs: Long? = null
    var firstMs: Long? = null
        private set

    val pending get() = firstMs == null || (previews.isNotEmpty() && previewMs == null) ||
        (fresh.isNotEmpty() && aiMs == null)

    fun stage(cards: List<RenderBubble>, previews: List<RenderBubble>, containsFresh: Boolean) {
        this.previews = previews
        if (!containsFresh) replay = cards
        // A provider batch is cumulative. A recalled line can come back
        // as a new object with a slightly adjusted box.
        fresh = if (!containsFresh || aiMs != null) emptyList() else cards.filter { card ->
            replay.none { it.translated == card.translated && Rect.intersects(it.box, card.box) }
        }
    }

    fun drawn(visible: List<RenderBubble>, elapsed: Long) {
        if (visible.isEmpty()) return
        if (firstMs == null) firstMs = elapsed
        if (previewMs == null && visible.any { v -> previews.any { it === v } }) previewMs = elapsed
        if (aiMs == null && visible.any { v -> fresh.any { it === v } }) aiMs = elapsed
    }

    fun details(): String = buildString {
        previewMs?.let { append("preview ${it}ms · ") }
        when {
            aiMs != null -> append("AI ${aiMs}ms · ")
            fresh.isNotEmpty() -> append("AI unmeasured · ")
        }
    }
}
