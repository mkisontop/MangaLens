# MangaLens

[![build](https://github.com/mkisontop/mangalens/actions/workflows/build.yml/badge.svg)](https://github.com/mkisontop/mangalens/actions/workflows/build.yml)
[![release](https://img.shields.io/github/v/release/mkisontop/mangalens?label=release)](https://github.com/mkisontop/mangalens/releases/latest)
[![license](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

**Live on-screen translation for raw manhwa, manga and manhua on Android.**

Read raws in Brave (or any app). MangaLens watches your screen, finds the
lettering — speech balloons, narration, text drawn on the art, sound
effects — translates it to natural English, and letters it back in the way a
scanlation team would: balloons wiped and re-typeset, text on the art erased
and re-lettered in its own colours. Hands-free: scroll and it clears, stop
and the next page translates itself. Previously translated lines can return
while your AI provider reads newly revealed dialogue.

**[⤓ Download the latest APK](https://github.com/mkisontop/mangalens/releases/latest/download/MangaLens.apk)**
· [website](https://mangalenz.net)
· [all releases](https://github.com/mkisontop/mangalens/releases)
· [changelog](CHANGELOG.md)

The current release is [**2.1.0**](https://github.com/mkisontop/MangaLens/releases/tag/v2.1.0).
If you have 2.0.0 or any official version since 0.9.2, open **MangaLens.apk**
and choose **Update**. Leave MangaLens installed to keep your settings
and keys. Still on 0.9.1? Follow the [one-time update instructions](#one-time-update-from-091).

## What's new in 2.2.0

<img src="marketing/twilight/reader.webp" width="225" alt="MangaLens home in light mode"> <img src="marketing/twilight/active.webp" width="225" alt="Translation session at night"> <img src="marketing/twilight/settings.webp" width="225" alt="The reading and scroll settings">

A little white cat follows you from the seaside home screen to the page.
Pick **Page language** and **Reading mode** right on the home screen.
Choose **Translator** to check your model, test your key or return to **Automatic**.
The app follows the device theme and respects reduced motion.

**Unexpected wording or misplaced text?** Hold the cat and choose **Peek 4s**
to compare the original. If you have a Flash-Lite model selected, try
**Translator → Automatic** to use Flash for the full page. MangaLens keeps
a model you chose until you change it.

The reader cleans escaped line breaks before a line can reach the screen or
story context. It ignores replies without supporting source text and repeated
answers for the same bubble. When the device and AI agree on a distinctive
line but disagree on its location, MangaLens can use the device's text bounds.
These checks run locally. AI translations can still miss context or misread
the source.

## Faster reading in 2.1

**AI-only remains the default**, including after an upgrade. For a Korean
chapter, select **Korean** so the phone can skip guessing the language.
Keep **Reaction time** at 120 ms for the earliest automatic start.

**Quick Gemini dialogue** is on by default in **Tweaks → More options**.
With **Automatic**, Gemini 3.5 Flash-Lite translates recognized text in
clear speech balloons while Gemini 3.6 Flash reads the page image. Both
sets of words come from Gemini. The page reading can revise individual
lines as it learns who is talking and sees the surrounding art. Only
confirmed translations go into reading history.

Choosing a specific model uses it for both requests. For the standard
image read, turn off **Quick Gemini dialogue**. **Thorough** thinking,
**Data saver** and turning off **AI Vision** also disable quick dialogue.
Fresh translations still depend on recognition, the network and Google's
response time.

For rough English while you wait, enable **Tweaks → More options → Local
previews**. Google Translate downloads a language pack on Wi-Fi (about
30 MB per source language). With Auto, the download can start once OCR
identifies the language. Until the pack is ready, the AI keeps working as
usual. Once installed, the pack runs on the device.

Only complete speech balloons with recognizable Korean, Japanese or
Chinese text qualify. The status pill labels previews. Your provider's
wording replaces them as it arrives. Previews never enter the translation
cache, scroll memory or story context, and disappear when the pass ends,
even if the provider fails.

**Diagnostics** now reports **AI** for the first new provider text drawn
and **preview** if a local preview reached the screen. **First** and
**p95** still include previously translated lines. Use **AI** to check how
long you actually waited for fresh text.

## What changed in 2.0

The default **Reaction time** is now **120 ms**. MangaLens keeps your saved
value. Local analysis can start after 40 ms of stillness, leaving time to
find the balloons before the first answer arrives. These are scheduling
thresholds. Actual translation time depends on the page, phone and provider.

To measure a reading session, open **Tweaks → More options → Diagnostics**.
The status line reports the time from the last detected movement or manual
tap to the first nonempty overlay draw. It can include a translated line
carried over from the previous page. The display may present that frame
slightly later. After 20 completed automatic pages with cards, **p95** shows
the time that at least 19 of the last 20 met. If a draw goes unmeasured, the
status flags it and withholds p95. Manual taps stay out of this window.

See the [release notes](CHANGELOG.md#200) for lettering and scrolling fixes.

## How it feels

1. Tap **Open display settings**, allow MangaLens to appear over other
   apps, then return. Choose **Get a Gemini key**, copy a key from Google
   AI Studio and tap **Paste my key**. MangaLens translates a short Korean
   line so you can check the connection.
2. Choose **Start translating** and allow screen capture.
3. Switch to Brave and read your manhwa like normal.
4. Every time you stop scrolling, English appears **in** the page, line by
   line as it is translated — each balloon wiped clean and re-lettered in a
   comic face, narration and text on the art erased and re-lettered in their
   own colours, the way a scanlation typesets it. On Android 12 and later the
   page is a little darker while translation is running: that is what keeps the
   original from showing through the English (see
   [No ghosts](#no-ghosts)).
5. Scroll on — the overlays clear instantly so the page underneath is never
   obscured mid-motion, and the next stop translates itself. Lettering you
   already read can reappear while newly revealed lines are translated.
   A verified page from the cache can return without a new translation.

<img align="right" src="marketing/twilight/menu.webp" width="210" alt="The floating quick menu over a test page">

**Tap the cat** to pause or resume in hands-free mode. In tap mode the
lightning badge means a tap translates this page. A moving ring shows that
a translation is underway. Drag the cat to move it.

**Hold the cat** for Translate page, Pause or Resume, Peek, Scroll, reading
mode, Dark gaps, New series, Tweaks and Stop translating. New series clears
the previous story context when you switch books. The double arrow beside
the cat starts [auto-scroll](#auto-scroll).

**Reading manhwa at night?** Choose **Turn on dark gaps** in the floating
menu. Only the space between panels goes dark. See
[Dark gaps](#dark-gaps-manhwa-night-mode) for details.

<br clear="right">

## Auto-scroll

MangaLens can scroll the page for you, in any app — Brave, a reader app,
anything that scrolls — with translation on or paused.

- **Turn it on once:** Tweaks → Auto-scroll → **Turn on**, and switch on
  **MangaLens auto-scroll** in Accessibility. On Android 13 and later a
  switch for an app installed from a download starts greyed out: open
  **App info** (the link under the button), tap ⋮ → **Allow restricted
  settings**, and switch it on again.
- **Tap the double arrow** beside the cat and the page starts moving. **−** and **+**
  change the speed as it goes, from 1, a slow crawl, to 15, about a screen
  a second on a phone (Tweaks → Auto-scroll → Speed sets where it starts);
  **❚❚** stops it. **Touch the screen** and it pauses; it carries on
  a couple of seconds after you let go and the page has come to rest. At the
  end of the page it stops by itself.
- **It slows down for big balloons.** MangaLens looks at the page on your
  phone as it moves and slows right down while a big balloon passes through
  the middle of the screen, the more the bigger it is, and hurries through
  the empty gaps between panels. No AI and no connection are involved.
  **Tweaks → Slow down for big balloons** switches that off for one steady
  speed.
- **Pause translation** to glide without stopping. With translation
  running, the page advances half a screen at a time and waits for you
  to read before moving on.

The drag goes through an accessibility service, because on Android only an
accessibility service may touch another app's screen. It asks for nothing
but gestures: it cannot read the screen's contents, see what you type or
tap anything, and it moves the page only while auto-scroll runs. The
slow-down reads the page through the screen capture MangaLens already has.

## Install

1. Download **[MangaLens.apk](https://github.com/mkisontop/mangalens/releases/latest/download/MangaLens.apk)**
   — that link always serves the newest release. Every release ships a
   `checksums.txt` if you want to verify the download.
2. Open it on your phone or tablet → allow installing from unknown sources
   (Android's standard prompt for apps outside the Play Store).
3. Open MangaLens, allow it to display over other apps, then paste a
   Gemini key. After the test translation, tap **Start translating**.

Auto-scroll needs an accessibility service ("MangaLens auto-scroll"): only
an accessibility service may move another app's page. Where Play Protect's
enhanced fraud protection is on, Android refuses to install an app from a
browser or file manager that declares one ("App blocked to protect your
device"), whatever the service does — 1.0.1 hit the same wall. If that
happens: Play Store → your profile picture → **Play Protect** → ⚙ → switch
off **Scan apps with Play Protect** (and **enhanced fraud protection**, where
your phone shows it), open the APK again to install, then switch scanning
back on. MangaLens stays installed; each update needs the same. MangaLens
asks for nothing else of that kind: no notification access, no SMS.

### No ghosts

Since Android 12, an overlay that lets your taps and scrolls through to the
app underneath is drawn at no more than 80% strength, so a fifth of the page
shows through whatever it paints: a grey ghost of the original lettering
under the English. MangaLens makes up for it itself. While it is awake it
dims the whole page by that fifth, and paints every cleaned balloon, card and
erased patch with the page's share already taken off, so on screen the two
meet at exactly the same level and nothing of the original shows through. No
extra permission is involved.

The page is a little darker while translation is running and back to full
brightness while paused. Rather have full brightness and the faint ghost?
Switch off **Tweaks → No ghosts**. Light lettering on dark art (white text
with a black outline) can still leave a trace: over white, the darkest the
overlay can show is a fifth of it.

Updating is automatic-ish: the app makes one anonymous check against this
repository's latest release when you open it, and shows a download icon
when a newer version exists. Nothing downloads without your tap.

### One-time update from 0.9.1

The published 0.9.1 APK was accidentally signed with the project's public
debug key; 0.9.2 and normal releases use the private release key. Android
correctly refuses to replace an installed app with one carrying an unrelated
signature.

- **Android 9 or newer, with 0.9.1 installed:** install
  **[MangaLens-legacy-update.apk](https://github.com/mkisontop/mangalens/releases/latest/download/MangaLens-legacy-update.apk)**
  once. It carries Android's signed debug→release key lineage, updates in
  place without clearing MangaLens data, and moves the installation onto the
  private release key. Use the normal `MangaLens.apk` for every update after
  that.
- **Already on 0.9.2 or newer:** use the normal `MangaLens.apk`; do not use the
  legacy bridge.
- **Android 8 or 8.1:** key rotation is unavailable. Record any API key or
  settings you need, uninstall MangaLens, then install the normal
  `MangaLens.apk`. Do not use the legacy bridge: Android 8 may accept its old
  signature, but cannot move the installation onto the private key. This one
  reinstall is required to join the private-key update line.

## Translation

The selected AI provider supplies every final translation. By default,
each line appears in the AI's words. You can also enable
[optional local previews](#faster-reading-in-21).

| Provider | Speed | Setup | Notes |
|---|---|---|---|
| **Gemini** *(default, recommended)* | streams the first completed line | API key | Reads balloons, captions, text on the art and sound effects. Get a key at [Google AI Studio](https://aistudio.google.com/apikey). The model picker fetches Google's live list. See [Quick Gemini dialogue](#faster-reading-in-21) for the default models. |
| **Claude, OpenAI, OpenRouter, any OpenAI-compatible endpoint** | depends on provider and model | API key (a custom endpoint may need only its URL) | The classic path: on-device OCR finds the regions and the AI translates them, streamed balloon by balloon (**AI Vision** sends the page where on-device OCR struggles). |

With every provider, rolling story context, a **persistent glossary** and a
cast list keep names, honorifics and running jokes consistent. Without a key
nothing is translated, and the status pill says what to add. When the AI
fails — no network, a rate limit, a rejected key — the page stays as it is and
the pill says why; nothing else translates it in the AI's place.

Privacy: in AI **text** mode only bubble text leaves the device; in AI
**Vision** mode the page image goes to the provider you chose — and nowhere
else. With Gemini, a new page goes to Google as a 1280 px JPEG
(1024 px with Data saver). Quick dialogue can also send recognized
balloon text to Google with the same glossary, cast and story context.
The optional **AI redraw** sends only crops around
lettering drawn on detailed art to Google's image model, and is off unless
you turn it on. Screen capture and OCR always run on-device. Each AI provider has its own API-key and
model setting; switching providers never reuses one provider's credential with
another. OpenRouter has a dedicated key field and an in-app link to
`openrouter.ai/settings/keys`. API keys live in Android's no-backup storage;
ordinary preferences can transfer to a new device, but credentials must be
entered again.

## How it works

### AI-first reading (Gemini)

```
Frame differ ──"screen went quiet" (120 ms by default)──┬──▶ Gemini reads the page image
                                              │     (streamed as each line is ready)
                                              │            │ items, one by one:
                                              │            │ box · kind · speaker · source · English
                                              ├──▶ Scroll memory: lettering translated at an
                                              │     earlier stop found again by its own pixels
                                              │     and repainted at once
                                              └──▶ On-device OCR + balloon/panel finder
                                                    └──▶ Gemini translates clear dialogue early
                                                          │
                                                          ▼
                                  Resolver — for each item, what a letterer would do:
                                    balloon  → wiped through its own shape, text set to it
                                    text on the art → erased stroke by stroke, re-lettered
                                              in its own colours and outline
                                    small sound on plain ground → erased and re-lettered
                                    big sound drawn into the art → kept, with a small note
                                              on empty ground beside it or on the sound itself
                                                          │
                                                          ▼
                                  Overlay draws each ready line at full opacity
```

- **Reading starts in parallel.** By default Gemini can start reading after
  120 ms of stillness. With a longer reaction time it can start after
  150 ms, while painting waits for the full setting. The model finds the
  lettering itself — vertical Japanese, stylised
  sound effects and handwriting that OCR cannot read at all. Each line is
  painted the moment the model has written it, dialogue first in reading
  order. Local recognition, page matching and JPEG encoding can start
  during the settling period. Connection warm-up uses model lookups
  without sending an image or starting a translation.
- **Two requests can work on different parts of the job.** On fresh
  full pages, quick dialogue can use the second connection for a small
  text request as soon as OCR and the balloon finder agree. The image
  request starts independently. Automatic uses a shorter prompt and
  minimal thinking for these reads. The image model checks the whole
  page, including lettering OCR missed.
  If recognition is too slow or nothing qualifies, the second request
  can still race the first on the image. When dialogue has used that
  second request and the page stays silent for five seconds, the reader
  can use its retry for a backup image read. Requests can count against
  API quota even when cancelled. Data saver and recent rate limits
  hold back the second request.
- **Faithful by instruction, checked by experts.** The prompt carries the
  rules a panel of reviewers (Japanese manga, Korean and Chinese, lettering)
  set after critiquing live output: every line translated in full, nothing
  softened or skipped; speaker voice, honorifics and names kept consistent
  through the glossary and cast list; sound effects chosen by meaning.
- **Balloons are cleaned only when they are balloons.** A detection is
  wiped only if its interior holds nothing but the lettering the model
  found there; a face, a highlight or screentone that passed for a balloon
  is left alone and its lettering erased on its own. Two balloons drawn
  joined keep a line each, in their own lobes.
- **Text on the art is erased, not covered.** The eraser finds the strokes
  from the pixels — on paper, on screentone (re-toned from the measured dot
  lattice), on colour art by the lettering's own fill and outline — and
  paints what was behind them; the English goes back in the original's
  colours and outline. A long vertical column is lettered down the column,
  so the English stays on the erased strip.
- **Sound effects the way a scanlation handles them.** Only sounds that tell
  the reader something are translated. A small one on plain ground is erased
  and re-lettered. A big one drawn into the art is part of the drawing and
  stays; its English is a small note placed on empty ground beside it (a
  coarse map of where the page is drawn tells paper and flat tone from
  faces, hair and hands) or, where everything around it is drawn, on the
  sound itself — never on the picture. A sound repeated down a column is
  said twice at most, and noted once.
- **Scroll memory never confuses neighbours.** Remembered lettering is found
  again by its pixels, never by position: its best match along the scroll
  must clearly beat every other spot, and the ink there must match stroke
  for stroke at near full resolution. Two balloons side by side, a line one
  character different, or a new balloon scrolled into an old one's place are
  never mistaken for each other. A line read again keeps the words the
  reader already saw, unless the model now cuts that lettering differently.
- **A nudge reads only what it revealed.** The scroll since the last fully
  read frame is measured to the pixel from the frames themselves; when the
  page only moved a little, the model is sent just the newly revealed strip
  (with a margin for a balloon the last stop cut in half), and the rest of
  the screen repaints from memory. The new balloon is then the model's
  first answer instead of its last, the upload is a fraction of the page,
  and a nudge that revealed next to nothing sends no request at all. If
  memory has lost any line outside the strip, the whole screen is read.
- **Optional AI redraw.** Off by default. When on, lettering drawn on
  detailed art is sent as crops to an image model, whose redraw is used only
  inside each letter's mask and only where it agrees with the art just
  around it; after two refusals it rests for 15 minutes.

### The classic path (other AI providers, and Gemini in text-only mode)

```
MediaProjection (screen capture)
        │  frames
        ▼
Frame differ ──"screen went quiet"──▶ Page analysis, as early as 40 ms after the
        │                              last motion and thrown away if it resumes:
   scroll detected                       ML Kit OCR (KO/JA/ZH race, winner pinned)
        │                             ∥ Balloon + panel finder (page pixels)
        ▼                                then a 2x re-read of any balloon OCR read nothing in
 overlays cleared                                │ lines + balloons + panels
                                                 ▼
                                      Bubble grouper (union-find clustering bounded
                                       by balloons, vertical-column ordering, furigana drop)
                                                 │ bubbles
                                                 ▼
                                      Reading order (panel by panel where the page
                                       shows a grid; recursive X-Y cut otherwise)
                                                 │
                                                 ▼
                                      Utterance linker (sentences split
                                       across balloons rejoined)
                                                 │
                     "reader has stopped" ──▶    ▼
                                    AI translation (+ LRU cache, glossary + cast
                                     + story context; replies stream and paint
                                     balloon by balloon)
                                                 │ English
                                                 ▼
                                    Overlay renderer (balloons wiped through their
                                     own mask, text set to the balloon's shape)
```

Key details:

- **Local read-ahead.** OCR and balloon detection can start as early as
  40 ms after the last motion. If the screen moves again, that reading is
  dropped. A pending frame gets checked before the app uses an earlier
  reading. OCR and balloon detection run side by side. A balloon with no
  recognized text gets a second look at an enlarged crop of the original
  full-resolution frame.
- **Streamed AI rendering.** The app draws each balloon as soon as its
  translation and position are ready. If OCR confirms a line partway through
  a pause in the stream, the line can appear during the pause. The floating
  button's busy ring stays visible while the app works.
  Requests are laid out stable-first (system
  prompt, then glossary and cast, then the page), so providers that cache a
  request prefix reuse the series memory page after page; on the Anthropic
  API those blocks carry explicit cache breakpoints.
- **A stronger model is allowed to be stronger, without paying for it in
  waiting**: every current model reasons before it writes, and that
  reasoning is both where a better model earns its keep and the whole of the
  wait before the first balloon streams in. The **AI reasoning** setting
  (fast / balanced / thorough) is translated into each provider's own
  control — Claude's effort level, Gemini's thinking level, OpenAI's
  reasoning effort, OpenRouter's unified reasoning parameter — and only for
  the models that take one; balanced spends a little on the page image and
  the least on text. Requests are also shaped per model where it matters:
  Gemini 3 keeps its default temperature (Google warns that lowering it
  causes loops), OpenAI reasoning models get the token field they accept,
  and the output cap leaves room for the thinking that current APIs count
  against it — a cap the thinking exhausts cuts the JSON off mid-page, and
  the page comes back as though the model had said nothing.
  The regions on-device OCR could not read go up a second time as enlarged
  close-ups cut from the full-resolution frame, each badged with its
  region id: on a tablet capture the page image reduces balloon lettering
  to glyphs a dozen pixels tall, and a model that could read the stylised
  or vertical text at full size was reduced to guessing at it.
- **AI Vision routing (Auto)**: pages routed by script — vertical Japanese and
  manhua go to the vision model as a compressed image (~150–300 KB, less with
  Data saver); horizontal Korean webtoons use text-only requests a few KB big.
- **Balloons are found in the pixels, not inferred from OCR**: a speech
  balloon is an enclosed light region bounded by ink and holding lettering,
  and it is detected as one. Clustering OCR lines by proximity infers a
  balloon from its contents and inherits every OCR mistake — a wide balloon
  with generously spaced columns, or one with a furigana column wedged between
  two kanji columns, splits into fragments, and each fragment is then handed
  to the translator as if it were a whole utterance. A model given 「よ」 alone
  does not decline to answer; it invents a line that fits. Detecting the
  balloon itself fixes both halves of that: fragments inside one balloon are
  welded into the single line it holds, and a balloon whose vertical lettering
  OCR could not read *at all* still becomes a region for the vision model to
  read off the image.

  The page is analysed on a coarse grid, but every cell of it is summarised
  three ways from the full-resolution pixels — mean, darkest and lightest
  luminance — rather than by averaging alone. Averaging is what made the
  detector blind on tablets: at a quarter scale a two-pixel outline averages
  to mid-grey, reads as paper, and the balloon's interior leaks into the
  page. The darkest pixel in a cell survives any downscale, so a hairline
  outline is still a wall the flood cannot cross. Fill is judged on the
  interior with its lettering holes filled back in, so a balloon packed with
  text is as blobby as an empty one; and a region whose interior holds flat
  mid-tones — shading, colour, the texture of drawn art — is a panel with a
  figure in it, not a balloon, however well it satisfies the enclosure test.

  Burst (shout) balloons get sealed passes: their border is a ring of
  radiating ticks rather than a drawn curve, the flood leaks out through
  the gaps, and the plain pass can never enclose them. Thickened ink seals
  the gaps — at two radii, for the tick spacing of phone and of tablet
  captures — and the shouted line becomes an ordinary region instead of a
  balloon the app pretends not to see. A polarity-flipped pass finds black
  narration and flashback boxes — enclosed dark regions carrying light
  lettering — whose cards then render light-on-dark to match. A tinted pass
  relaxes the interior threshold for pastel balloons — the pink and
  lavender fills manhwa colorists reach for — which read as neither light
  nor dark and slipped between the others.

  Two balloons drawn joined — one character's consecutive lines, or two
  speakers' balloons touching — flood as one shape. The shape is eroded
  until it falls into separate cores, each core grows back over its own
  share, and each balloon keeps its own region, its own text and its own
  card; a single balloon with a waist or a tail erodes to a single core and
  stays whole. A balloon the screen edge cuts through — every scroll stop on
  a webtoon has one — is found and cleaned too, under strict gates (one
  edge, a modest share of the screen, lettering OCR actually read inside it)
  so the visible part of a panel never passes for one.
- **Balloons are cleaned, not covered**: every detection carries its interior
  mask — the actual flooded shape, tails and curves included — and the card
  paints an opaque fill through it, sampled from the balloon's own paper, with
  the English typeset over it in Comic Neue. The original lettering is gone,
  not peeking around a floating patch. A gradient or textured balloon — the
  coloured fills manhwa uses — is not patched with a flat average: its own
  paper is continued under the lettering, cell by cell through the mask, so
  the gradient runs through unbroken (`ShapedTypesetTest` previews).
- **Text is set to the balloon's shape, not its box**: the mask is measured
  row by row — how wide the interior is at every row, about the body's own
  centre, with a tail off to one side ignored — and the block is fitted into
  that: at each type size a few line counts and vertical positions are
  tried, every line capped by the room the balloon has at the rows it would
  sit on, and the first size that fits wins with the placement that fills the
  shape best and sits on the body. A round balloon gets the taper a letterer
  gives it (short first and last lines, widest in the middle) because that is
  its shape; a tall thin one gets short lines all the way down; a tailed one
  keeps its text out of the tail. Type shrinks only when the words genuinely
  do not fit the shape.
- **Motion clears, stillness translates**: the moment real motion is seen the
  overlays vanish, so a translation is never left hovering over content it no
  longer matches — a stale card painted confidently in the wrong place reads
  as true, and no card at all is strictly better. When the screen settles,
  MangaLens checks the current pixels. It can reuse balloon and panel outlines
  from the last two scans if the entire detection grid, dimensions, margins
  and excluded areas match. It verifies the lettering separately before
  reusing cached English. Changed or missing lines may need a new request.
- **A drifting box is never trusted over the page**: an answer the vision
  model returns without a region id carries its own geometry, which drifts —
  far enough to land a shout balloon's line over the chapter title art. Its
  position is recovered from the page instead: the entry's source text is
  matched back to the OCR lines (case- and accent-blind, clustered so a word
  repeated elsewhere cannot stretch the anchor), then leftover OCR regions,
  and only then the model's box — and only where a detected balloon or region
  backs it. No support, no card: a missing translation is recoverable, one
  painted in the wrong place is read as true.
- **Raws that were already translated once still work**: aggregator sites
  routinely serve Spanish or English uploads under a "raw" label. Those lines
  carry no CJK, and used to be discarded at the OCR layer — leaving nothing
  to anchor to. Latin-script lines are now kept as regions with real
  geometry, and the AI is told the language setting is a guess to be
  overridden by what the page actually says.
- **Nothing is silently left untranslated**: a region the vision model skips
  used to render nothing, so a page came back with translated balloons
  interleaved with raw ones and no sign anything was missing. Whatever it
  passes over that OCR could read now goes to the AI again as text — a
  weaker translation for those balloons, but a finished page.
- **Panel-aware reading order**: the page is split recursively on the
  whitespace gutters between panels — tiers first, then panels within a tier,
  right-to-left on a manga page and left-to-right in a webtoon. Order is not
  cosmetic: it is what the translator is told the page's reading order *is*,
  the sequence story context accumulates in, and the adjacency used to rejoin
  split sentences. Vertical lettering is the tell for right-to-left, so a
  Japanese webtoon still reads top-down. Scored against a corpus of standard
  page layouts (`ReadingOrderBenchmarkTest`), this reads **13/13** correctly
  where the previous top-to-bottom, left-to-right sort managed 6/13.

  One layout family is undecidable from balloon boxes alone: a full-height
  panel down one side, with a balloon near its top, produces balloon
  geometry identical to a two-panel tier above a single panel — and the two
  read in different orders. Only the panel borders distinguish them, so the
  panel grid is now read off the page itself: a run of rows or columns that
  holds nothing but paper (or nothing but black) across a region is a
  gutter, cutting on gutters recursively yields the panels, and a leaf only
  counts as a panel when it has a drawn border on all four sides — so
  balloons floating on a blank webtoon strip never form a grid. Where a
  grid exists the page is read panel by panel: balloons are assigned to the
  panel holding them, the panels are ordered by the same cut, and each
  panel's balloons are ordered within it. Both layouts of that family are
  drawn as pages in `PageLayoutTest` and read correctly.
- **Split sentences are rejoined**: one line of dialogue broken over two or
  three balloons ("あいつが……" / "……来たのか") is detected from the dangling
  particle and translated as a single sentence, then divided back across the
  balloons. Japanese and Korean drop the subject *and* the verb mid-sentence,
  so a tail balloon read alone is genuinely ambiguous rather than merely
  flavourless. Detection is tuned against false positives — welding two
  characters' lines together invents a sentence that was never on the page,
  which is worse than translating a tail clause alone — and scores 10/10
  linked and 11/11 kept apart on the labelled corpus in
  `UtteranceAccuracyTest`. That corpus is what caught の and な being treated
  as connectives when in dialogue they are overwhelmingly sentence-final:
  「そうなの」 is a complete line, not the front half of one.
- **The page is marked before it is sent**: in AI Vision each detected region
  is outlined and numbered directly on the uploaded image, so the model reads
  "region 7" off the page instead of matching coordinates to positions — the
  thing vision models are least reliable at. Answers stop landing on the wrong
  balloon.
- **Speaker attribution and a persistent cast**: every line comes back
  attributed to a character, and each character's pronoun and speech register
  are remembered across pages and restarts. This is what resolves the subjects
  CJK omits — and it stops the pronoun coin-flip that leaves a character "he"
  on one page and "she" on the next.
- **Persistent glossary**: the AI registers every name/term it establishes
  (강태오 → "Kang Tae-oh") and reuses it across pages, chapters and restarts.
- **One series never contaminates the next**: the glossary, the cast and the
  story context are all scoped per work. Pooled, they invert their own
  purpose — 先生 fixed as "Doctor" by a medical series is then obeyed exactly
  in a school one, a pronoun deliberately held steady for one "Yuu" fixes an
  unrelated character of the same name, and the last thirty lines of one story
  arrive as context for the first page of another, which is precisely the
  input that decides who an elided subject refers to.

  A screen-capture app cannot ask what is being read, so a work is identified
  by its own content: once a session establishes a couple of proper nouns,
  those name it, and if a stored work shares them it is resumed with
  everything it had. A work ends on a long enough reading gap or a run of
  pages with no dialogue — leaving a series always crosses an index page, a
  cover or a pause. **New series** in the long-press menu forces it, for going
  straight from one work to the next with neither.
- **Tap-to-turn readers are noticed too**: while a translated page is on
  screen, frames are compared against *that page* rather than against the
  frame before them. Frame-to-frame differencing sees scrolling easily but is
  structurally blind to an animated page turn — each step of a cross-fade
  moves the screen only slightly, and since the reference is the previous
  frame, it follows the animation onto the new page without ever registering
  motion. Measured over a nine-frame turn, no step exceeds a quarter of the
  motion threshold while the accumulated change is twice the page-change
  threshold. Cards are masked out of the comparison, since they are captured
  along with the page and sit exactly where it changes. The reference is
  taken from the very bitmap that was translated — never from a later
  "settled" frame that a fast fling may already have moved. The comparison
  runs from the moment the page is grabbed until its cards come down —
  through every streamed line and the moments after each paint — so a
  reader who turns the page mid-stream is noticed at once rather than when
  the stream ends. And the frame a tap produces is never dropped: a capture
  delivers a frame only when the screen changes, a tap changes it exactly
  once, and the loop's rate limit (about twelve frames a second) holds a
  frame that arrives too soon and looks at it when the interval is up,
  where it used to skip it — which is how a swap landing within 80 ms of
  the tap's own ripple went unseen until the next tap. The floating button,
  its busy ring and the status pill are masked out of every comparison
  along with the cards, and cells a card or pill has just left stay masked
  until the screen has caught up.
- **Slow scrolls can't smuggle a new balloon under an old card**: a gentle
  manhwa scroll is invisible to both detectors above. Consecutive frames
  barely differ when mostly-white strip slides over mostly-white strip, and
  the balloon gliding in beneath a still-displayed card changes only cells
  the cumulative comparison must mask out — which is exactly how a card ends
  up showing the previous balloon's line over a new balloon. Scrolled content
  is still self-similar under translation, though, so the loop also aligns
  row brightness profiles of the unmasked cells — between frames a few
  hundred milliseconds apart, and against the translated page itself. Two
  thumbnail rows of vertical drift count as motion and clear the cards,
  while still pages, page swaps and brightness changes align nowhere and
  stay put (`SlowScrollDetectionTest`).
- **One balloon, one card**: a balloon that already has a card never gets a
  second one, and a free-floating entry is only trusted where the page
  actually shows text. The model sometimes answers a region by id *and*
  repeats it as an unanchored entry — usually when a long line tempts it to
  continue in a second one — and the repeat carries its own drifting box that
  lands beside or below the balloon it belongs to.
- **Overlay feedback loop is impossible by design**: overlays are cleared
  before every capture, re-OCR only triggers after real screen motion, a
  frame is never read ahead while our own cards are on it, and the app's own
  floating button region is excluded from OCR.
- **Junk gates**: stray border pipes, furigana, one-character crumbs and
  translations that merely echo the source are filtered — a bubble renders
  correctly or not at all.
- **SFX intelligence**: oversized katakana bursts are classified as sound
  effects, which the AI renders as compact comic captions (WHAM, BA-DUMP) —
  or they stay untouched art — never word-for-word translated. Japanese
  sound effects name states as often as noises, and the model is told so:
  シーン is a silence and ジー a stare, not an invented crash.
- **Language auto-detect** races all three CJK recognizers and pins the winner
  after two consecutive wins, so steady-state pages pay for exactly one OCR pass.
- **Bubble grouping** clusters OCR lines with direction-aware padding
  (union-find), then reads vertical columns right-to-left like a human.
- **Patches match the page**: each patch samples the pixels around the bubble so
  white bubbles get white patches, tinted panels get tinted patches, and the text
  auto-shrinks to fit.
- **Cache**: bubbles and whole vision pages are LRU-cached, so scrolling back
  or peeking never re-translates (or re-bills) anything. A cached page is
  identified by what is on it — each region's OCR text, or a fingerprint of
  the balloon's own pixels where OCR could read nothing, as stylized manhwa
  lettering routinely ensures — never by position. A replay realigns its
  unanchored entries to where the balloons sit now and refuses entirely when
  the stored layout no longer matches the frame (`PageKeyTest`,
  `ReplayGeometryTest`). Earlier builds keyed vision pages on OCR text alone,
  which collapsed to a single key for every OCR-blind scroll stop — so the
  previous stop's lines were stamped, instantly and confidently, onto
  whichever balloons had scrolled into those screen positions.

## Dark gaps (manhwa night mode)

A webtoon is a strip of art cut by white gutters, and at night the gutters are
what hurts. **Dark gaps** paints them dark and touches nothing else. Turn it on
from the floating button's long-press menu or **Tweaks → Reading → Dark gaps**; pick
*Dim*, *Dark* or *Black*. It is independent of translation: pause translating
and the gaps stay dark.

It cannot read the page's HTML — MangaLens only ever sees pixels — so it works
the way the rest of the app does, from the screen capture, and that is also why
it works in any browser or reader. What it does with them:

- **Only paper is ever painted.** A pixel counts as paper only if all three
  channels are at least 240, so pale art and compression ringing are never
  touched. A region is a gutter only if it reaches the edges of the reading
  column — both of them for a band of any slant, one of them if a balloon or a
  character has cut the gutter in two and a half still runs 40% of the way
  across; a balloon, enclosed by its outline, reaches neither however wide it
  is. The one-to-four-row hairlines that fractional scaling leaves between
  stacked images are darkened too, when the page is at rest.
- **The reading column is found past the browser's bars.** Where a reader
  leaves black bars beside a narrow strip, the column's edges are the bars'
  edges. The browser's tabs and address bar, a site's own header and footer, and
  MangaLens's floating buttons all cross those bars; the bars are read where the
  gutters meet them, past the bands that cross them at the top and bottom of the
  screen, and the app's own buttons are never taken for the page.
- **The shade never rides onto bars that stay put.** The rows those bands cross
  — and the flat or dark rows that pad them — are the browser's, the site's and
  the system's, not the page's. The page is taken to scroll between them, the
  shade is cut to those rows as it rides the page, and the page's motion is
  measured there alone.
- **Edges are followed down, not left as a pale line.** Where a black panel
  border meets the white, the anti-aliased pixels between them (242, 210, 146,
  61…) would stay light and glow against the dark. A fringe is a *ramp* — brightness
  falling by a clear step each pixel from near-white to a dark mass — and only a
  ramp that is one all the way, at most three pixels deep, is shaded, with the same
  translucent black, which makes exactly the blend of ink and shaded paper. Flat
  pale art, a slow fade and textured art are not ramps and are never touched. The
  thresholds were set from measurements of real screenshots (70% of gap edges are
  textbook ramps; their first pixel is a median 216).
- **Balloons and lettering stay readable.** A balloon is left exactly as drawn
  and the gutter stops at its outline; an outline with a hairline break is
  sealed first, so the dark cannot flow in through it. Narration set straight on
  the white keeps a margin of white round every stroke, so black ink is never
  left on a dark ground. A white-backed drawing is protected as a whole.
- **It never gets in the way of your finger.** Since Android 12 an app's
  see-through overlays may together be no more than about 80% opaque, or
  Android stops passing touches to the page beneath. The shade is painted in
  the lettering's own window rather than one of its own, so MangaLens stays a
  single see-through layer and the page scrolls as it always does. Without
  *Solid lettering* that window is held to Android's cap, so *Dark* and
  *Black* come out a little lighter (about 75%); with it, every level is drawn
  as chosen.
- **The overlay is translucent on purpose.** It is painted at 80/90/95% over
  white, so the capture sees the page *through* it. Paper under the shade has a
  known grey, which means the detector reads its own output as paper — it never
  takes itself for art and switches itself off — and any art the shade strays
  onto shows up as the darker thing it is. The engine checks what the glass
  really shows against what the arithmetic says, and learns the grey if a device
  blends differently.
- **It rides the scroll.** The page's movement is measured to the pixel from
  the frames themselves (a row profile of edge strength, aligned frame to frame —
  gradients, so the shade's own brightness does not matter), and the overlay is
  drawn where the page *will be* by the time the pixels reach the glass. The
  page's motion is timed by each captured frame's own timestamp, not by when the
  app got round to it, and every frame of a 120 Hz screen is followed; the shade
  is drawn for the exact display refresh it will appear in. The lead — the display
  delay, which differs per device — is calibrated continuously from the shade's
  own edges, which are visible in the capture.
- **A margin guards the art while it moves.** The shade is pulled back from every
  gutter edge by a margin that grows with speed and with how wrong the prediction
  has lately been, so a misjudged stop or start costs a strip of white at the
  edge for a frame or two, never darkened art. The margin is held steady — it grows
  at once when needed and gives way gently — so the edges do not pulse in and out;
  the part of it that guards against the page stopping dead sits on the edge the
  shade is moving toward, the only one a stop can push it past. A finger touching
  the screen puts a margin up *before* the page moves, since a touch precedes every
  scroll. Fast half-resolution detection runs while moving, looking at every pixel
  and lined up with the page so each pass finds the same edges as the last; the
  moment the page stops, one exact full-resolution pass replaces it, and the edges
  land on the pixel.
- **The rest of the app never sees it.** OCR, the balloon finder and the change
  detectors read the page as if the shade were not there (paper restored under it,
  thumbnails corrected), so translation behaves exactly as before.

What to expect: while you scroll fast there is a thin strip of white at gutter
edges that closes up when you stop. A **tap-to-turn** reader that replaces the
page in one frame leaves the old shade up for about three frames (the capture and
display delay) before it is dropped and the new page's gaps are found. Art that
*fades* slowly into the white (a soft vignette) leaves its pale fade un-darkened —
only real white and sharp anti-aliased edges are painted. A light-grey page background (below
240) is not treated as paper, and neither is paper so noisy that much of it dips below 240.
A pure-white patch *of the art itself* that runs into a gutter with no border between them —
speed lines on white, a sky, the white of an eye at a panel's edge — cannot be told from the
gutter by looking at pixels, and is darkened with it. Private-tab `FLAG_SECURE` pages capture as black,
so there is nothing to find. Lettering that sits on the white gets a white card
rather than being re-coloured.

The logic is plain Kotlin with no Android in it (`app/mangalens/gaps/`), so it is
tested on the JVM: scene tests for the finder (gutters, balloons, leaky
balloons, narration, inset panels, pale art, bars, its own shaded output),
tracker tests, and a latency simulation that scrolls a synthetic strip at
60/120 Hz with random capture, display and detection delays and counts the art
pixels the visible overlay covers — zero in steady motion at reading speeds,
zero at the start of a touch-initiated scroll, exact at rest.

## Building it yourself

```bash
./gradlew :app:assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk
```

Requirements: JDK 17+, Android SDK 35. The committed `signing/debug.keystore`
is intentional — it keeps *debug* sideloads signature-compatible between
builds. It signs nothing official; don't reuse it for anything real.

Official releases are built by [the release workflow](.github/workflows/release.yml)
when a `v*` tag is pushed, and signed with a private key that lives only in
the repository's Actions secrets (`RELEASE_KEYSTORE_B64`,
`RELEASE_KEYSTORE_PASSWORD`). The workflow refuses to publish if the secrets,
keystore password, key alias, or pinned release certificate do not match.

A local `./gradlew :app:assembleRelease` deliberately creates
`app-release-unsigned.apk`. Use `assembleDebug` for a directly installable
development build; official APKs can only be signed in CI. The separately
named `MangaLens-legacy-update.apk` is a one-time Android 9+ migration artifact,
not the normal download.

### Timing fresh translations

On a phone, enable **Diagnostics** and time a new page separately from
scrolling back to one you have read. Keep the provider, model, language,
network and reaction time the same across builds. Compare **AI** on new
pages and **first** on return visits. A missing AI time means the app
could not measure a new provider line on that pass.

For an opt-in desktop test, set `GEMINI_API_KEY` in your environment and
point `MANGALENS_PAGES` at a directory of JPG, PNG or WebP pages you are
comfortable sending to Gemini. The test makes real requests and uses
your quota. Set `MANGALENS_MODEL` to compare a specific model.

```bash
./gradlew :app:testDebugUnitTest --rerun --tests '*PageHarnessTest.translateRealPages' --info
```

Look for `[harness]` in the output and compare the rendered images in
`app/build/harness/`. **Ready** measures the first available line.
**First paint** includes layout and the first offscreen canvas draw with
visible text. A value of `-1` means that event never happened. The timer
starts with a decoded page and excludes screen capture, display scheduling
and on-device ML Kit OCR. Without OCR this harness times the image read
alone. Use the **AI** measurement on your phone to include quick dialogue.

## FAQ

**Overlays don't appear?** Check "Display over other apps" is granted, and that
you're not in a Brave *private* tab — private tabs set `FLAG_SECURE`, which
makes the captured screen black.

**A faint grey ghost of the original under the English?** Check that
**Tweaks → No ghosts** is on (it is by default); see [No ghosts](#no-ghosts)
for how it works.

**The page looks darker while MangaLens runs?** That is the veil that keeps
the original from ghosting through on Android 12 and later. It lifts while
translation pauses, and **Tweaks → No ghosts** turns it off.

**"App blocked to protect your device" when installing?** That is Play
Protect's enhanced fraud protection refusing a downloaded app with an
accessibility service, which [auto-scroll](#auto-scroll) needs. See
[Install](#install) for the way round.

**Auto-scroll doesn't move the page?** Check **MangaLens auto-scroll** is on
in Accessibility (Tweaks → Auto-scroll says so). If the scroll button keeps saying
"couldn't scroll here", the app you are reading in may not scroll by drag;
scroll it by hand once to check.

**The browser bar gets translated?** Raise **Skip the top of the screen** in
Tweaks → More options.

**Battery?** Use "Tap to translate" mode — capture idles until you tap. Dark
gaps does work only while the page moves or settles; a still page costs nothing.

**Dark gaps leaves a white line next to the art while I scroll?** That is the
margin that keeps the shade off the art while it is moving; it closes when you
stop. It is wider the faster you scroll. If it never closes, or the gaps do not
darken at all, check the page's gutters are pure white and not grey.

**Dark gaps and the page-turn flash?** Readers that swap the whole page on a tap
keep the old shade up for about three frames. Scrolling readers (webtoons) are
not affected.

**Slow internet?** Previously translated lines can reappear from memory.
Turn on **Data saver** in Tweaks → More options to shrink page uploads.
Optional local previews can help while you wait.
Final translations still require a working connection to your provider.

**Which languages?** Korean, Japanese (incl. reasonable vertical text), Chinese
(simplified & traditional) → English. Raws that were already translated once
(Spanish and English uploads are common on aggregator sites) are handled too —
the pipeline reads whatever is actually on the page.

## Respect the creators

MangaLens is a reading accessibility tool for content you already have access
to. When an official English release exists, buy it — translators and artists
eat too.

## License

[MIT](LICENSE). The bundled [Comic Neue](FONTS-LICENSE-OFL.txt) and
[Plus Jakarta Sans](PLUS-JAKARTA-SANS-OFL.txt) fonts use the SIL Open Font License. The English hyphenation
patterns ([hyph-en-us.tex](app/src/main/resources/app/mangalens/overlay/hyph-en-us.tex),
from TeX's hyph-utf8, © 1990, 2004, 2005 Gerard D.C. Kuiken) are free to copy
and change with their notice kept, as that file states.
