package dev.ccpocket.app.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.ccpocket.app.data.ALL_AGENTS
import dev.ccpocket.app.data.FocusSection
import dev.ccpocket.app.data.HomeSession
import dev.ccpocket.app.data.messageTime
import dev.ccpocket.app.data.SessionChoice
import dev.ccpocket.app.data.hasQuestionEvidence
import dev.ccpocket.app.data.agentFilterIsAll
import dev.ccpocket.app.data.managedRowKeyOf
import dev.ccpocket.app.data.recentQuestion
import dev.ccpocket.app.ui.session.SessionAttention
import dev.ccpocket.app.ui.session.attentionFor
import dev.ccpocket.app.ui.session.duplicateTags
import dev.ccpocket.protocol.ActiveSession
import dev.ccpocket.app.theme.Tok
import dev.ccpocket.app.theme.tightCenter
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.DirectoryEntry
import dev.ccpocket.protocol.HomeThread

// Project paths arrive in the daemon HOST's native format: Unix "/a/b" OR Windows "C:\a\b". Split on
// either separator, but rebuild paths with the ORIGINAL separator so equality against DirectoryEntry.path
// (e.g. base == entry.path, here and in App.kt) still holds on a Windows daemon.
private val PATH_SEP = Regex("""[/\\]""")
internal fun sepOf(path: String): Char = if (path.contains('\\')) '\\' else '/' // shared with App.kt's NewPathSheet seed

/** Collapse $HOME to ~ (so paths stop repeating /Users/<name>/ everywhere) — one home-detection
 *  rule for the whole file: [homePrefix]. */
fun tilde(path: String): String =
    homePrefix(path)?.let { "~" + path.substring(it.length).replace('\\', '/') } ?: path

/** Drop a trailing separator so a session never opens at "/foo/bar/", keeping a bare root ("/",
 *  "C:\") intact — shared by the two new-session inputs (mobile NewPathSheet, desktop popover). */
fun trimTrailingSep(s: String): String = s.trimEnd('/', '\\').ifEmpty { s }

private val REPEAT_SLASH = Regex("/{2,}") // compiled once, not per normalizedDirKey call

/** Canonical COMPARISON form of a workdir. Collapses $HOME → ~ (so a daemon's absolute cwd /Users/x/P and
 *  the new-session popover's tilde reseed ~/P name the SAME directory instead of splitting — issue #58),
 *  unifies separators, drops a trailing one, and squeezes repeats. [tilde] is structural (it matches
 *  /Users|/home layouts), so it converges even against a REMOTE daemon whose $HOME this client can't
 *  expand. Comparison-only — never stored, so case is left intact (a remote FS's case sensitivity is
 *  unknown, and the daemon already toRealPath()-canonicalizes). */
fun normalizedDirKey(path: String): String =
    tilde(trimTrailingSep(path)).replace('\\', '/').replace(REPEAT_SLASH, "/")

/** Whether two paths name the same directory (issue #58's identity, shared so the desktop's RECENT dedup
 *  and the repo's already-open guard can never drift apart). A null is "no directory", which matches
 *  nothing — not even another null. */
fun sameDirPath(a: String?, b: String?): Boolean =
    a != null && b != null && normalizedDirKey(a) == normalizedDirKey(b)

/** Just the project folder ("cc-pocket") — for tight surfaces like the chat header's meta line, where
 *  even a tail-truncated path is noise. Handles both host separators and trailing slashes; a bare
 *  root ("/", "C:\") falls back to the path itself. */
fun folderName(path: String?): String {
    val p = path?.trimEnd('/', '\\') ?: return ""
    return p.split(PATH_SEP).lastOrNull { it.isNotBlank() } ?: path
}

/** The home-dir prefix of one absolute path ("/Users/x", "/home/x", "C:\Users\x"), else null. Keeps
 *  seg[0] (the drive on Windows, "" on Unix) so the result stays a real prefix of the input. */
fun homePrefix(path: String): String? {
    val s = path.split(PATH_SEP)
    return if (s.size > 3 && (s[1] == "Users" || s[1] == "home")) s.take(3).joinToString(sepOf(path).toString()) else null
}

private val DRIVE_PREFIX = Regex("""^[A-Za-z]:[\\/].*""")

/** Light "absolute or ~ path" check shared by the new-session inputs (mobile NewPathSheet, desktop
 *  popover); the daemon stays the authority on whether the dir is actually usable. */
