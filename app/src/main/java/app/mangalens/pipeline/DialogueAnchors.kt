package app.mangalens.pipeline

import android.graphics.Rect
import app.mangalens.ocr.Balloon
import app.mangalens.ocr.Bubble
import app.mangalens.ocr.BubbleKind
import app.mangalens.ocr.Script
import app.mangalens.translate.ItemKind
import app.mangalens.translate.PageItem

/**
 * A plausible box can still point at the wrong speaker. Use the phone's
 * location only for an exact, distinctive transcription inside a complete
 * balloon. Match the original, never the English. Short cries and repeated
 * lines provide too little evidence to move dialogue between speakers.
 */
internal class DialogueAnchors(bubbles: List<Bubble>, detected: List<Balloon>) {
    private fun key(text: String) = text.filter(Char::isLetterOrDigit)

    private class Target(val text: Rect, val balloon: Rect, val distinctive: Boolean)

    private val anchors = bubbles.groupBy { key(it.text) }.mapNotNull { (text, hits) ->
        val bubble = hits.singleOrNull() ?: return@mapNotNull null
        val length = Script.cjkCount(text)
        if (bubble.kind != BubbleKind.DIALOGUE || length == 0) return@mapNotNull null
        val balloon = detected.filter { !it.partial && ReadResolver.containedShare(bubble.box, it.box) > .8f }
            .minByOrNull { it.box.width().toLong() * it.box.height() } ?: return@mapNotNull null
        text to Target(bubble.box, balloon.box, length >= 3)
    }.toMap()

    fun align(items: List<PageItem>): List<PageItem> {
        if (anchors.isEmpty() || items.isEmpty()) return items
        val keys = items.map { key(it.src) }
        val moves = mutableMapOf<Int, Rect>()
        for ((i, item) in items.withIndex()) {
            if (item.kind != ItemKind.SPEECH && item.kind != ItemKind.THOUGHT) continue
            val target = anchors[keys[i]] ?: continue
            if (target.text.contains(item.box.centerX(), item.box.centerY())) continue
            if (keys.indexOf(keys[i]) != keys.lastIndexOf(keys[i])) continue
            // A short reply can drift to the rim of its own balloon. Correct
            // that small offset before a gap fill translates it a second time.
            if (!target.distinctive && !target.balloon.contains(item.box.centerX(), item.box.centerY())) continue
            moves[i] = target.text
        }
        if (moves.isEmpty()) return items

        // Two matching lines can swap places. Never move a line on top of
        // another line which has no independently confirmed destination.
        do {
            val changed = moves.entries.removeAll { (i, target) ->
                items.indices.any { j ->
                    i != j && Rect.intersects(target, moves[j] ?: items[j].box)
                }
            }
        } while (changed && moves.isNotEmpty())
        if (moves.isEmpty()) return items
        return items.mapIndexed { i, item -> moves[i]?.let { item.copy(box = Rect(it)) } ?: item }
    }
}
