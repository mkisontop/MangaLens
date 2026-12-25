package app.mangalens.ui

import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.mangalens.R
import app.mangalens.capture.ScreenCaptureService
import app.mangalens.overlay.LetteringHost
import app.mangalens.overlay.OverlayStrength
import app.mangalens.scroll.AutoScrollHost
import app.mangalens.settings.AppSettings
import app.mangalens.settings.CaptureMode
import app.mangalens.settings.SettingsRepository
import app.mangalens.settings.SourceLang
import app.mangalens.translate.LlmHttp
import app.mangalens.update.UpdateChecker
import kotlinx.coroutines.delay

/** Everything the home screen shows, as plain values; see [HomeContent]. */
@Immutable
internal data class HomeUiState(
    /** Null until the settings store has answered; nothing but paper shows until then. */
    val settings: AppSettings?,
    val running: Boolean = false,
    val paused: Boolean = false,
    val overlayGranted: Boolean = false,
    /**
     * Whether "Make the English solid" is offered at all: only by a build
     * that declares the lettering host (see [LetteringHost.declared]), and
     * only on Android 12 and later, which hold a see-through overlay to 80%
     * opacity; before that the lettering is drawn as painted.
     */
    val solidOffered: Boolean = false,
    /** MangaLens is on in Accessibility, so the lettering is drawn at full strength. */
    val solidLettering: Boolean = false,
    /** "MangaLens auto-scroll" is on in Accessibility, so auto-scroll can move the page. */
    val autoScrollOn: Boolean = false,
    /**
     * Whether "No ghosts" is offered: Android draws the lettering below
     * full strength (see OverlayStrength), so the original would show
     * through it unless the page is veiled.
     */
    val ghostsOffered: Boolean = false,
    /** "Brave" when it is installed, else null and the copy says "your browser". */
    val browserName: String? = null,
    /** The last GO ended at the screen-capture dialog's Cancel. */
    val startRefused: Boolean = false,
    val update: UpdateChecker.Update? = null,
    val versionName: String = "",
)

/** What the home screen asks the activity to do. */
@Immutable
internal class HomeActions(
    val onStart: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onGrantOverlay: () -> Unit = {},
    val onTogglePause: () -> Unit = {},
    val onOpenBrowser: () -> Unit = {},
    /** Accessibility settings, where solid lettering is switched on. */
    val onTurnOnSolid: () -> Unit = {},
    /** App info, where Android 13 and later allow a restricted setting. */
    val onOpenAppInfo: () -> Unit = {},
    /** Accessibility settings, where auto-scroll is switched on. */
    val onTurnOnAutoScroll: () -> Unit = {},
)

private enum class Page { HOME, TWEAKS }

/**
 * The home screen: reads the settings store, the capture service and the
 * system, and hands plain state to [HomeContent]. It holds no UI of its
 * own, so every face of the screen can be rendered from a fixed state.
 */
