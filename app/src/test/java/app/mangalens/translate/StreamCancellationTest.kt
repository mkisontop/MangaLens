package app.mangalens.translate

import app.mangalens.settings.AppSettings
import app.mangalens.settings.LlmProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StreamCancellationTest {
    private val first = """{"choices":[{"delta":{"content":"first"}}]}"""

    private suspend fun reply(server: FakeHttpServer, emit: (suspend (String) -> Unit)?): String =
        LlmHttp.complete(
            AppSettings(provider = LlmProvider.CUSTOM, customUrl = server.base),
            "system", "stable", emptyList(), "page", "low", vision = false, onDelta = emit,
        )

    @Test
    fun doneStopsReadingEvenWhenServerKeepsTheSocketOpen() = runBlocking {
        FakeHttpServer { exchange ->
            exchange.startEvents()
            exchange.event(first)
            exchange.event("[DONE]")
            exchange.awaitHangUp()
        }.use { server ->
            val deltas = mutableListOf<String>()
            val request = async(Dispatchers.IO) { reply(server) { deltas.add(it) } }
            withTimeout(5_000) { assertEquals("first", request.await()) }
            assertEquals(listOf("first"), deltas)
        }
    }

    @Test
    fun openAiFinishIncludesLastContentAndIgnoresNullReasons() = runBlocking {
        val events = Buffer()
        for ((content, reason) in listOf("first" to "null", " last" to "\"stop\"")) {
            events.writeUtf8("""data: {"choices":[{"delta":{"content":"$content"},"finish_reason":$reason}]}""")
                .writeUtf8("\n\n")
        }
        val tail = "data: [DONE]\n\n"
        events.writeUtf8(tail)
        val deltas = mutableListOf<String>()
        assertEquals("first last", LlmHttp.readEvents(events, anthropic = false) { deltas += it })
        assertEquals(listOf("first", " last"), deltas)
        assertEquals(tail, events.readUtf8())
    }

    @Test
    fun anthropicMessageStopFinishesTheReply() = runBlocking {
        val tail = "data: {\"type\":\"ping\"}\n\n"
        val events = Buffer()
            .writeUtf8("data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"first\"}}\n\n")
            .writeUtf8("data: {\"type\":\"message_stop\"}\n\n")
            .writeUtf8(tail)
        val deltas = mutableListOf<String>()
        assertEquals("first", LlmHttp.readEvents(events, anthropic = true) { deltas += it })
        assertEquals(listOf("first"), deltas)
        assertEquals(tail, events.readUtf8())
    }

    @Test
    fun scrollingAwayAbortsAStalledResponseBody() = runBlocking {
        val disconnected = CompletableDeferred<Unit>()
        FakeHttpServer { exchange ->
            exchange.startEvents()
            exchange.event(first)
            exchange.awaitHangUp()
            disconnected.complete(Unit)
        }.use { server ->
            val received = CompletableDeferred<String>()
            val request = async(Dispatchers.IO) { reply(server) { received.complete(it) } }
            withTimeout(5_000) {
                assertEquals("first", received.await())
                request.cancelAndJoin()
                disconnected.await()
            }
        }
    }
}