fun looksAbsolutePath(s: String): Boolean = s.startsWith("/") || s.startsWith("~") || DRIVE_PREFIX.matches(s)

/** The shortest tail [fitTailPath] will ever fall back to when not even that fits — below this the
 *  string stops naming a file at all, so the Text is left to clip instead. */
private const val MIN_TAIL_CHARS = 4

/** What [TailPathText] currently renders, and the available width it was fitted for. */
private data class TailFit(val width: Int, val shown: String)

/**
 * The longest tail of [full] that still fits [maxWidth] px, prefixed with "…" once anything had to go.
 * [widthOf] measures a candidate in the very style the caller renders it with — a CJK name or an emoji
 * is not "one char wide", so the fit is MEASURED, never counted.
 *
 * Pure and monotone in [maxWidth] (a wider pane can only return a longer-or-equal tail), which is the
 * whole point: issue #392's truncation only ever grew, so a pane that got narrow once stayed narrow.
 */
fun fitTailPath(full: String, maxWidth: Int, widthOf: (String) -> Int): String {
    if (full.isEmpty() || maxWidth <= 0 || widthOf(full) <= maxWidth) return full
    // fits() is monotone decreasing in keep → binary search the largest keep that still fits
    fun candidate(keep: Int): String {
        var start = (full.length - keep).coerceIn(0, full.length)
        // never start on the low half of a surrogate pair (an emoji in the name would render as ￼)
        if (start in 1 until full.length && full[start].isLowSurrogate() && full[start - 1].isHighSurrogate()) start++
        return "…" + full.substring(start)
    }
    var lo = MIN_TAIL_CHARS.coerceAtMost(full.length) // floor, not known to fit
    var hi = full.length - 1
    var best = -1
    while (lo <= hi) {
        val mid = (lo + hi) / 2
        if (widthOf(candidate(mid)) <= maxWidth) { best = mid; lo = mid + 1 } else hi = mid - 1
    }
    return candidate(if (best >= 0) best else MIN_TAIL_CHARS.coerceAtMost(full.length))
}

/**
 * A one-line monospace path that overflows from the FRONT — the project folder (the tail) is what
 * identifies a workdir, so a long path renders as "…app/cc-pocket" instead of "/Users/yourname/…".
 * Compose 1.7 has no TextOverflow.StartEllipsis, so the tail is fitted here ([fitTailPath]) against
 * the width the layout actually offers, and REFITTED whenever that width changes — widening a pane
 * gives the path its characters back (issue #392), narrowing takes exactly as many as it must.
 *
 * [tight] for the callers that sit shoulder-to-shoulder with chips/icons in a centered Row (AGENTS.md's
 * tightCenter rule); the default keeps the stacked list rows' natural line box.
 */
@Composable
fun TailPathText(
    path: String,
    modifier: Modifier = Modifier,
    color: Color = Tok.tx2,
    fontSize: TextUnit = 11.sp,
    tight: Boolean = false,
) {
    val full = tilde(path)
    val measurer = rememberTextMeasurer()
    // ONE style object for both the rendering and the measuring: a metric difference between the two
    // (theme letter spacing, line height) would fit the tail against a width the Text doesn't have.
    val base = LocalTextStyle.current
    val style = remember(base, fontSize, color, tight) {
        base.merge(TextStyle(color = color, fontFamily = FontFamily.Monospace, fontSize = fontSize))
            .let { if (tight) it.merge(tightCenter(fontSize)) else it }
    }
    var fit by remember(full, style) { mutableStateOf(TailFit(width = -1, shown = full)) }
    Text(
        fit.shown, style = style,
        maxLines = 1, softWrap = false,
        onTextLayout = { r ->
            val avail = r.layoutInput.constraints.maxWidth
            if (avail != fit.width) {
                fit = TailFit(avail, fitTailPath(full, avail) { s -> measurer.measure(s, style, softWrap = false, maxLines = 1).size.width })
            }
        },
        modifier = modifier,
    )
}

/** The entries for the pinned [paths] (in pin order) that are still present in [dirs]. Shared by the flat
 *  and tree views so both resolve pins the same way. */
fun pinnedEntries(dirs: List<DirectoryEntry>, paths: List<String>): List<DirectoryEntry> =
    paths.mapNotNull { p -> dirs.firstOrNull { it.path == p } }