@Composable
internal fun HomeScreen(
    repo: SettingsRepository,
    browserName: String?,
    tweaksRequests: Int,
    tweaksTarget: TweaksTarget,
    startRefused: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onGrantOverlay: () -> Unit,
    onTogglePause: () -> Unit,
    onOpenBrowser: () -> Unit,
    onTurnOnSolid: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onTurnOnAutoScroll: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings: AppSettings? by repo.flow.collectAsState(initial = null)
    val running by ScreenCaptureService.running.collectAsState()
    val paused by ScreenCaptureService.pausedState.collectAsState()

    // Android 8.x reports a fresh overlay grant late, so this polls rather
    // than trusting one check on resume. The same tick notices "Remove
    // animations" being switched while the app is open.
    var overlayGranted by remember { mutableStateOf(android.provider.Settings.canDrawOverlays(context)) }
    var reducedMotion by remember { mutableStateOf(animationsOff(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            overlayGranted = android.provider.Settings.canDrawOverlays(context)
            reducedMotion = animationsOff(context)
            delay(1000)
        }
    }
    val solidOffered = remember { Build.VERSION.SDK_INT >= 31 && LetteringHost.declared(context) }
    val ghostsOffered = remember { OverlayStrength.of(context) < 1f }
    // Solid lettering is switched on in Settings, so it is checked again
    // each time the reader comes back. Only where it is offered: a switch
    // turned on in 1.0.1, the one release that declared the host, can
    // outlive the service in Accessibility's list, and taken at its word it
    // would hide "No ghosts" from a reader who cannot have solid lettering.
    var solidLettering by remember { mutableStateOf(solidOffered && LetteringHost.isOn(context)) }
    var autoScrollOn by remember { mutableStateOf(AutoScrollHost.isOn(context)) }
    LifecycleResumeEffect(Unit) {
        solidLettering = solidOffered && LetteringHost.isOn(context)
        autoScrollOn = AutoScrollHost.isOn(context)
        onPauseOrDispose { }
    }

    // One anonymous check per app open; show an icon only when a newer release exists.
    var update by remember { mutableStateOf<UpdateChecker.Update?>(null) }
    val versionName = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull().orEmpty()
    }
    LaunchedEffect(Unit) {
        if (versionName.isNotEmpty()) {
            update = UpdateChecker.check(
                currentVersion = versionName,
                sdkInt = Build.VERSION.SDK_INT,
                signingTrack = UpdateChecker.installedSigningTrack(context),
            )
        }
    }

    val sink = remember(repo, scope) { RepoSink(scope, repo) }
    val drafts = rememberAiDrafts(settings ?: AppSettings(), sink)
    val sayHi = remember(scope) { SayHi(scope) }
    val actions = remember(onStart, onStop, onGrantOverlay, onTogglePause, onOpenBrowser, onTurnOnSolid, onOpenAppInfo, onTurnOnAutoScroll) {
        HomeActions(onStart, onStop, onGrantOverlay, onTogglePause, onOpenBrowser, onTurnOnSolid, onOpenAppInfo, onTurnOnAutoScroll)
    }
    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
        HomeContent(
            state = HomeUiState(
                settings = settings,
                running = running,
                paused = paused,
                overlayGranted = overlayGranted,
                solidOffered = solidOffered,
                solidLettering = solidLettering,
                autoScrollOn = autoScrollOn,
                ghostsOffered = ghostsOffered,
                browserName = browserName,
                startRefused = startRefused,
                update = update,
                versionName = versionName,
            ),
            drafts = drafts,
            sayHi = sayHi,
            sink = sink,
            actions = actions,
            tweaksRequests = tweaksRequests,
            tweaksTarget = tweaksTarget,
        )
    }
}

private fun animationsOff(context: Context): Boolean = runCatching {
    android.provider.Settings.Global.getFloat(
        context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
    ) == 0f
}.getOrDefault(false)

/**
 * The whole home screen, from plain state. Owns only what the reader does
 * on it: which page is up, the setup latch, the tip on show and the sound
 * effect to play.
 */
