package app.mangalens.capture

import app.mangalens.settings.AppSettings
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanScheduleTest {
    private var now = 0L
    private val waits = mutableListOf<Long>()
    private var onWake: () -> Unit = {}
    private val schedule = ScanSchedule({ now }) { ms ->
        waits.add(ms)
        now += ms
        onWake()
    }
    private val original = intArrayOf(245)
    private val turned = intArrayOf(85)

    @Test
    fun `one still frame triggers an early local read then an exact deadline`() = runBlocking {
        val stability = AppSettings().stabilityMs
        schedule.sampled(original, 0, moved = true)
        val local = schedule.await(stability, -1, allowReadAt = 0)
        assertFalse(local.settled(now, stability))
        assertEquals(40L, now)
        val ready = schedule.await(stability, -1)
        assertTrue(ready.settled(now, stability))
        assertSame(local.thumb, ready.thumb)
        assertEquals(120L, now)
        assertEquals(listOf(40L, 80L), waits)
    }

    @Test
    fun `stored reaction time is respected without rounding to a tick`() = runBlocking {
        for (ms in listOf(80, 120, 209, 350, 873, 900)) {
            val start = now
            schedule.sampled(original, start, moved = true)
            schedule.await(ms, -1)
            assertEquals(start + ms, now)
        }
    }

    @Test
    fun `manual tap waits one sample instead of a slow automatic preference`() = runBlocking {
        schedule.sampled(original, 0, moved = true)
        schedule.await(ScanSchedule.quietMs(auto = false, preference = 900), -1)
        assertEquals(80L, now)
        schedule.await(ScanSchedule.quietMs(auto = true, preference = 900), -1)
        assertEquals(900L, now)
    }

    @Test
    fun `held tap blocks the old deadline until the new page has settled`() = runBlocking {
        schedule.sampled(original, 0, moved = true)
        onWake = { schedule.pending() }
        val release = async(start = CoroutineStart.UNDISPATCHED) { schedule.await(120, -1) }
        assertEquals(120L, now)
        assertFalse(release.isCompleted)
        onWake = {}
        now = 160L
        schedule.sampled(turned, 119L, moved = true)
        assertSame(turned, release.await().thumb)
        // The last frame arrived at 119 ms, then spent 41 ms in FrameGate.
        assertEquals(239L, now)
    }

    @Test
    fun `an unchanged held frame releases immediately once checked`() = runBlocking {
        schedule.sampled(original, 0, moved = true)
        now = 120L
        val checked = schedule.await(120, -1)
        schedule.pending()
        assertFalse(schedule.isCurrent(checked))
        val release = async(start = CoroutineStart.UNDISPATCHED) { schedule.await(120, -1) }
        assertFalse(release.isCompleted)
        now = 160L
        schedule.sampled(original.copyOf(), 115, moved = false)
        assertEquals(0L, release.await().motionAt)
        assertEquals(160L, now)
        assertTrue(waits.isEmpty())
    }

    @Test
    fun `old card frames cannot satisfy a clean capture even after a long quiet period`() = runBlocking {
        now = 500L
        schedule.sampled(original, 400L, moved = true)
        val release = async(start = CoroutineStart.UNDISPATCHED) {
            schedule.await(120, cleanAfter = 424)
        }
        schedule.sampled(original, 424L, moved = false)
        yield()
        assertFalse(release.isCompleted)
        schedule.sampled(turned, 445L, moved = false)
        assertSame(turned, release.await().thumb)
        // No 500 or 600 ms suppression penalty inherited from the earlier page.
        assertEquals(520L, now)
    }

    @Test
    fun `continuous fling never launches a read between motion samples`() = runBlocking {
        val gate = FrameGate(80)
        val preparedAt = mutableListOf<Long>()
        // Emulate deadlines and a 60 Hz producer with a held frame at every
        // early wake. Only the stop has no newer image in the gate.
        var next = 16L
        fun advance(t: Long) {
            schedule.pending()
            if (gate.arrival(t) == FrameGate.Action.PROCESS) {
                schedule.sampled(original, t, moved = true)
            }
        }
        advance(0)
        onWake = {
            while (next <= minOf(now, 800L)) {
                advance(next)
                next += 16L
            }
        }
        val scan = async(start = CoroutineStart.UNDISPATCHED) {
            schedule.await(120, -1, allowReadAt = 0)
            preparedAt.add(now)
            schedule.await(120, -1)
        }
        while (next <= 800) {
            now = next
            advance(next)
            next += 16L
            yield()
        }
        scan.await()
        assertEquals(listOf(840L), preparedAt)
        assertEquals(920L, now)
    }

    @Test
    fun `cooldown limits speculative work but never delays a settled page`() = runBlocking {
        schedule.sampled(original, 0, moved = true)
        schedule.await(120, -1, allowReadAt = 0)
        val nextRead = now + ScanSchedule.READ_AHEAD_SPACING_MS
        now = 80
        schedule.sampled(turned, now, moved = true)
        val ready = schedule.await(120, -1, allowReadAt = nextRead)
        assertTrue(ready.settled(now, 120))
        assertEquals(200L, now)
    }

    @Test
    fun `continuous masked animation does not starve a settled page`() = runBlocking {
        schedule.sampled(original, 0, moved = true)
        schedule.pending()
        now = 120
        // Like the capture handler's immediate dispatcher, this resumes
        // at publication even when another frame is already queued.
        val release = async(Dispatchers.Unconfined) { schedule.await(120, -1) }
        assertFalse(release.isCompleted)
        now = 160
        schedule.sampled(original.copyOf(), 159, moved = false)
        schedule.pending()
        assertTrue(release.isCompleted)
        assertEquals(0L, release.await().motionAt)
    }

    @Test
    fun `missing clear callback requests a fresh surface`() = runBlocking {
        val clear = ScanSchedule.Clear(100)
        now = 260
        schedule.sampled(original, 100, moved = true)
        assertFalse(schedule.awaitClear(clear))
        schedule.sampled(turned, 105, moved = false)
        assertFalse(schedule.awaitClear(clear))
    }

    @Test
    fun `a frame between requesting and drawing the clear cannot prove the overlay is gone`() = runBlocking {
        val clear = ScanSchedule.Clear(100)
        clear.drawnAt.complete(120)
        now = 260
        schedule.sampled(original, 118, moved = false)
        assertFalse(schedule.awaitClear(clear))
        schedule.sampled(turned, 125, moved = false)
        assertTrue(schedule.awaitClear(clear))
        assertSame(turned, schedule.await(120, -1).thumb)
    }

    @Test
    fun `app-only capture without a post-clear frame requests a new surface`() = runBlocking {
        val clear = ScanSchedule.Clear(100)
        clear.drawnAt.complete(120)
        now = 260
        schedule.sampled(original, 99, moved = true)
        assertFalse(schedule.awaitClear(clear))
        schedule.reset()
        schedule.sampled(turned, 265, moved = false)
        assertSame(turned, schedule.await(120, -1).thumb)
        assertEquals(385L, now)
    }

    @Test
    fun `rotation starts the new reader without waiting for the old interval`() {
        val gate = FrameGate(80)
        assertEquals(FrameGate.Action.PROCESS, gate.arrival(0))
        assertEquals(FrameGate.Action.HOLD_AND_SCHEDULE, gate.arrival(5))
        gate.reset()
        assertEquals(FrameGate.Action.PROCESS, gate.arrival(10))
        assertEquals(FrameGate.Action.HOLD_AND_SCHEDULE, gate.arrival(20))
    }

    @Test
    fun `reset invalidates the old reader and starts a fresh quiet window`() = runBlocking {
        schedule.sampled(original, 0, moved = true)
        now = 300
        val old = schedule.await(120, -1)
        schedule.reset()
        assertFalse(schedule.isCurrent(old))
        val release = async(start = CoroutineStart.UNDISPATCHED) { schedule.await(120, -1) }
        assertFalse(release.isCompleted)
        schedule.sampled(turned, now, moved = false)
        assertSame(turned, release.await().thumb)
        assertEquals(420L, now)
    }

    @Test
    fun `a saved slow reaction preserves the existing AI deadline and its own paint deadline`() = runBlocking {
        schedule.sampled(original, 0, moved = true)
        val aiAt = ScanSchedule.aiReadMs(900)
        schedule.await(aiAt, -1, allowReadAt = 0)
        assertEquals(40L, now)
        schedule.await(aiAt, -1)
        assertEquals(150L, now)
        schedule.await(900, -1)
        assertEquals(900L, now)
        assertEquals(120, ScanSchedule.aiReadMs(AppSettings().stabilityMs))
    }

    @Test
    fun `a programmatic glide through a blank gutter also resets both deadlines`() = runBlocking {
        schedule.sampled(original, 0, moved = true)
        now = 1000
        val candidate = schedule.await(120, -1, allowReadAt = 0, movedUntil = now)
        assertEquals(1040L, now)
        assertFalse(candidate.settled(now, 120, movedUntil = 1000))
        schedule.await(120, -1, movedUntil = 1000)
        assertEquals(1120L, now)
        assertTrue(candidate.settled(now, 120, movedUntil = 1000))
    }

    @Test
    fun `switching off a pinned model invalidates previous wording but UI changes do not`() {
        val pinned = AppSettings(model = "gemini-flash-lite-latest")
        assertTrue(ScreenCaptureService.readerChanged(pinned, pinned.copy(model = "")))
        assertTrue(ScreenCaptureService.readerChanged(pinned, pinned.copy(sourceLang = app.mangalens.settings.SourceLang.KO)))
        assertFalse(ScreenCaptureService.readerChanged(pinned, pinned.copy(textScale = 1.4f, darkGaps = true)))
    }

    @Test
    fun `only compatible settings can share a read`() {
        val saved = AppSettings()
        assertTrue(ScreenCaptureService.readChanged(saved, saved.copy(apiKey = "other")))
        assertTrue(ScreenCaptureService.readChanged(saved, saved.copy(model = "other")))
        assertTrue(ScreenCaptureService.readChanged(saved, saved.copy(stabilityMs = 900)))
        assertTrue(ScreenCaptureService.readChanged(saved, saved.copy(ignoreTopPct = 0.1f)))
        assertFalse(ScreenCaptureService.readChanged(saved, saved.copy(textScale = 1.2f, scrollLevel = 8)))
    }
}
