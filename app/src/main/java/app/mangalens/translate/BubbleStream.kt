package app.mangalens.translate

import org.json.JSONObject

/**
 * Pulls the entries of a reply's `"bubbles"` array out one at a time as the
 * reply's text streams in.
 *
 * A page's answer is a JSON object the model writes over several seconds,
 * and nothing about the first balloon depends on the last. Waiting for the
 * closing brace before painting anything is the single largest delay the
 * reader feels in AI mode; with the array parsed as it arrives, each
 * balloon can be painted the moment its entry closes, and the page fills
 * in the order the model reads it.
 *
 * Parsing is by brace matching with string and escape awareness, so a `}`
 * inside a translated line never closes an entry early. Anything before
 * the array — a markdown fence, prose — is skipped; anything malformed
 * ends the stream quietly, and the caller's full parse of the finished
 * reply decides what the page finally shows.
 */
class BubbleStream(private val key: String = "bubbles") {

    private val buf = StringBuilder()
    private var arrayFound = false
    private var scan = 0
    private var done = false
    private var objectStart = -1
    private var depth = 0
    private var inString = false
    private var escaped = false

    /** Appends [delta] and returns every entry that became complete with it. */
    fun feed(delta: String): List<JSONObject> {
        if (done || delta.isEmpty()) return emptyList()
        buf.append(delta)
        return drain()
    }

    private fun drain(): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        if (!arrayFound) {
            val k = buf.indexOf("\"$key\"")
            if (k < 0) return out
            val colon = buf.indexOf(":", k + key.length + 2)
            if (colon < 0) return out
            val bracket = buf.indexOf("[", colon)
            if (bracket < 0) return out
            for (i in colon + 1 until bracket) {
                if (!buf[i].isWhitespace()) {
                    done = true
                    return out
                }
            }
            arrayFound = true
            scan = bracket + 1
        }
        // A delta can end halfway through an escape sequence. Keep the
        // parser state there instead of rescanning the entry on every token.
        while (scan < buf.length) {
            val c = buf[scan++]
            if (depth == 0) {
                if (c.isWhitespace() || c == ',') continue
                if (c != '{') {
                    done = true
                    break
                }
                objectStart = scan - 1
            }
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        val text = buf.substring(objectStart, scan)
                        runCatching { JSONObject(text) }.getOrNull()?.let { out.add(it) }
                    }
                }
            }
        }
        // LlmHttp keeps the complete response for validation. Here we
        // only need to retain the current unfinished entry.
        if (depth == 0) {
            buf.setLength(0)
            scan = 0
        } else if (objectStart > 0) {
            buf.delete(0, objectStart)
            scan -= objectStart
            objectStart = 0
        }
        return out
    }
}