/** Merely having the terminal open does not mean its agent is working. */
internal val DirectoryEntry.hasOngoingWork: Boolean
    get() = executing || busy || activeSessions.any { it.executing || it.busy || it.childActive }

/**
 * Apply the persisted session-agent filter to PROJECT rows too (issue #188). [DirectoryEntry.sessionAgents]
 * is history provenance from a new daemon; empty means an older daemon, so fail open and keep the row rather
 * than hiding projects on an app-only upgrade. Live rows can still be filtered exactly because every
 * [dev.ccpocket.protocol.ActiveSession] carries its backend.
 *
 * Shared/bare roots with no history stay reachable: the filter governs existing sessions, not whether the
 * user may start a new one in an explicitly shared folder.
 */
internal fun filterDirectoriesByAgent(dirs: List<DirectoryEntry>, filter: Set<AgentKind>): List<DirectoryEntry> {
    // "every agent" returns the list UNTOUCHED rather than rebuilding each row through the copy() below —
    // that rebuild re-picks activeSessionId from the first surviving session, which must not happen when
    // nothing is being filtered out.
    if (agentFilterIsAll(filter)) return dirs
    return dirs.mapNotNull { entry ->
        val visibleLive = entry.activeSessions.filter { it.agent in filter }
        val historyKnown = entry.sessionAgents.isNotEmpty()
        val hasVisibleHistory = !entry.hasSessions || !historyKnown || entry.sessionAgents.any { it in filter }
        if (!hasVisibleHistory && visibleLive.isEmpty()) return@mapNotNull null

        // A pre-activeSessions daemon may expose only the legacy scalar fields. With no provenance either,
        // preserve that row untouched — it is unknowable, and keeping it matches the pre-#188 fallback.
        if (!historyKnown && entry.activeSessions.isEmpty()) return@mapNotNull entry

        val first = visibleLive.firstOrNull()
        entry.copy(
            activeSessions = visibleLive,
            open = first != null,
            executing = visibleLive.any { it.executing },
            busy = visibleLive.any { it.busy },
            activeSessionId = first?.sessionId,
            activeSessionTitle = first?.title,
            gitBranch = first?.gitBranch,
        )
    }
}

/**
 * The Projects screen's search MODE (issue #260) — the always-on filter field became an icon that expands
 * in the title row, and this is the rule that makes that safe.
 *
 * The whole state is (is the field on screen, what does it hold), and it moves only through the three
 * transitions below. [collapsed] clears the query BY CONSTRUCTION rather than by a caller remembering to:
 * a collapsed field with a live query would filter the list from a control nobody can see — and would also
 * be the one way to reach the text-search empty state (#250) without a search on screen to explain it.
 */
internal data class ProjectSearch(val open: Boolean = false, val query: String = "") {
    fun expanded(): ProjectSearch = copy(open = true)
    fun collapsed(): ProjectSearch = ProjectSearch(open = false, query = "")
    fun typed(text: String): ProjectSearch = copy(query = text)
}

/**
 * The "recently used" projects the new-task sheet prefills and lists (issue #260).
 *
 * There is no recent-PROJECTS store on the phone — the desktop's RECENT zone is a shell-local visit list and
 * the repo's MRU is session-scoped — so recency is DERIVED from what the daemon already reports per project:
 * [DirectoryEntry.recent] (the daemon's own recents flag) or any resumable history, ordered live-first and
 * then by [DirectoryEntry.lastModified], the newest-transcript mtime the flat list is already sorted on.
 *
 * Live-first because a project with a session running right now is the one "recent" that is not a guess; the
 * mtime ordering below it is the same signal the Projects list itself uses, so the sheet's top row and the
 * list's top row agree by construction. Bare shared roots with no history are excluded: the sheet is a
 * shortcut to work already under way, and "浏览其他文件夹…" is how anything else gets picked.
 */
internal fun recentProjects(dirs: List<DirectoryEntry>, limit: Int = 5): List<DirectoryEntry> =
    dirs.filter { it.recent || it.hasSessions || it.open || it.busy }
        .sortedWith(
            compareByDescending<DirectoryEntry> { it.open || it.busy }
                .thenByDescending { it.lastModified }
                .thenBy { it.name },
        )
        .take(limit)

