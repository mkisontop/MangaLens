package app.mangalens.capture

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.ViewConfiguration
import android.view.WindowManager
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import androidx.core.view.doOnPreDraw
import app.mangalens.MainActivity
import app.mangalens.MangaLensApp
import app.mangalens.R
import app.mangalens.ocr.BalloonFinder
import app.mangalens.ocr.OcrEngine
import app.mangalens.gaps.LiftedPixels
import app.mangalens.gaps.ShadeWindow
import app.mangalens.overlay.GapClock
import app.mangalens.overlay.Hyphenation
import app.mangalens.overlay.OverlayController
import app.mangalens.overlay.RenderBubble
import app.mangalens.pipeline.AiFailure
import app.mangalens.pipeline.ScrollMatch
import app.mangalens.pipeline.TranslatePipeline
import app.mangalens.pipeline.UpgradeMerge
import app.mangalens.scroll.AutoScroller
import app.mangalens.scroll.ScrollPace
import app.mangalens.settings.AppSettings
import app.mangalens.settings.CaptureMode
import app.mangalens.settings.SettingsRepository
import app.mangalens.translate.CastBook
import app.mangalens.translate.GlossaryStore
import app.mangalens.translate.LlmHttp
import app.mangalens.translate.LocalPreviews
import app.mangalens.translate.PendingRead
import app.mangalens.translate.StoryContext
import app.mangalens.translate.TranslationCache
import app.mangalens.translate.TranslationService
import app.mangalens.translate.WorkMemory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Foreground service that owns the MediaProjection capture and drives the live
 * translation loop:
 *
 *   SCANNING --(screen stable)--> TRANSLATING --(done)--> SHOWING
 *      ^                                                     |
 *      +----------------(scroll / motion detected)-----------+
 *
 * While SHOWING, overlays sit on top of the page; any scroll clears them
 * instantly so the reader never sees misplaced text. Because overlays are
 * cleared before every capture, the OCR never sees our own English output.
 */
class ScreenCaptureService : Service(), OverlayController.Listener {

    companion object {
        const val ACTION_START = "app.mangalens.action.START"
        const val ACTION_STOP = "app.mangalens.action.STOP"
        const val ACTION_TRANSLATE_NOW = "app.mangalens.action.TRANSLATE_NOW"
        const val ACTION_TOGGLE_PAUSE = "app.mangalens.action.TOGGLE_PAUSE"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_RESULT_DATA = "resultData"

        private const val NOTIF_ID = 41
        private const val MOTION_THRESHOLD = 3.6

        /**
         * Share of the visible page that must differ from the page we
         * translated before it counts as a new page. Readers that turn on a
         * tap swap the page between two frames with no scroll to notice, and
         * the swap is often too gentle for [MOTION_THRESHOLD] — two comic
         * pages are mostly white, so the average difference stays low even
         * when the panels are entirely different.
         */
        private const val PAGE_CHANGE_FRACTION = 0.015

        /**
         * A deliberate slow scroll on a manhwa strip is the motion
         * [MOTION_THRESHOLD] cannot see: mostly-white content slides over
         * mostly-white content, so consecutive frames barely differ, while a
         * new balloon glides in under a card that still shows the previous
         * balloon's line. Row-profile alignment sees the slide directly, so
         * frames are also compared for vertical drift — against a reference
         * this many milliseconds old while scanning, and cumulatively against
         * the translated page while cards are up.
         */
        private const val SLOW_SCROLL_SAMPLE_MS = 420L

        /** Thumb rows of drift (~2% of the screen) that count as scrolling. */
        private const val SLOW_SCROLL_MIN_ROWS = 2

        /** Watches the auto-scroller even when it drags through a blank gutter. */
        private const val TICK_MS = 60L

        /** A look at one screen long enough for a phone's radio to have gone idle. */
        private const val LONG_LOOK_MS = 8_000L

        /**
         * How far (thumb mean difference) the live frame may have drifted
         * from the frame read ahead before that reading is thrown away.
         * Identical frames differ by capture noise only, well under one.
         */
        private const val PREPARED_MAX_DRIFT = 1.2

        /**
         * How long the cells a mask has just given up stay excluded. A card
         * is on screen a frame or two after it is placed and gone a frame
         * or two after it is cleared, and the capture sees each frame later
         * still; for that long the mask and the screen disagree, and the
         * cells that still show a card must not be read as the page having
         * changed.
         */
        private const val MASK_GRACE_MS = 300L

        /**
         * Passes a page change may cancel mid-stream, one after another,
         * before the next pass is left to finish. A region that never stops
         * changing — an animated banner, a video — trips the page-change
         * check as surely as a swap does, and left unchecked it would cancel
         * every pass, and the reader would never see a translation at all.
         * Two in a row is a reader skimming; from the third the pass runs
         * to the end, and the page is watched again once it has.
         *
         * The watch must not be the banner's to trip again, or it would
         * take down every finished pass within a frame, forever. What
         * keeps changing while the third pass runs is learned as restless
         * (see [learnRestless]) and judged no more, while a page turned
         * under the cards still changes far more than that, and is caught.
         *
         * Only a page seen to be replaced counts. A scroll is the reader
         * moving on, which no banner can pass for: it cancels a pass
         * whatever the count, and it starts the next stop with the full
         * budget again and nothing learned restless.
         */
        private const val MAX_MID_PASS_CANCELS = 2

        /**
         * How long after a cell is first seen to change it must be seen
         * changing again to be restless. A page turned by a tap changes each
         * cell once, or over a fade a good deal shorter than this; a banner
         * or a video keeps changing the same cells.
         */
        private const val RESTLESS_MS = 600L

        /**
         * How far a cell's grey must move between two frames to count as
         * changing, as [FrameStability.changedFraction] counts it.
         */
        private const val RESTLESS_DELTA = 16

        /**
         * How long an alert holds the status pill. It is shown once, so it
         * stays long enough to be read, whatever the loop does meanwhile.
         */
        private const val ALERT_MS = 6000L

        /** How long the pill says why the AI could not read a page. */
        private const val FAILURE_MS = 4500L

        /**
         * The pill for a page the AI could not read — or, when [partly],
         * could not finish: some of its lines made it onto the page first.
         */
        internal fun failurePill(cause: String, partly: Boolean): String =
            "⚠ AI couldn't ${if (partly) "finish" else "read"} this page — $cause"

        val running = MutableStateFlow(false)

        /**
         * Whether translation is paused, for the home screen: it offers
         * Resume instead of treating a paused session
         * as a running one.
         */
        val pausedState = MutableStateFlow(false)

        /** A model or language change must not replay wording from the previous reader. */
        internal fun readerChanged(before: AppSettings, after: AppSettings): Boolean =
            before.provider != after.provider || before.customUrl != after.customUrl ||
                before.model != after.model || before.effectiveModel() != after.effectiveModel() ||
                before.sourceLang != after.sourceLang || before.aiReasoning != after.aiReasoning ||
                before.aiVision != after.aiVision

        /** Changes to appearance or scrolling controls need no new AI request. */
        internal fun readChanged(before: AppSettings, after: AppSettings): Boolean =
            before.copy(
                textScale = after.textScale,
                bgOpacity = after.bgOpacity,
                autoScrollButton = after.autoScrollButton,
                scrollLevel = after.scrollLevel,
                smartScroll = after.smartScroll,
                darkGaps = after.darkGaps,
                gapShade = after.gapShade,
            ) != after

        /**
         * Whether the screen moved between two frames. While our own
         * painting is settling — [ownPaintSettling] — the difference is taken
         * only over the cells [mask] leaves: a card fading in or a streamed
         * line joining the page changes nothing outside the mask, while
         * a scroll moves the page around the cards as much as under them.
         * The rest of the time every cell counts, as it always has.
         */
        internal fun frameMoved(
            prev: IntArray?,
            thumb: IntArray,
            mask: BooleanArray?,
            ownPaintSettling: Boolean,
        ): Boolean = FrameStability.meanDiff(prev, thumb, if (ownPaintSettling) mask else null) > MOTION_THRESHOLD

        /**
         * How [thumb] differs from [base], the page as it was translated,
         * over the cells [mask] leaves to judge by.
         *
         * The page may have moved (slow scroll — cells shift, and the balloon
         * that matters most may slide in under a card, changing only masked
         * cells), or been replaced (tap-to-turn swap — cells change in
         * place). A move is looked for first: a scroll changes plenty of
         * cells too, and must never be taken for a replaced page, which only
         * so many passes may be cancelled for.
         *
         * The bar for a replaced page adapts to how much of the page our own
         * cards hide. On a dense page the cards cover most of the text — the
         * very cells a page swap changes hardest — so the comparison runs
         * over gutters and margins, where a real swap moves far fewer cells.
         * Demanding the full fraction there is how a tap-to-turn under
         * blanket coverage went unnoticed while the old page's cards sat on
         * the new page.
         */
        internal fun judgeAgainstShown(base: IntArray, thumb: IntArray, mask: BooleanArray?): PageCheck {
            if (kotlin.math.abs(FrameStability.verticalShift(base, thumb, mask)) >= SLOW_SCROLL_MIN_ROWS) {
                return PageCheck.SCROLLED
            }
            val cov = FrameStability.coverage(mask)
            val pageBar = PAGE_CHANGE_FRACTION * when {
                cov > 0.60 -> 0.30
                cov > 0.35 -> 0.60
                else -> 1.0
            }
            return if (FrameStability.changedFraction(base, thumb, mask) > pageBar) PageCheck.REPLACED else PageCheck.SAME
        }

        /**
         * The cells [mask] leaves that are restless as of [thumb], taken at
         * [now]: seen changing from the frame before, [prev], at least
         * [RESTLESS_MS] after [stirredAt] says they were first seen to. Cells
         * seen changing for the first time are noted there. Null when no cell
         * is restless yet.
         *
         * Frames are compared with each other, not with the page translated:
         * a turned page differs from that on every frame after the turn, but
         * it changes from one frame to the next only while it turns.
         */
        internal fun learnRestless(
            prev: IntArray?,
            thumb: IntArray,
            mask: BooleanArray?,
            stirredAt: LongArray,
            now: Long,
        ): BooleanArray? {
            if (prev == null || prev.size != thumb.size || stirredAt.size != thumb.size) return null
            var learned: BooleanArray? = null
            for (i in thumb.indices) {
                if (mask != null && i < mask.size && mask[i]) continue
                if (kotlin.math.abs(prev[i] - thumb[i]) <= RESTLESS_DELTA) continue
                val first = stirredAt[i]
                if (first == 0L) {
                    stirredAt[i] = now
                } else if (now - first >= RESTLESS_MS) {
                    (learned ?: BooleanArray(thumb.size).also { learned = it })[i] = true
                }
            }
            return learned
        }

        /**
         * Runs [action] on [handler]'s thread, the capture thread, after
         * whatever that thread is already doing; at once when this is that
         * thread, or when it has quit and nothing else will. The reader and
         * the frame buffers are torn down only this way: the capture thread
         * copies each frame straight out of the reader's buffer, and freeing
         * either under that copy is a native crash, not an exception.
         */
        internal fun onCaptureThread(handler: Handler?, action: () -> Unit) {
            val thread = handler?.looper?.thread
            if (handler == null || thread == null || !thread.isAlive || thread === Thread.currentThread() ||
                !handler.post(action)
            ) {
                action()
            }
        }
    }

