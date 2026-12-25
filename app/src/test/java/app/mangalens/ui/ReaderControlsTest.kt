package app.mangalens.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.mangalens.settings.AppSettings
import app.mangalens.settings.CaptureMode
import app.mangalens.settings.SourceLang
import app.mangalens.settings.LlmProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h720dp-xhdpi")
class ReaderControlsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var settings by mutableStateOf(AppSettings(apiKey = "test-only"))
    private var root by mutableStateOf(HomeUiState(settings, overlayGranted = true))
    private val sink = object : SettingsSink by NoSink {
        override fun setSourceLang(v: SourceLang) { settings = settings.copy(sourceLang = v) }
        override fun setModel(provider: LlmProvider, v: String) { settings = settings.copy(model = v) }
        override fun setMode(v: CaptureMode) { settings = settings.copy(mode = v) }
    }
    private fun show(actions: HomeActions = HomeActions()) {
        compose.setContent {
            MangaLensTheme {
                val scope = rememberCoroutineScope()
                HomeContent(root.copy(settings = settings), rememberAiDrafts(settings, sink),
                    remember { SayHi(scope) { error("Unexpected API call") } }, sink, actions)
            }
        }
        compose.waitForIdle()
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    @Test fun languageCanBeChangedWithoutChangingProvider() {
        show()
        tap("Page language")
        tap("Korean")
        compose.waitForIdle()
        assertEquals(AppSettings(apiKey = "test-only", sourceLang = SourceLang.KO), settings)
        compose.onNodeWithText("Translate to English").assertDoesNotExist()
    }

    @Test fun tapModeCanBeChosenFromHome() {
        show()
        tap("Reading mode")
        tap("Tap to translate")
        compose.waitForIdle()
        assertEquals(CaptureMode.MANUAL, settings.mode)
    }

    @Test fun cancelPreservesTheCurrentMode() {
        show()
        tap("Reading mode")
        tap("Cancel")
        compose.waitForIdle()
        assertEquals(CaptureMode.AUTO, settings.mode)
    }

    @Test fun startUsesTheExistingConsentFlow() {
        var requests = 0
        show(HomeActions(onStart = { requests++ }))
        tap("Start translating")
        compose.waitForIdle()
        assertEquals(1, requests)
    }

    @Test fun pauseResumeAndStopHaveSeparateActions() {
        root = root.copy(running = true)
        val calls = mutableListOf<String>()
        show(HomeActions(
            onTogglePause = { calls += "toggle"; root = root.copy(paused = !root.paused) },
            onStop = { calls += "stop" },
            onOpenBrowser = { calls += "browser" },
        ))
        tap("Pause")
        tap("Browser")
        tap("Resume translation")
        tap("Stop")
        compose.waitForIdle()
        assertEquals(listOf("toggle", "browser", "toggle", "stop"), calls)
    }

    @Test fun theSystemPermissionCanBeOpenedFromSetup() {
        root = root.copy(overlayGranted = false)
        var requests = 0
        show(HomeActions(onGrantOverlay = { requests++ }))
        tap("Open display settings")
        compose.waitForIdle()
        assertEquals(1, requests)
        compose.onNodeWithText("Start translating").assertDoesNotExist()
    }

    @Test fun aPinnedModelIsKeptUntilAutomaticIsChosen() {
        val initial = settings
        settings = initial.copy(model = "gemini-flash-lite-latest")
        show()
        tap("Translator")
        compose.onNodeWithText("gemini-flash-lite-latest").assertIsDisplayed()
        compose.onNodeWithText("AI").assertIsSelected()
        compose.onNodeWithContentDescription("Use the automatic model").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(initial, settings)
    }

    @Test fun sectionShortcutsReachControlsAndExpandMore() {
        show()
        compose.onNodeWithContentDescription("Tweaks:", substring = true).performClick()
        for ((section, control) in listOf(
            "Scroll" to "Speed", "Text" to "Text size", "AI" to "Your AI",
            "More" to "Reaction time", "Read" to "Page language",
        )) {
            compose.onNodeWithText(section).performClick()
            compose.waitForIdle()
            compose.onNodeWithText(control).assertIsDisplayed()
        }
    }

    @Test fun translatorShortcutOpensProviderSettings() {
        show()
        tap("Translator")
        compose.onNodeWithText("Your AI").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close tweaks").performClick()
        compose.onNodeWithText("Ready to read?").assertExists()
    }
}