/**
 * Which empty state the Projects list owes the user (issue #250) — computed here so the three cases can be
 * asserted without a screen.
 *
 * The bug this replaces: an agent filter that emptied the list fell into the text-search empty state, which
 * printed «No projects match ""» and offered a "Clear filter" button that cleared the (already empty) query
 * — a dead end naming a filter the user never typed. The kinds are therefore distinguished by WHAT is
 * hiding the rows, and each one owns the action that can actually undo it.
 */
internal enum class DirEmptyKind {
    /** Rows to show — no empty state at all. */
    NONE,

    /** The computer reported no projects (or none survive with nothing filtering): nothing to clear. */
    NO_PROJECTS,

    /** Projects exist, the agent filter hid them all, and no search text is involved. */
    AGENT_FILTERED,

    /** A search term matched nothing. Only here does "clear the search" mean anything. */
    NO_QUERY_MATCH,
}

internal fun dirEmptyKind(
    loaded: Boolean,
    reportedCount: Int,
    nothingToShow: Boolean,
    query: String,
    agentFiltered: Boolean,
): DirEmptyKind = when {
    !loaded -> DirEmptyKind.NONE // still loading: the skeleton owns the screen, never an empty state
    reportedCount == 0 && query.isBlank() -> DirEmptyKind.NO_PROJECTS
    !nothingToShow -> DirEmptyKind.NONE
    query.isNotBlank() -> DirEmptyKind.NO_QUERY_MATCH
    agentFiltered -> DirEmptyKind.AGENT_FILTERED
    else -> DirEmptyKind.NO_PROJECTS // no query, no agent filter, still nothing renderable
}

/** Home is a single timeline. Section describes the current status only, never priority. */
internal data class ProjectSession(
    val project: DirectoryEntry,
    val session: ActiveSession,
    val section: FocusSection,
    val needsAnswer: Boolean,
    val tag: String? = null,
    val decision: ProjectDecision? = null,
    val choice: SessionChoice? = null,
    val closed: Boolean = false,
    val title: String? = session.title?.trim()?.takeIf { it.isNotEmpty() },
    val pin: Long = 0,
    val displayTime: Long? = null,
    val unread: Boolean = false,
) {
    val sessionKey get() = managedRowKeyOf(session.agent, session.sessionId)
    val key get() = sessionKey
    val preview: String? get() {
        val request = decision?.request?.takeIf { title == decision.subject }
        return (request ?: decision?.question ?: session.progress?.takeIf { it.completed }?.text)
            ?.trim()?.takeIf { it.isNotEmpty() && it != title }
    }
}

internal data class ProjectOverview(
    val projects: List<DirectoryEntry>,
    val pinned: List<DirectoryEntry>,
    val sessions: List<ProjectSession>,
)

/** Merge by native identity before filtering or searching. A newer message wins over a cached
 * preview. The live process alone owns running/approval state and never determines order. */
