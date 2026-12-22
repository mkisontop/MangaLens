package app.mangalens.translate

import app.mangalens.settings.AppSettings
import app.mangalens.settings.LlmProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
