package app.mangalens.ui

import android.os.Build
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.mangalens.R
import app.mangalens.gaps.ShadeLevel
import app.mangalens.scroll.ScrollPace
import app.mangalens.settings.AiReasoning
import app.mangalens.settings.AiVisionMode
import app.mangalens.settings.AppSettings
import app.mangalens.settings.CaptureMode
import app.mangalens.settings.LlmProvider
import app.mangalens.settings.SourceLang
import app.mangalens.translate.LlmHttp
import app.mangalens.translate.ModelCatalog
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Where Tweaks opens: at the top, at the Your AI card (a missing or refused
 * key, a server to set up), at the other providers, unfolded under More
 * options, or at Auto-scroll (its switch in Accessibility is off).
 */
internal enum class TweaksTarget { TOP, AI, OTHER_AI, SCROLL }

private enum class Section(val label: String) {
    READING("Read"), SCROLL("Scroll"), TEXT("Text"), AI("AI"), MORE("More")
}

/** Jump directly to frequently used controls. More opens the advanced options. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TweaksPage(
    settings: AppSettings,
    sink: SettingsSink,
    drafts: AiDrafts,
    sayHi: SayHi,
    target: TweaksTarget,
    versionName: String,
    solidOffered: Boolean,
    solidLettering: Boolean,
    ghostsOffered: Boolean,
    onTurnOnSolid: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onClose: () -> Unit,
    autoScrollOn: Boolean,
    onTurnOnAutoScroll: () -> Unit,
) {
    val palette = LocalPalette.current
    var moreOpen by rememberSaveable { mutableStateOf(target == TweaksTarget.OTHER_AI) }
    val otherAiRequester = remember { BringIntoViewRequester() }
    val sections = remember { mutableStateMapOf<Section, Int>() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    // The final sections can be shorter than the viewport. Keep the
    // requested tab highlighted even if its header cannot scroll to the top.
    var destination by remember { mutableStateOf<Section?>(null) }
    val current by remember {
        derivedStateOf {
            val requested = destination
            if (requested != null && scroll.value == scroll.maxValue &&
                (sections[requested] ?: 0) >= scroll.value
            ) requested
            else if (scroll.value > 0 && scroll.value == scroll.maxValue && !moreOpen) Section.AI
            else Section.entries.lastOrNull { (sections[it] ?: Int.MAX_VALUE) <= scroll.value + 2 } ?: Section.READING
        }
    }
    fun anchor(id: Section) = Modifier.fillMaxWidth().onGloballyPositioned {
        sections[id] = it.positionInParent().y.roundToInt()
    }
    LaunchedEffect(target) {
        val section = when (target) {
            TweaksTarget.TOP -> return@LaunchedEffect
            TweaksTarget.SCROLL -> Section.SCROLL
            TweaksTarget.AI -> Section.AI
            TweaksTarget.OTHER_AI -> Section.MORE
        }
        destination = section
        if (section == Section.MORE) moreOpen = true
        scroll.scrollTo(snapshotFlow { sections[section] }.filterNotNull().first())
        if (target == TweaksTarget.OTHER_AI) otherAiRequester.bringIntoView()
    }

    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        val scale = LocalDensity.current.fontScale
        val narrow = maxWidth < 380.dp || scale > 1.2f
        val short = maxHeight < 420.dp
        val overflow = maxWidth < 360.dp || scale > 1.18f
        Column(Modifier.widthIn(max = 660.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = if (short) 48.dp else 62.dp).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Glyph(R.drawable.ic_menu_back, palette.ink, 24.dp, "Close tweaks")
                }
                Spacer(Modifier.width(6.dp))
                Text("Tweaks", style = MaterialTheme.typography.headlineSmall, color = palette.ink,
                    modifier = Modifier.weight(1f).semantics { heading() })
            }
            if (!short) {
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                        .then(if (overflow) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
                        .selectableGroup().background(palette.surfaceHi, RoundedCornerShape(18.dp)).padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Section.entries.forEach { id ->
                        val active = current == id
                        Box(
                            Modifier.then(if (overflow) Modifier.widthIn(min = 70.dp) else Modifier.weight(1f))
                                .clip(RoundedCornerShape(15.dp))
                                .background(if (active) palette.surface else palette.surfaceHi)
                                .selectable(active, role = Role.Tab) {
                                    destination = id
                                    val expanding = id == Section.MORE && !moreOpen
                                    if (expanding) moreOpen = true
                                    scope.launch {
                                        if (expanding) {
                                            // Let the new section lay out. A tablet may fit
                                            // the entire expanded form without any scroll.
                                            androidx.compose.runtime.withFrameNanos { }
                                            androidx.compose.runtime.withFrameNanos { }
                                            if (destination != id) return@launch
                                        }
                                        val offset = sections[id] ?: return@launch
                                        if (reduced) scroll.scrollTo(offset) else scroll.animateScrollTo(offset, tween(280))
                                    }
                                }.heightIn(min = 48.dp).padding(horizontal = 5.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(id.label, color = if (active) palette.indigo else palette.inkSoft,
                                style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 20.dp)) {
                Column(anchor(Section.READING)) {
                    ReadingSection(settings, sink, columns = if (narrow) 2 else 4)
                }
                AutoScrollSection(
                    settings, sink, autoScrollOn, onTurnOnAutoScroll, onOpenAppInfo,
                    stacked = narrow, modifier = anchor(Section.SCROLL),
                )
                Column(anchor(Section.TEXT)) {
                    TextSizeSection(settings, sink)
                    if (solidOffered) SolidLetteringRow(solidLettering, onTurnOnSolid, onOpenAppInfo, stacked = narrow)
                    if (ghostsOffered && !solidLettering) NoGhostsRow(settings, sink)
                }
                Column(anchor(Section.AI)) {
                    YourAiSection(drafts, sayHi, Modifier)
                }
                Column(anchor(Section.MORE)) {
                    Spacer(Modifier.height(24.dp))
                    MoreOptions(
                        settings, sink, drafts, open = moreOpen, onToggle = { destination = null; moreOpen = !moreOpen },
                        otherAi = Modifier.bringIntoViewRequester(otherAiRequester),
                    )
                }
                Spacer(Modifier.height(28.dp))
                Text(
                    listOf("MangaLens", versionName).filter { it.isNotEmpty() }.joinToString(" "),
                    style = MaterialTheme.typography.labelMedium, color = palette.inkSoft,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String, icon: Int) {
    val p = LocalPalette.current
    Spacer(Modifier.height(22.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, p.accent, 22.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.titleLarge, color = p.ink,
            modifier = Modifier.semantics { heading() })
    }
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun GroupTitle(text: String) {
    Spacer(Modifier.height(20.dp))
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = LocalPalette.current.ink,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun Helper(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalPalette.current.inkSoft, modifier = modifier)
}

@Composable
private fun ReadingSection(settings: AppSettings, sink: SettingsSink, columns: Int) {
    val palette = LocalPalette.current
    SectionTitle("Reading", R.drawable.ic_menu_book)
    Text("Page language", style = MaterialTheme.typography.titleMedium, color = palette.ink)
    Spacer(Modifier.height(8.dp))
    ChoiceTiles(
        listOf(
            ChoiceTile(SourceLang.AUTO, "Auto", glyph = "★"),
            ChoiceTile(SourceLang.KO, "Korean", glyph = "한"),
            ChoiceTile(SourceLang.JA, "Japanese", glyph = "日"),
            ChoiceTile(SourceLang.ZH, "Chinese", glyph = "中"),
        ),
        selected = settings.sourceLang,
        onSelect = sink::setSourceLang,
        columns = columns,
    )
    Spacer(Modifier.height(8.dp))
    Helper(
        when (settings.sourceLang) {
            SourceLang.AUTO -> "Detect Japanese, Korean or Chinese on each page."
            SourceLang.KO -> "Reading Korean (manhwa)."
            SourceLang.JA -> "Reading Japanese (manga)."
            SourceLang.ZH -> "Reading Chinese (manhua)."
        }
    )
    Spacer(Modifier.height(12.dp))
    val handsFree = settings.mode == CaptureMode.AUTO
    ToggleRow(
        "Hands-free",
        if (handsFree) "Translate when you stop scrolling."
        else "Tap the floating cat to translate a page.",
        handsFree,
        { sink.setMode(if (it) CaptureMode.AUTO else CaptureMode.MANUAL) },
    )
    Spacer(Modifier.height(12.dp))
    ToggleRow(
        "Dark gaps",
        if (settings.darkGaps) "Choose a shade for the spaces between panels. Dark and Black may appear lighter without Solid lettering."
        else "Dim the white space between panels at night.",
        settings.darkGaps,
        sink::setDarkGaps,
    )
    if (settings.darkGaps) {
        Spacer(Modifier.height(8.dp))
        ChoiceTiles(
            listOf(
                ChoiceTile(ShadeLevel.DIM, "Dim", glyph = "◐"),
                ChoiceTile(ShadeLevel.DARK, "Dark", glyph = "◑"),
                ChoiceTile(ShadeLevel.BLACK, "Black", glyph = "●"),
            ),
            selected = settings.gapShade,
            onSelect = sink::setGapShade,
            columns = columns,
        )
    }
}

/**
 * Auto-scroll: whether its switch in Accessibility is on — only an
 * accessibility service may move another app's page — and when it is not,
 * the way there, with App info a tap away for a switch Android has greyed
 * out; then how fast it goes, whether it slows down for balloons, and
 * whether its button sits beside the cat.
 */
