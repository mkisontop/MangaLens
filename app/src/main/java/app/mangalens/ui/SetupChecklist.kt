package app.mangalens.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.mangalens.R
import app.mangalens.settings.AppSettings
import app.mangalens.settings.LlmProvider
import app.mangalens.translate.LlmHttp
import kotlinx.coroutines.launch

private enum class TicketState { CURRENT, TODO, DONE }

/** Setup keeps the optional lettering step independent of the two requirements. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SetupChecklist(
    settings: AppSettings,
    drafts: AiDrafts,
    sayHi: SayHi,
    overlayGranted: Boolean,
    aiReady: Boolean,
    solidOffered: Boolean,
    solidLettering: Boolean,
    browser: String,
    onGrantOverlay: () -> Unit,
    onOpenAiTweaks: () -> Unit,
    onOpenOtherAi: () -> Unit,
    onTurnOnSolid: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onAllSet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    val brainDone = aiReady && sayHi.phase !is SayHi.Phase.Running
    var tapped by remember { mutableStateOf<Int?>(null) }
    // A ticket opened by hand folds back once its step is done — for the
    // brain, once a test line has answered — so the next undone step
    // opens by itself.
    LaunchedEffect(overlayGranted) { if (overlayGranted && tapped == 1) tapped = null }
    LaunchedEffect(brainDone, sayHi.phase) { if (brainDone && tapped == 2) tapped = null }
    LaunchedEffect(solidLettering) { if (solidLettering && tapped == 3) tapped = null }
    val current = when {
        !overlayGranted -> 1
        !brainDone -> 2
        solidOffered && !solidLettering -> 3
        else -> null
    }
    val expanded = tapped ?: current
    // One per ticket, then "All set".
    val requesters = remember { List(4) { BringIntoViewRequester() } }
    val doneCount = (if (overlayGranted) 1 else 0) + (if (brainDone) 1 else 0)
    fun stateOf(step: Int, done: Boolean) = when {
        done -> TicketState.DONE
        step == current -> TicketState.CURRENT
        else -> TicketState.TODO
    }

    Column(modifier.fillMaxWidth()) {
        Text(
            if (doneCount == 2) "You’re all set" else "Set up MangaLens",
            style = MaterialTheme.typography.headlineLarge, color = palette.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (doneCount == 2) "Open any manga in $browser to get started."
            else "Two steps to translate manga in $browser.",
            style = MaterialTheme.typography.bodyLarge, color = palette.inkSoft,
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            for (filled in listOf(overlayGranted, brainDone)) {
                Box(Modifier.weight(1f).height(5.dp)
                    .background(if (filled) palette.accent else palette.line, CircleShape))
                Spacer(Modifier.width(8.dp))
            }
            Text("$doneCount of 2 complete", style = MaterialTheme.typography.labelMedium, color = palette.inkSoft)
        }
        Spacer(Modifier.height(18.dp))

        Ticket(
            number = 1,
            title = "Floating controls",
            state = stateOf(1, overlayGranted),
            expanded = expanded == 1,
            requester = requesters[0],
            onHeaderClick = { tapped = 1 },
            done = { DoneLine("Allowed over other apps.") },
        ) {
            Text(
                "Allow MangaLens to show the floating cat and translated text over your browser.",
                style = MaterialTheme.typography.bodyLarge,
                color = palette.inkSoft,
            )
            Spacer(Modifier.height(12.dp))
            ActionButton("Open display settings", onGrantOverlay, icon = R.drawable.ic_menu_layers)
            Spacer(Modifier.height(8.dp))
            Text(
                "Select MangaLens, turn on the switch, then return here.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.inkSoft,
            )
        }
        Spacer(Modifier.height(16.dp))

        val label = LlmHttp.providerLabel(settings)
        val custom = settings.provider == LlmProvider.CUSTOM
        Ticket(
            number = 2,
            title = "Connect your AI",
            state = stateOf(2, brainDone),
            expanded = expanded == 2,
            requester = requesters[1],
            onHeaderClick = { tapped = 2 },
            headerTrailing = if (custom) null else ({ TextLink("Change", { tapped = 2 }) }),
            done = {
                DoneLine(if (custom) "Server saved." else "$label key saved.")
                SayHiResult(sayHi.phase, onRetry = { sayHi.runIfReady(drafts.settings) })
            },
        ) {
            BrainStep(settings, drafts, sayHi, onOpenAiTweaks, onOpenOtherAi)
        }

        if (solidOffered) {
            Spacer(Modifier.height(16.dp))
            Ticket(
                number = 3,
                title = "Make the English solid",
                tag = "Optional",
                state = stateOf(3, solidLettering),
                expanded = expanded == 3,
                requester = requesters[2],
                onHeaderClick = { tapped = 3 },
                done = { DoneLine("Done! My English is solid now.") },
            ) {
                SolidStep(onTurnOnSolid, onOpenAppInfo)
            }
        }

        AnimatedVisibility(
            visible = overlayGranted && brainDone,
            enter = expandVertically(tween(220)) + fadeIn(tween(220)),
            exit = shrinkVertically(tween(150)) + fadeOut(tween(150)),
        ) {
            Column(Modifier.bringIntoViewRequester(requesters[3])) {
                Spacer(Modifier.height(20.dp))
                ActionButton("All set, let's read!", onAllSet, height = 64.dp)
            }
        }
    }
}

@Composable
private fun DoneLine(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalPalette.current.sea, modifier = modifier.padding(start = 50.dp))
}

/** Completed steps fold into a summary. The reader can reopen them to make changes. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Ticket(
    number: Int,
    title: String,
    state: TicketState,
    expanded: Boolean,
    requester: BringIntoViewRequester,
    onHeaderClick: () -> Unit,
    tag: String? = null,
    headerTrailing: (@Composable () -> Unit)? = null,
    done: @Composable ColumnScope.() -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val reduced = LocalReducedMotion.current
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val sink = rememberPress(interaction)
    val folded = state == TicketState.DONE && !expanded
    ReaderSurface(
        Modifier.fillMaxWidth().bringIntoViewRequester(requester),
        RoundedCornerShape(20.dp),
        color = palette.surface,
        strokeColor = if (expanded) palette.accent.copy(alpha = .46f) else palette.line,
        sunk = { sink.value },
    ) {
        Column(
            Modifier
                .then(
                    if (reduced) Modifier
                    else Modifier.animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
                )
                .padding(horizontal = 17.dp, vertical = if (expanded) 17.dp else 12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .weight(1f).heightIn(min = 48.dp)
                        .clickable(interaction, indication = null, enabled = !expanded, role = Role.Button) {
                            view.buzz(Buzz.TICK)
                            onHeaderClick()
                        }
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Step $number, $title" + (tag?.let { ", ${it.lowercase()}" } ?: "")
                            stateDescription = when (state) {
                                TicketState.DONE -> "Done"
                                TicketState.CURRENT -> "Next"
                                TicketState.TODO -> "To do"
                            }
                            heading()
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StepBadge(number, state)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).clearAndSetSemantics { }) {
                        Text(title, style = MaterialTheme.typography.titleMedium, color = palette.ink)
                        if (tag != null) {
                            Text(tag, style = MaterialTheme.typography.labelMedium, color = palette.inkSoft)
                        }
                    }
                }
                if (!expanded && !folded) Glyph(R.drawable.ic_menu_down, palette.inkSoft, 18.dp)
                if (folded && headerTrailing != null) {
                    Spacer(Modifier.width(8.dp))
                    headerTrailing()
                }
            }
            if (expanded) {
                Spacer(Modifier.height(12.dp))
                body()
            } else if (state == TicketState.DONE) {
                Spacer(Modifier.height(4.dp))
                done()
            }
        }
    }
}

@Composable
private fun StepBadge(number: Int, state: TicketState) {
    val p = LocalPalette.current
    if (state == TicketState.DONE) {
        Box(Modifier.size(38.dp).background(p.seaWash, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, null, tint = p.sea, modifier = Modifier.size(21.dp))
        }
    } else when (number) {
        1 -> IconBadge(R.drawable.ic_menu_layers, p.indigoWash, p.indigo)
        2 -> IconBadge(R.drawable.ic_menu_key, p.sunsetWash, p.sunset)
        else -> IconBadge(R.drawable.ic_menu_letter, p.seaWash, p.sea)
    }
}

@Composable
private fun ColumnScope.BrainStep(
    settings: AppSettings,
    drafts: AiDrafts,
    sayHi: SayHi,
    onOpenAiTweaks: () -> Unit,
    onOpenOtherAi: () -> Unit,
) {
    val palette = LocalPalette.current
    val provider = settings.provider
    val label = LlmHttp.providerLabel(settings)
    val uri = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    val view = LocalView.current
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val pasteWiggle = rememberWiggle()
    var notice by remember { mutableStateOf<String?>(null) }
    var geminiHint by remember { mutableStateOf(false) }
    var typeOpen by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var askedForKey by remember { mutableStateOf(false) }

    // Back from the browser with a key on the clipboard: nudge the Paste button once.
    LifecycleResumeEffect(Unit) {
        if (askedForKey) {
            askedForKey = false
            scope.launch { pasteWiggle.play(reduced) }
        }
        onPauseOrDispose { }
    }
    // A refused key can only be fixed by a new one, so point at Paste, not at a retry.
    val phase = sayHi.phase
    LaunchedEffect(phase) {
        if (phase is SayHi.Phase.Failed && phase.rejected) {
            view.buzz(Buzz.REJECT)
            pasteWiggle.play(reduced)
        }
    }

    fun submit(raw: String) {
        notice = null
        geminiHint = false
        val check = drafts.submitKey(raw, sayHi)
        val refusal = pasteNotice(check)
        if (refusal != null) {
            notice = refusal
            view.buzz(Buzz.REJECT)
            scope.launch { pasteWiggle.play(reduced) }
        } else {
            geminiHint = provider == LlmProvider.GEMINI && !looksLikeGeminiKey(raw.trim())
            typed = ""
        }
    }

    if (provider == LlmProvider.CUSTOM) {
        Text(
            "Add your server's URL. I'll talk to any OpenAI-compatible server.",
            style = MaterialTheme.typography.bodyLarge,
            color = palette.inkSoft,
        )
        Spacer(Modifier.height(12.dp))
        ActionButton("Set up server", onOpenAiTweaks)
        return
    }

    val help = providerKeyHelp(provider)
    Text(
        if (provider == LlmProvider.GEMINI) "Add a Gemini API key to translate pages. Each provider has its own key."
        else "Paste your $label API key to get started.",
        style = MaterialTheme.typography.bodyLarge,
        color = palette.inkSoft,
    )
    Spacer(Modifier.height(12.dp))
    help.url?.let { url ->
        ActionButton(
            if (provider == LlmProvider.GEMINI) "Get a Gemini key ↗" else help.linkLabel,
            {
                notice = null
                askedForKey = true
                uri.openUri(url)
            },
        )
        if (provider == LlmProvider.GEMINI) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Choose “Create API key”, then copy it here.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkSoft,
            )
        }
        Spacer(Modifier.height(12.dp))
    }
    ActionButton(
        "Paste my key",
        { submit(clipboard.getText()?.text.orEmpty()) },
        style = ActionStyle.Surface,
        wiggle = pasteWiggle,
    )
    notice?.let {
        Spacer(Modifier.height(8.dp))
        Text(it, style = MaterialTheme.typography.bodyMedium, color = palette.danger)
    }
    if (geminiHint) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Gemini keys usually start with “AIza”. I'll try it anyway.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.inkSoft,
        )
    }
    SayHiResult(phase, onRetry = { sayHi.runIfReady(drafts.settings) })
    Spacer(Modifier.height(8.dp))
    TextLink("Type it instead", {
        notice = null
        typeOpen = !typeOpen
    })
    AnimatedVisibility(
        visible = typeOpen,
        enter = if (reduced) fadeIn(snap()) else expandVertically(tween(200)) + fadeIn(tween(200)),
        exit = if (reduced) fadeOut(snap()) else shrinkVertically(tween(200)) + fadeOut(tween(200)),
    ) {
        Column {
            SecretField(
                value = typed,
                onValueChange = {
                    typed = it
                    notice = null
                },
                label = apiKeyLabel(provider),
                onDone = { submit(typed) },
            )
            Spacer(Modifier.height(12.dp))
            ActionButton("Save key", { submit(typed) }, style = ActionStyle.Surface, height = 48.dp)
            Spacer(Modifier.height(4.dp))
        }
    }
    if (provider == LlmProvider.GEMINI) {
        TextLink("Use Claude, OpenAI or another AI →", onOpenOtherAi)
    }
}

/**
 * Step 3, optional. Android keeps an overlay that lets touches through at
 * most 80% solid, so a faint ghost of the original shows under every line;
 * switched on in Accessibility, MangaLens letters in a window that is
 * drawn as painted. On Android 13 and later a sideloaded app's switch is
 * greyed out as a restricted setting until App info allows it, so that
 * way round is spelled out too.
 */
