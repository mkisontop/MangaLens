package app.mangalens.pipeline

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import app.mangalens.ocr.OcrEngine
import app.mangalens.ocr.OcrLine
import app.mangalens.overlay.BubbleOverlayView
import app.mangalens.settings.AiReasoning
import app.mangalens.settings.AiVisionMode
import app.mangalens.settings.AppSettings
import app.mangalens.settings.LlmProvider
import app.mangalens.settings.SourceLang
import app.mangalens.translate.FakeHttpServer
import app.mangalens.translate.GeminiApi
import app.mangalens.translate.GeminiHttpException
import app.mangalens.translate.GeminiRateLimited
import app.mangalens.translate.ItemKind
import app.mangalens.translate.LlmEngine
import app.mangalens.translate.PageItem
import app.mangalens.translate.PageKey
import app.mangalens.translate.PageReader
import app.mangalens.translate.PendingRead
import app.mangalens.translate.PreviewTranslator
import app.mangalens.translate.StoryContext
import app.mangalens.translate.TranslationCache
import app.mangalens.translate.TranslationService
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The default is AI only. Optional previews never become the page's
 * answer, even when the provider fails, and cannot replace an AI line.
 *
 * The read is canned and on-device OCR is a stand-in, so nothing leaves the
 * machine: any other translation the pass asked for would reach the
 * loopback server standing in for the AI, and be counted there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AiOnlyReadTest {

    /** OCR that reads one line, as ML Kit would off a real balloon. */
    private class OneLineOcr(private val line: OcrLine) : OcrEngine() {
        override suspend fun recognize(bitmap: Bitmap, setting: SourceLang) = Result(listOf(line), SourceLang.KO)
        override suspend fun recognizeRegion(bitmap: Bitmap, lang: SourceLang?): List<OcrLine> = emptyList()
    }

    /** OCR that reads nothing, as ML Kit does on lettering it cannot make out. */
    private class NoOcr : OcrEngine() {
        override suspend fun recognize(bitmap: Bitmap, setting: SourceLang) = Result(emptyList(), setting)
        override suspend fun recognizeRegion(bitmap: Bitmap, lang: SourceLang?): List<OcrLine> = emptyList()
    }

    /** A page read that hands over [items] and ends — or then fails with [failure]. */
    private class CannedRead(
        private val items: List<PageItem>,
        private val failure: Exception? = null,
        private val before: suspend () -> Unit = {},
        private val afterItem: suspend (PageItem) -> Unit = {},
    ) : PendingRead {
        override val isActive: Boolean get() = false

        override suspend fun collect(onItem: (suspend (PageItem) -> Unit)?): List<PageItem> {
            before()
            for (item in items) {
                onItem?.invoke(item)
                afterItem(item)
            }
            failure?.let { throw it }
            return items
        }

        override fun cancel() = Unit
    }

    /** Keep the image stream open until the test has exercised its spare. */
    private class EarlyRead(
        items: List<PageItem>,
        before: suspend () -> Unit,
        private val offer: suspend (List<String>, SourceLang, suspend (Int, String) -> Unit) -> Unit,
    ) : PendingRead by CannedRead(items, before = before) {
        override val isActive: Boolean get() = true
        override suspend fun translateEarly(texts: List<String>, lang: SourceLang, onLine: suspend (Int, String) -> Unit) =
            offer(texts, lang, onLine)
    }

    private companion object {
        const val OCR_MS = 2500L
    }

    private val box = Rect(220, 400, 500, 450)
    private val line = OcrLine("괜찮아. 내가 지켜줄게.", box, false)
    private val item = PageItem(Rect(box), ItemKind.SPEECH, "괜찮아. 내가 지켜줄게.", "It's okay. I've got you.")

    /** A page with nothing drawn where the model says the line is: only OCR can vouch for it. */
    private val page: Bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888).apply {
        Canvas(this).drawColor(Color.WHITE)
    }

    /** The same page with the line lettered in black, as a real page would show it. */
    private val lettered: Bitmap = page.copy(Bitmap.Config.ARGB_8888, true).apply {
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            strokeWidth = 4f
            style = Paint.Style.STROKE
        }
        val c = Canvas(this)
        for (i in 0 until 8) {
            val x = box.left + 12f + i * 32f
            val y = box.top + 10f
            c.drawLine(x, y, x + 22f, y, ink)
            c.drawLine(x + 11f, y, x + 11f, y + 30f, ink)
            c.drawLine(x, y + 30f, x + 22f, y + 18f, ink)
        }
    }

    private val settings = AppSettings(provider = LlmProvider.GEMINI, apiKey = "k")

    private var server: FakeHttpServer? = null

    @Before
    fun setUp() {
        PageReader.resetCalm()
        GeminiApi.resetLearned()
        StoryContext.reset()
    }

    @After
    fun tearDown() {
        server?.close()
        GeminiApi.base = GeminiApi.BASE
        PageReader.resetCalm()
        GeminiApi.resetLearned()
        StoryContext.reset()
    }

    /** The stand-in for the AI's text path: every request fails, and is counted. */
    private fun failingAi(code: Int = 500): FakeHttpServer =
        FakeHttpServer { ex -> ex.respond(code, "{\"error\":{\"code\":$code,\"message\":\"unavailable\"}}") }.also {
            server = it
            GeminiApi.base = it.base
        }

    private fun pass(read: PendingRead, on: Bitmap = page): Pair<List<TranslatePipeline.PageResult>, TranslatePipeline.PageResult> = runBlocking {
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(OneLineOcr(line), TranslationService(cache), cache)
        val analysis = pipeline.analyze(on, settings)
        val partials = ArrayList<TranslatePipeline.PageResult>()
        val result = pipeline.translate(analysis, settings, onPartial = { partials += it }, read = read)
        partials to result
    }

    @Test
    fun `a page read AI-first letters only the AI's lines, each once`() {
        val ai = failingAi()
        val (partials, result) = pass(CannedRead(listOf(item)), on = lettered)

        assertEquals(listOf(item.en), result.bubbles.map { it.translated })
        assertTrue("the line streamed onto the page", partials.isNotEmpty())
        for (p in partials) {
            assertEquals(listOf(item.en), p.bubbles.map { it.translated })
            assertNull("no pass announces an upgrade", p.note)
        }
        assertNull(result.failure)
        assertNull(result.alert)
        // Nothing but the read was asked to translate the page.
        assertTrue(ai.exchanges.isEmpty())
    }

    @Test
    fun `a line with nothing to erase under it is lettered once OCR has read it there`() {
        // OCR is read beside the request, not before it: the line may reach
        // the screen only once OCR lands, but it is there when the read ends.
        val ai = failingAi()
        val (partials, result) = pass(CannedRead(listOf(item)))

        assertEquals(listOf(item.en), result.bubbles.map { it.translated })
        for (p in partials) assertTrue(p.bubbles.all { it.translated == item.en })
        assertNull(result.failure)
        assertTrue(ai.exchanges.isEmpty())
    }

    @Test
    fun `a streamed answer needing OCR becomes visible while the stream is still open`() = runBlocking {
        failingAi()
        val firstSent = CompletableDeferred<Unit>()
        val painted = CompletableDeferred<Unit>()
        val delayed = object : OcrEngine() {
            override suspend fun recognize(bitmap: Bitmap, setting: SourceLang): Result {
                firstSent.await()
                return Result(listOf(line), SourceLang.KO)
            }
        }
        val read = CannedRead(listOf(item), afterItem = {
            firstSent.complete(Unit)
            painted.await() // No second item or EOF can trigger this repaint.
        })
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(delayed, TranslationService(cache), cache)
        val result = withTimeout(5_000) {
            pipeline.translate(pipeline.analyze(page, settings), settings, read = read, onPartial = { update ->
                if (update.bubbles.singleOrNull()?.translated == item.en) painted.complete(Unit)
            })
        }
        assertEquals(item.en, result.bubbles.single().translated)
    }

    @Test
    fun `a slow OCR never holds back the first line`() {
        // ML Kit takes from a fraction of a second to a few on a phone.
        // Read AI-first it only backs the model up, so the first line is
        // painted the moment it streams, not once OCR is done.
        failingAi()
        val slow = object : OcrEngine() {
            override suspend fun recognize(bitmap: Bitmap, setting: SourceLang): Result {
                delay(OCR_MS)
                return Result(listOf(line), SourceLang.KO)
            }
            override suspend fun recognizeRegion(bitmap: Bitmap, lang: SourceLang?): List<OcrLine> = emptyList()
        }
        runBlocking {
            val cache = TranslationCache()
            val pipeline = TranslatePipeline(slow, TranslationService(cache), cache)
            val started = System.nanoTime()
            val analysis = pipeline.analyze(lettered, settings)
            var firstAt = -1L
            val result = pipeline.translate(analysis, settings, read = CannedRead(listOf(item)), onPartial = {
                if (firstAt < 0) firstAt = (System.nanoTime() - started) / 1_000_000
            })
            assertTrue("first line painted at $firstAt ms, with OCR taking $OCR_MS", firstAt in 0 until OCR_MS / 2)
            assertEquals(listOf(item.en), result.bubbles.map { it.translated })
        }
    }

    @Test
    fun `a read that fails keeps the AI's lines and says why, with no other translation`() {
        val ai = failingAi()
        val (partials, result) = pass(CannedRead(listOf(item), GeminiRateLimited("quota exceeded")))

        assertEquals("rate limited", result.failure)
        assertNull(result.alert)
        // The line the AI wrote before it failed stays; nothing else appears.
        assertEquals(listOf(item.en), result.bubbles.map { it.translated })
        for (p in partials) assertTrue(p.bubbles.all { it.translated == item.en })
        // What OCR read went to the AI as text, and only to the AI.
        assertTrue(ai.exchanges.isNotEmpty())
        assertTrue(ai.exchanges.all { it.target.contains(":generateContent") || it.target.contains(":streamGenerateContent") })
    }

    @Test
    fun `on the classic path an AI that fails is thrown, and nothing is painted in its place`() = runBlocking {
        val ai = FakeHttpServer { ex -> ex.respond(503, "{\"error\":\"overloaded\"}") }.also { server = it }
        val custom = AppSettings(
            provider = LlmProvider.CUSTOM, model = "m", customUrl = ai.base + "chat", aiVision = AiVisionMode.OFF,
        )
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(OneLineOcr(line), TranslationService(cache), cache)
        val analysis = pipeline.analyze(page, custom)
        val partials = ArrayList<TranslatePipeline.PageResult>()
        try {
            pipeline.translate(analysis, custom, onPartial = { partials += it })
            fail("expected the AI's failure")
        } catch (e: RuntimeException) {
            assertEquals("HTTP 503", AiFailure.cause(e))
        }
        assertTrue(partials.isEmpty())
        assertEquals(1, ai.exchanges.size)
    }

    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        strokeWidth = 3.5f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    /**
     * A page of paper holding, at each of [lines]' rows, a balloon with that
     * text in one line, and the items a model reports for them, boxes tight
     * on the lettering. Glyphs are seeded stroke patterns, as in
     * [ItemMemoryTest]: every character distinct on any JVM, whatever fonts
     * it has.
     */
    private fun balloons(vararg lines: Pair<Float, String>): Pair<Bitmap, List<PageItem>> {
        val bmp = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(236, 236, 232))
        val items = lines.map { (cy, text) ->
            val size = 26f
            // A couple of strokes in the normal six-character balloon look
            // like an empty panel to the detector. Fit the oval to short replies.
            val oval = when (text.length) {
                1 -> RectF(325f, cy - 33, 395f, cy + 33)
                2 -> RectF(310f, cy - 36, 410f, cy + 36)
                else -> RectF(210f, cy - 90, 510f, cy + 90)
            }
            c.drawOval(oval, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            c.drawOval(oval, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.BLACK })
            val left = 360f - text.length * size / 2
            text.forEachIndexed { i, ch ->
                val rnd = Random(ch.code * 7919)
                val x = left + i * size
                val y = cy - size / 2
                repeat(4) {
                    c.drawLine(x + rnd.nextFloat() * 22, y + rnd.nextFloat() * 22, x + rnd.nextFloat() * 22, y + rnd.nextFloat() * 22, pen)
                }
            }
            val box = Rect((left - 4).toInt(), (cy - size / 2 - 4).toInt(), (left + text.length * size + 4).toInt(), (cy + size / 2 + 4).toInt())
            PageItem(box, ItemKind.SPEECH, text, "")
        }
        return bmp to items
    }

    @Test
    fun `gap filling and text fallback both paint the first balloon before the second`() = runBlocking {
        fun chunk(delta: String): String =
            """{"candidates":[{"content":{"parts":[{"text":${JSONObject.quote(delta)}}]}}]}"""
        server = FakeHttpServer { ex ->
            ex.startEvents()
            ex.event(chunk("""{"bubbles":[{"id":0,"en":"Wait!"}"""))
            ex.event(chunk(""",{"id":1,"en":"Come back!"}]}"""))
        }.also { GeminiApi.base = it.base }
        val (frame, sources) = balloons(320f to "잠깐기다려요", 800f to "다시돌아와요")
        for (error in listOf(null, GeminiRateLimited("quota exceeded"))) {
            val cache = TranslationCache()
            val pipeline = TranslatePipeline(ocrFor(sources), TranslationService(cache), cache)
            val updates = ArrayList<List<String>>()
            val result = pipeline.translate(
                pipeline.analyze(frame, settings), settings, read = CannedRead(emptyList(), error),
                onPartial = { update -> updates.add(update.bubbles.map { it.translated }) },
            )
            assertEquals(listOf("Wait!"), updates.first())
            assertEquals(listOf("Wait!", "Come back!"), result.bubbles.map { it.translated })
            assertEquals(if (error == null) null else "rate limited", result.failure)
        }
    }

    private fun ocrFor(items: List<PageItem>) = object : OcrEngine() {
        override suspend fun recognize(bitmap: Bitmap, setting: SourceLang) =
            Result(items.map { OcrLine(it.src, it.box, false) }, SourceLang.KO)
        override suspend fun recognizeRegion(bitmap: Bitmap, lang: SourceLang?) = emptyList<OcrLine>()
    }

    /**
     * An actual Gemini 3.5 Flash-Lite reply recorded against an eight-balloon
     * synthetic Korean page. The OCR boxes below are the fixture's known
     * text bounds. No user pages, credentials or live model are required.
     */
    @Test
    fun `recorded Flash Lite page reaches Android lettering once per balloon`() = runBlocking {
        val ai = failingAi()
        val frame = requireNotNull(AiOnlyReadTest::class.java.getResourceAsStream("/reader/dialogue.png")).use {
            BitmapFactory.decodeStream(it)!!
        }.apply { density = Bitmap.DENSITY_NONE }
        val raw = requireNotNull(AiOnlyReadTest::class.java.getResourceAsStream("/reader/flash-lite.json")).bufferedReader().use { it.readText() }
        val regions = listOf(
            "네가 도적 두목이구나! 혼내주마!" to Rect(588, 214, 733, 322),
            "흥, 요즘 소문난 그 꼬마 영웅이군" to Rect(72, 201, 166, 325),
            "엘프의 은신처에 혼자서 쳐들어오다니, 참 멍청한 놈이군 순식간에 재로 만들어 버리겠다" to Rect(57, 387, 187, 641),
            "그렇겐 안 돼!" to Rect(608, 748, 687, 816),
            "하아아!" to Rect(562, 917, 646, 951),
            "구속 마법 발동!" to Rect(569, 1155, 730, 1189),
            "뭐?" to Rect(398, 761, 443, 795),
            "몸이 움직이지 않아" to Rect(72, 1062, 170, 1160),
        )
        val input = regions.map { (src, box) -> PageItem(box, ItemKind.SPEECH, src, "") }
        val options = settings.copy(model = "gemini-3.5-flash-lite")
        val transport = PageReader.Transport { _, _, _, sent, finish, delta ->
            sent()
            for (chunk in raw.chunked(7)) delta(chunk)
            finish("STOP")
            raw
        }
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(ocrFor(input), TranslationService(cache), cache)
        val reader = PageReader(options, null, null, transport, race = 1)
        val read = reader.start(this, frame, SourceLang.KO)
        val result = pipeline.translate(pipeline.analyze(frame, options), options, read = read)
        val screen = frame.copy(Bitmap.Config.ARGB_8888, true)
        val view = BubbleOverlayView(RuntimeEnvironment.getApplication())
        view.layout(0, 0, screen.width, screen.height)
        view.setBubbles(result.bubbles, frame)
        view.draw(Canvas(screen))
        val out = File("build/render-preview").apply { mkdirs() }
        File(out, "flash-lite.png").outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }

        assertTrue("unnecessary gap request for " + ai.exchanges.map { it.body.takeLast(350) }, ai.exchanges.isEmpty())
        assertEquals(8, result.bubbles.size)
        fun words(s: String) = s.filter(Char::isLetterOrDigit)
        for ((text, region) in regions) {
            val card = result.bubbles.single { words(it.original) == words(text) }
            assertTrue("$text over "+card.box, card.box.contains(region.centerX(), region.centerY()))
            assertFalse(card.translated.contains("\\n") || card.translated.contains('\n'))
        }
    }

    @Test
    fun `matching full source text puts swapped model boxes back in their own balloons`() = runBlocking {
        val ai = failingAi()
        val (frame, sources) = balloons(320f to "기다려요!", 800f to "돌아가세요!")
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(ocrFor(sources), TranslationService(cache), cache)
        val swapped = listOf(
            sources[0].copy(box = Rect(sources[1].box), src = "기다\n려요!", en = "Wait!"),
            sources[1].copy(box = Rect(sources[0].box), en = "Go back!"),
        )
        val result = pipeline.translate(pipeline.analyze(frame, settings), settings, read = CannedRead(swapped))
        assertEquals(listOf("Wait!", "Go back!"), result.bubbles.sortedBy { it.box.centerY() }.map { it.translated })
        assertTrue("correct placement needs no second translation", ai.exchanges.isEmpty())
        assertEquals(sources.map { it.box }, pipeline.lastItems.map { it.box })
    }

    @Test
    fun `a punctuated Korean interjection qualifies for quick dialogue but a lone glyph does not`() = runBlocking {
        val (frame, sources) = balloons(320f to "뭐?", 800f to "아")
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(ocrFor(sources), TranslationService(cache), cache)
        val ready = CompletableDeferred<Unit>()
        val read = EarlyRead(
            listOf(sources[0].copy(en = "What?"), sources[1].copy(en = "Ah.")),
            before = { ready.await() },
        ) { texts, _, send ->
            assertEquals(listOf("뭐?"), texts)
            send(0, "What?")
            ready.complete(Unit)
        }
        val updates = mutableListOf<TranslatePipeline.PageResult>()
        val analysis = pipeline.analyze(frame, settings)
        assertEquals("Both short replies need detected balloons", 2, analysis.detected.size)
        val answer = withTimeout(5_000) {
            pipeline.translate(analysis, settings, read = read, onPartial = { updates.add(it) })
        }
        assertEquals("What?", updates.first().early.single().translated)
        assertTrue(answer.early.isEmpty())
        assertEquals(2, answer.bubbles.size)
    }

    @Test
    fun `Gemini text lands first then each full page line replaces just its own balloon`() = runBlocking {
        val ai = failingAi()
        val (frame, sources) = balloons(320f to "잠깐기다려요", 800f to "다시돌아와요")
        val answers = listOf(sources[0].copy(en = "Wait!"), sources[1].copy(en = "Come back!"))
        val ready = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        var offers = 0
        val read = EarlyRead(answers, before = { ready.await() }) { texts, lang, send ->
            offers++
            assertEquals(sources.map { it.src }, texts)
            assertEquals(SourceLang.KO, lang)
            send(8, "Stray ID.")
            send(0, texts[0])
            send(0, "One moment.")
            send(0, "Duplicate.")
            send(1, "Return.")
            try {
                ready.complete(Unit)
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        val cache = TranslationCache()
        // Recognition has already run alongside the scan. Reading again
        // would find nothing, and would miss the chance for an early line.
        val pipeline = TranslatePipeline(NoOcr(), TranslationService(cache), cache)
        val ocr = CompletableDeferred<OcrEngine.Result?>(ocrFor(sources).recognize(frame, SourceLang.AUTO))
        val updates = ArrayList<TranslatePipeline.PageResult>()
        val result = withTimeout(5_000) {
            pipeline.translate(
                pipeline.analyze(frame, settings), settings, read = read, earlyOcr = ocr,
                onPartial = { updates += it },
            )
        }
        assertTrue(cancelled.isCompleted)
        assertEquals(4, updates.size)
        assertTrue(updates.all { it.containsFresh && it.engineLabel == "Gemini" && it.previews.isEmpty() })
        assertTrue(updates.first().bubbles.isEmpty())
        assertEquals(listOf("One moment."), updates.first().early.map { it.translated })
        assertEquals(listOf("One moment.", "Return."), updates[1].early.map { it.translated })
        assertEquals(listOf("Wait!"), updates[2].bubbles.map { it.translated })
        assertEquals(listOf("Return."), updates[2].early.map { it.translated })
        assertTrue(updates.last().early.isEmpty())
        assertTrue(result.early.isEmpty())
        assertEquals(answers.map { it.en }, result.bubbles.map { it.translated })
        assertEquals(answers, pipeline.lastItems)
        val again = pipeline.translate(
            pipeline.analyze(frame, settings), settings, read = read, onPartial = { updates += it },
        )
        assertFalse(again.containsFresh)
        assertEquals(answers.map { it.en }, again.bubbles.map { it.translated })
        assertEquals(1, offers)
        assertTrue(ai.exchanges.isEmpty())
    }

    @Test
    fun `a local translation cannot cover early Gemini text even before the image stream opens`() = runBlocking {
        failingAi()
        val enabled = settings.copy(aiReasoning = AiReasoning.FAST, fastPreview = true)
        val (frame, sources) = balloons(320f to "잠깐기다려요")
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        val last = CompletableDeferred<Unit>()
        val preview = PreviewTranslator { _, _, send ->
            send(0, "Local.")
            first.complete(Unit)
            second.await()
            send(0, "Too late.")
            last.complete(Unit)
        }
        // Exercise the real two-request coordination and item parsers. Hold
        // the page open until both local callbacks and Gemini text have run.
        val transport = PageReader.Transport { _, _, independent, sent, finish, delta ->
            sent()
            val reply = if (independent) {
                first.await()
                """{"bubbles":[{"id":0,"en":"One moment."}]}"""
            } else {
                last.await()
                """{"items":[{"kind":"speech","box_2d":[237,386,263,614],"src":"잠깐기다려요","en":"Wait!"}]}"""
            }
            delta(reply)
            finish("STOP")
            reply
        }
        val reader = PageReader(enabled, null, null, transport, earlyText = true, earlyWindowMs = 10_000, staggerMs = 10_000)
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(ocrFor(sources), TranslationService(cache), cache, preview = preview)
        val updates = ArrayList<TranslatePipeline.PageResult>()
        withTimeout(5_000) {
            val analysis = pipeline.analyze(frame, enabled)
            val read = reader.start(this, frame, SourceLang.AUTO)
            pipeline.translate(analysis, enabled, read = read, onPartial = {
                updates += it
                if (it.early.isNotEmpty()) second.complete(Unit)
            })
        }
        assertEquals(3, updates.size)
        assertEquals("Local.", updates.first().previews.single().translated)
        assertEquals("One moment.", updates[1].early.single().translated)
        assertTrue(updates.drop(1).all { it.previews.isEmpty() })
        assertEquals("Wait!", updates.last().bubbles.single().translated)
    }

    @Test
    fun `only fresh Gemini vision with automatic or fast reasoning can offer OCR text`() {
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(NoOcr(), TranslationService(cache), cache)
        assertTrue(pipeline.earlyGemini(settings))
        assertTrue(pipeline.earlyGemini(settings.copy(aiReasoning = AiReasoning.FAST)))
        assertFalse(pipeline.earlyGemini(settings.copy(aiReasoning = AiReasoning.THOROUGH)))
        assertFalse(pipeline.earlyGemini(settings.copy(fastGemini = false)))
        assertFalse(pipeline.earlyGemini(settings.copy(dataSaver = true)))
        assertFalse(pipeline.earlyGemini(settings.copy(provider = LlmProvider.OPENAI)))
        assertFalse(pipeline.earlyGemini(settings.copy(aiVision = AiVisionMode.OFF)))
    }

    @Test
    fun `the spare is released for non-CJK balloons and its errors never fail the image read`() = runBlocking {
        val ai = failingAi()
        val (frame, sources) = balloons(320f to "잠깐기다려요")
        val answers = listOf(sources.first().copy(en = "Wait!"))
        for (cjk in listOf(false, true)) {
            val ocr = ocrFor(if (cjk) sources else listOf(sources.first().copy(src = "www.example.com")))
            val cache = TranslationCache()
            val pipeline = TranslatePipeline(ocr, TranslationService(cache), cache)
            val ready = CompletableDeferred<Unit>()
            val read = EarlyRead(answers, before = { ready.await() }) { texts, _, _ ->
                assertEquals(if (cjk) sources.map { it.src } else emptyList(), texts)
                ready.complete(Unit)
                throw GeminiRateLimited("quota exceeded")
            }
            val result = withTimeout(5_000) {
                pipeline.translate(
                    pipeline.analyze(frame, settings), settings, read = read, onPartial = { assertTrue(it.early.isEmpty()) },
                )
            }
            assertNull(result.failure)
            assertEquals("Wait!", result.bubbles.single().translated)
        }
        assertTrue(ai.exchanges.isEmpty())
    }

    @Test
    fun `scrolling before the image stream opens remembers no early Gemini translation`() = runBlocking {
        val ai = failingAi()
        val (frame, sources) = balloons(320f to "잠깐기다려요")
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(ocrFor(sources), TranslationService(cache), cache)
        val shown = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val read = EarlyRead(emptyList(), before = { awaitCancellation() }) { _, _, send ->
            try {
                send(0, "One moment.")
                awaitCancellation()
            } finally {
                stopped.complete(Unit)
            }
        }
        withTimeout(5_000) {
            val pass = launch {
                pipeline.translate(pipeline.analyze(frame, settings), settings, read = read, onPartial = {
                    if (it.early.isNotEmpty()) shown.complete(Unit)
                })
            }
            shown.await()
            pass.cancelAndJoin()
        }
        assertTrue(stopped.isCompleted)
        assertTrue(pipeline.lastItems.isEmpty())
        val updates = ArrayList<TranslatePipeline.PageResult>()
        pipeline.translate(
            pipeline.analyze(frame, settings), settings,
            read = CannedRead(listOf(sources.first().copy(en = "Wait!"))), onPartial = { updates += it },
        )
        assertEquals("Wait!", updates.single().bubbles.single().translated)
        assertTrue(ai.exchanges.isEmpty())
    }

    @Test
    fun `a rejected image item and a cached gap cannot claim a new AI draw`() = runBlocking {
        val ai = failingAi()
        val (frame, sources) = balloons(640f to "잠깐기다려요")
        val cache = TranslationCache()
        cache.put(TranslationCache.key(LlmEngine(settings).cacheNamespace, SourceLang.KO.name, sources.single().src), "Wait!")
        val pipeline = TranslatePipeline(ocrFor(sources), TranslationService(cache), cache)
        val ignored = item.copy(box = Rect(10, 0, 100, 2))
        val result = pipeline.translate(
            pipeline.analyze(frame, settings), settings, read = CannedRead(listOf(ignored)),
            onPartial = { assertFalse(it.containsFresh) },
        )
        assertEquals("Wait!", result.bubbles.single().translated)
        assertFalse(result.containsFresh)
        assertTrue(ai.exchanges.isEmpty())
    }

    @Test
    fun `mixed text pages only ask the preview model for uncached balloons`() = runBlocking {
        val attempted = CountDownLatch(1)
        val requested = CompletableDeferred<List<String>>()
        val local = PreviewTranslator { lines, _, _ ->
            requested.complete(lines)
            attempted.countDown()
        }
        val ai = FakeHttpServer { ex ->
            attempted.await(5, TimeUnit.SECONDS)
            val reply = """{"bubbles":[{"id":0,"en":"Come back!"}]}"""
            ex.respond(200, """{"choices":[{"message":{"content":${JSONObject.quote(reply)}}}]}""")
        }.also { server = it }
        val opts = settings.copy(
            provider = LlmProvider.CUSTOM, model = "m", customUrl = ai.base + "chat",
            aiVision = AiVisionMode.OFF, fastPreview = true,
        )
        val (frame, sources) = balloons(320f to "잠깐기다려요", 800f to "다시돌아와요")
        val cache = TranslationCache()
        cache.put(TranslationCache.key(LlmEngine(opts).cacheNamespace, SourceLang.KO.name, sources.first().src), "Wait!")
        val pipeline = TranslatePipeline(ocrFor(sources), TranslationService(cache), cache, preview = local)
        val updates = ArrayList<TranslatePipeline.PageResult>()
        val result = pipeline.translate(pipeline.analyze(frame, opts), opts, onPartial = { updates.add(it) })
        assertEquals(listOf(sources.last().src), withTimeout(1_000) { requested.await() })
        assertEquals("Wait!", updates.first().bubbles.single().translated)
        assertFalse(updates.first().containsFresh)
        assertEquals(listOf("Wait!", "Come back!"), result.bubbles.map { it.translated })
    }

    @Test
    fun `preview paints while the provider waits but cannot win over an answer or enter memory`() = runBlocking {
        val ai = failingAi()
        val enabled = settings.copy(fastPreview = true)
        val (frame, sources) = balloons(320f to "잠깐기다려요", 800f to "다시돌아와요")
        val answers = listOf(sources[0].copy(en = "Wait!"), sources[1].copy(en = "Come back!"))
        val ready = CompletableDeferred<Unit>()
        val firstAnswer = CompletableDeferred<Unit>()
        val late = CompletableDeferred<Unit>()
        var calls = 0
        val local = PreviewTranslator { lines, lang, send ->
            calls++
            assertEquals(SourceLang.KO, lang)
            assertEquals(sources.map { it.src }, lines)
            send(0, "One moment.")
            send(1, "Return.")
            ready.complete(Unit)
            firstAnswer.await()
            send(0, "Too late.")
            late.complete(Unit)
        }
        val read = CannedRead(answers, before = { ready.await() }, afterItem = {
            if (it == answers.first()) {
                firstAnswer.complete(Unit)
                late.await()
            }
        })
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(ocrFor(sources), TranslationService(cache), cache, preview = local)
        val updates = ArrayList<TranslatePipeline.PageResult>()
        val result = withTimeout(5_000) {
            pipeline.translate(pipeline.analyze(frame, enabled), enabled, read = read, onPartial = { updates += it })
        }
        assertTrue(updates.first().bubbles.isEmpty())
        assertFalse(updates.first().containsFresh)
        assertEquals(listOf("One moment."), updates.first().previews.map { it.translated })
        val mixed = updates.first { it.containsFresh }
        assertEquals(listOf("Wait!"), mixed.bubbles.map { it.translated })
        assertEquals(listOf("Return."), mixed.previews.map { it.translated })
        assertFalse(updates.any { p -> p.previews.any { it.translated == "Too late." } })
        assertTrue(updates.last().previews.isEmpty())
        assertTrue(result.previews.isEmpty())
        assertEquals(answers.map { it.en }, result.bubbles.map { it.translated })
        assertEquals(answers, pipeline.lastItems)
        val again = pipeline.translate(
            pipeline.analyze(frame, enabled), enabled, read = CannedRead(emptyList()), onPartial = { updates += it },
        )
        assertFalse(again.containsFresh)
        assertEquals(answers.map { it.en }, again.bubbles.map { it.translated })
        assertEquals(1, calls)
        assertTrue(ai.exchanges.isEmpty())
    }

    @Test
    fun `previews require opt-in and a slow local model never delays a completed page`() = runBlocking {
        val ai = failingAi()
        val (frame, sources) = balloons(640f to "잠깐기다려요")
        val answer = sources.single().copy(en = "Wait!")
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val local = PreviewTranslator { _, _, _ ->
            try {
                started.complete(Unit)
                awaitCancellation()
            } finally {
                stopped.complete(Unit)
            }
        }
        for (enabled in listOf(false, true)) {
            val opts = settings.copy(fastPreview = enabled)
            val cache = TranslationCache()
            val pipeline = TranslatePipeline(ocrFor(sources), TranslationService(cache), cache, preview = local)
            val read = CannedRead(listOf(answer), before = { if (enabled) started.await() })
            val result = withTimeout(5_000) {
                pipeline.translate(
                    pipeline.analyze(frame, opts), opts, read = read, onPartial = { assertTrue(it.previews.isEmpty()) },
                )
            }
            assertEquals(enabled, started.isCompleted)
            assertEquals(enabled, stopped.isCompleted)
            assertEquals(answer.en, result.bubbles.single().translated)
        }
        assertTrue(ai.exchanges.isEmpty())
    }

    @Test
    fun `on text-only reads a failed local model cannot change or delay the provider's answer`() = runBlocking {
        val attempted = CountDownLatch(1)
        val local = PreviewTranslator { _, _, send ->
            send(0, "One moment.")
            attempted.countDown()
            error("model unavailable")
        }
        val ai = FakeHttpServer { ex ->
            attempted.await(5, TimeUnit.SECONDS)
            val reply = """{"bubbles":[{"id":0,"en":"Wait!"}]}"""
            ex.respond(200, """{"choices":[{"message":{"content":${JSONObject.quote(reply)}}}]}""")
        }.also { server = it }
        val opts = settings.copy(
            provider = LlmProvider.CUSTOM, model = "m", customUrl = ai.base + "chat",
            aiVision = AiVisionMode.OFF, fastPreview = true,
        )
        val (frame, sources) = balloons(640f to "잠깐기다려요")
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(ocrFor(sources), TranslationService(cache), cache, preview = local)
        val partials = ArrayList<TranslatePipeline.PageResult>()
        val result = pipeline.translate(pipeline.analyze(frame, opts), opts, onPartial = { partials += it })
        assertEquals("One moment.", partials.first().previews.single().translated)
        assertEquals("Wait!", result.bubbles.single().translated)
        assertTrue(result.previews.isEmpty())
        assertNull(result.failure)
        assertEquals(1, ai.exchanges.size)
        assertFalse(ai.exchanges.single().body.contains("One moment."))
        assertFalse(ai.exchanges.single().body.contains("image_url"))
    }

    @Test
    fun `scrolling away cancels the preview with the read and leaves no word behind`() = runBlocking {
        val ai = failingAi()
        val ready = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val local = PreviewTranslator { _, _, send ->
            try {
                send(0, "One moment.")
                awaitCancellation()
            } finally {
                stopped.complete(Unit)
            }
        }
        val opts = settings.copy(fastPreview = true)
        val (frame, sources) = balloons(640f to "잠깐기다려요")
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(ocrFor(sources), TranslationService(cache), cache, preview = local)
        val pass = launch {
            val read = CannedRead(emptyList(), before = { awaitCancellation() })
            pipeline.translate(pipeline.analyze(frame, opts), opts, read = read, onPartial = {
                if (it.previews.isNotEmpty()) ready.complete(Unit)
            })
        }
        withTimeout(5_000) {
            ready.await()
            pass.cancelAndJoin()
        }
        assertTrue(stopped.isCompleted)
        assertTrue(pipeline.lastItems.isEmpty())
        val answer = sources.single().copy(en = "Wait!")
        val next = pipeline.translate(
            pipeline.analyze(frame, settings), settings, read = CannedRead(listOf(answer)),
            onPartial = { assertTrue(it.previews.isEmpty()) },
        )
        assertEquals("Wait!", next.bubbles.single().translated)
        assertTrue(ai.exchanges.isEmpty())
    }

    @Test
    fun `a cached answer is replayed only onto the lettering it was written for`() = runBlocking {
        failingAi()
        val diagnosed = settings.copy(diagnostics = true)
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(NoOcr(), TranslationService(cache), cache)
        suspend fun stop(on: Bitmap, answer: PageItem) =
            pipeline.translate(pipeline.analyze(on, diagnosed), diagnosed, read = CannedRead(listOf(answer)))
        fun TranslatePipeline.PageResult.replayed() = diag.orEmpty().contains("cached")
        val (first, a) = balloons(640f to "ABCD")
        val (other, b) = balloons(640f to "WXYZ")
        val why = a.single().copy(en = "Why?")
        val what = b.single().copy(en = "What?")
        // Read AI-first, OCR has read neither balloon: the key is only the
        // layout of their lettering, and it is the same.
        suspend fun key(page: Bitmap) = PageKey.regionHash(page, pipeline.analyze(page, diagnosed).bubbles.single().box)
        assertEquals(key(first), key(other))

        assertEquals(listOf("Why?"), stop(first, why).bubbles.map { it.translated })
        val again = stop(first.copy(Bitmap.Config.ARGB_8888, false), why.copy(en = "Hm?"))
        assertTrue("memory finds the lettering again: the answer is replayed", again.replayed())
        assertEquals(listOf("Why?"), again.bubbles.map { it.translated })

        val next = stop(other, what)
        assertFalse("other lettering is read, whatever the key says", next.replayed())
        assertEquals(listOf("What?"), next.bubbles.map { it.translated })
        // The key now holds the other page's answer, which memory's own
        // word for the first page's lettering tells apart.
        val back = stop(first.copy(Bitmap.Config.ARGB_8888, false), why.copy(en = "Hm?"))
        assertFalse("nor is it replayed onto the first page", back.replayed())
        assertEquals(listOf("Why?"), back.bubbles.map { it.translated })
    }

    @Test
    fun `a strip read that fails letters no half of a balloon its edge cut`() = runBlocking {
        failingAi()
        val cache = TranslationCache()
        val pipeline = TranslatePipeline(NoOcr(), TranslationService(cache), cache)
        val (before, lines) = balloons(900f to "ABCD")
        val whole = lines.single().copy(en = "Where were you? I looked everywhere.")
        pipeline.translate(pipeline.analyze(before, settings), settings, read = CannedRead(listOf(whole)))

        // Scrolled 300 rows, bringing a new balloon into view. The strip read
        // for it begins partway down the old one, and the model reads the
        // half it was shown as a line of its own before the read fails.
        val (after, now) = balloons(600f to "ABCD", 1000f to "WXYZ")
        val old = now[0].box
        val strip = Rect(0, old.centerY(), 720, 1280)
        // Boxed on the strip, as the model boxes what it is shown.
        val half = PageItem(Rect(old.left, 1, old.right, old.bottom - strip.top), ItemKind.SPEECH, "CD", "I looked everywhere.")
        val match = ScrollMatch.of(after)
        val read = StripRead(CannedRead(listOf(half), GeminiRateLimited("quota exceeded")), strip, 300, Seen(match, emptyList()), match)
        val partials = ArrayList<TranslatePipeline.PageResult>()
        val result = pipeline.translate(pipeline.analyze(after, settings), settings, onPartial = { partials += it }, read = read)

        assertEquals("rate limited", result.failure)
        // Memory holds the balloon whole, and it stays lettered whole, as
        // it was while the read streamed.
        assertEquals(listOf(whole.en), result.bubbles.map { it.translated })
        for (p in partials) assertEquals(listOf(whole.en), p.bubbles.map { it.translated })
    }

    @Test
    fun `a rejected key is an alert as well as the reason`() {
        failingAi()
        val (_, result) = pass(CannedRead(emptyList(), GeminiHttpException(401, "API key not valid")))

        assertEquals("key rejected", result.failure)
        assertEquals("Gemini rejected the API key — check it in MangaLens", result.alert)
        assertTrue(result.bubbles.isEmpty())
    }
}