@Composable
private fun AutoScrollSection(
    settings: AppSettings,
    sink: SettingsSink,
    on: Boolean,
    onTurnOn: () -> Unit,
    onOpenAppInfo: () -> Unit,
    stacked: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        SectionTitle("Auto-scroll", R.drawable.ic_menu_scroll)
        val palette = LocalPalette.current
        ReaderSurface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), color = palette.surface) {
            val words: @Composable (Modifier) -> Unit = { m ->
                Column(m) {
                    Text(
                        if (on) "Auto-scroll · ready ✓" else "Enable auto-scroll",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.ink,
                    )
                    Spacer(Modifier.height(2.dp))
                    // With Scroll button off there is no ▼ to tap: the words
                    // point to the long-press, as that row below does.
                    Helper(
                        when {
                            !on -> "Turn on “MangaLens auto-scroll” in Accessibility to scroll other apps."
                            settings.autoScrollButton -> "Tap the double arrow beside the $MARK to start scrolling."
                            else -> "Hold the $MARK and choose Scroll to start."
                        }
                    )
                }
            }
            val button: @Composable (Modifier) -> Unit = { m ->
                ActionButton(
                    "Turn on ↗", onTurnOn, modifier = m, style = ActionStyle.Surface, height = 48.dp,
                    fillWidth = stacked, contentDescription = "Turn on auto-scroll in Accessibility",
                )
            }
            when {
                on -> words(Modifier.fillMaxWidth().padding(16.dp))
                stacked -> Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    words(Modifier)
                    Spacer(Modifier.height(12.dp))
                    button(Modifier)
                }
                else -> Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    words(Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    button(Modifier)
                }
            }
        }
        if (!on && Build.VERSION.SDK_INT >= 33) {
            Spacer(Modifier.height(4.dp))
            TextLink("Auto-scroll greyed out? Allow it in App info ↗", onOpenAppInfo)
        }
        Spacer(Modifier.height(16.dp))
        ReaderSlider(
            "Speed",
            settings.scrollLevel.toFloat(),
            ScrollPace.MIN_LEVEL.toFloat()..ScrollPace.MAX_LEVEL.toFloat(),
            { "${it.roundToInt()}" },
            { sink.setScrollLevel(it.roundToInt()) },
            startLabel = "slow",
            endLabel = "fast",
        )
        Spacer(Modifier.height(12.dp))
        ToggleRow(
            "Slow down for big balloons",
            if (settings.smartScroll) "Adjust speed to give longer dialogue more reading time."
            else "One steady speed, whatever is on the page.",
            settings.smartScroll,
            sink::setSmartScroll,
        )
        Spacer(Modifier.height(12.dp))
        ToggleRow(
            "Scroll button",
            if (settings.autoScrollButton) "Show the double arrow beside the $MARK. Touch the page to pause scrolling."
            else "Hidden. Hold the $MARK and choose Scroll.",
            settings.autoScrollButton,
            sink::setAutoScrollButton,
        )
        Spacer(Modifier.height(6.dp))
        Helper(
            "Auto-scroll waits for each translation and gives you time to read. Pause translation for continuous scrolling."
        )
    }
}