    private enum class State { SCANNING, TRANSLATING, SHOWING }

    /** What a frame says about the page that was translated; see [judgeAgainstShown]. */
    internal enum class PageCheck { SAME, SCROLLED, REPLACED }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var settingsRepo: SettingsRepository

    @Volatile private var settings = AppSettings()

    /**
     * Whether [settings] holds what the reader saved yet, rather than the
     * defaults it starts as. The store is read off the main thread and the
     * capture can start first; a pass before then would see no key and
     * tell a reader who has one to add it. Main thread only.
     */
    private var settingsLoaded = false

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    @Volatile private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private lateinit var captureDispatcher: CoroutineDispatcher
    private val schedule = ScanSchedule(SystemClock::uptimeMillis)
    private var scanJob: Job? = null
    private var nextReadAt = 0L
    private var glidingAt = 0L
    private var pendingClear: ScanSchedule.Clear? = null
    private val draws = DrawWindow()

    private var controller: OverlayController? = null

    /** Dark gaps between panels; null until the projection starts. */
    private var shade: GapShadeController? = null
    private val ocr = OcrEngine()
    // lazy: these need a Context, which a Service only has after construction
    private val glossary by lazy { GlossaryStore(this) }
    private val cast by lazy { CastBook(this) }

    /**
     * Keeps each series' glossary, cast and story context to itself. Reading
     * several works in a sitting otherwise pools them, and the memory that
     * makes one story consistent then contradicts the next.
     */
    private val works by lazy { WorkMemory(this, glossary, cast) }
    private val previews = LocalPreviews()
    @Volatile private var sessionReader = lazy { newReader() }
    private val pipeline get() = sessionReader.value

    // Dropping the whole reader also isolates late callbacks from a cancelled
    // request. They may finish remembering a line, but only in the old cache.
    private fun newReader(): TranslatePipeline {
        val cache = TranslationCache()
        val translation = TranslationService(cache, glossary, cast)
        return TranslatePipeline(ocr, translation, cache, glossary, cast, previews)
    }

    private val frameLock = Any()
    private var latestBitmap: Bitmap? = null

    /** [latestBitmap]'s timestamp on the shade's clock. Guarded by [frameLock]. */
    private var latestBitmapAtMs = 0.0
    private class Frame(val bitmap: Bitmap, val atMs: Double, val thumb: IntArray)
    private var prevThumb: IntArray? = null

    /**
     * The page as it looked when we translated it — taken from the very
     * bitmap the pipeline processed, never from a later frame that may
     * already show something else. While overlays are up, every frame is
     * compared against this rather than against the frame before it: a
     * tap-to-turn swap produces one changed frame and then stillness, so
     * frame-to-frame differencing has a single chance to catch it and
     * cumulative comparison has every frame.
     */
    @Volatile private var shownThumb: IntArray? = null

    /**
     * The thumb cells our own overlays currently cover: the cards, and the
     * floating button with its status pill. All of it is captured along
     * with the page, so these cells show us, not the reader's content, and
     * every comparison excludes them. Maintained by [paintCards],
     * [clearCards] and the controls' own layout changes, so it is always
     * the truth about what is on screen — including the lines that stream
     * in mid-translation and a pill that comes and goes on its own —
     * and it keeps the cells just given up for [MASK_GRACE_MS], see
     * [setOverlayMask].
     */
    @Volatile private var overlayMask: BooleanArray? = null

    /** Bumped on every mask change, so a stale narrowing never lands. Main thread only. */
    private var maskEpoch = 0

    /**
     * The share of itself the page shows at on screen, wherever the
     * lettering paints nothing: below 1 while MangaLens's own veil is up
     * (see BubbleOverlayView.veiled), since the veil is captured along with
     * the page. Frames are divided by it, so everything downstream reads the
     * page as it is. Set on the main thread, read on the capture thread.
     */
    @Volatile private var screenLevel = 1f

    /** [screenLevel] as it was when the newest frame was read. Guarded by [frameLock]. */
    private var latestLevel = 1f

    /**
     * The pass already holds a private frame, read-only after unshading.
     * Share it with the overlay while the veil needs it, including a peek.
     * Never copy another full display on main before the first line.
     */
    private var cardsPage: Bitmap? = null

    // Reference for slow-scroll drift detection (capture thread only).
    private var slowRefThumb: IntArray? = null
    private var slowRefAt = 0L

    /** The newest frame's thumb, for judging whether a frame read ahead is still the one on screen. */
    @Volatile private var latestThumb: IntArray? = null

    /**
     * A frame grabbed and read ahead of the stability window: the page
     * analysis runs while the loop is still waiting to be sure the reader
     * has stopped. Main thread only; [preparing] mirrors it for the
     * capture thread, which must cancel it the moment the screen moves.
     */
    private class Prepared(
        val bitmap: Bitmap,
        /** The frame's thumbnail, taken as it was grabbed, to tell at once whether the screen has moved on. */
        val thumb: IntArray,
        val settings: AppSettings,
    ) {
        lateinit var job: Deferred<TranslatePipeline.Analysis>
        var image: Deferred<TranslatePipeline.PreparedRead?>? = null
        var earlyOcr: Deferred<OcrEngine.Result?>? = null
        // The pass needs the resulting stream, not its final answer.
        var readJob: Job? = null
        val started = CompletableDeferred<PendingRead?>()
    }

    private var prepared: Prepared? = null
    @Volatile private var preparing = false

    /**
     * Passes in flight, so a cancelled pass's late cleanup can never switch
     * the busy ring off under a newer pass. Main thread only.
     */
    private var busyDepth = 0

    // Reused frame buffers (capture thread only): the display feeds frames at
    // refresh rate, but scroll detection only needs ~12 fps, and allocating a
    // full-screen bitmap per frame melts batteries. One buffer holds the
    // latest complete frame; the other is being written.
    private var frameA: Bitmap? = null
    private var frameB: Bitmap? = null
    private val gate = FrameGate(ScanSchedule.FRAME_INTERVAL_MS)
    private val recheckRunnable = Runnable { recheck() }

    /**
     * A frame that arrived inside the interval, kept — not copied — until
     * the interval is up, when it is looked at unless a newer one has
     * arrived by then. Capture thread only.
     */
    private var heldImage: Image? = null
    private var heldAt = 0L

    @Volatile private var lastMotionAt = 0L

    /**
     * Passes cancelled by a replaced page since the reader last scrolled;
     * see [MAX_MID_PASS_CANCELS]. Written on the main thread only.
     */
    @Volatile private var midPassCancels = 0

    /**
     * The cells seen to keep changing while a pass was left to finish over
     * a page that would not stop changing (see [MAX_MID_PASS_CANCELS]): an
     * animated banner, a video. Every judgement of the page leaves them out,
     * as it leaves out our own overlays, until the reader scrolls. Written
     * on the capture thread only, see [forgetRestless].
     */
    @Volatile private var restless: BooleanArray? = null

    /**
     * When each cell was first seen changing while the current pass is left
     * to finish, and the page that pass translated: a new pass starts
     * learning afresh. Capture thread only; see [learnRestless].
     */
    private var stirredAt: LongArray? = null
    private var stirredFor: IntArray? = null


    /**
     * Until when our own painting or clearing is still settling on screen.
     * Meanwhile frame differencing looks only past the overlays (see
     * [frameMoved]). A new stop never inherits this delay.
     */
    @Volatile private var suppressUntil = 0L
    @Volatile private var state = State.SCANNING
    @Volatile private var paused = false

    private var translateJob: Job? = null
    // Read-ahead can start before translateJob exists, so it isn't a
    // child of that job. Keep its cancellation handle after adoption.
    private var adoptedRead: Job? = null
    private var waitingForTapFrame = false

    /** The alert last shown, so the same one is not shown again; see [showAlert]. Main thread only. */
    private var alerted: String? = null

    /** Uptime until which an alert holds the pill; see [setPill]. Main thread only. */
    private var alertUntil = 0L

    private var lastShown: List<RenderBubble> = emptyList()