@Composable
internal fun HomeContent(
    state: HomeUiState,
    drafts: AiDrafts,
    sayHi: SayHi,
    sink: SettingsSink,
    actions: HomeActions,
    tweaksRequests: Int = 0,
    tweaksTarget: TweaksTarget = TweaksTarget.TOP,
) {
    val palette = LocalPalette.current
    val reduced = LocalReducedMotion.current
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var target by rememberSaveable { mutableStateOf(TweaksTarget.TOP) }
    // Runs once for each new count, which is all the marking a request
    // needs. The count lives in the activity and starts again at 0 when it
    // is recreated; a mark saved with the page would outlive it and swallow
    // the first request after a rotation.
    LaunchedEffect(tweaksRequests) {
        if (tweaksRequests > 0) {
            target = tweaksTarget
            page = Page.TWEAKS
        }
    }
    BackHandler(page == Page.TWEAKS) { page = Page.HOME }
    val openTweaks: (TweaksTarget) -> Unit = {
        target = it
        page = Page.TWEAKS
    }

    val settings = state.settings
    val loaded = settings != null
    val aiReady = settings != null && LlmHttp.setupNeeded(settings) == null && !sayHi.rejects(settings)

    // The latch: up whenever something is missing, down only on "All set" or a start.
    var setupOpen by rememberSaveable { mutableStateOf(false) }
    val needsSetup = loaded && !state.running && (!state.overlayGranted || !aiReady)
    LaunchedEffect(needsSetup) { if (needsSetup) setupOpen = true }
    LaunchedEffect(state.running) { if (state.running) setupOpen = false }
    val stage = homeStage(loaded, state.running, state.paused, state.overlayGranted, aiReady, setupOpen)

    // One tip index for every stage, so a stage change never snaps back
    // to the first tip; a new mode starts its own list from the top.
    var tipIndex by rememberSaveable(settings?.mode) { mutableIntStateOf(0) }

    val onAllSet = { setupOpen = false }

    Box(
        Modifier
            .fillMaxSize()
            .background(palette.paper)
    ) {
        if (settings == null) return@Box
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                when {
                    reduced -> EnterTransition.None togetherWith ExitTransition.None
                    targetState == Page.TWEAKS ->
                        (slideInVertically(tween(220)) { it / 14 } + fadeIn(tween(220))) togetherWith fadeOut(tween(180))
                    else -> fadeIn(tween(220)) togetherWith (slideOutVertically(tween(180)) { it / 14 } + fadeOut(tween(180)))
                }.apply { targetContentZIndex = if (targetState == Page.TWEAKS) 1f else 0f }
            },
            label = "page",
        ) { p ->
            when (p) {
                Page.TWEAKS -> Box(
                    Modifier
                        .fillMaxSize()
                        .background(palette.paper)
                ) {
                    TweaksPage(
                        settings = settings,
                        sink = sink,
                        drafts = drafts,
                        sayHi = sayHi,
                        target = target,
                        versionName = state.versionName,
                        solidOffered = state.solidOffered,
                        solidLettering = state.solidLettering,
                        ghostsOffered = state.ghostsOffered,
                        onTurnOnSolid = actions.onTurnOnSolid,
                        onOpenAppInfo = actions.onOpenAppInfo,
                        autoScrollOn = state.autoScrollOn,
                        onTurnOnAutoScroll = actions.onTurnOnAutoScroll,
                        onClose = { page = Page.HOME },
                    )
                }
                Page.HOME -> HomePage(
                    state, settings, stage, aiReady, drafts, sayHi, actions, sink,
                    tip = tipIndex,
                    onNextTip = { tipIndex++ },
                    onAllSet = onAllSet,
                    openTweaks = openTweaks,
                )
            }
        }
    }
}

private enum class Popup { UPDATE, LANGUAGE, MODE }

