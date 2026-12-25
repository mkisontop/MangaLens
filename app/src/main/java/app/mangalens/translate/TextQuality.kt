package app.mangalens.translate

import app.mangalens.ocr.Script
import org.json.JSONObject

/**
 * Rejects translations that would read as garbage on the page: empty results
 * and source echoed back untranslated. Better an untouched bubble than junk.
 *
 * Romanized kana is not gated. The model is told to skip what it cannot
 * read rather than romanize it, and a shouted name (カナタ! -> "Kanata!") is
 * legitimate romaji that a romanization check would throw away.
 */
object JunkFilter {

    /** Returns null when the translation should not be rendered at all. */
    fun accept(source: String, translated: String): String? {
        val out = ModelText.english(source, translated) ?: return null
        // Untranslated echo: painting the original text over itself helps nobody.
        if (Script.cjkCount(out) > out.length * 0.4f) return null
        // The Latin flavour of the same failure — a Spanish source coming
        // back as the same Spanish. Short identical answers are left alone:
        // "No!" translates to "No!" legitimately.
        if (Script.cjkCount(source) == 0) {
            val a = source.lowercase().filter { it.isLetterOrDigit() }
            if (a.length >= 12 && a == out.lowercase().filter { it.isLetterOrDigit() }) return null
        }
        val letters = out.count { it.isLetter() }
        if (letters < 2) return null
        return out
    }
}

/**
 * Model strings after JSON decoding. A model can copy a printed line break as
 * a literal escape, even inside valid JSON. Preserve source rows for vertical
 * text detection, but let the letterer choose every English line break.
 * Never reparse the whole string as JSON (quotes and other slashes are data).
 */
internal object ModelText {
    private val escapedBreak = Regex("""\\+(?:[nr]|u000[aAdD])""")
    private val breaks = Regex("""[ \t]*[\r\n\u2028\u2029]+[ \t]*""")
    private val spaces = Regex("""[ \t]{2,}""")

    fun source(value: Any?): String {
        val raw = value as? String ?: return ""
        val decoded = if ('\\' in raw) escapedBreak.replace(raw, "\n") else raw
        return breaks.replace(decoded, "\n").trim()
    }

    fun line(value: Any?): String = spaces.replace(source(value).replace('\n', ' '), " ")

    /** Validate before publishing, caching or feeding a line back as story context. */
    fun english(src: String, value: Any?): String? {
        val text = line(value)
        if (src.isBlank() || text.isEmpty()) return null
        // Punctuation alone cannot be evidence for spoken dialogue. Keep
        // legitimate short interjections, numeric signs, ellipses and symbols.
        if (src.none(Char::isLetterOrDigit) && text.any(Char::isLetterOrDigit)) return null
        if (Script.cjkCount(text) > 0 && text.none { it in 'a'..'z' || it in 'A'..'Z' }) return null
        return text
    }
}

/** Don't coerce fractional ids into another speaker's balloon. */
internal fun JSONObject.bubbleIndex(size: Int): Int? {
    val number = opt("id") as? Number ?: return null
    val id = number.toInt()
    return id.takeIf { it in 0 until size && it.toDouble() == number.toDouble() }
}
