package dev.ccpocket.app.ui.mermaid

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.ccpocket.app.theme.PocketTheme
import dev.ccpocket.app.ui.MarkdownText
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class MermaidBlockUiTest {
    private var opened = 0
    private val png = Base64.encode(Image.makeFromBitmap(Bitmap().apply { allocN32Pixels(600, 300) }).encodeToData(EncodedImageFormat.PNG)!!.bytes)

    private fun renderer(reply: String) = MermaidRenderer(loadHtml = { "" }, openPage = {
        opened++
        object : MermaidPage {
            override suspend fun eval(script: String) = when {
                script.startsWith("typeof pocketRender") -> "ready"
                script.startsWith("typeof mermaid") -> "loaded"
                script.startsWith("pocketRender") -> "started"
                else -> reply
            }
            override fun close() = Unit
        }
    })

    private fun ComposeUiTest.show(reply: String, text: () -> String) {
        val r = renderer(reply)
        setContent {
            CompositionLocalProvider(LocalMermaidRenderer provides r) {
                PocketTheme { SelectionContainer { Box(Modifier.width(360.dp)) { MarkdownText(text(), Color.White) } } }
            }
        }
    }

    private fun ComposeUiTest.sourceShown() = onAllNodesWithText("A-->B", substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun streamsAsSourceThenTurnsIntoADiagramThatTogglesAndEnlarges() = runComposeUiTest {
        var text by mutableStateOf("图：\n```mermaid\ngraph TD\nA-->B")
        show("""{"width":200,"height":100,"png":"$png"}""") { text }
        waitForIdle()
        assertEquals(true, sourceShown())
        assertEquals(0, opened) // an open fence never reaches the web engine

        text += "\n```\n完"
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag(MERMAID_IMAGE_TAG).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(false, sourceShown())
        val size = onNodeWithTag(MERMAID_IMAGE_TAG).fetchSemanticsNode().size
        assertEquals(200 to 100, with(density) { size.width.toDp().value.toInt() to size.height.toDp().value.toInt() })

        val label = if (onAllNodesWithText("Source").fetchSemanticsNodes().isNotEmpty()) "Source" else "源码"
        onAllNodesWithText(label)[0].performClick()
        waitForIdle()
        assertEquals(true, sourceShown())
        onAllNodesWithTag(MERMAID_IMAGE_TAG).assertCountEquals(0)
        onAllNodesWithText(if (label == "Source") "Diagram" else "图表")[0].performClick()

        onNodeWithTag(MERMAID_IMAGE_TAG).performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasTestTag(MERMAID_VIEWER_TAG)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun aBrokenDiagramKeepsItsSourceReadable() = runComposeUiTest {
        show("""{"stage":"parse","error":"x"}""") { "```Mermaid\ngraph TD\nA-->B\n```" }
        waitUntil(timeoutMillis = 5_000) {
            onAllNodesWithText("Diagram syntax error", substring = true).fetchSemanticsNodes().isNotEmpty() ||
                onAllNodesWithText("图表语法有误", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(true, sourceShown())
        onAllNodesWithTag(MERMAID_IMAGE_TAG).assertCountEquals(0)
    }

    @Test
    fun otherLanguagesStayCode() = runComposeUiTest {
        show("") { "```kotlin\nA-->B\n```" }
        waitForIdle()
        assertEquals(true, sourceShown())
        assertEquals(0, opened)
    }
}