internal fun projectOverview(
    dirs: List<DirectoryEntry>,
    pinned: List<String>,
    query: String,
    attention: List<SessionAttention>,
    unseen: Set<String>,
    now: Long = dev.ccpocket.app.epochMillis(),
    choices: Map<String, SessionChoice> = emptyMap(),
    agents: Set<AgentKind> = ALL_AGENTS,
    home: Map<String, HomeSession> = emptyMap(),
    hidden: Set<HomeThread> = emptySet(),
    possible: (ActiveSession) -> Boolean,
): ProjectOverview {
    val byPath = dirs.associateBy { it.path }
    val rows = linkedMapOf<String, ProjectSession>()
    fun add(e: DirectoryEntry, s: ActiveSession, closed: Boolean) {
        val key = managedRowKeyOf(s.agent, s.sessionId)
        if (s.agent !in agents || key in rows || s.sessionId.isBlank()) return
        if (hidden.isNotEmpty() && HomeThread(e.path, s.agent, s.sessionId) in hidden) return
        val saved = home[key]
        val request = attentionFor(s.sessionId, e.path, attention)
        val choice = choices[key]
        val at = maxOf(saved?.at ?: 0L, s.progress?.messageTime() ?: 0L, choice?.later?.at ?: 0L)
        if (saved?.removedThrough != null && saved.removedThrough >= at && request == null) return
        val working = s.executing || s.busy || s.childActive
        val progress = s.progress?.takeIf { it.messageTime() >= at } ?: saved?.preview?.takeIf { it.at >= at }
        val current = s.copy(title = s.title?.takeIf { it.isNotBlank() } ?: saved?.title, progress = progress)
        val dismissed = progress != null && choice?.dismissedAt == progress.at
        val decision = if (request == null && !working) current.recentQuestion(now)?.let { decisionExcerpt(it.text) } else null
        val unread = !dismissed && current.sessionId in unseen
        val status = when {
            request != null -> FocusSection.PENDING
            working -> FocusSection.WORKING
            !dismissed && (decision != null || (possible(current) && progress?.text?.let(::hasQuestionEvidence) == true)) &&
                (choice?.later == null || at > choice.later.at) -> FocusSection.POSSIBLE
            unread && (choice?.later == null || at > choice.later.at) -> FocusSection.RESULT
            choice?.later != null -> FocusSection.LATER
            else -> FocusSection.OPEN
        }
        rows[key] = ProjectSession(e, current, status, request?.isQuestion == true, decision = decision,
            choice = choice, closed = closed, pin = saved?.pin ?: 0,
            displayTime = at.takeIf { it > 0 }, unread = unread)
    }
    for (e in dirs) {
        if (!e.open && !e.busy) continue
        val live = e.activeSessions.ifEmpty {
            listOfNotNull(e.activeSessionId?.let { ActiveSession(it, e.activeSessionTitle, e.executing, e.busy, e.gitBranch) })
        }
        live.forEach { add(e, it, false) }
    }
    fun project(path: String) = byPath[path] ?: DirectoryEntry(path, folderName(path), isDir = true)
    for (saved in home.values) {
        if (saved.key !in rows) add(project(saved.path), ActiveSession(saved.id, saved.title, agent = saved.agent), true)
    }
    for ((key, choice) in choices) {
        val link = choice.later ?: continue
        if (key !in rows && key !in home) add(project(link.path), ActiveSession(link.id, link.title, agent = link.agent), true)
    }
    val all = rows.values
    val tags = duplicateTags(all.map { it.key to it.title.orEmpty() })
    val q = query.trim()
    fun matchesProject(e: DirectoryEntry) = e.name.contains(q, true) || e.path.contains(q, true)
    val named = all.map { row ->
        val title = row.choice?.alias ?: row.suggestTitle(row.key in tags)
        if (title == row.title) row else row.copy(title = title)
    }
    val displayTags = duplicateTags(named.map { it.key to it.title.orEmpty() })
    val sessions = named.map { it.copy(tag = displayTags[it.key] ?: tags[it.key]) }.filter {
        q.isEmpty() || matchesProject(it.project) || it.title?.contains(q, true) == true ||
            it.session.title?.contains(q, true) == true || it.choice?.later?.title?.contains(q, true) == true ||
            it.session.agent.name.contains(q, true) || it.session.progress?.text?.contains(q, true) == true ||
            it.tag?.let { tag -> "#$tag".contains(q, true) } == true
    }.sortedWith(compareByDescending<ProjectSession> { it.pin }.thenByDescending { it.displayTime ?: 0L }.thenBy { it.key })
    val projects = if (q.isEmpty()) dirs else dirs.filter(::matchesProject)
    return ProjectOverview(projects, pinnedEntries(projects, pinned), sessions)
}

// ── tree browse: a client-side hierarchy over the flat project list ───────────────────────────────
// The daemon only knows project dirs (cwds with Claude history); it has no real filesystem tree. We
// derive one by grouping those flat paths on their directory segments, so the phone can drill in level
// by level (one level per screen, mobile-first) with a breadcrumb back up.

/** A node at the current tree level: a folder to drill into, or a project leaf to open. */
sealed interface TreeRow {
    /** [project] is non-null when this folder is ALSO a project itself — tapping then opens its sessions
     *  directly (a separate chevron drills into subfolders), instead of dead-ending behind the drill. */
    data class Folder(val name: String, val path: String, val project: DirectoryEntry? = null) : TreeRow
    data class Leaf(val entry: DirectoryEntry) : TreeRow
}

