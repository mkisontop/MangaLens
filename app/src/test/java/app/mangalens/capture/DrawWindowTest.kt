package app.mangalens.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class DrawWindowTest {
    private val window = DrawWindow()

    @Test
    fun manualTapsStayOutOfAutoSamplesAndTheOldestSampleExpires() {
        assertEquals("first 42ms", window.record(42, false))
        assertEquals("first 400ms · 1/20", window.record(400, true))
        repeat(17) { window.record(129, true) }
        assertEquals("first 200ms · 19/20", window.record(200, true))
        assertEquals("first 100ms · p95 200ms", window.record(100, true))
        assertEquals("first 142ms · p95 142ms", window.record(142, true))
        window.clear()
        assertEquals("first 110ms · 1/20", window.record(110, true))
    }

    @Test
    fun aMissingDrawStopsPublicationOfAnUnrepresentativePercentile() {
        assertEquals("first unmeasured · 1/1 unmeasured", window.record(null, true))
        repeat(18) { window.record(120, true) }
        assertEquals("first 120ms · 1/20 unmeasured", window.record(120, true))
        assertEquals("first 120ms · p95 120ms", window.record(120, true))
    }
}
