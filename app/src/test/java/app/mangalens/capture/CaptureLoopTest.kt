package app.mangalens.capture

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.mangalens.overlay.OverlayController
import app.mangalens.overlay.RenderBubble
import app.mangalens.settings.AppSettings
import app.mangalens.settings.CaptureMode
import app.mangalens.settings.AiVisionMode
import java.nio.ByteOrder
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers

/**
 * Drive the actual service callback, ImageReader planes and hold timer on
 * the paused main looper. No projection consent, ML models or network.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CaptureLoopTest {
    private val width = 192
    private val height = 384
    private val settings = AppSettings(mode = CaptureMode.MANUAL, aiVision = AiVisionMode.OFF, apiKey = "fixture")
    private val service = Robolectric.buildService(ScreenCaptureService::class.java).get()
    private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
    private val main = Looper.getMainLooper()
    private val schedule = field<ScanSchedule>("schedule")
    private val latest get() = field<IntArray?>("latestThumb")
    private val state get() = field<Any>("state").toString()

    private fun <T> field(name: String): T = ReflectionHelpers.getField(service, name)
    private fun set(name: String, value: Any) = ReflectionHelpers.setField(service, name, value)
    private fun advance(ms: Long) = shadowOf(main).idleFor(Duration.ofMillis(ms))

    @Before
    fun setup() {
        val handler = Handler(main)
        set("captureHandler", handler)
        set("captureDispatcher", handler.asCoroutineDispatcher().immediate)
        set("projection", Shadow.newInstanceOf(MediaProjection::class.java))
        set("settings", settings)
        set("settingsLoaded", true)
        set("capW", width)
        set("capH", height)
    }

    @After
    fun close() {
        service.onDestroy()
        shadowOf(main).idle()
        reader.close()
    }

    /** Paint exact thumbnail cells into a native plane. Robolectric's
     * surface canvas doesn't copy its pixels into the ImageReader buffer. */
    private fun frame(color: Int = Color.WHITE, ink: (Int, Int) -> Boolean = { _, _ -> false }) {
        val surface = reader.surface
        surface.unlockCanvasAndPost(surface.lockCanvas(null))
        val image = checkNotNull(reader.acquireNextImage())
        val plane = image.planes[0]
        val pixels = plane.buffer.order(ByteOrder.LITTLE_ENDIAN)
        for (y in 0 until height) for (x in 0 until width) {
            pixels.putInt(y * plane.rowStride + x * 4, if (ink(x / 2, y / 4)) Color.BLACK else color)
        }
        ReflectionHelpers.callInstanceMethod<Unit>(
            service, "arrived", ReflectionHelpers.ClassParameter.from(Image::class.java, image),
        )
    }

    @Test
    fun `a pause cancels an adopted request even while the pass is unwinding`() {
        val release = CompletableDeferred<Unit>()
        val translating = CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { release.await() }
            }
        }
        val request = Job()
        set("translateJob", translating)
        set("adoptedRead", request)
        try {
            ReflectionHelpers.callInstanceMethod<Unit>(service, "takeDown")
            assertTrue(translating.isCancelled)
            assertFalse(translating.isCompleted)
            assertTrue(request.isCancelled)
            assertNull(field<Job?>("adoptedRead"))
        } finally {
            release.complete(Unit)
        }
    }

    @Test
    fun `a veiled first draw borrows the private frame through peek and releases it on clear`() {
        val controller = OverlayController(service, service)
        set("controller", controller)
        val page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        controller.bubbleView.apply {
            layout(0, 0, width, height)
            windowAlpha = 0.8f
            veiled = true
        }
        val card = RenderBubble(Rect(10, 90, 182, 198), "Here!", "여기", Color.WHITE, Color.BLACK, false)
        ReflectionHelpers.callInstanceMethod<Unit>(
            service, "paintCards", ReflectionHelpers.ClassParameter.from(List::class.java, listOf(card)),
            ReflectionHelpers.ClassParameter.from(Bitmap::class.java, page),
        )
        assertSame(page, field<Bitmap>("cardsPage"))
        fun clear(peeking: Boolean) = ReflectionHelpers.callInstanceMethod<Unit>(
            service, "clearCards", ReflectionHelpers.ClassParameter.from(java.lang.Boolean.TYPE, peeking),
        )
        clear(peeking = true)
        assertSame(page, field<Bitmap>("cardsPage"))
        clear(peeking = false)
        assertNull(field<Bitmap?>("cardsPage"))
    }

    @Test
    fun `a callback ahead of an overdue recheck does not strand a newer tap`() {
        frame()
        advance(5)
        frame(Color.GRAY)
        // The handler was occupied. A new callback runs before the timer.
        ShadowSystemClock.advanceBy(Duration.ofMillis(75))
        frame(Color.BLACK)
        frame()
        shadowOf(main).idle()
        assertEquals(0, latest?.first())
        advance(79)
        assertEquals(0, latest?.first())
        advance(1)
        assertEquals(255, latest?.first())
    }

    @Test
    fun `a usable post-draw image held just past the clear timeout needs no new surface`() {
        val clear = ScanSchedule.Clear(SystemClock.uptimeMillis())
        val clean = CoroutineScope(Dispatchers.Main.immediate).async { schedule.awaitClear(clear) }
        frame()
        advance(81)
        frame()
        advance(9)
        clear.drawnAt.complete(SystemClock.uptimeMillis())
        advance(63)
        frame(Color.BLACK)
        advance(7)
        assertFalse(clean.isCompleted)
        advance(1)
        assertTrue(clean.isCompleted)
        assertTrue(runBlocking { clean.await() })
        assertEquals(0, latest?.first())
    }

    @Test
    fun `a sparse final scroll step restarts the quiet window`() {
        fun strip(offset: Int) = frame { x, y ->
            x in 30..41 && (y + offset == 26 || y + offset == 31 || y + offset == 42)
        }
        strip(0)
        advance(80)
        strip(0)
        val before = latest
        advance(80)
        strip(2)
        assertTrue(FrameStability.meanDiff(before, latest) < 3.6)
        assertTrue(FrameStability.changedFraction(before, latest) < 0.015)
        assertEquals(-2, FrameStability.verticalShift(before, latest))
        val observed = runBlocking { schedule.await(0, -1) }
        assertEquals(SystemClock.uptimeMillis(), observed.motionAt)
    }

    @Test
    fun `a tap received before a frame survives the first motion sample`() {
        service.onTranslateNow()
        assertEquals("TRANSLATING", state)
        frame()
        advance(20)
        frame(Color.BLACK)
        advance(60)
        // The held page arrived 20 ms after the tap. It needs one quiet
        // interval from that arrival, not from the tap. No work has started.
        assertEquals(0, latest?.first())
        assertEquals("TRANSLATING", state)
        assertTrue(field<Boolean>("waitingForTapFrame"))
        assertEquals(0, field<Int>("busyDepth"))
    }
}