@Composable
private fun TextSizeSection(settings: AppSettings, sink: SettingsSink) {
    val palette = LocalPalette.current
    SectionTitle("Lettering", R.drawable.ic_menu_letter)
    ReaderSlider(
        "Text size",
        settings.textScale,
        0.8f..1.5f,
        { "${(it * 100).toInt()}%" },
        sink::setTextScale,
        below = { v ->
            SpeechBalloon(palette.surface, tail = Tail.Start) {
                Text(
                    "Hey! Over here!",
                    fontFamily = ComicNeue,
                    fontWeight = FontWeight.Bold,
                    fontSize = (16 * v).sp,
                    lineHeight = (20 * v).sp,
                    color = palette.ink,
                )
            }
        },
    )
    Spacer(Modifier.height(6.dp))
    Helper("Preview of your lettering size.")
}

/**
 * Under Look: whether the page is veiled so nothing of the original shows
 * through the English, at the price of a page a fifth darker while
 * MangaLens is awake. Android draws the lettering at no more than 80%.
 */
@Composable
private fun NoGhostsRow(settings: AppSettings, sink: SettingsSink) {
    Spacer(Modifier.height(16.dp))
    ToggleRow(
        "No ghosts",
        if (settings.noGhosts) "Hide the original lettering by dimming the page slightly."
        else "Keep full brightness. Original lettering may show through.",
        settings.noGhosts,
        sink::setNoGhosts,
    )
}

