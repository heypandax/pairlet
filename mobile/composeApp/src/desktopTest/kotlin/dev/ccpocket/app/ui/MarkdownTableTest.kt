package dev.ccpocket.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.ccpocket.app.theme.PocketTheme
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A table cell that carries a link still takes its equal share of the row. LinkifiedText wraps its
 * Text in a Box once a link is recognised; the cell's RowScope.weight used to land on the inner Text,
 * where the Row never sees it — the linked column collapsed to one glyph per line and the next column
 * painted across the whole row.
 */
@OptIn(ExperimentalTestApi::class)
class MarkdownTableTest {
    private val second = "测试正文较长时每一列都应在自己的边界内换行"
    private val third = "检查最后一列的文字是否仍可正常阅读"

    @Test
    fun linkedCellsKeepTheirColumnShare() = runComposeUiTest {
        val md = """
            | 工作 | 截至 11/29 的实际进展 | 还差什么 |
            | --- | --- | --- |
            | 示例任务，[项目说明](https://example.com/okr) · [详细记录](https://example.com/log) | $second | $third |
        """.trimIndent()
        setContent { PocketTheme { Box(Modifier.width(360.dp)) { MarkdownText(md, Color.Black) } } }
        waitForIdle()
        val density = density.density
        val col = 360f * density / 3f
        val first = onNode(hasText("示例任务", substring = true), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val mid = onNode(hasText(second), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val last = onNode(hasText(third), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        // the linked first cell gets real width (wraps by words, not one glyph per line)
        assertTrue(first.width > col * 0.6f, "linked cell collapsed: width=${first.width}, column=$col")
        assertTrue(first.right <= col + density, "linked cell overflows its column: right=${first.right}, column=$col")
        // the neighbours stay inside their own thirds instead of painting across the row
        assertTrue(mid.left >= col - density && mid.right <= 2 * col + density, "middle cell escaped its column: $mid")
        assertTrue(last.left >= 2 * col - density, "last cell escaped its column: $last")
    }
}
