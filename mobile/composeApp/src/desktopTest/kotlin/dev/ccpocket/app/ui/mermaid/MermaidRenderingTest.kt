package dev.ccpocket.app.ui.mermaid

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toPixelMap
import dev.ccpocket.app.resources.Res
import dev.ccpocket.app.theme.DarkPalette
import dev.ccpocket.app.theme.LightPalette
import dev.ccpocket.app.theme.Palette
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeFalse
import java.awt.GraphicsEnvironment
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Draws with the shipped mermaid.js in the shipped WebKit. Set CCP_MERMAID_OUT to a directory to keep the PNGs. */
class MermaidRenderingTest {
    private fun theme(p: Palette) = MermaidTheme(p.dark, p.base, p.raised, p.surface, p.tx2, p.muted, p.tx, p.accent, p.ok, p.info, p.warn, p.danger)

    @Test
    fun drawsTheCommonDiagramTypesInBothThemes() = runBlocking {
        assumeFalse(GraphicsEnvironment.isHeadless())
        val r = MermaidRenderer(timeoutMs = 60_000)
        val problems = mutableListOf<String>()
        for (palette in listOf(DarkPalette, LightPalette)) for ((name, code) in DIAGRAMS) {
            val result = r.render(MermaidRequest(code, theme(palette)))
            val key = "$name-${if (palette.dark) "dark" else "light"}"
            if (result !is MermaidResult.Ready) { problems += "$key: $result"; continue }
            val pixels = result.bitmap.toPixelMap()
            val background = pixels[0, 0]
            var ink = 0
            for (y in 0 until pixels.height step 2) for (x in 0 until pixels.width step 2) if (pixels[x, y] != background) ink++
            if (background != palette.base) problems += "$key: background $background"
            if (ink < 200) problems += "$key: blank ($ink)"
            System.getenv("CCP_MERMAID_OUT")?.let { dir ->
                File(dir).mkdirs()
                val png = org.jetbrains.skia.Image.makeFromBitmap(result.bitmap.asSkiaBitmap()).encodeToData()!!.bytes
                File(dir, "$key.png").writeBytes(png)
            }
        }
        assertEquals(emptyList(), problems)
    }

    @Test
    fun reportsSyntaxErrorsAndSurvivesHostileSource() = runBlocking {
        assumeFalse(GraphicsEnvironment.isHeadless())
        val r = MermaidRenderer(timeoutMs = 60_000)
        val dark = theme(DarkPalette)
        assertEquals(MermaidResult.Invalid, r.render(MermaidRequest("flowchart TD\n  A[open --> B{", dark)))
        val hostile = """
            %%{init: {"securityLevel":"loose","htmlLabels":true,"flowchart":{"htmlLabels":true}}}%%
            flowchart TD
              A["<img src=x onerror='mermaid=null'><script>mermaid=null</script>hi ' \" \u2028 </script>"] --> B
              click A "javascript:mermaid=null"
        """.trimIndent()
        r.render(MermaidRequest(hostile, dark)) // drawn or refused, either is fine; the page must stay intact
        assertIs<MermaidResult.Ready>(r.render(MermaidRequest(DIAGRAMS.getValue("flow"), dark)))
        Unit
    }

    @Test
    fun aHugeDiagramStaysWithinTheBitmapBudget() = runBlocking {
        assumeFalse(GraphicsEnvironment.isHeadless())
        val code = "flowchart LR\n" + (0 until 120).joinToString("\n") { "  N$it[节点 $it] --> N${it + 1}" }
        val ready = assertIs<MermaidResult.Ready>(MermaidRenderer(timeoutMs = 60_000).render(MermaidRequest(code, theme(DarkPalette))))
        assertTrue(ready.bitmap.width <= 4096 && ready.bitmap.width.toLong() * ready.bitmap.height <= 5_010_000L, "${ready.bitmap.width}x${ready.bitmap.height}")
    }

    /** The library is inlined into a script element, which this sequence would end early. */
    @Test
    fun theBundledLibraryCanBeInlined() = runBlocking {
        assertFalse("</script" in Res.readBytes("files/mermaid/mermaid.min.js").decodeToString().lowercase())
    }

    private companion object {
        val DIAGRAMS = mapOf(
            "flow" to "flowchart TD\n  A[手机 App] -->|E2E 加密| B{中转 relay}\n  B -->|在线| C[(本机 daemon)]\n  B -->|离线| D[推送通知<br/>稍后重试]\n  C --> E[一个很长很长很长的中文标签用来检查换行效果]\n  subgraph 云端\n    B\n  end",
            "sequence" to "sequenceDiagram\n  participant 手机\n  participant R as Relay\n  手机->>+R: 握手 hello\n  R-->>-手机: ok\n  Note over 手机,R: 端到端加密\n  loop 每 30 秒\n    手机->>R: ping\n  end",
            "class" to "classDiagram\n  class Animal{\n    +String name\n    +eat() void\n  }\n  Animal <|-- Dog",
            "state" to "stateDiagram-v2\n  [*] --> 空闲\n  空闲 --> 运行: 启动\n  运行 --> [*]",
            "er" to "erDiagram\n  USER ||--o{ ORDER : places\n  USER { string name }",
            "gantt" to "gantt\n  title 发布计划\n  dateFormat YYYY-MM-DD\n  section 开发\n  编码 :a1, 2026-12-01, 7d\n  测试 :crit, after a1, 5d",
            "pie" to "pie title 占比\n  \"甲\" : 40\n  \"乙\" : 60",
            "mindmap" to "mindmap\n  root((中心))\n    分支一\n      叶子\n    分支二",
            "git" to "gitGraph\n  commit\n  branch dev\n  commit\n  checkout main\n  merge dev",
            "timeline" to "timeline\n  title 历史\n  2025 : 立项\n  2026 : 发布 : 迁移",
        )
    }
}