@Composable
private fun ColumnScope.SolidStep(onTurnOnSolid: () -> Unit, onOpenAppInfo: () -> Unit) {
    val palette = LocalPalette.current
    Text(
        "Android lets a see-through overlay be at most 80% solid, so the original text shows faintly under my English. " +
            "Turn MangaLens on in Accessibility and I letter at full strength.",
        style = MaterialTheme.typography.bodyLarge,
        color = palette.inkSoft,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        "This switch only lets me draw: it can't read your screen or tap anything.",
        style = MaterialTheme.typography.bodyMedium,
        color = palette.inkSoft,
    )
    Spacer(Modifier.height(12.dp))
    ActionButton("Turn it on ↗", onTurnOnSolid)
    Spacer(Modifier.height(8.dp))
    Text(
        "Find MangaLens in the list, switch it on and tap Allow, then come back.",
        style = MaterialTheme.typography.bodyMedium,
        color = palette.inkSoft,
    )
    if (Build.VERSION.SDK_INT >= 33) {
        Spacer(Modifier.height(12.dp))
        Text(
            "Switch greyed out as a “Restricted setting”? Open App info, tap ⋮ → Allow restricted settings, then try again.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.inkSoft,
        )
        Spacer(Modifier.height(8.dp))
        ActionButton("Open App info ↗", onOpenAppInfo, style = ActionStyle.Surface, height = 48.dp)
    }
}
