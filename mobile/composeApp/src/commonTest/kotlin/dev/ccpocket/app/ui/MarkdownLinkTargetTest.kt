package dev.ccpocket.app.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarkdownLinkTargetTest {
    @Test
    fun labelledChineseDocumentKeepsTheCompleteDestination() {
        val target = "/repo/docs/项目交接.md"
        val text = inline("请看 [交接文档]($target)。")
        assertEquals("请看 交接文档。", text.text)
        val entity = recognizeEntities(text, null) { true }.single()
        assertEquals("交接文档", entity.display)
        assertEquals(target, entity.target)
        assertEquals(target, entity.copyValue)
        assertEquals("交接文档", text.text.substring(entity.start, entity.end))
    }

    @Test
    fun spacesParenthesesAndTitlesDoNotTruncateThePath() {
        val target = "/Users/alex/My Project/设计 (最终).md"
        val text = inline("[设计](<$target> \"optional title\")")
        assertEquals(target, recognizeEntities(text, null) { false }.single().copyValue)
        assertEquals("设计", text.text)
    }

    @Test
    fun aUrlRetainsItsQueryFragmentAndBalancedParentheses() {
        val url = "https://example.org/a_(b)?name=%E4%B8%AD&x=1#part-2"
        val entity = recognizeEntities(inline("[网站]($url)"), null) { false }.single()
        assertEquals(EntityKind.URL, entity.kind)
        assertEquals(url, entity.copyValue)
    }

    @Test
    fun relativeAndWindowsDestinationsUseTheSessionDirectoryOnlyForCopy() {
        val entity = recognizeEntities(inline("[说明](docs/readme.md)"), "C:\\work\\project") { true }.single()
        assertEquals("docs/readme.md", entity.target)
        assertEquals("C:\\work\\project\\docs\\readme.md", entity.copyValue)
        val drive = "C:\\work\\project\\readme.md"
        assertEquals(drive, recognizeEntities(inline("[Windows]($drive)"), "/other") { true }.single().copyValue)
    }

    @Test
    fun aPathShapedLabelDoesNotOverrideItsExplicitTarget() {
        val e = recognizeEntities(inline("[docs/wrong.md](/srv/right.md) and /srv/other.md"), null) { true }
        assertEquals(listOf("/srv/right.md", "/srv/other.md"), e.map { it.copyValue })
    }

    @Test
    fun fileUrlsUseTheDecodedAbsolutePathForOpeningAndCopying() {
        val uri = "file:///repo/build/a+b%20%28%E9%A2%84%E8%A7%88%29%23%2520.png?download=1#view"
        val path = "/repo/build/a+b (预览)#%20.png"
        val text = inline("请看 [效果图]($uri)。")
        assertEquals("请看 效果图。", text.text)
        val link = recognizeEntities(text, "/other") { it == path }.single()
        assertEquals(EntityKind.OPEN, link.kind)
        assertEquals(path, link.target)
        assertEquals(path, link.copyValue)
        assertEquals(EntityKind.COPY, recognizeEntities(text, null) { false }.single().kind)
    }

    @Test
    fun localImageSyntaxAndBareFileUrlsNeverLinkOnlyTheFilenameTail() {
        val uri = "file:///repo/build/preview-test/preview-dark.png"
        val path = uri.removePrefix("file://")
        for (source in listOf("![预览]($uri)", "![]($uri)", "查看 $uri。")) {
            val link = recognizeEntities(inline(source), "/other") { true }.single()
            assertEquals(path, link.target)
            assertEquals(path, link.copyValue)
        }
        assertEquals("预览", inline("![预览]($uri)").text)
        assertEquals("preview-dark.png", inline("![]($uri)").text)
    }

    @Test
    fun localFileUrlsSupportWindowsAndLeaveOrdinaryPercentSignsAlone() {
        fun target(dest: String) = recognizeEntities(inline("[图]($dest)"), "/other") { true }.single().target
        assertEquals("C:/My Files/demo.png", target("file:///C:/My%20Files/demo.png"))
        assertEquals("/tmp/img.png", target("FILE://localhost/tmp/img.png"))
        assertEquals("/tmp/a%20b.png", target("/tmp/a%20b.png"))
    }

    @Test
    fun malformedAndNonLocalFileUrlsDoNotProducePartialPaths() {
        for (uri in listOf("file://server/share/dir/img.png", "file:////server/share/dir/img.png",
            "file:///tmp/a%00b/dir/img.png", "file:///tmp/bad%2Z/dir/img.png")) {
            val source = "[图]($uri)"
            assertEquals(source, inline(source).text)
            assertTrue(recognizeEntities(inline(source), "/other") { true }.isEmpty(), uri)
        }
    }

    @Test
    fun networkImageReferencesDoNotReachTheLocalFileOpener() {
        for (destination in listOf("//cdn.example.org/images/banner.png", """\\server\images\banner.png""")) {
            val source = "![预览]($destination)"
            val text = inline(source)
            assertEquals(source, text.text)
            assertTrue(recognizeEntities(destination, null) { true }.isEmpty())
            assertTrue(recognizeEntities(text, null) { error("unexpected local file lookup: $it") }.isEmpty())
        }
    }

    @Test
    fun unsupportedSchemesAndIncompleteMarkdownStayLiteral() {
        val original = "[mail](mailto:hello@example.org) [pending](/srv/readme.md"
        assertEquals(original, inline(original).text)
        assertTrue(inline(original).getStringAnnotations(MARKDOWN_LINK_TARGET, 0, original.length).isEmpty())
    }
}