/**
 * Under Look: whether the lettering is solid, and when it is not, the way
 * to switch it on — the same trip to Accessibility as the optional setup
 * step, with App info a tap away for a switch Android has greyed out.
 * [stacked] puts the button under the words, for a narrow screen or large
 * text.
 */
@Composable
private fun SolidLetteringRow(on: Boolean, onTurnOn: () -> Unit, onOpenAppInfo: () -> Unit, stacked: Boolean) {
    val palette = LocalPalette.current
    Spacer(Modifier.height(16.dp))
    ReaderSurface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), color = palette.surface) {
        val words: @Composable (Modifier) -> Unit = { m ->
            Column(m) {
                Text(
                    if (on) "Solid lettering · on ✓" else "Solid lettering · off",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink,
                )
                Spacer(Modifier.height(2.dp))
                Helper(
                    if (on) "The translation fully covers the original lettering."
                    else "Enable MangaLens in Accessibility to cover the original lettering."
                )
            }
        }
        val button: @Composable (Modifier) -> Unit = { m ->
            ActionButton(
                "Turn on ↗", onTurnOn, modifier = m, style = ActionStyle.Surface, height = 48.dp,
                fillWidth = stacked, contentDescription = "Turn on solid lettering in Accessibility",
            )
        }
        when {
            on -> words(Modifier.fillMaxWidth().padding(16.dp))
            stacked -> Column(Modifier.fillMaxWidth().padding(16.dp)) {
                words(Modifier)
                Spacer(Modifier.height(12.dp))
                button(Modifier)
            }
            else -> Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                words(Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                button(Modifier)
            }
        }
    }
    if (!on && Build.VERSION.SDK_INT >= 33) {
        Spacer(Modifier.height(4.dp))
        TextLink("Greyed out? Allow it in App info ↗", onOpenAppInfo)
    }
}

