package app.mangalens.capture

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One timer per deadline, no periodic wakeups. The capture thread withdraws
 * the current sample as soon as another frame arrives, even if [FrameGate]
 * will hold that frame. A reader that stops after a single tap still gets
 * a deadline without waiting for another screen update.
 */
internal class ScanSchedule(
    private val now: () -> Long,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    companion object {
        const val FRAME_INTERVAL_MS = 80L
        const val READ_AHEAD_MS = 40L

        // AI-first providers already start reading after 150 ms in 1.1.4.
        // A slower reaction preference still delays painting until that
        // full window. Speculative local analysis never sends the image.
        fun aiReadMs(stabilityMs: Int) = minOf(stabilityMs, 150)

        // The slider applies to automatic detection. A deliberate tap needs
        // just one quiet sample interval, even with a long auto setting.
        fun quietMs(auto: Boolean, preference: Int) =
            if (auto) preference else FRAME_INTERVAL_MS.toInt()

        // Sparse animations can arrive slower than FrameGate. Don't repeat
        // speculative OCR at every step if a read has just been interrupted.
        const val READ_AHEAD_SPACING_MS = 200L
    }

    class Sample(val thumb: IntArray, val arrivedAt: Long, val motionAt: Long) {
        fun settled(now: Long, stabilityMs: Int, movedUntil: Long = 0) =
            now >= maxOf(motionAt, movedUntil) + stabilityMs
    }

    class Clear(val requestedAt: Long) {
        val drawnAt = CompletableDeferred<Long>()
    }

    /**
     * The old overlay can still be visible on a frame arriving between a
     * clear request and the actual draw. If the callback or the following
     * image is missing, request a new surface after two sample intervals.
     */
    suspend fun awaitClear(clear: Clear): Boolean {
        val remaining = clear.requestedAt + 2 * FRAME_INTERVAL_MS - now()
        val fresh = withTimeoutOrNull(remaining) { await(0, clear.drawnAt.await()) }
        if (fresh != null) return true
        if (!clear.drawnAt.isCompleted) return false
        val drawnAt = clear.drawnAt.await()
        if (lastSampledAt > drawnAt) return true
        // A post-draw image may be queued in FrameGate at the timeout.
        // Let that image finish its one interval instead of throwing away
        // the only clean frame and rebuilding the projection surface.
        if (pendingAt <= drawnAt) return false
        return withTimeoutOrNull(FRAME_INTERVAL_MS + 1) { await(0, drawnAt) } != null
    }

    private var lastSampledAt = -1L
    private var pendingAt = -1L
    private val sample = MutableStateFlow<Sample?>(null)
    private var lastMotion: Long? = null

    /** Called on the capture handler before processing or holding a new image. */
    fun pending(arrivedAt: Long = now()) {
        pendingAt = arrivedAt
        sample.value = null
    }

    /** Time means arrival, even when the frame spent part of the window held. */
    fun sampled(thumb: IntArray, arrivedAt: Long, moved: Boolean) {
        pendingAt = -1L
        lastSampledAt = arrivedAt
        if (moved || lastMotion == null) lastMotion = arrivedAt
        sample.value = Sample(thumb, arrivedAt, checkNotNull(lastMotion))
    }

    fun reset() {
        pending(-1L)
        lastMotion = null
        lastSampledAt = -1L
    }

    fun isCurrent(s: Sample) = sample.value === s

    /**
     * With [allowReadAt], return for a local read or the full deadline,
     * whichever comes first. Without it only a settled page qualifies.
     * [cleanAfter] excludes queued frames from before clearing old cards.
     */
    suspend fun await(
        stabilityMs: Int,
        cleanAfter: Long,
        allowReadAt: Long? = null,
        // A programmatic glide can move across blank gutters without a
        // single changed pixel. Its last active tick is also motion.
        movedUntil: Long = 0,
    ): Sample {
        while (true) {
            val current = checkNotNull(sample.first { it != null && it.arrivedAt > cleanAfter })
            val stop = maxOf(current.motionAt, movedUntil)
            val stableAt = stop + stabilityMs
            val deadline = if (allowReadAt != null) {
                minOf(stableAt, maxOf(allowReadAt, stop + READ_AHEAD_MS))
            } else stableAt
            val remaining = deadline - now()
            if (remaining <= 0 && isCurrent(current)) return current
            if (remaining > 0) sleep(remaining)
            // Motion might have restarted the clock or a newer frame may
            // be held. Re-read the current sample before releasing the pass.
        }
    }
}
