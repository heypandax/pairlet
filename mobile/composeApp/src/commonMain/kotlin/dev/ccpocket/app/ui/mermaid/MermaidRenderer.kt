package dev.ccpocket.app.ui.mermaid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import dev.ccpocket.app.media.decodeImageBitmap
import dev.ccpocket.app.resources.Res
import dev.ccpocket.app.theme.Tok
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

/** The app colors a diagram is drawn in; part of the cache key, so a theme switch draws it again. */
internal data class MermaidTheme(
    val dark: Boolean, val background: Color, val node: Color, val alt: Color, val line: Color, val border: Color,
    val text: Color, val accent: Color, val ok: Color, val info: Color, val warn: Color, val danger: Color,
)

@Composable
internal fun mermaidTheme(): MermaidTheme = MermaidTheme(
    dark = Tok.current.dark, background = Tok.base, node = Tok.raised, alt = Tok.surface, line = Tok.tx2,
    border = Tok.muted, text = Tok.tx, accent = Tok.accent, ok = Tok.ok, info = Tok.info, warn = Tok.warn, danger = Tok.danger,
)

internal data class MermaidRequest(val code: String, val theme: MermaidTheme)

internal sealed interface MermaidResult {
    /** [width] is the diagram's natural width in dp; [bitmap] is drawn denser than that. */
    data class Ready(val bitmap: ImageBitmap, val width: Int) : MermaidResult
    /** The source isn't a diagram Mermaid understands. */
    data object Invalid : MermaidResult
    /** The source may be fine, but this host could not draw it. */
    data object Unavailable : MermaidResult
}

internal val LocalMermaidRenderer = staticCompositionLocalOf { MermaidRenderer.shared }

/**
 * Turns Mermaid source into bitmaps with the bundled mermaid.js, running in ONE hidden web page.
 *
 * Bitmaps rather than a web view per diagram: a transcript scrolls through a lazy list, where a live web
 * view costs a process, takes the drag that should scroll the chat, and on desktop paints over every
 * Compose layer above it. The page has no network (CSP) and no native object, since the source comes from
 * an agent. It is opened on first use and closed after [idleMs] without work.
 *
 * `files/mermaid/mermaid.min.js` is npm `mermaid@13.0.0` `dist/mermaid.min.js`, unmodified, with its LICENSE
 * and THIRD_PARTY_NOTICES beside it. To upgrade, replace all three and run `MermaidRenderingTest`, which
 * draws real diagrams in the desktop WebKit.
 */