/**
 * "Gemini · key saved ✓", or what is still missing, as the Your AI card
 * and the home screen say it. [refused] is whether the provider turned
 * away the key held now: setup then asks for a new key, and a line still
 * ticking it off would contradict it.
 */
internal fun aiBrainSummary(s: AppSettings, refused: Boolean = false): Pair<String, Boolean> {
    val label = LlmHttp.providerLabel(s)
    val custom = s.provider == LlmProvider.CUSTOM
    return when {
        LlmHttp.setupNeeded(s) != null -> (if (custom) "$label · no server URL yet" else "$label · no key yet") to false
        refused -> (if (custom) "$label · token refused" else "$label · key refused") to false
        else -> (if (custom) "$label · server set ✓" else "$label · key saved ✓") to true
    }
}

/**
 * The AI, reduced to what a reader needs to know: is the key in, and does
 * it work. A saved key shows as a line with Test it and Change key; the
 * key box itself appears only when there is no key yet, the key was
 * refused, or the reader asked to change it. A custom server's URL is
 * asked for here too, since nothing works without it.
 */
@Composable
private fun YourAiSection(drafts: AiDrafts, sayHi: SayHi, modifier: Modifier) {
    val palette = LocalPalette.current
    val uri = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    val view = LocalView.current
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val pasteWiggle = rememberWiggle()
    val s = drafts.settings
    val provider = s.provider
    val (summary, ready) = aiBrainSummary(s, sayHi.rejects(s))
    var changing by remember(provider) { mutableStateOf(false) }
    var notice by remember(provider) { mutableStateOf<String?>(null) }
    val phase = sayHi.phase
    LaunchedEffect(phase) {
        when {
            // A refused key can only be fixed by a new one: open the box and point at Paste.
            phase is SayHi.Phase.Failed && phase.rejected -> {
                changing = true
                view.buzz(Buzz.REJECT)
                pasteWiggle.play(reduced)
            }
            phase is SayHi.Phase.Ok -> changing = false
        }
    }

    SectionTitle("Your AI", R.drawable.ic_menu_spark)
    ReaderSurface(modifier.fillMaxWidth(), RoundedCornerShape(20.dp), color = palette.surface) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                summary,
                style = MaterialTheme.typography.titleMedium,
                color = if (ready) palette.sea else palette.danger,
            )
            if (provider == LlmProvider.CUSTOM) {
                Spacer(Modifier.height(12.dp))
                SecretField(
                    value = drafts.customUrl,
                    onValueChange = drafts::editCustomUrl,
                    label = "Server URL (chat completions)",
                    secret = false,
                    keyboardType = KeyboardType.Uri,
                    isError = drafts.customUrl.isBlank(),
                    placeholder = "https://host/v1/chat/completions",
                )
            }
            if (ready && !changing) {
                Spacer(Modifier.height(12.dp))
                val testing = phase == SayHi.Phase.Running
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionButton(
                        if (testing) "Testing…" else "Test it",
                        { if (!testing && !sayHi.runIfReady(s)) view.buzz(Buzz.REJECT) },
                        modifier = Modifier.weight(1f),
                        style = ActionStyle.Surface,
                        height = 48.dp,
                        contentDescription = if (provider == LlmProvider.CUSTOM) "Test the server on a line" else "Test the key on a line",
                    )
                    ActionButton(
                        if (provider == LlmProvider.CUSTOM) "Change token" else "Change key",
                        { changing = true },
                        modifier = Modifier.weight(1f),
                        style = ActionStyle.Surface,
                        height = 48.dp,
                    )
                }
            } else if (provider != LlmProvider.CUSTOM || drafts.customUrl.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                    SecretField(
                        value = drafts.key,
                        onValueChange = {
                            notice = null
                            drafts.editKey(it)
                        },
                        label = apiKeyLabel(provider),
                        modifier = Modifier.weight(1f),
                        showLabel = false,
                        placeholder = apiKeyLabel(provider),
                    )
                    Spacer(Modifier.width(10.dp))
                    ActionButton(
                        "Paste",
                        {
                            notice = null
                            val check = drafts.submitKey(clipboard.getText()?.text.orEmpty(), sayHi)
                            pasteNotice(check)?.let {
                                notice = it
                                view.buzz(Buzz.REJECT)
                                scope.launch { pasteWiggle.play(reduced) }
                            }
                        },
                        modifier = Modifier.fillMaxHeight(),
                        style = ActionStyle.Primary,
                        height = 48.dp,
                        fillWidth = false,
                        wiggle = pasteWiggle,
                        contentDescription = "Paste key from clipboard",
                    )
                }
                notice?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = palette.danger)
                }
                providerKeyHelp(provider).url?.let { url ->
                    Spacer(Modifier.height(4.dp))
                    TextLink(providerKeyHelp(provider).linkLabel, { uri.openUri(url) })
                }
            }
        }
    }
    SayHiResult(phase, onRetry = { sayHi.runIfReady(s) })
    Spacer(Modifier.height(16.dp))
    ModelChoice(drafts)
}