@Composable
private fun HomePage(
    state: HomeUiState,
    settings: AppSettings,
    stage: Stage,
    aiReady: Boolean,
    drafts: AiDrafts,
    sayHi: SayHi,
    actions: HomeActions,
    sink: SettingsSink,
    tip: Int,
    onNextTip: () -> Unit,
    onAllSet: () -> Unit,
    openTweaks: (TweaksTarget) -> Unit,
) {
    val uri = LocalUriHandler.current
    var popup by rememberSaveable { mutableStateOf<Popup?>(null) }
    val browser = state.browserName ?: "your browser"
    val setup = stage == Stage.SETUP
    val controlsScroll = key(setup) { rememberScrollState() }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        val wide = maxWidth >= 740.dp && maxHeight < maxWidth * 1.15f
        val compact = maxHeight < 740.dp || LocalDensity.current.fontScale > 1.3f
        val hero: @Composable () -> Unit = {
            TopRow(state.update, tweaksSummary(settings), { popup = Popup.UPDATE }) { openTweaks(TweaksTarget.TOP) }
            Spacer(Modifier.height(if (compact) 6.dp else 12.dp))
            Seaside(if (compact || setup) 2.45f else 2.2f, animate = !state.running)
        }
        val controls: @Composable () -> Unit = {
            if (setup) {
                SetupChecklist(
                    settings, drafts, sayHi, state.overlayGranted, aiReady, state.solidOffered,
                    state.solidLettering, browser, actions.onGrantOverlay,
                    { openTweaks(TweaksTarget.AI) }, { openTweaks(TweaksTarget.OTHER_AI) },
                    actions.onTurnOnSolid, actions.onOpenAppInfo, onAllSet,
                )
            } else {
                SessionActions(stage, state, settings, aiReady, browser, actions, openTweaks)
                Spacer(Modifier.height(if (compact) 16.dp else 24.dp))
                ReadingControls(settings, aiReady, { popup = Popup.LANGUAGE }, { popup = Popup.MODE }) {
                    openTweaks(TweaksTarget.AI)
                }
                if (!wide) {
                    Spacer(Modifier.height(18.dp))
                    ReaderTip(settings.mode, tip, onNextTip)
                }
            }
        }
        if (wide) {
            Row(Modifier.widthIn(max = 1100.dp).fillMaxSize().align(Alignment.TopCenter)
                .padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
                    hero()
                    if (!setup) {
                        Spacer(Modifier.height(16.dp))
                        ReaderTip(settings.mode, tip, onNextTip)
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(controlsScroll).padding(vertical = 24.dp)) { controls() }
            }
        } else {
            Column(
                Modifier.widthIn(max = 580.dp).fillMaxSize().align(Alignment.TopCenter)
                    .verticalScroll(controlsScroll).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            ) {
                hero()
                Spacer(Modifier.height(if (compact) 18.dp else 24.dp))
                controls()
            }
        }
    }

    val close = { popup = null }
    when (popup) {
        Popup.UPDATE -> state.update?.let { update ->
            UpdateDialog(update, onDownload = { close(); uri.openUri(update.url) }, onDismiss = close)
        }
        Popup.LANGUAGE -> ChoiceSheet(
            "Page language", SourceLang.entries, settings.sourceLang, { it.label() },
            { if (it == SourceLang.AUTO) "Detect each page" else "Translate to English" },
            { sink.setSourceLang(it); close() }, close,
        )
        Popup.MODE -> ChoiceSheet(
            "Reading mode", CaptureMode.entries, settings.mode, { it.label() },
            { if (it == CaptureMode.AUTO) "Translate when scrolling stops." else "Tap the cat to translate a page." },
            { sink.setMode(it); close() }, close,
        )
        null -> Unit
    }
}

private fun SourceLang.label(): String = when (this) {
    SourceLang.KO -> "Korean"
    SourceLang.JA -> "Japanese"
    SourceLang.ZH -> "Chinese"
    SourceLang.AUTO -> "Auto"
}

private fun CaptureMode.label() = if (this == CaptureMode.AUTO) "Hands-free" else "Tap to translate"

@Composable
private fun TopRow(update: UpdateChecker.Update?, summary: String, onUpdate: () -> Unit, onTweaks: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.ic_fuki), null, Modifier.size(37.dp)
            .background(Color(0xFF34499F), RoundedCornerShape(13.dp)).padding(2.dp))
        Spacer(Modifier.width(10.dp))
        Text("MangaLens", Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, color = p.ink)
        if (update != null) {
            IconButton(onClick = onUpdate) {
                Box(Modifier.size(40.dp).background(p.sunsetWash, CircleShape), contentAlignment = Alignment.Center) {
                    Glyph(R.drawable.ic_menu_download, p.sunset, 21.dp, "Update available " + update.version)
                }
            }
        }
        IconButton(onClick = onTweaks) {
            Box(Modifier.size(40.dp).background(p.surface, CircleShape), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_menu_tweaks, p.ink, 22.dp, "Tweaks: " + summary)
            }
        }
    }
}

@Composable
private fun Seaside(ratio: Float, animate: Boolean) {
    // One brief glint when the reader opens. No ticking clock during capture.
    val motion = animate && !LocalReducedMotion.current
    val time = remember { Animatable(0f) }
    LaunchedEffect(motion) {
        if (motion) time.animateTo(1f, tween(1450)) else time.snapTo(1f)
    }
    Image(
        painterResource(R.drawable.seaside), contentDescription = null,
        modifier = Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(26.dp))
            .drawWithCache {
                val r = 7.dp.toPx()
                val glint = Path().apply {
                    moveTo(0f, -r)
                    quadraticTo(0f, 0f, r * .8f, 0f)
                    quadraticTo(0f, 0f, 0f, r)
                    quadraticTo(0f, 0f, -r * .8f, 0f)
                    quadraticTo(0f, 0f, 0f, -r)
                    close()
                }
                val stars = listOf(Offset(.37f, .115f), Offset(.51f, .06f), Offset(.84f, .095f))
                onDrawWithContent {
                    drawContent()
                    if (motion && time.value < 1f) {
                        stars.forEachIndexed { index, point ->
                            val amount = 1f - kotlin.math.abs(time.value - .27f - index * .23f) * 4f
                            if (amount > 0f) translate(size.width * point.x, size.height * point.y) {
                                scale(amount, pivot = Offset.Zero) { drawPath(glint, Color(0xFFFFE4B8), alpha = amount) }
                            }
                        }
                    }
                }
            },
        contentScale = ContentScale.Crop,
    )
}

