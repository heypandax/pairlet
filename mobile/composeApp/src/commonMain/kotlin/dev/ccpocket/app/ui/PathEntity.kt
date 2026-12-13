package dev.ccpocket.app.ui

import androidx.compose.ui.text.AnnotatedString
import io.ktor.http.decodeURLPart

internal const val MARKDOWN_LINK_TARGET = "markdown-link-target"

/**
 * Classification of a recognised transcript reference, for the share-side affordance (issue #116).
 * The interaction layer uses the kind to style and act on each hit:
 *   • [OPEN] — a filesystem path the CURRENT machine can open (desktop, resolves + exists locally).
 *   • [COPY] — a filesystem path that belongs to another machine (the paired computer, or a remote
 *     session's box). It can't be opened here, but the address is exactly what you want to copy and
 *     share, so it is still recognised — copy-only, no open.
 *   • [URL]  — an http(s) link; openable from any machine and always copyable.
 */
enum class EntityKind { OPEN, COPY, URL }

/**
 * One recognised path/URL span in a piece of transcript text. [start]/[end] index the rendered text;
 * [display] is the substring as it appears inline; [target] is its destination; [copyValue] is the normalized value that share
 * actually copies — a relative path resolved to an absolute one under the session cwd, or a URL with
 * glued sentence punctuation already stripped (so "所见即所复制": the chip/sheet shows exactly this).
 */
data class LinkEntity(
    val start: Int,
    val end: Int,
    val kind: EntityKind,
    val display: String,
    val copyValue: String,
    /** Destination differs from the visible label for an explicit Markdown link. */
    val target: String = display,
)

/** Explicit Markdown destinations take precedence over auto-detection inside their visible labels. */
fun recognizeEntities(text: AnnotatedString, cwd: String?, canOpen: (String) -> Boolean): List<LinkEntity> {
    val explicit = text.getStringAnnotations(MARKDOWN_LINK_TARGET, 0, text.length).map { link ->
        val target = link.item
        val kind = when {
            target.startsWith("https://") || target.startsWith("http://") -> EntityKind.URL
            canOpen(target) -> EntityKind.OPEN
            else -> EntityKind.COPY
        }
        LinkEntity(link.start, link.end, kind, text.text.substring(link.start, link.end),
            if (kind == EntityKind.URL) target else normalizePath(target, cwd), target)
    }
    return (explicit + recognizeEntities(text.text, cwd, canOpen).filter { auto ->
        explicit.none { auto.start < it.end && it.start < auto.end }
    }).sortedBy { it.start }
}

/**
 * Resolves what a path reference should COPY as. Absolute, `~`, and drive-letter paths are already
 * portable and pass through untouched (the phone can't expand `~` — it's the paired computer's home,
 * a meaningful reference as-is). A cwd-relative path is joined onto [cwd] with the base's own
 * separator, mirroring how [DesktopPathOpener] resolves it for opening — so the copied value points a
 * teammate at the same file the CLI wrote about. With no cwd known, the relative value copies verbatim.
 */
fun normalizePath(display: String, cwd: String?): String {
    if (display.startsWith('/') || display.startsWith('~')) return display
    if (display.length >= 2 && display[1] == ':') return display // windows drive, e.g. C:\...
    val base = cwd?.takeIf { it.isNotBlank() } ?: return display
    val sep = sepOf(base)
    // A mixed C:\repo\docs/file.md loses the docs directory when the viewer splits on '\'.
    return base.trimEnd('/', '\\') + sep + if (sep == '\\') display.replace('/', '\\') else display
}

internal fun String.isNetworkPath(): Boolean = length >= 2 && this[0] in "/\\" && this[1] in "/\\"

/** A file URI names a path on the session computer. Never pass a host or a network share to
 *  the opener. Decode the path once, after stripping URI metadata, so %23, %25 and + survive. */
internal fun fileLinkPath(uri: String): String? {
    val raw = uri.substringAfter(':').substringBefore('?').substringBefore('#')
    val encoded = when {
        raw.startsWith("//localhost/", ignoreCase = true) -> raw.drop("//localhost".length)
        raw.startsWith("///") -> raw.drop(2)
        raw.startsWith("//") || !raw.startsWith('/') -> return null
        else -> raw
    }
    val path = runCatching { encoded.decodeURLPart() }.getOrNull() ?: return null
    if (path.startsWith("//") || '\\' in path || path.any { it.isISOControl() }) return null
    // file:///C:/... has a URI-only leading slash.
    return if (path.length >= 4 && path[1].isLetter() && path.startsWith(":/", 2)) path.drop(1) else path
}

internal fun webLinks(text: String): List<LinkEntity> {
    if (!text.contains("http")) return emptyList()
    val rx = urlRx ?: return emptyList()
    return rx.findAll(text).mapNotNull { match ->
        val url = cleanUrl(text, match) ?: return@mapNotNull null
        val start = match.range.first
        LinkEntity(start, start + url.length, EntityKind.URL, url, url)
    }.toList()
}

/** An explicit file URI occupies the whole match even when invalid: never reinterpret a suffix
 *  of a rejected URI as a relative path in the current project. */
fun recognizeEntities(text: String, cwd: String?, canOpen: (String) -> Boolean): List<LinkEntity> {
    val urls = webLinks(text)
    if (!text.contains('/') && !text.contains('\\')) return urls
    val rx = pathRx ?: return urls
    val out = urls.toMutableList()
    for (m in rx.findAll(text)) {
        val start = m.range.first
        if (urls.any { start < it.end && it.start <= m.range.last }) continue
        if (m.value.isNetworkPath()) continue
        val fileUri = m.value.startsWith("file:", ignoreCase = true)
        val display = if (fileUri) m.value.trimEnd { it in URL_TRAIL } else m.value.trimEnd('.')
        val target = if (fileUri) fileLinkPath(display) ?: continue else display
        val kind = if (canOpen(target)) EntityKind.OPEN else EntityKind.COPY
        out += LinkEntity(start, start + display.length, kind, display, normalizePath(target, cwd), target)
    }
    out.sortBy { it.start }
    return out
}