    /**
     * The scroll signature of the frame [lastShown] was lettered for, so the
     * next stop can carry those cards across a measured scroll; null when
     * unknown. Main thread only.
     */
    private var shownOn: ScrollMatch? = null
    private var capW = 0
    private var capH = 0

    /** Translation passes finished so far: auto-scroll waits on the next one when stops are translated. */
    private var passes = 0

    private var autoScroller: AutoScroller? = null

    /** What auto-scroll sees of the screen and of translation. Main thread, but for [balloons]. */
    private val scrollPage = object : AutoScroller.Page {
        override fun size(): Pair<Int, Int> = capW to capH

        override fun obstacles(): List<Rect> = controller?.overlayExclusions() ?: emptyList()

        override fun thumb(): IntArray? = latestThumb

        override fun mask(): BooleanArray? = overlayMask

        override fun holding(): Boolean = controller?.menuOpen == true

        override suspend fun balloons(): List<Rect>? {
            val s = settings
            val exclusions = controller?.overlayExclusions() ?: emptyList()
            return withContext(Dispatchers.Default) {
                val bmp = grabFrame()?.bitmap ?: return@withContext null
                try {
                    BalloonFinder.analyze(
                        bmp, (bmp.height * s.ignoreTopPct).toInt(), (bmp.height * s.ignoreBottomPct).toInt(), exclusions,
                    ).balloons.map { it.box }
                } finally {
                    bmp.recycle()
                }
            }
        }

        override fun translating(): Boolean =
            !paused && settings.mode == CaptureMode.AUTO && LlmHttp.setupNeeded(settings) == null

        override fun passes(): Int = passes

        override fun englishBelow(y: Int): Int =
            if (state != State.SHOWING) 0 else lastShown.filter { it.box.centerY() > y }.sumOf { it.translated.length }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        settingsRepo = SettingsRepository(this)
        scope.launch {
            settingsRepo.flow.collect { s ->
                // A new key gets its own verdict, even when it is the same
                // words the old key earned.
                if (s.apiKey != settings.apiKey || s.provider != settings.provider) alerted = null
                val changed = settingsLoaded && readChanged(settings, s)
                val resetReader = changed && readerChanged(settings, s)
                val modeChanged = settings.mode != s.mode
                if (s.fastPreview && (!settings.fastPreview || settings.sourceLang != s.sourceLang)) {
                    scope.launch(Dispatchers.Default) { previews.warm(s.sourceLang) }
                }
                settings = s
                settingsLoaded = true
                if (changed) {
                    // A read and all its requests belong to one configuration.
                    takeDown()
                    if (resetReader) {
                        StoryContext.reset()
                        sessionReader = lazy { newReader() }
                    }
                    lastShown = emptyList()
                    shownOn = null
                    draws.clear()
                }
                controller?.bubbleView?.let { v ->
                    v.textScale = s.textScale
                    v.bgOpacity = s.bgOpacity
                }
                applyShadeSettings()
                controller?.setManual(s.mode == CaptureMode.MANUAL)
                if (modeChanged && running.value) updateNotification()
                controller?.setScrollButtonShown(s.autoScrollButton)
                autoScroller?.let { a ->
                    a.level = s.scrollLevel
                    a.smart = s.smartScroll
                }
                updateVeil()
                scheduleScan()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                pausedState.value = paused
                val code = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
                if (code != Activity.RESULT_OK || data == null) {
                    stopSelf()
                } else {
                    startAsForeground()
                    startProjection(code, data)
                }
            }
            ACTION_STOP -> stopSelf()
            ACTION_TRANSLATE_NOW -> onTranslateNow()
            ACTION_TOGGLE_PAUSE -> onTogglePause()
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        ServiceCompat.startForeground(
            this,
            NOTIF_ID,
            buildNotification(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        )
    }

    private fun startProjection(code: Int, data: Intent) {
        if (projection != null) return
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val mp = try {
            mpm.getMediaProjection(code, data)
        } catch (e: Exception) {
            null
        }
        if (mp == null) {
            stopSelf()
            return
        }
        projection = mp
        val thread = HandlerThread("mangalens-capture").also { it.start() }
        captureThread = thread
        captureHandler = Handler(thread.looper).also {
            captureDispatcher = it.asCoroutineDispatcher().immediate
        }
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                scope.launch { stopSelf() }
            }
        }, captureHandler)
        setupDisplay()
        pipeline.warm(settings)
        // The hyphenation patterns load here, not on the UI thread when the
        // first long word is lettered.
        scope.launch(Dispatchers.Default) { Hyphenation.warm() }
        controller = OverlayController(this, this).also { it.attach() }
        controller?.bubbleView?.let { v ->
            v.textScale = settings.textScale
            v.bgOpacity = settings.bgOpacity
        }
        controller?.setManual(settings.mode == CaptureMode.MANUAL)
        controller?.setScrollButtonShown(settings.autoScrollButton)
        autoScroller = AutoScroller(
            scope = scope,
            handler = Handler(mainLooper),
            touchSlop = ViewConfiguration.get(this).scaledTouchSlop,
            density = resources.displayMetrics.density,
            page = scrollPage,
            listener = object : AutoScroller.Listener {
                override fun onRunningChanged(running: Boolean) {
                    controller?.setAutoScrolling(running)
                }

                override fun say(text: String, ms: Long) = answer(text, ms)
            },
        ).also {
            it.level = settings.scrollLevel
            it.smart = settings.smartScroll
        }
        controller?.onFootprintChanged = { refreshOverlayMask() }
        val shadeController = GapShadeController(
            captureHandler = captureHandler ?: Handler(thread.looper),
            restFrame = {
                synchronized(frameLock) { latestBitmap to latestLevel }.let { (bitmap, level) ->
                    bitmap?.let { b ->
                        val px = BitmapPixels(b, capW, capH)
                        if (level < 0.999f) LiftedPixels(px, 1f / level) else px
                    }
                }
            },
            onProblem = { message ->
                setPill(message, 3500)
                // it has switched itself off: the menu and the settings must say so
                scope.launch { settingsRepo.setDarkGaps(false) }
            },
        )
        controller?.let { shadeController.attach(it.shadeLayer) }
        shade = shadeController
        controller?.bubbleView?.let { v ->
            v.onVeilChanged = {
                screenLevel = v.screenLevel
                // The lettering's window moved or changed strength: the shade is drawn in it.
                applyShadeSettings()
            }
        }
        updateVeil()
        refreshOverlayMask()
        applyShadeSettings()
        // The session starts unattributed before anything reads ahead with
        // the glossary, the cast or the story so far.
        works.startNewWork()
        running.value = true
        startTicker()
        scheduleScan()
        setPill(
            if (settings.mode == CaptureMode.AUTO) "Hands-free · Stop scrolling to translate"
            else "Tap the cat to translate this page",
            2600,
        )
    }

    private fun displaySize(): Triple<Int, Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            Triple(b.width(), b.height(), resources.configuration.densityDpi)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Triple(dm.widthPixels, dm.heightPixels, dm.densityDpi)
        }
    }

    private fun setupDisplay() {
        val (w, h, dpi) = displaySize()
        capW = w
        capH = h
        pendingClear = null
        nextReadAt = 0L
        maskEpoch++
        overlayMask = currentOverlayMask()
        // Three buffers: one may be held across the frame interval (see
        // [FrameGate]), one is being acquired, and the display always has
        // one left to draw into.
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        val old = imageReader
        imageReader = reader
        // The handover is ordered before the new reader's callbacks. A
        // callback already copying from the old surface can finish safely.
        releaseFrameBuffers()
        onCaptureThread(captureHandler) { runCatching { old?.close() } }
        reader.setOnImageAvailableListener({ r -> onFrame(r) }, captureHandler)
        val vd = virtualDisplay
        if (vd == null) {
            virtualDisplay = projection?.createVirtualDisplay(
                "mangalens",
                w, h, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                captureHandler
            )
        } else {
            // Android 14+ allows only one createVirtualDisplay per projection,
            // so rotations are handled by resizing the existing one.
            vd.resize(w, h, dpi)
            vd.surface = reader.surface
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (projection == null) return
        val (w, h, _) = displaySize()
        if (w != capW || h != capH) {
            takeDown()
            shownOn = null
            setupDisplay()
            applyShadeSettings()
            scheduleScan()
        }
    }

    /** Runs on the capture HandlerThread. */
    private fun onFrame(reader: ImageReader) {
        if (reader !== imageReader) return
        // Stop and rotation close the reader on this thread, so never under a
        // frame being copied, but a callback queued before the close still
        // arrives for the closed reader, which throws rather than returning
        // null. The frame is simply over.
        val image = try {
            reader.acquireLatestImage()
        } catch (_: IllegalStateException) {
            null
        } ?: return
        arrived(image)
    }

    /** The gate owns the image now, including while a frame waits. */
    private fun arrived(image: Image) {
        val now = SystemClock.uptimeMillis()
        schedule.pending(now)
        // The dark gaps follow the page frame by frame, not at the loop's pace below.
        shade?.onFrame(image, screenLevel)
        when (gate.arrival(now)) {
            FrameGate.Action.PROCESS -> {
                dropHeld()
                process(image, now)
            }
            FrameGate.Action.HOLD_AND_SCHEDULE -> {
                hold(image, now)
                captureHandler?.postDelayed(recheckRunnable, gate.delayFor(now))
            }
            FrameGate.Action.HOLD -> hold(image, now)
        }
    }

    /**
     * The interval since the last frame looked at is up: the frame held
     * meanwhile — or a newer one, if the reader has one — is looked at now.
     * Runs on the capture HandlerThread.
     */
    private fun recheck() {
        val newer = try {
            imageReader?.acquireLatestImage()
        } catch (_: IllegalStateException) {
            null
        }
        val now = SystemClock.uptimeMillis()
        val image: Image
        val arrivedAt: Long
        if (newer != null) {
            dropHeld()
            image = newer
            arrivedAt = now
            schedule.pending(now)
        } else {
            image = heldImage ?: run {
                gate.recheckIdle()
                return
            }
            heldImage = null
            arrivedAt = heldAt
        }
        when (gate.recheck(now)) {
            FrameGate.Action.PROCESS -> process(image, arrivedAt)
            // A frame arrived and was looked at just before this fired; this
            // one is newer still, so it waits its turn rather than going.
            else -> {
                hold(image, arrivedAt)
                captureHandler?.postDelayed(recheckRunnable, gate.delayFor(now))
            }
        }
    }

    /** Keeps [image] as the newest frame of the current interval, releasing the one held before. */
    private fun hold(image: Image, arrivedAt: Long) {
        dropHeld()
        heldImage = image
        heldAt = arrivedAt
    }

    private fun dropHeld() {
        heldImage?.let { runCatching { it.close() } }
        heldImage = null
    }

    /**
     * Looks at one frame, which arrived at [now]: keeps it as the newest
     * frame for the next pass to grab, and judges whether the screen moved
     * or the page changed. Runs on the capture HandlerThread; closes [image].
     */
    private fun process(image: Image, now: Long) {
        var sampled: IntArray? = null
        try {
            val level = screenLevel
            // when this frame was on the screen, on the dark gaps' clock: what was drawn over it then is what it carries
            val shownAtMs = GapClock.frameMs(image.timestamp)
            val bmp = imageToBitmap(image)
            val thumb = FrameStability.grayThumb(bmp, capW, capH)
            if (level != 1f) FrameStability.lift(thumb, 1f / level)
            // Our own dark gaps are in the capture; the detectors below were written for a
            // page with white ones, so the thumbnail is made to read as the page would.
            shade?.correctThumb(thumb, capW, capH, shownAtMs)
            // Publish the exact same captured image, shade time and motion
            // baseline together. A concurrent auto-scroll probe also grabs
            // frames and must never overwrite a translation's shade time.
            synchronized(frameLock) {
                latestBitmap = bmp
                latestLevel = level
                latestBitmapAtMs = shownAtMs
                latestThumb = thumb
            }
            val mask = overlayMask
            // Our own painting and clearing is motion too, as far as
            // frame-to-frame differencing can tell. For the moments around
            // it the difference is taken past the cells our overlays cover,
            // so a card fading in cannot pass for a scroll. Every card is in
            // the mask from the moment it is painted and for a while after it
            // is cleared. The check used to sit these moments out altogether,
            // and the page repaints each time the model streams an item.
            // For as long as a stream lasted there was then no motion check
            // at all, and cards stayed painted over a page that had moved.
            val prev = prevThumb
            val moved = frameMoved(prev, thumb, mask, ownPaintSettling = now < suppressUntil)
            prevThumb = thumb
            sampled = thumb
            if (moved) {
                slowRefThumb = thumb
                slowRefAt = now
                scrolled(now)
                return
            }
            // Slow scrolls hide from frame differencing, so drift is measured
            // over a longer baseline: whatever this sampled check misses while
            // cards are up, the cumulative check below accumulates. It looks
            // only past the mask, so our own painting never reads as drift.
            val ref = slowRefThumb
            val refresh = now - slowRefAt >= SLOW_SCROLL_SAMPLE_MS
            // A final small step can be the only image before a short
            // stability window closes. Check it against the long baseline.
            if (ref != null && (state == State.SCANNING || refresh) &&
                kotlin.math.abs(FrameStability.verticalShift(ref, thumb, mask)) >= SLOW_SCROLL_MIN_ROWS
            ) {
                slowRefThumb = thumb
                slowRefAt = now
                scrolled(now)
                return
            }
            if (ref == null || refresh) {
                slowRefThumb = thumb
                slowRefAt = now
            }
            // The page is compared against the page we translated, from the
            // moment it is grabbed until its cards come down. The comparison
            // excludes exactly the cells we paint, so it runs through every
            // paint, and a page turned mid-stream is caught at once rather
            // than when the stream ends.
            val current = state
            if (current == State.SCANNING) return
            val base = shownThumb ?: return
            if (current == State.TRANSLATING && midPassCancels >= MAX_MID_PASS_CANCELS) {
                // The page is not judged while this pass runs to the end, and
                // what keeps changing meanwhile is what spent the budget.
                val stirred = stirredAt?.takeIf { stirredFor === base }
                    ?: LongArray(base.size).also {
                        stirredAt = it
                        stirredFor = base
                    }
                learnRestless(prev, thumb, mask, stirred, now)?.let { restless = FrameStability.union(restless, it) }
            }
            when (judgeAgainstShown(base, thumb, FrameStability.union(mask, restless))) {
                PageCheck.SCROLLED -> scrolled(now)
                PageCheck.REPLACED -> if (current == State.SHOWING || midPassCancels < MAX_MID_PASS_CANCELS) {
                    lastMotionAt = now
                    scope.launch { onMotion(pageChanged = true) }
                }
                PageCheck.SAME -> Unit
            }
        } catch (_: IllegalStateException) {
            return
        } finally {
            runCatching { image.close() }
            sampled?.let { schedule.sampled(it, now, moved = lastMotionAt == now) }
        }
    }

    /**
     * Copies the frame into one of two reused buffers (stride-padded width;
     * cropped only when a translation pass actually grabs it).
     */
    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val strideW = plane.rowStride / plane.pixelStride
        val current = synchronized(frameLock) { latestBitmap }
        var target = if (current === frameA && frameA != null) frameB else frameA
        if (target == null || target.width != strideW || target.height != image.height) {
            target?.recycle()
            target = Bitmap.createBitmap(strideW, image.height, Bitmap.Config.ARGB_8888)
            if (current === frameA && frameA != null) frameB = target else frameA = target
        }
        plane.buffer.rewind()
        target.copyPixelsFromBuffer(plane.buffer)
        return target
    }

    /**
     * Serialized onto the capture thread so a buffer is never freed
     * mid-write. What the frames taught about the screen goes with them.
     */
    private fun releaseFrameBuffers() {
        onCaptureThread(captureHandler) {
            captureHandler?.removeCallbacks(recheckRunnable)
            dropHeld()
            gate.reset()
            schedule.reset()
            synchronized(frameLock) {
                latestBitmap = null
                latestThumb = null
            }
            frameA?.recycle()
            frameB?.recycle()
            frameA = null
            frameB = null
            prevThumb = null
            slowRefThumb = null
            slowRefAt = 0L
            forgetRestless()
        }
    }

    /**
     * The reader moved the page, as a frame at [now] shows. Capture thread.
     * Between stops there is usually nothing to take down, and no reason to
     * wake the main thread for every frame of a scroll. The exceptions are
     * a frame being read ahead, and a count of cancelled passes for the
     * scroll to wipe.
     */
    private fun scrolled(now: Long) {
        // Moving on after a long look at one screen: the radio has likely
        // dropped to idle, and waking it costs the next request a few
        // hundred milliseconds on mobile data. It wakes now, during the
        // scroll, instead.
        if (now - lastMotionAt >= LONG_LOOK_MS) pipeline.warm(settings, afterIdle = true)
        lastMotionAt = now
        // What never stopped changing moved with the page, or off it.
        forgetRestless()
        if (state != State.SCANNING || preparing || midPassCancels > 0) scope.launch { onMotion() }
    }

    /** Forgets the cells learned [restless], and what was learning them. Capture thread only. */
    private fun forgetRestless() {
        restless = null
        stirredAt = null
        stirredFor = null
    }

    /**
     * The screen moved, or — [pageChanged] — the page under the cards is no
     * longer the page they were written for. Main thread only.
     */
    private fun onMotion(pageChanged: Boolean = false) {
        // A scroll is the reader moving on, which a region that never stops
        // changing cannot pass for. Whatever stop comes next gets the full
        // budget of page-change cancels again.
        if (!pageChanged) midPassCancels = 0
        if (waitingForTapFrame) return
        when (state) {
            State.TRANSLATING -> {
                if (pageChanged) midPassCancels++
                takeDown()
                setPill(null)
            }
            State.SHOWING -> {
                takeDown()
                setPill(null)
            }
            // Between stops the only thing left to throw away is a frame
            // read ahead, which the screen no longer shows.
            State.SCANNING -> if (!pageChanged) {
                scanJob?.cancel()
                discardPrepared()
            }
        }
        scheduleScan()
    }

    /**
     * Back to scanning from wherever the loop is: the pass stops, a frame
     * read ahead is dropped, and the cards come down with the page they
     * were written for. A step with nothing to do does nothing: a frame is
     * read ahead only while scanning, and a pass has ended by the time its
     * cards show. Main thread only.
     */
    private fun takeDown() {
        scanJob?.cancel()
        waitingForTapFrame = false
        // Settings can already describe the next pass, including previews
        // being turned off while a draft is visible.
        if (state == State.TRANSLATING) setPill(null)
        cancelTranslation()
        discardPrepared()
        state = State.SCANNING
        shownThumb = null
        clearCards()
    }

    private fun cancelTranslation() {
        translateJob?.cancel()
        // A cancelled pass may still be unwinding OCR or a synchronous
        // render. Don't let an old request use the radio until finally.
        adoptedRead?.cancel()
        adoptedRead = null
    }

    private fun pushBusy() {
        busyDepth++
        // A spinning control alone produces a full display capture every
        // vsync. On a high-refresh tablet it can put another image in the
        // hold slot on *every* hop from awaitSample back to main. Show the
        // arc immediately but don't animate until the last frame check.
        controller?.setBusy(true, sweep = false)
    }

    private fun popBusy() {
        busyDepth--
        if (busyDepth <= 0) {
            busyDepth = 0
            controller?.setBusy(false)
        }
    }

    /**
     * Paints cards and records the cells they cover, in one step — the mask
     * must never describe cards other than the ones actually on screen.
     * That includes the lines painted mid-pass as they stream in: left
     * unrecorded, their static pixels would count as the page not having
     * changed, and the balloon that slid in under one would never be
     * noticed. Main thread only.
     */
    private fun paintCards(bubbles: List<RenderBubble>, frame: Bitmap? = null) {
        val view = controller?.bubbleView ?: return
        // A failed read can withdraw the last preview. A tap just then
        // must still wait for the captured overlay to disappear.
        if (bubbles.isEmpty() && view.hasBubbles()) return clearCards()
        if (frame != null) cardsPage = frame.takeIf { view.veil > 0f && bubbles.isNotEmpty() }
        view.setBubbles(bubbles, cardsPage)
        setOverlayMask(currentOverlayMask())
    }

    /**
     * Veils the page while MangaLens is awake and the reader wants no
     * ghosts (see BubbleOverlayView.veiled). Frames are read through the
     * veil from the next one on; the one or two the screen takes to catch
     * up change all over like a scroll does, which only restarts the wait
     * for the page to settle. Main thread only.
     */
    private fun updateVeil() {
        val view = controller?.bubbleView ?: return
        view.veiled = !paused && settings.noGhosts
        screenLevel = view.screenLevel
        if (view.veil <= 0f) cardsPage = null
    }

    /** Clears cards and the mask that described them. Main thread only. */
    private fun clearCards(peeking: Boolean = false) {
        if (!peeking) cardsPage = null
        val view = controller?.bubbleView ?: return
        if (view.hasBubbles() || view.debugStrokeRects().isNotEmpty()) {
            // A captured card can outlive clear(). Wait for the redraw and
            // an image newer than it, even on a static tap-to-turn page.
            val clear = ScanSchedule.Clear(SystemClock.uptimeMillis())
            pendingClear = clear
            view.doOnPreDraw {
                view.post {
                    clear.drawnAt.complete(SystemClock.uptimeMillis())
                    view.postInvalidateOnAnimation()
                }
            }
        }
        view.clear()
        setOverlayMask(currentOverlayMask())
    }

    /** The floating controls moved, or the pill came, went or was re-measured. Main thread only. */
    private fun refreshOverlayMask() {
        setOverlayMask(currentOverlayMask())
        // The floating controls sit still while the page moves: the dark gaps must not follow them.
        controller?.let { shade?.setExclusions(it.overlayExclusions()) }
    }

    /** Pushes the dark-gap settings, and the screen's size, to the shade; and the touch watch that anticipates a scroll. */
    private fun applyShadeSettings() {
        val s = settings
        val c = shade ?: return
        val on = s.darkGaps && projection != null
        // The top band is the browser's bar and the status bar. The bottom band exists for OCR; to the
        // shade it would only leave a strip of white across real content, so the shade has none.
        // The shade is drawn in the lettering's window, and can be no darker than that window can show.
        val cap = ShadeWindow.cap(controller?.bubbleView?.windowAlpha ?: 1f)
        c.configure(on, s.gapShade, cap, capW, capH, (capH * s.ignoreTopPct).toInt(), 0)
        controller?.watchTouches(on) { shade?.arm() }
    }

    /** The cells under the cards on screen, if any, and under the floating controls. */
    private fun currentOverlayMask(): BooleanArray? {
        val rects = ArrayList<Rect>()
        controller?.let { c ->
            if (c.bubbleView.hasBubbles()) rects.addAll(c.bubbleView.placedRects())
            rects.addAll(c.bubbleView.debugStrokeRects())
            rects.addAll(c.overlayExclusions())
        }
        return if (rects.isEmpty() || capW <= 0 || capH <= 0) null else FrameStability.mask(rects, capW, capH)
    }

    /**
     * Records what our overlays cover. The cells the previous mask covered
     * and this one does not stay excluded for [MASK_GRACE_MS] more: the
     * screen catches up with a change a few frames after it is made, and
     * until it has, those cells still show the card or pill that was there
     * — which, compared against the translated page, looks exactly like
     * the page having changed. Main thread only.
     */
    private fun setOverlayMask(current: BooleanArray?) {
        val previous = overlayMask
        val epoch = ++maskEpoch
        overlayMask = FrameStability.union(previous, current)
        if (previous == null) return
        scope.launch {
            delay(MASK_GRACE_MS)
            if (maskEpoch == epoch) overlayMask = current
        }
    }

    /** Only the auto-scroller needs polling. Stops are driven by [schedule]. */
    private fun startTicker() {
        scope.launch {
            while (isActive) {
                delay(TICK_MS)
                if (paused || settings.mode == CaptureMode.MANUAL) continue
                val now = SystemClock.uptimeMillis()
                if (autoScroller?.moving == true) {
                    // A blank gutter can glide without any changed cells.
                    pipeline.warm(settings, afterIdle = now - lastMotionAt >= LONG_LOOK_MS)
                    glidingAt = now
                    lastMotionAt = now
                    scanJob?.cancel()
                    if (state != State.SCANNING || preparing || midPassCancels > 0) onMotion()
                } else if (state == State.SCANNING) {
                    if (now - lastMotionAt < 200) pipeline.warm(settings)
                    scheduleScan()
                }
            }
        }
    }

    /** One automatic stop. Local analysis, AI read and paint have distinct deadlines. */
    private fun scheduleScan() {
        if (scanJob?.isActive == true || !settingsLoaded || paused || projection == null ||
            settings.mode == CaptureMode.MANUAL || state != State.SCANNING || autoScroller?.moving == true
        ) return
        val pass = settings
        scanJob = scope.launch {
            awaitClear()
            val aiAt = ScanSchedule.aiReadMs(pass.stabilityMs)
            val readAt = if (pipeline.readsAiFirst(pass)) aiAt else pass.stabilityMs
            val candidate = awaitSample(readAt, nextReadAt)
            if (autoScroller?.moving == true || state != State.SCANNING) return@launch
            val now = SystemClock.uptimeMillis()
            if (candidate.settled(now, pass.stabilityMs, glidingAt)) {
                startTranslate(auto = true, settled = candidate)
                return@launch
            }
            if (!preparing && LlmHttp.setupNeeded(pass) == null) {
                // Starting on every step of a slow fling would waste more
                // than we save. Never defer the actual settled pass.
                nextReadAt = now + ScanSchedule.READ_AHEAD_SPACING_MS
                startPrepare(pass)
            }
            if (readAt < pass.stabilityMs && preparing) {
                val current = awaitSample(readAt)
                if (autoScroller?.moving == true) return@launch
                prepared?.let { p ->
                    if (stillOnScreen(p.thumb, current.thumb)) startPreparedRead(p, readAt, current)
                    else discardPrepared()
                }
            }
            val settled = awaitSample(pass.stabilityMs)
            if (autoScroller?.moving != true && state == State.SCANNING) startTranslate(auto = true, settled = settled)
        }
    }

    /**
     * No assumption about how quickly a cleared overlay disappears from
     * the projection. An app-only capture may coalesce the redraw entirely,
     * so ask the existing display for a fresh surface on a bounded timeout.
     */
    private suspend fun awaitClear() {
        val clear = pendingClear ?: return
        val fresh = withContext(captureDispatcher) {
            schedule.awaitClear(clear).also { clean ->
                if (clean) {
                    slowRefThumb = latestThumb
                    slowRefAt = SystemClock.uptimeMillis()
                }
            }
        }
        if (pendingClear !== clear) return
        if (!fresh) {
            setupDisplay()
            applyShadeSettings()
            return
        }
        pendingClear = null
        maskEpoch++
        overlayMask = currentOverlayMask()
    }

    private suspend fun awaitSample(ms: Int, allowReadAt: Long? = null): ScanSchedule.Sample {
        val floor = glidingAt
        while (true) {
            val current = withContext(captureDispatcher) {
                schedule.await(ms, -1, allowReadAt, movedUntil = floor)
            }
            // A tap can enter the hold slot on the hop back to main.
            if (schedule.isCurrent(current)) return current
        }
    }

    /** Prepare only on the device. No request or story update on this deadline. */
    private suspend fun startPrepare(pass: AppSettings) {
        if (controller?.bubbleView?.hasBubbles() == true || pendingClear != null) return
        val exclusions = controller?.overlayExclusions() ?: emptyList()
        preparing = true
        val frame = copyForRead() ?: run {
            preparing = false
            return
        }
        val bmp = frame.bitmap
        val p = Prepared(bmp, frame.thumb, pass)
        if (pipeline.readsAiFirst(pass)) {
            p.image = scope.async(Dispatchers.Default) { pipeline.prepareRead(bmp, pass) }
            p.earlyOcr = startRecognition(bmp, pass)
        }
        p.job = scope.async(Dispatchers.Default) { pipeline.analyze(bmp, pass, exclusions) }
        prepared = p
    }

    private fun startRecognition(bmp: Bitmap, pass: AppSettings): Deferred<OcrEngine.Result?>? {
        if (!pipeline.earlyGemini(pass)) return null
        return scope.async(Dispatchers.Default) { pipeline.recognizeEarly(bmp, pass) }
    }

    /**
     * Cancelling ML Kit's await does not cancel the native reader. If it was
     * interrupted, let Android free the bitmap once the reader drops its
     * reference. A timer cannot make an explicit recycle safe in that case.
     */
    private fun canRecycleAfterOcr(job: Deferred<OcrEngine.Result?>?): Boolean {
        if (job == null || job.isCompleted && !job.isCancelled) return true
        job.cancel()
        return false
    }

    /** Lifting a full display through the veil and shade can take a frame. */
    private suspend fun copyForRead(): Frame? = withContext(Dispatchers.Default) {
        grabFrame()?.also { shade?.unshade(it.bitmap, it.atMs) }
    }

    /** The AI-first strip read starts independently of the local job. */
    private fun startPreparedRead(p: Prepared, quietMs: Int, settled: ScanSchedule.Sample?) {
        if (p.readJob != null || !pipeline.readsAiFirst(p.settings)) return
        p.readJob = scope.launch(Dispatchers.Default) {
            val image = p.image?.await()
            val live = settled?.takeIf(schedule::isCurrent)
                ?: withContext(captureDispatcher) { schedule.await(quietMs, -1) }
            if (isActive && !p.job.isCancelled && !readChanged(p.settings, settings) && stillOnScreen(p.thumb, live.thumb)) {
                works.beginPass(System.currentTimeMillis())
                p.started.complete(pipeline.startRead(p.bitmap, p.settings, this, image))
            }
        }.also { job ->
            job.invokeOnCompletion { p.started.complete(null) }
        }
    }

    /** Drops the frame read ahead, if any. Main thread only. */
    private fun discardPrepared() {
        val p = prepared
        prepared = null
        preparing = false
        if (p != null) abandon(p)
    }

    /**
     * Gives up a frame read ahead. Its analysis and its AI read stop, and
     * the frame is freed once nothing can still be looking at it. The read
     * does not stop with its analysis, since it runs in a sibling job, and
     * nobody else will cancel it. Left running, it streams on to the end,
     * spends the rate limit on racing requests, and teaches the glossary
     * and cast from a page nobody reads. Main thread only.
     */
    private fun abandon(p: Prepared) {
        p.job.cancel()
        p.image?.cancel()
        p.readJob?.cancel()
        if (!canRecycleAfterOcr(p.earlyOcr)) return
        scope.launch {
            // Neither cancellation nor a fixed delay proves a synchronous
            // image encode has returned. Wait until all owners let go.
            p.job.join()
            p.image?.join()
            p.readJob?.join()
            retireLater(p.bitmap)
        }
    }

    /**
     * Whether the frame read ahead is still what the screen shows, judged
     * over the cells our own overlays do not cover — the button's busy ring
     * and whatever the pill says, which must not count — nor the cells seen
     * never to stop changing ([restless]), which would throw away every
     * frame read ahead. Drift is measured two ways, as a page change is: by
     * how far the cells moved on average, which a scroll makes obvious, and
     * by how many moved at all, which a tap-to-turn between two
     * mostly-white pages does and the average hides.
     */
    private fun stillOnScreen(read: IntArray, live: IntArray?): Boolean {
        if (read === live) return true
        val mask = FrameStability.union(overlayMask, restless)
        return FrameStability.meanDiff(read, live, mask) <= PREPARED_MAX_DRIFT &&
            FrameStability.changedFraction(read, live, mask) <= PAGE_CHANGE_FRACTION &&
            kotlin.math.abs(FrameStability.verticalShift(read, live, mask)) < SLOW_SCROLL_MIN_ROWS
    }

    /**
     * [lastShown], moved to where the scroll since it was lettered put its
     * lettering on [frame]; empty when that scroll is not known.
     */
    private fun carry(frame: Bitmap): List<RenderBubble> {
        val before = shownOn ?: return emptyList()
        if (lastShown.isEmpty()) return emptyList()
        val now = pipeline.signatureOf(frame) ?: return emptyList()
        val d = now.scrolledFrom(before) ?: return emptyList()
        val ignoreTop = (frame.height * settings.ignoreTopPct).toInt()
        val ignoreBottom = (frame.height * settings.ignoreBottomPct).toInt()
        return CardCarry.carried(lastShown, -d, frame.height, ignoreTop, ignoreBottom) { box ->
            now.keeps(before, d, box.top, box.bottom)
        }
    }

    /**
     * Hands over the frame read ahead, or null when there is none. The
     * caller owns it from here, and must adopt or [abandon] it however it
     * ends. Main thread only.
     */
    private fun takePrepared(): Prepared? {
        val p = prepared ?: return null
        prepared = null
        preparing = false
        if (p.job.isCancelled || readChanged(p.settings, settings)) {
            abandon(p)
            return null
        }
        return p
    }

    /**
     * Frees a frame whose reading was cut short. The recognizer may still
     * be looking at the pixels for a moment after its coroutine is
     * cancelled, so the memory is given back a little later rather than
     * from under it.
     */
    private fun retireLater(bmp: Bitmap) {
        scope.launch {
            delay(1500)
            if (bmp !== cardsPage) runCatching { bmp.recycle() }
        }
    }

    private fun startTranslate(auto: Boolean, settled: ScanSchedule.Sample? = null) {
        if (state == State.TRANSLATING || !settingsLoaded) return
        val settings = this.settings
        val pipeline by sessionReader
        val quietMs = ScanSchedule.quietMs(auto, settings.stabilityMs)
        if (!auto) {
            scanJob?.cancel()
            if (prepared == null) preparing = false
            // A completed pass can still be waiting on its diagnostic draw.
            cancelTranslation()
        }
        // A preview never bypasses setup. Without a key there is nothing to
        // ask, and a pass would only spin the busy ring to paint nothing,
        // so the reader is told what to add instead — once per stop: a
        // bare page counts as shown, with nothing on it, until they move
        // it. Cards already up from an earlier pass stay, watched as before.
        LlmHttp.setupNeeded(settings)?.let { missing ->
            discardPrepared()
            if (state == State.SCANNING) {
                lastShown = emptyList()
                state = State.SHOWING
                passes++
            }
            setPill(missing, 4000)
            return
        }
        state = State.TRANSLATING
        waitingForTapFrame = !auto
        translateJob = scope.launch {
            var busy = false
            // What the pass holds, and must give back however it ends:
            // finished, failed, or cancelled by a scroll or a pause at any
            // point where it suspends. Each is recorded the moment the pass
            // takes it on, before it can suspend again. A frame read ahead is
            // held whole until the pass adopts its bitmap and read in one
            // step. A read started here is recorded as it starts, not once
            // the page has been analysed. Prepared reads can outlive
            // the local analysis, and one missed here would run to its end.
            var prep: Prepared? = null
            var adopted: Job? = null
            var bmp: Bitmap? = null
            var read: PendingRead? = null
            var earlyOcr: Deferred<OcrEngine.Result?>? = null
            val stopAt = if (auto) maxOf(lastMotionAt, glidingAt) else SystemClock.uptimeMillis()
            val view = controller?.bubbleView
            val timings = if (settings.diagnostics) PassDraws() else null
            val finalDraw = CompletableDeferred<Unit>()
            lateinit var onDraw: (List<RenderBubble>) -> Unit
            onDraw = { visible ->
                timings?.drawn(visible, SystemClock.uptimeMillis() - stopAt)
                if (timings?.pending == true) {
                    // A carried card can draw while a menu obscures the new
                    // line. The one-shot hook must see the next frame too.
                    view?.onNextBubbleDrawn = onDraw
                } else if (state == State.SHOWING) {
                    // Do not resume a coroutine changing the UI inside onDraw.
                    view?.post { finalDraw.complete(Unit) }
                }
            }
            var showingPreview = false
            var showingTemporary = false
            fun show(
                cards: List<RenderBubble>,
                frame: Bitmap?,
                containsFresh: Boolean = false,
                previews: List<RenderBubble> = emptyList(),
                early: List<RenderBubble> = emptyList(),
            ) {
                // Early Gemini lines outrank on-device drafts. Neither kind
                // of temporary card enters lastShown or scroll carry.
                val ai = CardCarry.withPreviews(cards, early)
                val visible = CardCarry.withPreviews(ai, previews)
                val hasPreview = visible.size > ai.size
                showingTemporary = visible.size > cards.size
                if (showingPreview != hasPreview) {
                    showingPreview = hasPreview
                    setPill(if (hasPreview) "Preview · Google Translate" else null)
                }
                if (timings != null) {
                    val drafts = if (showingPreview) visible.subList(ai.size, visible.size) else emptyList()
                    timings.stage(ai, drafts, containsFresh)
                    view?.onNextBubbleDrawn = if (visible.isNotEmpty() && timings.pending) onDraw else null
                }
                paintCards(visible, frame)
            }
            // The lines on screen so far, as they streamed in.
            var streamed: List<RenderBubble> = emptyList()
            // The last stop's cards, moved by the scroll, standing in until
            // this pass letters the same lines itself.
            var carried: List<RenderBubble> = emptyList()
            try {
                shownThumb = null
                var ready = settled
                if (!auto) {
                    if (view?.hasBubbles() == true || view?.debugStrokeRects()?.isNotEmpty() == true) clearCards()
                    awaitClear()
                    ready = awaitSample(quietMs)
                    waitingForTapFrame = false
                }
                if (auto && autoScroller?.moving == true) {
                    state = State.SCANNING
                    discardPrepared()
                    return@launch
                }
                // A long enough break since the last translated page means the
                // next one probably belongs to a different series.
                works.beginPass(System.currentTimeMillis())
                pushBusy()
                busy = true
                val exclusions = controller?.overlayExclusions() ?: emptyList()

                // The page may already have been read: analysis starts as
                // soon as the screen goes quiet, ahead of the stability
                // window, and is picked up here when the frame has not moved
                // since. Otherwise the frame is grabbed and read now.
                //
                // Either way the baseline for page-change detection is taken
                // from the exact bitmap handed to the pipeline. Waiting for a
                // later "settled" frame instead left a hole: a fling inside
                // the suppression window put a new page on screen first, the
                // baseline then described the new page while the cards
                // described the old one, and the mismatch could never be
                // noticed.
                var ahead: TranslatePipeline.Analysis? = null
                val taken = takePrepared()?.let { t ->
                    // A frame the screen has already moved on from — the
                    // page was still creeping when it was grabbed — is given
                    // up at once, not after its whole analysis.
                    if (stillOnScreen(t.thumb, latestThumb)) t else {
                        abandon(t)
                        null
                    }
                }
                prep = taken
                val encoded = if (taken != null) {
                    // Watch for a tap throughout encoding and local analysis,
                    // including before the first carried card is painted.
                    shownThumb = taken.thumb
                    startPreparedRead(taken, quietMs, ready)
                    adopted = taken.readJob
                    adoptedRead = adopted
                    if (taken.readJob != null) taken.started.await() else null
                } else null
                if (taken != null && auto && stillOnScreen(taken.thumb, latestThumb)) {
                    // A scroll cleared the cards. Those still on screen come
                    // back now, where the measured scroll put their lettering,
                    // rather than once the page is analysed, memory has found
                    // them again and each is re-lettered: on a phone, most of
                    // a second more of a raw page after every nudge.
                    carried = carry(taken.bitmap)
                    if (carried.isNotEmpty()) {
                        lastShown = carried
                        shownOn = pipeline.signatureOf(taken.bitmap)
                        suppressUntil = SystemClock.uptimeMillis() + 600
                        show(carried, taken.bitmap)
                    }
                }
                if (taken != null) {
                    val done = try {
                        taken.job.await()
                    } catch (e: CancellationException) {
                        if (!isActive) throw e
                        null
                    } catch (_: Exception) {
                        null
                    }
                    // Either the pass adopts the frame and its read, or it
                    // gives both up. It holds them whole no longer.
                    prep = null
                    if (done != null && stillOnScreen(taken.thumb, latestThumb)) {
                        bmp = taken.bitmap
                        read = encoded
                        earlyOcr = taken.earlyOcr
                        ahead = done
                    } else {
                        // The screen moved under the reading, or it failed.
                        // What was carried was for that frame: the fresh one
                        // is grabbed clean of it, and letters its own lines.
                        abandon(taken)
                        shownThumb = null
                        if (carried.isNotEmpty()) clearCards()
                        carried = emptyList()
                    }
                }
                val analysis: TranslatePipeline.Analysis = ahead ?: run {
                    awaitClear()
                    if (ready?.let(schedule::isCurrent) != true) ready = awaitSample(quietMs)
                    val frame = copyForRead()
                    if (frame == null) {
                        state = State.SCANNING
                        return@launch
                    }
                    val fresh = frame.bitmap
                    bmp = fresh
                    shownThumb = frame.thumb
                    // A read the pass starts itself runs as the pass's child.
                    // A scroll or a pause then stops it the moment the pass is
                    // cancelled, even when local analysis is still working.
                    val passScope = CoroutineScope(coroutineContext + Dispatchers.IO)
                    val live = ready?.takeIf(schedule::isCurrent) ?: awaitSample(quietMs)
                    ready = live
                    if ((auto && autoScroller?.moving == true) ||
                        (midPassCancels < MAX_MID_PASS_CANCELS && !stillOnScreen(frame.thumb, live.thumb))
                    ) {
                        shownThumb = null
                        state = State.SCANNING
                        return@launch
                    }
                    earlyOcr = startRecognition(fresh, settings)
                    withContext(Dispatchers.Default) {
                        // Manual taps, cooldowns and discarded read-aheads
                        // also get parallel image encoding and detection.
                        if (!pipeline.readsAiFirst(settings)) {
                            return@withContext pipeline.analyze(fresh, settings, exclusions)
                        }
                        val local = async { pipeline.analyze(fresh, settings, exclusions) }
                        read = pipeline.startRead(fresh, settings, passScope)
                        local.await()
                    }
                }
                // OCR may have taken much longer than a frame. A tap in
                // the hold slot must be judged before any further request.
                val sample = ready?.takeIf(schedule::isCurrent) ?: awaitSample(quietMs)
                if (readChanged(settings, this@ScreenCaptureService.settings) ||
                    (auto && autoScroller?.moving == true) ||
                    (midPassCancels < MAX_MID_PASS_CANCELS &&
                        shownThumb?.let { stillOnScreen(it, sample.thumb) } != true)
                ) {
                    clearCards()
                    shownThumb = null
                    state = State.SCANNING
                    return@launch
                }
                val passRead = read
                controller?.setBusy(true)

                // While the pass works, the button's busy ring says so and
                // the pill stays out of the way except to label optional
                // drafts or explain a pause for art clean-up.
                var spoke = false
                val result = withContext(Dispatchers.Default) {
                    pipeline.translate(analysis, settings, read = passRead, earlyOcr = earlyOcr, onPartial = { partial ->
                        // Previews and provider lines both paint as they land.
                        withContext(Dispatchers.Main.immediate) {
                            if (isActive && state == State.TRANSLATING) {
                                streamed = partial.bubbles
                                // Carried cards give way to the lines this
                                // pass letters over them, and stay until then.
                                val shown = UpgradeMerge.merge(carried, partial.bubbles)
                                lastShown = shown
                                shownOn = bmp?.let(pipeline::signatureOf)
                                suppressUntil = SystemClock.uptimeMillis() + 600
                                show(shown, bmp, partial.containsFresh, partial.previews, partial.early)
                                if (partial.note == "cleaning art…") {
                                    setPill("Cleaning artwork…")
                                    spoke = true
                                }
                            }
                        }
                    })
                }
                if (!isActive) return@launch
                // The finished answer replaces the lines it covers and never
                // erases the ones it doesn't: the reader may be reading them.
                // Cards carried from the last stop go now: the answer holds
                // every line this stop read or remembered.
                val shown = UpgradeMerge.merge(streamed, result.bubbles)
                lastShown = shown
                shownOn = bmp?.let(pipeline::signatureOf)
                suppressUntil = if (shown.isEmpty() && !showingTemporary) 0L else SystemClock.uptimeMillis() + 500
                show(shown, bmp, result.containsFresh)
                state = State.SHOWING
                passes++
                // A page with dialogue keeps the current work alive and feeds it
                // the names that identify it; a run of pages without any means
                // the reader has left the story — an index, a cover, a menu.
                if (shown.isNotEmpty()) {
                    works.noteTranslated(System.currentTimeMillis(), glossary.snapshot().keys)
                } else if (result.failure == null) {
                    // A read that failed says nothing about whether the page
                    // has dialogue, the same as a pass that threw (see the
                    // catch below): a few stops offline must not end the series.
                    works.noteQuietPass()
                }
                controller?.bubbleView?.setDebugBalloons(
                    if (settings.diagnostics) result.balloons else emptyList(),
                    if (settings.diagnostics) result.panels else emptyList(),
                )
                if (settings.diagnostics) refreshOverlayMask()
                // A page that stays the page it was for a moment after the
                // pass is a page whose changes are real, not perpetual.
                scope.launch {
                    delay(1500)
                    if (state == State.SHOWING && lastShown === shown) midPassCancels = 0
                }
                // A problem the reader has to act on comes before everything
                // else, in auto mode too. Diagnostics stay up: they exist to
                // be read off a page that came back wrong, and a pill that
                // vanishes is no use for that. A page that simply came out
                // right needs no word at all — the lines are on it.
                val alert = result.alert?.takeIf { it.isNotBlank() && it != alerted }
                val failure = result.failure
                if (alert != null) {
                    showAlert(alert)
                } else if (result.diag != null) {
                    val now = SystemClock.uptimeMillis()
                    // The final batch may hold the first provider line.
                    // Wait only in diagnostics, bounded for a hidden window.
                    val timing = when {
                        timings == null -> ""
                        shown.isEmpty() -> timings.details()
                        else -> {
                            if (timings.pending) withTimeoutOrNull(120L) { finalDraw.await() }
                            timings.details() + draws.record(timings.firstMs, auto) + " · "
                        }
                    }
                    val waited = timing +
                        (if (carried.isNotEmpty()) "carried ${carried.size} · " else "") +
                        "stop→done ${now - stopAt} ms"
                    setPill("$waited · ${result.engineLabel.ifBlank { "—" }} · ${result.diag} · ${works.describe()}")
                } else if (failure != null) {
                    setPill(failurePill(failure, partly = shown.isNotEmpty()), FAILURE_MS)
                } else if (shown.isEmpty() && !auto) {
                    setPill("No text detected", 1800)
                } else if (spoke) {
                    setPill(null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The page still needs watching or a failed pass would sit
                // here until something scrolls. The baseline from the grabbed
                // frame (when the grab got that far) and the mask over
                // whatever lines streamed in are both already in place.
                state = State.SHOWING
                // Nothing of this pass is on screen: the scroll cleared the
                // last stop's cards, and a peek or a hold must not count
                // them as shown. Carried or streamed lines are what
                // lastShown already holds.
                if (streamed.isEmpty() && carried.isEmpty()) lastShown = emptyList()
                if (showingTemporary) {
                    suppressUntil = SystemClock.uptimeMillis() + 500
                    paintCards(lastShown, bmp)
                }
                // Nothing else translates the page, so the reader is told
                // why it stays raw. A rejected key fails every page alike
                // and gets the one-time alert first.
                passes++
                val rejected = if (AiFailure.keyRejected(e)) {
                    LlmHttp.providerLabel(settings) + " rejected the API key — check it in MangaLens"
                } else {
                    null
                }
                val cause = AiFailure.cause(e)
                when {
                    rejected != null && rejected != alerted -> showAlert(rejected)
                    // Not the AI's doing (on-device analysis threw, say):
                    // the page is not blamed on it.
                    cause == AiFailure.UNEXPECTED -> setPill("⚠ couldn't read this page — scroll a little to retry", FAILURE_MS)
                    else -> setPill(failurePill(cause, partly = streamed.isNotEmpty()), FAILURE_MS)
                }
            } finally {
                // Cancellation is this loop's steady state. Every scroll
                // that interrupts a pass lands here, so what the pass holds
                // is given back on that path too, not only on success. The
                // read stays the pass's to stop even once it is passed to
                // translate, which reads from it but does not stop it when
                // the pass is cancelled. Cancelling a finished read does
                // nothing.
                prep?.let { abandon(it) }
                read?.cancel()
                if (adoptedRead === adopted) adoptedRead = null
                // A veiled page stays in use for redraws and peeking. Its
                // last owner releases it on clear or replacement.
                if (canRecycleAfterOcr(earlyOcr)) {
                    bmp?.takeUnless { it === cardsPage }?.let { if (isActive) it.recycle() else retireLater(it) }
                }
                if (view != null && view.onNextBubbleDrawn === onDraw) view.onNextBubbleDrawn = null
                if (busy) popBusy()
            }
        }
    }

    /**
     * A private copy of the newest frame, cropped of any stride padding, or
     * null before the first frame has arrived. Always a copy, so the reused
     * capture buffers stay the capture thread's own.
     */
    private fun grabFrame(): Frame? = synchronized(frameLock) {
        latestBitmap?.let { src ->
            val w = capW.coerceAtMost(src.width)
            val h = capH.coerceAtMost(src.height)
            val copy = if (latestLevel != 1f) {
                lifted(src, w, h, 1f / latestLevel)
            } else {
                val out = Bitmap.createBitmap(src, 0, 0, w, h)
                if (out === src) src.copy(Bitmap.Config.ARGB_8888, false) else out
            }
            Frame(copy, latestBitmapAtMs, checkNotNull(latestThumb))
        }
    }

    /** The top-left [w]×[h] of [src], brightened by [gain]: the page as it is under MangaLens's veil. */
    private fun lifted(src: Bitmap, w: Int, h: Int, gain: Float): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val lift = Paint().apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(gain, gain, gain, 1f) })
        }
        val area = Rect(0, 0, w, h)
        Canvas(out).drawBitmap(src, area, area, lift)
        return out
    }

    /**
     * Shows [text] in the status pill, or hides it. While an alert holds
     * the pill (see [showAlert]), the loop's own messages leave it alone. A
     * scroll, or the next page's own word, would otherwise wipe the one
     * message the reader has to act on before they could read it, and
     * it is not shown twice. Main thread only.
     */
    private fun setPill(text: String?, autoHideMs: Long = 0) {
        if (SystemClock.uptimeMillis() < alertUntil) return
        controller?.setStatus(text, autoHideMs)
    }

    /** Answers something the reader just did. It shows at once, over an alert too. Main thread only. */
    private fun answer(text: String, autoHideMs: Long) {
        alertUntil = 0L
        setPill(text, autoHideMs)
    }

    /**
     * Shows a problem the reader has to act on, such as a rejected key. It
     * shows in auto mode too, where the pill otherwise stays quiet, because
     * nothing on the page would say why it stays untranslated. Each text is
     * shown once, unless another comes between. A rejected key fails every
     * page the same way, and once the reader has read it, they do not need
     * it over every page after. Main thread only.
     */
    private fun showAlert(text: String) {
        alerted = text
        alertUntil = 0L
        setPill(if (text.startsWith("⚠")) text else "⚠ $text", ALERT_MS)
        alertUntil = SystemClock.uptimeMillis() + ALERT_MS
    }

    // ---- OverlayController.Listener (all invoked on main thread) ----

    override fun onTranslateNow() {
        if (projection == null || state == State.TRANSLATING) return
        startTranslate(auto = false)
    }

    override fun onNewSeries() {
        // The automatic boundaries — a long gap, or a run of pages with no
        // dialogue — cover switching series the usual way. This is for going
        // straight from one work to the next with neither.
        takeDown()
        lastShown = emptyList()
        shownOn = null
        works.startNewWork()
        sessionReader = lazy { newReader() }
        scheduleScan()
        answer("New series · Names reset", 2000)
    }

    override fun onTogglePause() {
        paused = !paused
        updateVeil()
        if (paused) {
            // Cancelling the pass stops its AI read too: the pass gives
            // back everything it holds on the way out. A frame read ahead
            // and not yet taken is stopped here.
            takeDown()
            // A nap may end anywhere; whatever is restless then is learned again.
            onCaptureThread(captureHandler) { forgetRestless() }
            answer("Paused · Tap the cat to resume", 1600)
        } else {
            answer("Translation resumed", 1200)
            scheduleScan()
        }
        pausedState.value = paused
        controller?.setPaused(paused)
        updateNotification()
    }

    override fun onToggleMode() {
        val next = if (settings.mode == CaptureMode.AUTO) CaptureMode.MANUAL else CaptureMode.AUTO
        scope.launch { settingsRepo.setMode(next) }
        answer(if (next == CaptureMode.AUTO) "Hands-free · Stop scrolling to translate" else "Tap the cat to translate each page", 2200)
    }

    override fun onPeek() {
        if (state != State.SHOWING) return
        val shown = lastShown
        if (shown.isEmpty()) return
        scope.launch {
            clearCards(peeking = true)
            suppressUntil = SystemClock.uptimeMillis() + 900
            delay(4000)
            if (state != State.SHOWING) return@launch
            suppressUntil = SystemClock.uptimeMillis() + 900
            if (lastShown === shown) {
                // A newer pass owns the screen now; resurrecting the list
                // captured at peek time would paint the previous page's
                // lines over it — and the mask would then hide the mistake
                // from every detector.
                paintCards(shown)
            }
        }
    }

    override fun onToggleDarkGaps() {
        val next = !settings.darkGaps
        scope.launch { settingsRepo.setDarkGaps(next) }
        setPill(if (next) "Dark gaps on" else "Dark gaps off", 1800)
    }

    override fun isDarkGapsOn() = settings.darkGaps

    override fun onOpenSettings() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra(MainActivity.EXTRA_OPEN_TWEAKS, true)
        )
    }

    override fun onStopRequested() {
        stopSelf()
    }

    override fun isPaused() = paused

    override fun isAutoMode() = settings.mode == CaptureMode.AUTO

    override fun isAutoScrolling() = autoScroller?.running == true

    override fun onToggleAutoScroll() {
        val scroller = autoScroller ?: return
        if (scroller.running) {
            scroller.stop(null)
            answer("Auto-scroll off", 1200)
            return
        }
        if (!scroller.start()) {
            // Only an accessibility service may move another app's page.
            answer("switch on \"MangaLens auto-scroll\" in Accessibility first", 5000)
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    .putExtra(MainActivity.EXTRA_OPEN_SCROLL, true)
            )
            return
        }
        answer(
            if (scrollPage.translating()) "Auto-scroll pauses for translation"
            else "Auto-scroll · Touch to pause",
            2600,
        )
    }

    override fun onScrollSpeed(step: Int) {
        val scroller = autoScroller ?: return
        // From the scroller's own level: taps faster than the store echoes each count.
        val next = ScrollPace.level(scroller.level + step)
        scroller.level = next
        scroller.carryOn()
        scope.launch { settingsRepo.setScrollLevel(next) }
        answer("Speed $next", 900)
    }

    // ---- notification ----

    private fun buildNotification(): Notification {
        fun serviceIntent(action: String, req: Int): PendingIntent = PendingIntent.getService(
            this, req,
            Intent(this, ScreenCaptureService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val open = PendingIntent.getActivity(
            this, 3,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, MangaLensApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bubble)
            .setColor(0xFF465ACC.toInt())
            .setContentTitle(if (paused) "Translation paused" else "MangaLens is translating")
            .setContentText(when {
                paused -> "Tap Resume to keep reading."
                settings.mode == CaptureMode.MANUAL -> "Tap the floating cat to translate a page."
                else -> "Hands-free · Stop scrolling to translate."
            })
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, if (paused) "Resume" else "Pause", serviceIntent(ACTION_TOGGLE_PAUSE, 2))
            .addAction(0, "Stop", serviceIntent(ACTION_STOP, 1))
            .build()
    }

    private fun updateNotification() {
        // The user can deny or revoke notification access while reading.
        // Only skip the optional update, never the initial startForeground.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(this).notify(NOTIF_ID, buildNotification()) }
    }

    override fun onDestroy() {
        autoScroller?.close()
        autoScroller = null
        running.value = false
        pausedState.value = false
        cancelTranslation()
        discardPrepared()
        scope.cancel()
        ocr.close()
        previews.close()
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        // Releasing the display stops new frames, not the copy of one the
        // capture thread may be making. Closing the reader frees the buffer
        // that copy reads from, a native crash rather than an exception, so
        // it waits its turn there, as it does on a rotation. The thread
        // quits only once it has run what is already queued.
        val reader = imageReader
        imageReader = null
        onCaptureThread(captureHandler) { runCatching { reader?.close() } }
        runCatching { projection?.stop() }
        projection = null
        controller?.onFootprintChanged = null
        shade?.shutdown()
        shade = null
        controller?.bubbleView?.onVeilChanged = null
        controller?.detach()
        controller = null
        cardsPage = null
        releaseFrameBuffers()
        captureThread?.quitSafely()
        captureThread = null
        super.onDestroy()
    }
}
