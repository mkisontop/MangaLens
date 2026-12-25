package app.mangalens.translate

import app.mangalens.ocr.BubbleKind
import app.mangalens.settings.AppSettings
import app.mangalens.settings.SourceLang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * The "master translator" text engine: sends the whole page of bubbles in one
 * request together with the story so far, the persistent glossary and the cast
 * of characters, so pronouns, tone, honorifics and names stay consistent
 * across pages and sessions. Understands bubble kinds (dialogue vs SFX) and
 * sentences split across balloons, and returns any new names, terms and
 * character details it established.
 *
 * Without the page image this engine cannot see who is drawn where, so speaker
 * attribution rests on turn-taking and the established cast rather than on
 * balloon tails — which is exactly why it asks for the speaker explicitly and
 * banks what it learns. [VisionLlmEngine] is the stronger path when the
 * lettering itself is hard.
 */
class LlmEngine(
    private val settings: AppSettings,
    private val glossary: GlossaryStore? = null,
    private val cast: CastBook? = null,
) {

    /** Short name shown in the status pill, e.g. "Claude" or "Gemini". */
    val label: String get() = LlmHttp.providerLabel(settings)

    /** Cache namespace: the provider and the model, so a new model never replays an old one's lines. */
    val cacheNamespace: String get() = label + ":" + settings.effectiveModel()

    /** Translates every item as dialogue; the result matches [items] in size and order. */
    suspend fun translate(items: List<String>, lang: SourceLang): List<String> =
        translateWithKinds(
            items,
            List(items.size) { BubbleKind.DIALOGUE },
            List(items.size) { -1 },
            List(items.size) { 0 },
            lang,
        )

    /**
     * @param onEntry receives each bubble's English as the model finishes
     *   it, by input index, so a page can be painted while the rest of the
     *   reply streams. The returned list is the complete answer regardless.
     */
    suspend fun translateWithKinds(
        items: List<String>,
        kinds: List<BubbleKind>,
        runs: List<Int>,
        parts: List<Int>,
        lang: SourceLang,
        onEntry: (suspend (Int, String) -> Unit)? = null,
    ): List<String> = withContext(Dispatchers.IO) {
        LlmHttp.requireConfig(settings)
        // Noted before the memory is taken: see the learning below.
        val generation = StoryContext.generation

        val bubbles = JSONArray()
        items.forEachIndexed { i, t ->
            val o = JSONObject()
                .put("id", i)
                .put("text", t)
                .put("kind", if (kinds.getOrNull(i) == BubbleKind.SFX) "sfx" else "dialogue")
            val run = runs.getOrNull(i) ?: -1
            if (run >= 0) o.put("run", run).put("part", parts.getOrNull(i) ?: 0)
            bubbles.put(o)
        }
        // Series memory first, page last: see LlmHttp.
        val stable = JSONObject()
            .put("glossary", JSONObject(glossary?.snapshot() ?: emptyMap<String, String>()))
            .put("characters", JSONObject(cast?.describeAll() ?: emptyMap<String, String>()))
            .toString()
        val page = JSONObject()
            .put("source_language", lang.name.lowercase())
            .put("story_so_far", JSONArray(StoryContext.snapshot()))
            .put("bubbles", bubbles)
            .toString()

        // A stream and its final JSON must select the same first valid
        // answer per id. A later repeat cannot overwrite a visible line.
        fun entry(o: JSONObject, seen: BooleanArray): Pair<Int, String>? {
            val id = o.bubbleIndex(items.size) ?: return null
            if (seen[id] || o.optString("kind") == "skip") return null
            val en = ModelText.english(items[id], o.opt("en")) ?: return null
            seen[id] = true
            return id to en
        }

        val streamed = BooleanArray(items.size)
        val stream = if (onEntry == null) null else BubbleStream()
        val raw = LlmHttp.complete(
            settings, SYSTEM_PROMPT, stable, emptyList(), page,
            effort = LlmHttp.effortLevel(settings, vision = false),
            vision = false,
            onDelta = if (stream == null) null else { delta ->
                for (o in stream.feed(delta)) {
                    val (id, en) = entry(o, streamed) ?: continue
                    onEntry!!(id, en)
                }
            },
        )

        val reply = LlmHttp.extractJsonObject(raw)
        val out = MutableList(items.size) { "" }
        val who = MutableList(items.size) { "" }
        val seen = BooleanArray(items.size)
        val arr = reply.optJSONArray("bubbles") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val (id, en) = entry(o, seen) ?: continue
            out[id] = en
            who[id] = ModelText.line(o.opt("who")).take(24)
        }
        // A reply that lands after the reader moved on to another work (a
        // long pause, "New series") still translates its page, but what it
        // would teach belongs to the work it was asked about.
        if (generation == StoryContext.generation) {
            reply.optJSONObject("new_terms")?.let { terms ->
                val learned = HashMap<String, String>()
                for (k in terms.keys()) learned[k] = terms.optString(k, "")
                glossary?.learn(learned)
            }
            cast?.learn(CastBook.parse(reply.optJSONObject("characters")))
            out.forEachIndexed { i, en ->
                if (en.isNotBlank() && kinds.getOrNull(i) != BubbleKind.SFX) {
                    StoryContext.remember(en, who[i])
                }
            }
        }
        out
    }

    companion object {
        internal val SYSTEM_PROMPT = """
Translate this page of manga/manhwa/manhua speech bubbles into scanlation-quality English for direct typesetting. Use the "glossary", "characters" and "story_so_far". Bubbles arrive in reading order.
"source_language" is a guess from settings. Aggregator sites often serve raws already translated once (Spanish is common) — translate whatever language the text actually is into the same natural English. If a bubble is already English, answer it with "kind":"skip".

WHO IS SPEAKING — decide this before you translate
Japanese, Korean and Chinese omit the subject constantly, so a line's meaning depends on who is saying it and to whom. Work out the speaker of each dialogue bubble from turn-taking against "story_so_far", forms of address, and each character's register in "characters". Return it as "who".
Resolve the omitted subject from that speaker and commit to it. If it is genuinely unresolvable, use a subjectless English phrasing ("Not going back." / "Can't do it.") rather than inventing a pronoun.
Honour "characters" exactly: once a character has a pronoun there, keep it. Never re-decide a character's gender between pages — a consistent pronoun matters more than a freshly-guessed one.

SPLIT SENTENCES
Bubbles sharing a "run" value are ONE sentence broken across balloons, in "part" order. Translate the whole sentence first, then split the English across the parts so each balloon carries its share and they read continuously. Never translate a part as though it were a complete sentence, and never repeat the whole sentence in every part.

VOICE
- Write the way real people speak. Contractions, slang where the source is slangy, formal where it is formal. Match each line's emotion: shouting, whispering, teasing, panic.
- Match each speaker's register from "characters" so a character sounds like themselves across pages.
- Use the glossary EXACTLY for any name or term it contains. Romanize new names sensibly and keep them consistent within the page.
- Keep honorifics that carry nuance (oppa, hyung, noona, unnie, -nim, -ssi, senpai, -san, -sama, -chan, shifu, gege, jiejie).
- Keep lines as tight as real typeset dialogue. No translator notes, no explanations.
- Natural, idiomatic English as a skilled native scanlator writes it: carry meaning, intent and tone, not word order; no calques (idioms and sentence particles become what an English speaker would say). Rephrase, never reinterpret: add nothing the source does not say.
- Faithful and complete: never omit, summarise or soften; match crudeness and heat. Explicit scenes use the plain words of English adult comics, never clinical or anatomical terms.
- Proofread every line: correct spelling, grammar and punctuation.

DAMAGED INPUT
This text came from on-device OCR and may contain recognition errors, scrambled column order, or stray characters. Translate only the readable words in this bubble. Use context to disambiguate them, never to fill in missing dialogue. No line breaks or escaped breaks in English. If a bubble is pure noise (UI scraps, page numbers, unreadable fragments), skip it rather than guessing wildly.

SOUND EFFECTS
Bubbles with "kind":"sfx" are sound effects: render as punchy comic onomatopoeia in CAPS (WHAM, BA-DUMP, KRAK). Japanese SFX cover states as well as sounds — silence (シーン), staring (ジー), nervousness (ドキドキ) — so translate the effect, not a literal noise. If an sfx fragment is meaningless, skip it.

Respond with compact single-line JSON only. Put "bubbles" first. Omit empty fields and sections.
{"bubbles":[{"id":0,"who":"<speaker>","en":"<English>"}],"new_terms":{"<source name/term>":"<English>"},"characters":{"<English name>":{"pronoun":"he|she|they","register":"<how they speak>","note":"<role or relationship>"}}}
- One entry per input bubble, same ids. Sound effects need only "id" and "en". Return skipped bubbles last with only their "id" and "kind":"skip".
- "new_terms": ONLY newly established proper nouns / recurring terms not already in the glossary.
- "characters": ONLY characters on this page whose pronoun or register is not already recorded, or whom you can now describe more precisely.
""".trim()
    }
}
