package app.mangalens.translate

import app.mangalens.settings.AppSettings
import app.mangalens.settings.LlmProvider
import app.mangalens.settings.SourceLang
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Translation is the AI's alone. When the AI fails, the failure is what
 * comes back — never some other translation in its place, which the reader
 * could not tell from the AI's own — and the failure keeps its type, so the
 * pill can say whether it was the key, the network or the rate limit.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranslationServiceTest {

    private var server: FakeHttpServer? = null

    @Before
    fun setUp() {
        GeminiApi.resetLearned()
        StoryContext.reset()
    }

    @After
    fun tearDown() {
        server?.close()
        GeminiApi.base = GeminiApi.BASE
        GeminiApi.resetLearned()
        StoryContext.reset()
    }

    private fun serve(handler: (FakeHttpServer.Exchange) -> Unit): FakeHttpServer =
        FakeHttpServer(handler).also {
            server = it
            GeminiApi.base = it.base
        }

    private fun custom(srv: FakeHttpServer) =
        AppSettings(provider = LlmProvider.CUSTOM, model = "m", customUrl = srv.base + "chat", apiKey = "k")

    private val lines = listOf("괜찮아.", "내가 지켜줄게.")

    @Test
    fun `word boundaries distinguish otherwise identical text in the cache`() {
        fun key(text: String) = TranslationCache.key("Gemini", "KO", text)
        assertTrue(key("아버지가 방에") != key("아버지 가방에"))
        assertEquals(key("아버지가 방에"), key(" 아버지가\n  방에 "))
    }

    @Test
    fun `one clean answer per OCR id is streamed remembered and replayed`() = runBlocking {
        val srv = serve { ex ->
            val content = """{"bubbles":[{"id":0.5,"en":"Wrong balloon."},{"id":0,"en":"It's\\nokay."},{"id":0,"en":"Second guess."},{"id":1,"en":"I'll\\nprotect you."}]}"""
            val answer = JSONObject().put("message", JSONObject().put("content", content))
            ex.respond(200, JSONObject().put("choices", JSONArray().put(answer)).toString())
        }
        val settings = custom(srv)
        val service = TranslationService(TranslationCache())
        val progress = mutableListOf<Map<Int, String>>()
        val fresh = service.translate(lines, SourceLang.KO, settings) { texts, _ -> progress.add(texts) }
        val clean = listOf("It's okay.", "I'll protect you.")
        assertEquals(clean, fresh.texts)
        assertTrue(progress.isNotEmpty())
        assertTrue(progress.all { step -> step.all { (i, text) -> text == clean[i] } })
        assertEquals(clean, service.translate(lines, SourceLang.KO, settings).texts)
        assertEquals(clean.map { "— $it" }, StoryContext.snapshot())
        assertEquals(1, srv.exchanges.size)
    }

    @Test
    fun `a mixed page paints independent cache hits before sending the new lines`() = runBlocking {
        val srv = serve { ex ->
            val content = """{"bubbles":[{"id":0,"en":"I'll protect you."}]}"""
            val answer = JSONObject().put("message", JSONObject().put("content", content))
            ex.respond(200, JSONObject().put("choices", JSONArray().put(answer)).toString())
        }
        val settings = custom(srv)
        val ns = LlmEngine(settings).cacheNamespace
        val cache = TranslationCache()
        cache.put(TranslationCache.key(ns, SourceLang.KO.name, lines.first()), "It's okay.")
        val service = TranslationService(cache)
        val replay = mutableListOf<Map<Int, String>>()
        val result = service.translate(lines, SourceLang.KO, settings) { texts, fresh ->
            if (!fresh) {
                assertTrue(srv.exchanges.isEmpty())
                replay.add(texts)
            }
        }
        assertEquals(listOf(mapOf(0 to "It's okay.")), replay)
        assertTrue(result.containsFresh)
        assertEquals(listOf("It's okay.", "I'll protect you."), result.texts)
        assertEquals(1, srv.exchanges.size)
        assertTrue(!service.translate(lines, SourceLang.KO, settings).containsFresh)
    }

    @Test
    fun `a cached clause being retranslated with its sentence does not flash on its own`() = runBlocking {
        val srv = serve { ex -> ex.respond(500, "{}") }
        val settings = custom(srv)
        val cache = TranslationCache()
        cache.put(TranslationCache.key(LlmEngine(settings).cacheNamespace, SourceLang.KO.name, lines.first()), "It's okay.")
        try {
            TranslationService(cache).translate(lines, SourceLang.KO, settings, runs = listOf(1, 1)) { _, _ ->
                fail("A broken run was replayed")
            }
            fail("Expected the AI's failure")
        } catch (e: RuntimeException) {
            assertTrue(e.message.orEmpty().contains("HTTP 500"))
        }
        assertEquals(1, srv.exchanges.size)
    }

    @Test
    fun `an AI that fails is reported, not answered in other words`() = runBlocking {
        val srv = serve { ex -> ex.respond(500, "{\"error\":\"down\"}") }
        try {
            TranslationService(TranslationCache()).translate(lines, SourceLang.KO, custom(srv))
            fail("expected the AI's failure")
        } catch (e: RuntimeException) {
            assertTrue(e.message, e.message.orEmpty().contains("HTTP 500"))
        }
        // The AI was asked once, and nothing else was asked at all.
        assertEquals(1, srv.exchanges.size)
    }

    @Test
    fun `a gemini rate limit comes back as itself`() = runBlocking {
        val srv = serve { ex ->
            ex.respond(429, "{\"error\":{\"code\":429,\"message\":\"Resource has been exhausted\",\"status\":\"RESOURCE_EXHAUSTED\"}}")
        }
        val settings = AppSettings(provider = LlmProvider.GEMINI, apiKey = "k", model = "gemini-flash-latest")
        try {
            TranslationService(TranslationCache()).translate(lines, SourceLang.KO, settings)
            fail("expected the rate limit")
        } catch (e: GeminiRateLimited) {
            // The type the status pill names the cause by.
        }
        assertTrue(srv.exchanges.isNotEmpty())
    }

    @Test
    fun `no key fails before anything is sent`() = runBlocking {
        val srv = serve { ex -> ex.respond(500, "{}") }
        try {
            TranslationService(TranslationCache()).translate(lines, SourceLang.KO, AppSettings(apiKey = ""))
            fail("expected no key")
        } catch (e: RuntimeException) {
            assertEquals("No API key set for Gemini", e.message)
        }
        assertEquals(0, srv.exchanges.size)
    }

    @Test
    fun `the AI's answers come back in its own words and are kept for the next pass`() = runBlocking {
        val reply = JSONObject().put(
            "bubbles",
            JSONArray()
                .put(JSONObject().put("id", 0).put("en", "It's okay.").put("kind", "dialogue"))
                .put(JSONObject().put("id", 1).put("en", "I'll protect you.").put("kind", "dialogue")),
        ).toString()
        val srv = serve { ex ->
            ex.respond(200, JSONObject().put("choices", JSONArray().put(JSONObject().put("message", JSONObject().put("content", reply)))).toString())
        }
        val service = TranslationService(TranslationCache())
        val first = service.translate(lines, SourceLang.KO, custom(srv))
        assertEquals(listOf("It's okay.", "I'll protect you."), first.texts)
        assertEquals("Custom AI", first.engineLabel)
        val again = service.translate(lines, SourceLang.KO, custom(srv))
        assertEquals(first.texts, again.texts)
        assertEquals(1, srv.exchanges.size)
    }
}
