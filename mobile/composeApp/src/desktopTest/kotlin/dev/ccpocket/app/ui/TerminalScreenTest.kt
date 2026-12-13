package dev.ccpocket.app.ui

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import dev.ccpocket.app.data.PocketRepository
import dev.ccpocket.app.resources.Res
import dev.ccpocket.app.resources.terminal_run
import dev.ccpocket.app.str
import dev.ccpocket.app.theme.AccentTheme
import dev.ccpocket.app.theme.PocketTheme
import dev.ccpocket.protocol.RunShellCommand
import dev.ccpocket.protocol.ShellResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class TerminalScreenTest {
    // Measure the rendered label against its fill, including any parent alpha. Skip the outline and corners.
    private fun SemanticsNodeInteraction.assertReadable(state: String) {
        val pixels = captureToImage().toPixelMap()
        var low = 1f
        var high = 0f
        for (y in pixels.height / 4 until pixels.height * 3 / 4) {
            for (x in pixels.width / 8 until pixels.width * 7 / 8) {
                val light = pixels[x, y].luminance()
                low = minOf(low, light)
                high = maxOf(high, light)
            }
        }
        val contrast = (high + 0.05f) / (low + 0.05f)
        assertTrue(contrast >= 4.5f, "$state contrast was $contrast")
    }

    @Test
    fun commandAndRunStayLegibleInBothThemesAndAccents() {
        for (dark in listOf(false, true)) for (accent in AccentTheme.entries) {
            val scope = CoroutineScope(Dispatchers.Unconfined)
            val sent = mutableListOf<RunShellCommand>()
            val repo = PocketRepository(scope).apply {
                convoId.value = "test"
                workdir.value = "/repo"
                onSendForTest = { if (it is RunShellCommand) sent += it }
            }
            try {
                runDesktopComposeUiTest(375, 480) {
                    setContent { PocketTheme(dark = dark, accent = accent) { TerminalScreen(repo) {} } }
                    val field = onNode(hasSetTextAction())
                    val run = onNodeWithText(str(Res.string.terminal_run))
                    val theme = "dark=$dark accent=$accent"
                    run.assertIsNotEnabled().assertReadable("disabled $theme")
                    field.assertReadable("placeholder $theme")
                    field.performTextInput("  ")
                    run.assertIsNotEnabled()
                    field.performTextInput("git status")
                    field.assertReadable("command $theme")
                    run.assertIsEnabled().assertReadable("enabled $theme")
                    run.performClick()
                    runOnIdle {
                        assertEquals(listOf(RunShellCommand("test", "git status", "/repo")), sent)
                        assertTrue(repo.terminalBusy.value)
                        repo.receiveForTest(ShellResult("test", "git status", 0))
                    }
                    run.assertIsNotEnabled()
                }
            } finally {
                scope.cancel()
            }
        }
    }
}