internal class MermaidRenderer(
    private val idleMs: Long = 60_000,
    private val timeoutMs: Long = 15_000,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val loadHtml: suspend () -> String = ::mermaidPageHtml,
    private val openPage: suspend (String) -> MermaidPage = ::openMermaidPage,
) {
    private val lock = Mutex() // guards everything below except [finished]
    private var page: MermaidPage? = null
    private var idle: Job? = null
    private var jobs = 0
    private val failures = HashMap<MermaidRequest, Int>()
    private val finished = MermaidCache()

    /** An already drawn result, so a diagram scrolled back into view has its size on the first frame. */
    fun cached(request: MermaidRequest): MermaidResult? = finished[request]

    suspend fun render(request: MermaidRequest): MermaidResult {
        if (request.code.isBlank()) return MermaidResult.Invalid
        if (request.code.length > MAX_CODE_CHARS) return MermaidResult.Unavailable
        cached(request)?.let { return it }
        return withContext(Dispatchers.Default) {
            lock.withLock {
                cached(request) ?: run {
                    idle?.cancel()
                    try {
                        draw(request).also { finished[request] = it }
                    } finally {
                        idle = scope.launch { delay(idleMs); lock.withLock { closePage() } }
                    }
                }
            }
        }
    }

    private suspend fun draw(request: MermaidRequest): MermaidResult {
        // Bounded: a source that hangs the engine would otherwise cost a timeout on every scroll past it.
        if ((failures[request] ?: 0) >= MAX_ATTEMPTS) return MermaidResult.Unavailable
        return try {
            withTimeout(timeoutMs) { drawOnPage(request) }
        } catch (e: TimeoutCancellationException) {
            failed(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) { // a missing web engine surfaces as an Error (UnsatisfiedLinkError) on desktop
            failed(request)
        }
    }

    /** The page itself is suspect after a timeout or an engine error, so the next diagram gets a fresh one. */
    private fun failed(request: MermaidRequest): MermaidResult {
        failures[request] = (failures[request] ?: 0) + 1
        closePage()
        return MermaidResult.Unavailable
    }

    private suspend fun drawOnPage(request: MermaidRequest): MermaidResult {
        val live = page ?: run {
            val html = loadHtml()
            // not cancellable between creation and assignment, or a scrolled-away row would leak the web view
            withContext(NonCancellable) { openPage(html).also { page = it } }
        }
        while (live.eval("typeof pocketRender === 'function' && document.readyState === 'complete' ? 'ready' : null") != "ready") delay(POLL_MS)
        // a page whose engine is too old to parse mermaid.js still becomes ready, without the library
        check(live.eval("typeof mermaid === 'undefined' ? 'missing' : 'loaded'") == "loaded") { "mermaid.js did not load" }
        val id = "j${jobs++}"
        live.eval("pocketRender('$id', ${jsLiteral(Json.encodeToString(request.toJob()))})")
        var raw: String? = null
        while (raw == null) { raw = live.eval("pocketTake('$id')"); if (raw == null) delay(POLL_MS) }
        val reply = Json.decodeFromString<MermaidReply>(raw)
        if (reply.stage == "parse") return MermaidResult.Invalid
        val bitmap = reply.png?.let { decodeImageBitmap(Base64.decode(it)) }
        if (bitmap == null) { // the page is healthy, this one diagram isn't drawable: don't try it again
            failures[request] = MAX_ATTEMPTS
            return MermaidResult.Unavailable
        }
        return MermaidResult.Ready(bitmap, reply.width)
    }

    private fun closePage() {
        page?.close()
        page = null
    }

    companion object {
        val shared by lazy { MermaidRenderer() }
        const val MAX_CODE_CHARS = 20_000
        private const val MAX_ATTEMPTS = 2
        private const val POLL_MS = 30L
    }
}

/** Least-recently-used results, bounded by decoded pixels. Read during composition and written by the
 *  renderer, so every operation swaps an immutable map instead of locking. */
private class MermaidCache {
    @kotlin.concurrent.Volatile
    private var entries: Map<MermaidRequest, MermaidResult> = emptyMap()

    operator fun get(key: MermaidRequest): MermaidResult? = entries[key]

    /** Single writer: only called under the renderer's lock. Oldest-drawn goes first. */
    operator fun set(key: MermaidRequest, value: MermaidResult) {
        if (value == MermaidResult.Unavailable) return
        val next = LinkedHashMap(entries)
        next[key] = value
        var pixels = next.values.sumOf(::pixelsOf)
        val oldest = next.entries.iterator()
        while ((pixels > MAX_CACHED_PIXELS || next.size > MAX_CACHED) && next.size > 1) {
            pixels -= pixelsOf(oldest.next().value)
            oldest.remove()
        }
        entries = next
    }

    private fun pixelsOf(r: MermaidResult): Long =
        (r as? MermaidResult.Ready)?.bitmap?.let { it.width.toLong() * it.height } ?: 0L

    private companion object {
        const val MAX_CACHED_PIXELS = 16_000_000L // about 64 MB decoded
        const val MAX_CACHED = 64
    }
}

@Serializable
private data class MermaidJob(
    val code: String, val dark: Boolean, val theme: Map<String, String>, val fontFamily: String, val maxSide: Int, val maxPixels: Int,
)

@Serializable
private data class MermaidReply(val width: Int = 0, val height: Int = 0, val png: String? = null, val stage: String? = null, val error: String? = null)

private fun MermaidRequest.toJob() = MermaidJob(
    code = code,
    dark = theme.dark,
    theme = theme.variables(),
    fontFamily = FONTS,
    maxSide = 4096,
    maxPixels = 5_000_000,
)

/** iOS and Android stop at their own system face. The rest is for the desktop WebKit, which doesn't know
 *  -apple-system and, in a family with many weights (PingFang, Helvetica Neue, Hiragino), picks the ultralight
 *  cut for some glyphs: so only families with a plain regular and bold. */
private const val FONTS =
    "-apple-system, Roboto, \"Segoe UI\", Arial, \"Heiti SC\", \"Microsoft YaHei\", \"Noto Sans CJK SC\", sans-serif"

/** JSON is a JavaScript literal except for the two line separators older engines reject in strings. */
internal fun jsLiteral(json: String): String = json.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")

private fun hex(c: Color): String = "#" + (c.toArgb() and 0xFFFFFF).toString(16).padStart(6, '0')

/** Mermaid derives what isn't named here from these; the named ones are where its derivation clashes with
 *  the app (yellow notes, black mind-map branches in dark mode). */
private fun MermaidTheme.variables(): Map<String, String> = buildMap {
    fun put(value: Color, vararg names: String) = names.forEach { put(it, hex(value)) }
    put(background, "background", "edgeLabelBackground", "labelBackgroundColor")
    put(node, "primaryColor", "mainBkg", "actorBkg", "noteBkgColor", "labelBoxBkgColor", "activationBkgColor")
    put(alt, "secondaryColor", "tertiaryColor", "clusterBkg")
    put(border, "primaryBorderColor", "secondaryBorderColor", "tertiaryBorderColor", "clusterBorder", "actorBorder", "noteBorderColor", "labelBoxBorderColor")
    put(line, "lineColor", "signalColor", "actorLineColor")
    put(text, "primaryTextColor", "secondaryTextColor", "tertiaryTextColor", "textColor", "titleColor", "noteTextColor", "signalTextColor", "actorTextColor", "loopTextColor", "labelTextColor")
    val hues = listOf(accent, info, ok, warn, danger)
    // category fills are tints of the app hues over the background, so the normal text color stays readable
    fun tint(c: Color) = Color(
        red = background.red + (c.red - background.red) * TINT,
        green = background.green + (c.green - background.green) * TINT,
        blue = background.blue + (c.blue - background.blue) * TINT,
    )
    for (i in 0 until 12) {
        put(tint(hues[i % hues.size]), "cScale$i", "pie${i + 1}")
        put(hues[i % hues.size], "cScaleInv$i", "cScalePeer$i")
        put(text, "cScaleLabel$i")
    }
    for (i in 0 until 8) { // git branches, and the root of a mind map
        put(tint(hues[i % hues.size]), "git$i")
        put(text, "gitBranchLabel$i")
    }
    put(tint(danger), "critBkgColor")
    put(danger, "critBorderColor")
    put(text, "pieTitleTextColor", "pieSectionTextColor", "pieLegendTextColor")
}

private const val TINT = 0.35f

private suspend fun mermaidPageHtml(): String {
    val lib = Res.readBytes("files/mermaid/mermaid.min.js").decodeToString()
    return Res.readBytes("files/mermaid/page.html").decodeToString().replace("/*MERMAID_LIB*/", lib)
}
