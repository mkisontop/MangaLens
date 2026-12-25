package app.mangalens.translate

import app.mangalens.settings.SourceLang
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translator
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalPreviewsTest {
    private class Client : Translator {
        var downloads = 0
        var closed = 0
        var ready = TaskCompletionSource<Void>()
        val submitted = mutableListOf<String>()
        override fun downloadModelIfNeeded(): Task<Void> = error("Must wait for Wi-Fi")
        override fun downloadModelIfNeeded(conditions: DownloadConditions): Task<Void> {
            assertTrue(conditions.isWifiRequired)
            downloads++
            return ready.task
        }

        override fun translate(text: String): Task<String> {
            submitted += text
            return Tasks.forResult("draft $text")
        }

        override fun close() { closed++ }
    }

    @Test
    fun `automatic mode waits for OCR then shares a language download across page turns`() = runBlocking {
        val client = Client()
        val languages = mutableListOf<String>()
        val preview = LocalPreviews { code -> languages.add(code); client }
        preview.warm(SourceLang.AUTO)
        preview.translate(emptyList(), SourceLang.JA) { _, _ -> error("empty") }
        assertTrue(languages.isEmpty())
        preview.warm(SourceLang.KO)
        val oldPage = launch(start = CoroutineStart.UNDISPATCHED) {
            preview.translate(listOf("이전"), SourceLang.KO) { _, _ -> error("stale draft") }
        }
        oldPage.cancelAndJoin()
        client.ready.setResult(null)
        val shown = mutableListOf<Pair<Int, String>>()
        preview.translate(listOf("첫째", "둘째"), SourceLang.KO) { i, en -> shown += i to en }
        assertEquals(listOf(0 to "draft 첫째", 1 to "draft 둘째"), shown)
        assertEquals(listOf("첫째", "둘째"), client.submitted)
        assertEquals(1, client.downloads)
        preview.close()
        preview.close()
        preview.warm(SourceLang.JA)
        assertEquals(listOf("ko"), languages)
        assertEquals(1, client.closed)
    }

    @Test
    fun `a failed download is retried and cancelled pages submit no more work`() = runBlocking {
        val client = Client()
        val preview = LocalPreviews { client }
        preview.warm(SourceLang.JA)
        client.ready.setException(IllegalStateException("offline"))
        client.ready = TaskCompletionSource<Void>().apply { setResult(null) }
        val page = launch(start = CoroutineStart.UNDISPATCHED) {
            preview.translate(listOf("一つ", "二つ"), SourceLang.JA) { _, _ ->
                kotlinx.coroutines.awaitCancellation()
            }
        }
        page.cancelAndJoin()
        assertEquals(listOf("一つ"), client.submitted)
        assertEquals(2, client.downloads)
        preview.close()
    }
}