/**
 * Everything whose default is right for nearly everyone, folded: timing
 * and data, how the AI works, which AI, and troubleshooting.
 */
@Composable
private fun MoreOptions(
    settings: AppSettings,
    sink: SettingsSink,
    drafts: AiDrafts,
    open: Boolean,
    onToggle: () -> Unit,
    otherAi: Modifier,
) {
    val palette = LocalPalette.current
    val reduced = LocalReducedMotion.current
    val interaction = remember { MutableInteractionSource() }
    val sunk = rememberPress(interaction)
    val chevron = animateFloatAsState(if (open) 180f else 0f, if (reduced) snap() else tween(200), label = "chevron")
    Column(Modifier.fillMaxWidth()) {
        ReaderSurface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), color = palette.surface, sunk = { sunk.value }) {
            Row(
                Modifier
                    .clickable(interaction, indication = null, role = Role.Button, onClick = onToggle)
                    .semantics(mergeDescendants = true) {
                        stateDescription = if (open) "Expanded" else "Collapsed"
                    }
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "More options",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.ink,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "Timing, data use and providers",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkSoft,
                    )
                }
                Box(Modifier.graphicsLayer { rotationZ = chevron.value }) {
                    Glyph(R.drawable.ic_menu_down, palette.inkSoft, 20.dp)
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (reduced) Modifier else Modifier.animateContentSize())
        ) {
            if (open) MoreOptionsBody(settings, sink, drafts, otherAi)
        }
    }
}