/** The tree root: the user's home (~/…) inferred from the project paths, else their common parent dir. */
fun treeRoot(dirs: List<DirectoryEntry>): String {
    dirs.firstNotNullOfOrNull { homePrefix(it.path) }?.let { return it }
    val paths = dirs.map { it.path }
    if (paths.isEmpty()) return "/"
    val sep = sepOf(paths.first())
    var prefix = paths.first().substringBeforeLast(sep)
    for (p in paths.drop(1)) {
        while (prefix.isNotEmpty() && p != prefix && !p.startsWith("$prefix$sep")) prefix = prefix.substringBeforeLast(sep, "")
    }
    return prefix.ifEmpty { sep.toString() }
}

/**
 * Rows directly under [base]: immediate child folders (drill in) + project leaves (open). Newest-first.
 * A child that has ANY deeper project is a Folder (drillable) EVEN if it is itself a project — otherwise
 * dirs like ~/Desktop (a project that also holds many projects) would dead-end as a leaf. When [base]
 * itself is a project, its own sessions appear as a leaf at the top of this level.
 *
 * [includeOrphans] (pass true at the tree ROOT): projects NOT under [base] — another drive on Windows,
 * or outside the inferred home — are appended as plain leaves, else tree mode simply loses them (the
 * home-pinned root filters them out and no drill can reach them; flat view always had them).
 */
fun buildTree(dirs: List<DirectoryEntry>, base: String, includeOrphans: Boolean = false): List<TreeRow> {
    // sep from base when it carries one; a degenerate root ("C:" from the common-prefix walk, or "/")
    // has none to detect, so fall back to what the entries actually use
    val sep = if (base.contains('\\') || base.contains('/')) sepOf(base) else dirs.firstOrNull()?.path?.let(::sepOf) ?: '/'
    val prefix = if (base.endsWith(sep)) base else "$base$sep" // don't double the sep when base already ends with it ("/", "C:\")
    val relevant = dirs.filter { it.path == base || it.path.startsWith(prefix) }
    val rows = ArrayList<TreeRow>()
    relevant.firstOrNull { it.path == base }?.let { rows += TreeRow.Leaf(it) } // base's own sessions, if any
    val byChild = LinkedHashMap<String, MutableList<DirectoryEntry>>()
    for (e in relevant) {
        if (e.path == base) continue
        val seg = e.path.removePrefix(prefix).split(PATH_SEP).first()
        byChild.getOrPut(seg) { mutableListOf() }.add(e)
    }
    byChild.entries
        .sortedByDescending { (_, es) -> es.maxOf { it.lastModified } }
        .forEach { (seg, es) ->
            val childPath = prefix + seg
            if (es.any { it.path.startsWith("$childPath$sep") }) { // has deeper projects → drillable folder
                rows += TreeRow.Folder(seg, childPath, project = es.firstOrNull { it.path == childPath })
            } else {
                rows += TreeRow.Leaf(es.first { it.path == childPath })
            }
        }
    if (includeOrphans) {
        dirs.filterNot { it.path == base || it.path.startsWith(prefix) }
            .sortedByDescending { it.lastModified }
            .forEach { rows += TreeRow.Leaf(it) }
    }
    return rows
}

/** Breadcrumb segments for [base], home collapsed to ~. e.g. /Users/x/proj/app -> [~, proj, app]. */
fun crumbs(base: String): List<String> = tilde(base).split(PATH_SEP).filter { it.isNotEmpty() }

/**
 * Breadcrumb labels WITH their drill targets, anchored at the tree [root]. The old label-only
 * reconstruction assumed the first segment WAS the root — wrong whenever root is deeper than one
 * segment (a common-prefix root like `/opt/x` or `C:\dev`), where a middle-crumb jump then composed
 * a nonsense path and bounced the view back to root.
 */
fun crumbTargets(base: String, root: String): List<Pair<String, String>> {
    val sep = sepOf(base)
    val rs = root.split(PATH_SEP)
    // the home root itself is exactly [drive-or-empty, Users|home, <user>] — tilde() only collapses DEEPER paths
    val rootLabel = if (rs.size == 3 && (rs[1] == "Users" || rs[1] == "home")) "~" else rs.lastOrNull { it.isNotEmpty() } ?: root
    val rest = base.removePrefix(root).split(PATH_SEP).filter { it.isNotEmpty() }
    val out = ArrayList<Pair<String, String>>()
    out += rootLabel to root
    var acc = root
    for (seg in rest) {
        acc = if (acc.endsWith(sep)) "$acc$seg" else "$acc$sep$seg"
        out += seg to acc
    }
    return out
}
