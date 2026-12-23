package dev.ccpocket.app.ui.mermaid

import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

/** The page's lifecycle and the result policy, against a scripted page (no web engine). */
class MermaidRendererTest {
    private val c = Color.Black
    private fun request(code: String, dark: Boolean = true) = MermaidRequest(code, MermaidTheme(dark, c, c, c, c, c, c, c, c, c, c, c))

    private class FakePage(private val library: String = "loaded", private val reply: suspend () -> String?) : MermaidPage {
        var jobs = 0
        var closed = false
        override suspend fun eval(script: String): String? = when {
            script.startsWith("typeof pocketRender") -> "ready"
            script.startsWith("typeof mermaid") -> library
            script.startsWith("pocketRender") -> { jobs++; "started" }
            else -> reply()
        }
        override fun close() { closed = true }
    }

    private fun renderer(pages: MutableList<FakePage>, idleMs: Long = 60_000, timeoutMs: Long = 5_000, next: () -> FakePage) =
        MermaidRenderer(idleMs, timeoutMs, loadHtml = { "" }, openPage = { next().also(pages::add) })

    private val drawn = """{"width":40,"height":20,"png":"$PIXEL"}"""

    @Test
    fun onePageServesConcurrentDiagramsAndRepeatsComeFromTheCache() = runBlocking {
        val pages = mutableListOf<FakePage>()
        val r = renderer(pages) { FakePage { drawn } }
        val same = List(4) { async { r.render(request("graph A")) } }.map { it.await() }
        r.render(request("graph B"))
        r.render(request("graph A", dark = false)) // a theme switch is a different picture
        assertEquals(40, assertIs<MermaidResult.Ready>(same.first()).width)
        assertEquals(1, pages.size)
        assertEquals(3, pages.single().jobs)
        assertSame(same.first(), r.cached(request("graph A")))
    }

    @Test
    fun syntaxErrorIsRememberedAndKeepsThePage() = runBlocking {
        val pages = mutableListOf<FakePage>()
        val r = renderer(pages) { FakePage { """{"stage":"parse","error":"no"}""" } }
        repeat(3) { assertEquals(MermaidResult.Invalid, r.render(request("nope"))) }
        assertEquals(1, pages.single().jobs)
        assertEquals(false, pages.single().closed)
    }

    @Test
    fun aHungDiagramIsGivenUpAfterTwoFreshPagesAndDoesNotBlockTheNext() = runBlocking {
        val pages = mutableListOf<FakePage>()
        var hang = true
        val r = renderer(pages, timeoutMs = 150) { FakePage { if (hang) awaitCancellation() else drawn } }
        repeat(4) { assertEquals(MermaidResult.Unavailable, r.render(request("hang"))) }
        assertEquals(listOf(true, true), pages.map { it.closed })
        hang = false
        assertIs<MermaidResult.Ready>(r.render(request("fine")))
        assertEquals(3, pages.size)
    }

    @Test
    fun anUndrawableDiagramIsNotRetriedAndKeepsThePage() = runBlocking {
        val pages = mutableListOf<FakePage>()
        val r = renderer(pages) { FakePage { """{"stage":"render","error":"boom"}""" } }
        repeat(3) { assertEquals(MermaidResult.Unavailable, r.render(request("x"))) }
        assertEquals(1, pages.single().jobs)
        assertEquals(false, pages.single().closed)
    }

    @Test
    fun missingEngineOrTooOldEngineIsUnavailableNotACrash() = runBlocking {
        val none = MermaidRenderer(loadHtml = { "" }, openPage = { throw UnsatisfiedLinkError("no webkit") })
        assertEquals(MermaidResult.Unavailable, none.render(request("a")))
        val pages = mutableListOf<FakePage>()
        assertEquals(MermaidResult.Unavailable, renderer(pages) { FakePage(library = "missing") { drawn } }.render(request("a")))
        assertEquals(true, pages.single().closed)
    }

    @Test
    fun idlePageClosesAndTheNextDiagramReopensOne() = runBlocking {
        val pages = mutableListOf<FakePage>()
        val r = renderer(pages, idleMs = 50) { FakePage { drawn } }
        r.render(request("a"))
        withTimeout(5_000) { while (!pages.single().closed) delay(10) }
        assertIs<MermaidResult.Ready>(r.render(request("b")))
        assertEquals(2, pages.size)
    }

    @Test
    fun aRowScrolledAwayWhileThePageOpensLeaksNoPage() = runBlocking {
        val opening = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        val page = FakePage { drawn }
        var opened = 0
        val r = MermaidRenderer(loadHtml = { "" }, openPage = { opened++; opening.complete(Unit); proceed.await(); page })
        val row = launch { r.render(request("a")) }
        opening.await()
        launch { proceed.complete(Unit) }
        row.cancelAndJoin()
        assertIs<MermaidResult.Ready>(r.render(request("a")))
        assertEquals(1, opened) // the page opened for the cancelled row is the one reused
    }

    @Test
    fun oversizeAndBlankSourcesNeverReachThePage() = runBlocking {
        val pages = mutableListOf<FakePage>()
        val r = renderer(pages) { FakePage { drawn } }
        assertEquals(MermaidResult.Unavailable, r.render(request("x".repeat(MermaidRenderer.MAX_CODE_CHARS + 1))))
        assertEquals(MermaidResult.Invalid, r.render(request(" \n")))
        assertNull(r.cached(request(" \n")))
        assertEquals(0, pages.size)
    }

    private companion object {
        const val PIXEL = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
    }
}