@Composable
private fun MoreOptionsBody(settings: AppSettings, sink: SettingsSink, drafts: AiDrafts, otherAi: Modifier) {
    val palette = LocalPalette.current
    val provider = settings.provider

    GroupTitle("Timing and data")
    ReaderSlider(
        "Reaction time",
        settings.stabilityMs.toFloat(),
        120f..900f,
        { "${it.toInt()} ms" },
        { sink.setStabilityMs(it.toInt()) },
        startLabel = "Snappy",
        endLabel = "Patient",
    )
    Helper("Delay after scrolling stops, before the AI request.")
    Spacer(Modifier.height(16.dp))
    if (provider == LlmProvider.GEMINI) {
        ToggleRow(
            "Quick Gemini dialogue",
            when {
                settings.dataSaver -> "Paused while Data saver is on."
                settings.aiReasoning == AiReasoning.THOROUGH -> "Available with Fast or Balanced thinking."
                settings.aiVision == AiVisionMode.OFF -> "Available when Gemini reads page images."
                drafts.model.isNotBlank() -> "Your chosen model can translate dialogue while it reads the page. Wording may change."
                else -> "Flash-Lite translates clear dialogue while Flash reads the page. Flash can refine the wording."
            },
            settings.fastGemini,
            sink::setFastGemini,
        )
        Spacer(Modifier.height(16.dp))
    }
    ToggleRow(
        "Local previews",
        "Show rough English in speech bubbles while your AI reads. Wording may change. " +
            "Google Translate downloads about 30 MB per language on Wi-Fi, then runs on your device.",
        settings.fastPreview,
        sink::setFastPreview,
    )
    Spacer(Modifier.height(16.dp))
    ReaderSlider(
        "Skip the top of the screen",
        settings.ignoreTopPct,
        0f..0.15f,
        { "${(it * 100).toInt()}%" },
        sink::setIgnoreTopPct,
    )
    Helper("Exclude the address bar from translation.")
    Spacer(Modifier.height(16.dp))
    ToggleRow(
        "Data saver",
        "Smaller page uploads. Tiny text may read a little less sharply.",
        settings.dataSaver,
        sink::setDataSaver,
    )

    GroupTitle("How the AI works")
    Text("Thinking time", style = MaterialTheme.typography.bodyLarge, color = palette.ink)
    Spacer(Modifier.height(8.dp))
    ChoiceTiles(
        listOf(
            ChoiceTile(AiReasoning.FAST, "Fast"),
            ChoiceTile(AiReasoning.BALANCED, "Balanced"),
            ChoiceTile(AiReasoning.THOROUGH, "Thorough"),
        ),
        selected = settings.aiReasoning,
        onSelect = sink::setAiReasoning,
        columns = if (LocalDensity.current.fontScale > 1.25f) 1 else 3,
        minHeight = 56.dp,
    )
    Spacer(Modifier.height(8.dp))
    Helper(
        when (settings.aiReasoning) {
            AiReasoning.FAST -> "Quickest first line. Fine for clean lettering."
            AiReasoning.BALANCED -> "The best mix of speed and care. Recommended."
            AiReasoning.THOROUGH -> "Most careful with who's speaking and wild lettering, but slower."
        }
    )
    if (provider == LlmProvider.GEMINI) {
        Spacer(Modifier.height(16.dp))
        ToggleRow(
            "AI art redraw",
            "Asks an image model to repaint busy art under text. Often refused on explicit pages; off is fine.",
            settings.aiCleanup,
            sink::setAiCleanup,
        )
    } else {
        Spacer(Modifier.height(16.dp))
        val sees = settings.aiVision != AiVisionMode.OFF
        ToggleRow(
            "Let the AI see the page",
            if (sees) "Sends the page image, so handwriting and wild lettering are read too."
            else "Sends only the text your phone reads. Uses less data; fancy lettering may be missed.",
            sees,
            { sink.setAiVision(if (it) AiVisionMode.AUTO else AiVisionMode.OFF) },
        )
    }

    Column(otherAi) {
        GroupTitle("Use a different AI")
        Helper("Each provider uses its own key. You can switch back without entering it again.")
    }
    Spacer(Modifier.height(8.dp))
    ChoiceTiles(
        listOf(
            ChoiceTile(LlmProvider.GEMINI, "Gemini", caption = "Recommended"),
            ChoiceTile(LlmProvider.ANTHROPIC, "Claude", caption = "by Anthropic"),
            ChoiceTile(LlmProvider.OPENAI, "OpenAI", caption = "Paid key"),
            ChoiceTile(LlmProvider.OPENROUTER, "OpenRouter", caption = "Many models"),
            ChoiceTile(LlmProvider.CUSTOM, "Custom", caption = "Your own server"),
        ),
        selected = provider,
        onSelect = sink::setProvider,
        columns = 2,
        minHeight = 56.dp,
    )
    Spacer(Modifier.height(8.dp))
    Helper("The key and, for Custom, the server URL go in Your AI above.")

    GroupTitle("Troubleshooting")
    ToggleRow(
        "Diagnostics",
        "See when new AI text and previews appear. First draw and p95 also count reused lines. " +
            "After 20 automatic pages with text, p95 shows how fast 19 of the last 20 appeared.",
        settings.diagnostics,
        sink::setDiagnostics,
    )
}