@Composable
private fun SessionActions(
    stage: Stage, state: HomeUiState, settings: AppSettings, aiReady: Boolean, browser: String,
    actions: HomeActions, openTweaks: (TweaksTarget) -> Unit,
) {
    val p = LocalPalette.current
    val running = stage == Stage.RUNNING
    val paused = stage == Stage.PAUSED
    val refused = state.startRefused && stage == Stage.READY
    val title = when {
        running -> "Translating"
        paused -> "Reading paused"
        refused -> "Share your screen"
        else -> "Ready to read?"
    }
    val caption = when {
        running && settings.mode == CaptureMode.MANUAL -> "Tap the floating cat to translate a page. Hold it for more controls."
        running -> "Stop scrolling to translate. Tap the cat to pause, or hold it for more controls."
        paused -> "Your place is safe. Resume here or tap the sleeping cat on your page."
        refused -> "Try again and choose “Entire screen” so MangaLens can see the page."
        else -> "Share your screen, then open a manga in " + browser + ". English will appear over the original text."
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f, fill = false).semantics { heading(); liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.headlineLarge, color = p.ink)
        Spacer(Modifier.width(10.dp))
        if (running) Box(Modifier.size(18.dp).background(p.seaWash, CircleShape).padding(5.dp).background(p.sea, CircleShape))
        else Glyph(if (paused) R.drawable.ic_menu_moon else R.drawable.ic_menu_spark,
            if (paused) p.accent else Color(0xFFFF805F), 27.dp)
    }
    Spacer(Modifier.height(8.dp))
    Text(caption, style = MaterialTheme.typography.bodyLarge, color = if (refused) p.danger else p.inkSoft)
    Spacer(Modifier.height(20.dp))
    if (paused || running) {
        if (!aiReady) {
            ActionButton("Add an AI key", { openTweaks(TweaksTarget.AI) }, style = ActionStyle.Warn)
            Spacer(Modifier.height(10.dp))
        }
        ActionButton(if (paused) "Resume translation" else "Open " + (state.browserName ?: "browser"),
            if (paused) actions.onTogglePause else actions.onOpenBrowser,
            icon = if (paused) R.drawable.ic_menu_play else R.drawable.ic_menu_browser)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionButton(if (paused) "Browser" else "Pause",
                if (paused) actions.onOpenBrowser else actions.onTogglePause,
                Modifier.weight(1f), ActionStyle.Surface, 50.dp,
                icon = if (paused) R.drawable.ic_menu_browser else R.drawable.ic_menu_pause)
            ActionButton("Stop", actions.onStop, Modifier.weight(1f), ActionStyle.Warn, 50.dp,
                icon = R.drawable.ic_menu_stop, contentDescription = "Stop translating")
        }
    } else {
        ActionButton(if (refused) "Try again" else "Start translating", actions.onStart, height = 60.dp,
            icon = R.drawable.ic_menu_play)
    }
}

@Composable
internal fun IconBadge(icon: Int, fill: Color, fg: Color, size: Dp = 38.dp) {
    Box(Modifier.size(size).background(fill, RoundedCornerShape(size * .34f)), contentAlignment = Alignment.Center) {
        Glyph(icon, fg, size * .55f)
    }
}

