package app.mangalens.translate

import app.mangalens.settings.SourceLang
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import java.io.Closeable

/** A transient draft for a recognised balloon. The provider owns the final text. */
fun interface PreviewTranslator {
    suspend fun translate(lines: List<String>, lang: SourceLang, onLine: suspend (Int, String) -> Unit)
}

/**
 * Owned by one capture session. A page may end while its language pack is
 * downloading. The next page can join that task without starting over.
 * No client or download is created until the reader opts in.
 */
internal class LocalPreviews(
    private val create: (String) -> Translator = { source ->
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(source)
                .setTargetLanguage(TranslateLanguage.ENGLISH)
                .build(),
        )
    },
) : PreviewTranslator, Closeable {
    private class Model(val client: Translator, var ready: Task<Void>? = null)

    private val models = mutableMapOf<String, Model>()
    private var closed = false

    @Synchronized
    private fun prepare(lang: SourceLang): Pair<Translator, Task<Void>>? {
        if (closed) return null
        val source = when (lang) {
            SourceLang.KO -> TranslateLanguage.KOREAN
            SourceLang.JA -> TranslateLanguage.JAPANESE
            SourceLang.ZH -> TranslateLanguage.CHINESE
            // Auto waits for OCR. Never download all three languages speculatively.
            SourceLang.AUTO -> return null
        }
        val model = models.getOrPut(source) { Model(create(source)) }
        val ready = model.ready?.takeIf { !it.isComplete || it.isSuccessful }
            ?: model.client.downloadModelIfNeeded(DownloadConditions.Builder().requireWifi().build())
                .also { model.ready = it }
        return model.client to ready
    }

    /** Begin the Wi-Fi download while the user is switching to the reader. */
    fun warm(lang: SourceLang) {
        runCatching { prepare(lang) }
    }

    override suspend fun translate(lines: List<String>, lang: SourceLang, onLine: suspend (Int, String) -> Unit) {
        if (lines.isEmpty()) return
        currentCoroutineContext().ensureActive()
        val (client, ready) = prepare(lang) ?: return
        ready.await()
        // Queue one line at a time. ML Kit tasks already submitted survive
        // cancellation and would delay the first balloon on the next page.
        for ((i, line) in lines.withIndex()) {
            currentCoroutineContext().ensureActive()
            val english = client.translate(line).await()
            currentCoroutineContext().ensureActive()
            onLine(i, english)
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        models.values.forEach { runCatching { it.client.close() } }
        models.clear()
    }
}
