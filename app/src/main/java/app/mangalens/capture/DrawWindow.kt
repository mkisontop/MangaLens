package app.mangalens.capture

/**
 * Main-thread diagnostics for completed automatic passes with cards. No
 * text, screenshots, identifiers or history beyond these durations.
 */
internal class DrawWindow {
    private val samples = ArrayDeque<Long?>()

    fun clear() = samples.clear()

    fun record(firstMs: Long?, auto: Boolean): String {
        val current = firstMs?.let { "first ${it}ms" } ?: "first unmeasured"
        if (!auto) return current
        if (samples.size == 20) samples.removeFirst()
        samples.addLast(firstMs)
        val times = samples.filterNotNull()
        val missing = samples.size - times.size
        // Don't silently drop a draw that missed the callback deadline.
        val window = when {
            missing > 0 -> "$missing/${samples.size} unmeasured"
            times.size < 20 -> "${times.size}/20"
            else -> "p95 ${times.sorted()[18]}ms" // nearest rank, ceil(.95 * 20)
        }
        return "$current · $window"
    }
}
