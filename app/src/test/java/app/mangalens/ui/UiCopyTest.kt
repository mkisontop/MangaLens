package app.mangalens.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The selected provider still supplies every final translation. Only
 * the optional preview switch and the temporary status identify the
 * on-device translator. Check literals so identifiers don't trip the test.
 */
class UiCopyTest {

    private val literal = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")

    private val banned = listOf("offline", "upgrading", "draft", "AI Pro", "Free · Google")

    private fun sources(): List<File> {
        val root = File("src/main/java/app/mangalens")
        val ui = root.resolve("ui").listFiles { f -> f.extension == "kt" }.orEmpty().toList()
        assertTrue("found the ui sources", ui.size >= 5)
        return ui + listOf(
            root.resolve("overlay/OverlayController.kt"),
            root.resolve("overlay/OverlayStyle.kt"),
            root.resolve("MainActivity.kt"),
            root.resolve("capture/ScreenCaptureService.kt"),
        ).onEach { assertTrue("${it.path} exists", it.isFile) }
    }

    @Test
    fun `no visible copy mentions a machine, offline or draft translation`() {
        for (file in sources()) {
            for (m in literal.findAll(file.readText())) {
                val text = m.groupValues[1]
                for (word in banned) {
                    assertTrue("${file.name}: \"$text\" mentions \"$word\"", !text.contains(word, ignoreCase = true))
                }
            }
        }
    }

    @Test
    fun `Google Translate is attributed only for optional previews`() {
        val attributions = mutableListOf<String>()
        for (file in sources()) {
            for (m in literal.findAll(file.readText())) {
                val text = m.groupValues[1]
                if (!text.contains("Google")) continue
                val preview = when (file.name) {
                    "TweaksPage.kt" -> text.startsWith("Google Translate downloads") && "Wi-Fi" in text
                    "ScreenCaptureService.kt" -> text == "Preview · Google Translate"
                    else -> false
                }
                assertTrue("${file.name}: \"$text\" names Google outside previews", preview)
                attributions.add(file.name)
            }
        }
        org.junit.Assert.assertEquals(listOf("ScreenCaptureService.kt", "TweaksPage.kt"), attributions.sorted())
    }

    @Test
    fun `the ui never names the removed engines`() {
        val ui = File("src/main/java/app/mangalens/ui").listFiles { f -> f.extension == "kt" }.orEmpty()
        for (file in ui) {
            val code = file.readText()
            for (name in listOf("EngineKind", "GoogleFreeEngine", "MlKitEngine", "setEngine")) {
                assertTrue("${file.name} names $name", name !in code)
            }
        }
    }
}