/**
 * The model: automatic unless the reader picked one. For Gemini it is
 * chosen from the account's live list, never typed; other providers take
 * a model id, blank for their default.
 */
@Composable
private fun ModelChoice(drafts: AiDrafts) {
    val palette = LocalPalette.current
    val s = drafts.settings
    Text("Model", style = MaterialTheme.typography.bodyLarge, color = palette.ink)
    Spacer(Modifier.height(6.dp))
    if (s.provider == LlmProvider.GEMINI) {
        val pinned = drafts.model.isNotBlank()
        Helper(when {
            pinned -> drafts.model
            s.quickPage -> "Automatic · Gemini 3.6 Flash reads pages. Flash-Lite gets the first lines ready."
            else -> "Automatic · Latest Gemini Flash"
        })
        if (pinned && "lite" in drafts.model.lowercase() && s.aiVision != AiVisionMode.OFF) {
            Spacer(Modifier.height(4.dp))
            Helper("If lines appear in the wrong bubble, try Automatic. It uses Flash for page layout.")
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GeminiModelPicker(apiKey = drafts.key.trim(), onPick = drafts::editModel, modifier = Modifier.weight(1f))
            if (pinned) {
                ActionButton(
                    "Automatic",
                    { drafts.editModel("") },
                    modifier = Modifier.weight(1f),
                    style = ActionStyle.Surface,
                    height = 48.dp,
                    contentDescription = "Use the automatic model",
                )
            }
        }
    } else {
        SecretField(
            value = drafts.model,
            onValueChange = drafts::editModel,
            label = "Model",
            secret = false,
            showLabel = false,
            placeholder = "Blank = " + s.copy(model = "").effectiveModel().ifEmpty { "your server's default" },
        )
    }
}

/**
 * Fetches Gemini's live model list on demand and offers it as a menu — the
 * newest Flash first — so the picker shows models released long after this
 * build shipped. Typing in the Model field always stays available. The copy
 * names Gemini, never its maker: to a reader who found the old machine
 * translation useless, the maker's name reads as that engine coming back.
 */
@Composable
private fun GeminiModelPicker(apiKey: String, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var models by remember { mutableStateOf<List<ModelCatalog.LiveModel>>(emptyList()) }
    Box(modifier) {
        ActionButton(
            if (loading) "Asking Gemini…" else "Choose a model ▾",
            {
                if (loading) return@ActionButton
                if (apiKey.isBlank()) {
                    error = "Add your key first. The list comes from your account."
                    return@ActionButton
                }
                error = null
                if (models.isNotEmpty()) {
                    open = true
                    return@ActionButton
                }
                loading = true
                scope.launch {
                    try {
                        models = ModelCatalog.gemini(apiKey)
                        open = models.isNotEmpty()
                        if (models.isEmpty()) error = "Gemini returned no usable models."
                    } catch (e: Exception) {
                        error = "Couldn't fetch models: " + (e.message ?: "network error")
                    } finally {
                        loading = false
                    }
                }
            },
            style = ActionStyle.Surface,
            height = 48.dp,
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = palette.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, palette.line),
        ) {
            models.forEach { m ->
                DropdownMenuItem(
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(m.label, style = MaterialTheme.typography.titleMedium, color = palette.ink)
                            Text(m.id, style = MonoStyle.copy(fontSize = 14.sp), color = palette.inkSoft)
                        }
                    },
                    onClick = {
                        open = false
                        onPick(m.id)
                    },
                )
            }
        }
    }
    error?.let {
        Spacer(Modifier.height(6.dp))
        Text(it, style = MaterialTheme.typography.bodyMedium, color = palette.danger)
    }
}