@Composable
private fun ReadingControls(
    settings: AppSettings, aiReady: Boolean, language: () -> Unit, mode: () -> Unit, ai: () -> Unit,
) {
    val p = LocalPalette.current
    ReaderSurface(Modifier.fillMaxWidth()) {
        Column {
            ControlRow(R.drawable.ic_menu_language, p.indigoWash, p.indigo, "Page language",
                settings.sourceLang.label(), language)
            HorizontalDivider(Modifier.padding(start = 66.dp, end = 16.dp), color = p.line)
            ControlRow(if (settings.mode == CaptureMode.AUTO) R.drawable.ic_menu_hands_free else R.drawable.ic_menu_tap,
                p.sunsetWash, p.sunset, "Reading mode", settings.mode.label(), mode)
            HorizontalDivider(Modifier.padding(start = 66.dp, end = 16.dp), color = p.line)
            ControlRow(R.drawable.ic_menu_cloud, p.seaWash, p.sea, "Translator",
                if (aiReady) LlmHttp.providerLabel(settings) else "Set up", ai)
        }
    }
}

@Composable
private fun ControlRow(icon: Int, bg: Color, fg: Color, label: String, value: String, action: () -> Unit) {
    val p = LocalPalette.current
    BoxWithConstraints(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = action)) {
        val stack = maxWidth < 340.dp || LocalDensity.current.fontScale > 1.12f
        Row(Modifier.fillMaxWidth().heightIn(min = 67.dp).padding(horizontal = 15.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, bg, fg)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium, color = p.ink)
                if (stack) Text(value, style = MaterialTheme.typography.bodyMedium, color = p.inkSoft)
            }
            if (!stack) Text(value, style = MaterialTheme.typography.titleSmall, color = p.inkSoft)
            Spacer(Modifier.width(7.dp))
            Glyph(R.drawable.ic_menu_right, p.stroke, 17.dp)
        }
    }
}

@Composable
private fun ReaderTip(mode: CaptureMode, index: Int, next: () -> Unit) {
    val p = LocalPalette.current
    val tips = tipsFor(mode)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .clickable(onClickLabel = "Next tip", role = Role.Button, onClick = next)
            .heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(R.drawable.ic_menu_book, p.indigo, 21.dp)
        Spacer(Modifier.width(12.dp))
        Text(tips[index % tips.size], Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = p.inkSoft)
        Spacer(Modifier.width(8.dp))
        Glyph(R.drawable.ic_menu_arrow, p.indigo, 19.dp)
    }
}

@Composable
private fun <T> ChoiceSheet(
    title: String, options: List<T>, selected: T, label: (T) -> String, sub: (T) -> String,
    pick: (T) -> Unit, close: () -> Unit,
) {
    val p = LocalPalette.current
    Dialog(onDismissRequest = close) {
        ReaderSurface(Modifier.padding(horizontal = 12.dp).widthIn(max = 440.dp).fillMaxWidth()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text(title, Modifier.padding(8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, color = p.ink)
                Spacer(Modifier.height(8.dp))
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    options.forEach { option ->
                        val active = option == selected
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(if (active) p.indigoWash else p.surface)
                            .selectable(active, role = Role.RadioButton) { pick(option) }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(label(option), color = p.ink, style = MaterialTheme.typography.titleMedium)
                                Text(sub(option), color = p.inkSoft, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (active) Icon(Icons.Filled.Check, null, tint = p.indigo)
                        }
                    }
                }
                TextLink("Cancel", close, Modifier.align(Alignment.End))
            }
        }
    }
}

@Composable
internal fun UpdateDialogCard(update: UpdateChecker.Update, onDownload: () -> Unit, onLater: () -> Unit) {
    val p = LocalPalette.current
    ReaderSurface(Modifier.padding(horizontal = 12.dp).fillMaxWidth()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp)) {
            IconBadge(R.drawable.ic_menu_download, p.indigoWash, p.indigo, 48.dp)
            Spacer(Modifier.height(16.dp))
            Text("MangaLens " + update.version + " is ready", Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall, color = p.ink)
            Spacer(Modifier.height(8.dp))
            Text(when {
                update.requiresReinstall -> "Save your API key and settings first. This older version requires a reinstall, which clears your data."
                update.legacyBridge -> "Use this one-time update to keep your data and switch to the official signing key."
                else -> "Open the download and choose Update. Your settings and API keys stay in place."
            }, color = p.inkSoft, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(20.dp))
            ActionButton("Download", onDownload)
            TextLink("Later", onLater, Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun UpdateDialog(update: UpdateChecker.Update, onDownload: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) { UpdateDialogCard(update, onDownload, onDismiss) }
}
