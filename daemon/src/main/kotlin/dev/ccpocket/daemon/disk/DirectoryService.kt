package dev.ccpocket.daemon.disk

import dev.ccpocket.protocol.ActiveSession
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.displayOrder
import dev.ccpocket.protocol.DirectoryEntry
import dev.ccpocket.protocol.PATH_FILTER_SMART
import dev.ccpocket.protocol.PathEntry
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isDirectory
import kotlin.io.path.isReadable
import kotlin.io.path.isWritable

/** Enumerate candidate working directories + validate a chosen cwd. M0 = in-memory recents.
 *  The constructor params are test seams only (issue #184: the cross-backend merge/dedup needs
 *  controllable sources); production always uses the defaults. */
class DirectoryService(
    private val projectsRoot: () -> Path = ProjectPaths::projectsRoot,
    private val codexCwds: () -> Map<String, Long> = { dev.ccpocket.daemon.codex.CodexTranscriptScanner.cwdsByNewest() },
    private val opencodeCwds: () -> Map<String, Long> = { dev.ccpocket.daemon.opencode.OpenCodeTranscriptScanner.cwdsByNewest() },
    private val kimiCwds: () -> Map<String, Long> = { dev.ccpocket.daemon.kimi.KimiTranscriptScanner.cwdsByNewest() },
    private val zcodeCwds: () -> Map<String, Long> = { dev.ccpocket.daemon.zcode.ZCodeTranscriptScanner.cwdsByNewest() },
    private val dshCwds: () -> Map<String, Long> = { dev.ccpocket.daemon.dsh.DshTranscriptScanner.cwdsByNewest() },
    private val liveClaudeCwds: () -> Set<String> = LiveProcesses::claudeCwds,
    private val liveCodexCwds: () -> Set<String> = LiveProcesses::codexCwds,
    private val activeCodexSessions: (Set<String>) -> Map<String, dev.ccpocket.protocol.SessionSummary> =
        dev.ccpocket.daemon.codex.CodexTranscriptScanner::activeSummaries,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    // issue #290 test seam: tests create their fixture workdirs UNDER the real system temp, so they pin
    // this to emptyList() to opt out of the noise filter; production uses the machine's temp roots.
    private val tempNoiseRoots: List<String>? = null,
    private val antigravityCwds: () -> Map<String, Long> = { dev.ccpocket.daemon.antigravity.AntigravityStore().cwds() },
    private val claudeStarted: (Long) -> java.time.Instant? = ClaudeSessionProcesses::claudeStart,
) {
    private val recents = LinkedHashSet<String>()

    private companion object {
        const val ACTIVE_WINDOW_MS = 30_000L // conversation written within 30s = actively executing
    }

    private fun scanSource(backend: dev.ccpocket.observability.AgentBackendLabel,
        read: () -> Map<String, Long>): Map<String, Long> = runCatching(read).onFailure { error ->
        dev.ccpocket.observability.Diagnostics.report(dev.ccpocket.observability.ErrorPath.SESSION_LIST,
            dev.ccpocket.observability.Stage.SCAN, dev.ccpocket.observability.ErrorCode.READ_FAILED, error,
            dev.ccpocket.observability.SafeMetrics(backend = backend, totalCount = 1, failedCount = 1,
                resultQuality = dev.ccpocket.observability.ResultQuality.PARTIAL))
    }.getOrDefault(emptyMap())

    fun noteRecent(workdir: String) {
        recents.remove(workdir)
        recents.add(workdir)
        while (recents.size > 10) {
            val it = recents.iterator()
            it.next()
            it.remove()
        }
    }

    /**
     * List directories that have agent history: Claude's (from ~/.claude/projects, the authoritative
     * `cwd` read from each project's newest .jsonl rather than the lossy dir-key) merged with Codex's
     * (cwds recorded in ~/.codex/sessions rollouts) and OpenCode's (directories in its SQLite session
     * table). A dir the user only ever ran Codex in has no Claude project folder — without the merge it
     * never appears at all, so its Codex sessions are unreachable from the app.
     *
     * Cross-source identity is [ProjectPaths.canonicalKey] (realpath-based): each source records the SAME
     * dir in its own spelling (tilde, trailing/doubled separators, macOS /var↔/private/var symlinks), and
     * the weaker string compare let every variant through as its own row — issue #184's duplicate "~"
     * project, whose second row then listed nothing because the session match used the same weak key.
     *
     * [includeOpencode]=false — a client that never declared AgentKind.OPENCODE support — skips the
     * OpenCode source entirely: that client's session list strips opencode sessions anyway (emitSessions),
     * so a row ONLY opencode sustains would open onto a bare "New session" screen (#184 mechanism ②). A dir
     * that also has claude/codex history keeps its row through those sources.
     */
    fun listDirectories(
        root: String?,
        busyCwds: Set<String> = emptySet(),
        // the daemon's OWN live conversations per cwd (exact turn state, any backend) — see SessionRegistry.liveByCwd
        liveByCwd: Map<String, List<ActiveSession>> = emptyMap(),
        includeOpencode: Boolean = true,
        includeKimi: Boolean = true,
        includeZcode: Boolean = true,
        includeDsh: Boolean = true,
        includeProgress: Boolean = false,
        includeAntigravity: Boolean = false,
    ): List<DirectoryEntry> {
        // canonical-keyed so ANY spelling mismatch (tilde, symlink, separators) between OpenSession's
        // workdir and a transcript's recorded cwd still matches
        val codex = scanSource(dev.ccpocket.observability.AgentBackendLabel.CODEX, codexCwds)
        val opencode = if (includeOpencode) scanSource(dev.ccpocket.observability.AgentBackendLabel.OPENCODE, opencodeCwds) else emptyMap()
        val kimi = if (includeKimi) scanSource(dev.ccpocket.observability.AgentBackendLabel.KIMI, kimiCwds) else emptyMap()
        val zcode = if (includeZcode) scanSource(dev.ccpocket.observability.AgentBackendLabel.ZCODE, zcodeCwds) else emptyMap()
        val dsh = if (includeDsh) scanSource(dev.ccpocket.observability.AgentBackendLabel.DSH, dshCwds) else emptyMap()
        val antigravity = if (includeAntigravity) scanSource(dev.ccpocket.observability.AgentBackendLabel.UNKNOWN, antigravityCwds) else emptyMap()
        val daemonLive = liveByCwd.entries
            .groupBy({ ProjectPaths.canonicalKey(it.key) }, { it.value })
            .mapValues { (_, v) -> v.flatten() }
        // A Codex CLI launched from Terminal/Codex Desktop is outside SessionRegistry, so enrich the
        // project list from its process cwd and the newest rollout for that cwd. Process presence means
        // `open`; transcript freshness only decides `executing`. The daemon-owned row wins on a duplicate
        // session id because it has exact turn state, while this external probe is necessarily heuristic.
        val codexTranscriptKeys = codex.keys.mapTo(HashSet()) { ProjectPaths.canonicalKey(it) }
        val externalCodexCwds = runCatching { liveCodexCwds() }.getOrDefault(emptySet())
            .filterTo(linkedSetOf()) { cwd -> ProjectPaths.canonicalKey(cwd) in codexTranscriptKeys }
        // A daemon-owned Codex process is already authoritative proof that this session is live. Include
        // those workdirs even when no separate Terminal/Codex Desktop process exists; otherwise the
        // transcript probe never runs and the exact daemon row keeps its intentionally-null title.
        val daemonCodexCwds = liveByCwd.entries
            .filterTo(linkedSetOf()) { (_, sessions) -> sessions.any { it.agent == AgentKind.CODEX } }
            .mapTo(linkedSetOf()) { it.key }
        val codexTitleCwds = externalCodexCwds + daemonCodexCwds
        val externalCodexLive = runCatching { activeCodexSessions(codexTitleCwds) }.getOrDefault(emptyMap())
            .map { (cwd, session) ->
                ProjectPaths.canonicalKey(cwd) to ActiveSession(
                    sessionId = session.sessionId,
                    // A rollout with no user turn yet (terminal sitting at a fresh `codex` prompt) now
                    // answers for its cwd instead of letting a stale older rollout do it (PR #296 review),
                    // and it has no title to offer. Null, not "": ActiveSession.title is the app's "no
                    // title known" signal, and an empty string would render as an empty row label.
                    title = session.title.takeIf { it.isNotBlank() },
                    executing = session.live && (!includeProgress || session.progress?.completed != true),
                    progress = session.progress.takeIf { includeProgress },
                    gitBranch = session.gitBranch,
                    agent = AgentKind.CODEX,
                )
            }
            .groupBy({ it.first }, { it.second })
        val liveNorm = (daemonLive.keys + externalCodexLive.keys).associateWith { key ->
            val external = externalCodexLive[key].orEmpty()
            val externalById = external.associateBy { it.sessionId }
            // Keep the daemon's exact execution/busy/origin state, but fill its deliberately-null
            // presentation metadata from the transcript probe. A plain distinctBy kept the daemon row
            // whole and discarded the duplicate probe row, so tapping a live Codex project opened the
            // correct session with a null title and the phone rendered its generic "Chat" fallback.
            val authoritative = daemonLive[key].orEmpty().map { live ->
                val sibling = if (includeProgress && live.agent == AgentKind.CODEX && live.sessionId !in externalById) {
                    runCatching { dev.ccpocket.daemon.codex.CodexTranscriptScanner.activeSibling(live.sessionId, key) }.getOrNull()
                } else null
                val transcript = externalById[live.sessionId]?.takeIf { it.agent == live.agent }
                live.copy(
                    title = live.title ?: transcript?.title ?: sibling?.title?.takeIf { it.isNotBlank() },
                    gitBranch = live.gitBranch ?: transcript?.gitBranch,
                    progress = transcript?.progress ?: sibling?.progress,
                )
            }
            (authoritative + external.filterNot { probe -> authoritative.any { it.sessionId == probe.sessionId } })
                .sortedByDescending { it.executing }
        }
        // SessionRegistry keys background work by its canonical OpenSession path, while transcript/index
        // sources may retain a symlink spelling. Busy is project identity, so normalize it at the same merge
        // boundary as live sessions; otherwise ActiveSession.busy=true can coexist with a false project scalar.
        val busyNorm = busyCwds.mapTo(HashSet()) { ProjectPaths.canonicalKey(it) }
        val claude = claudeDirectories(busyNorm, liveNorm, includeProgress)
        // issue #290: programmatic one-shot sessions (a dsh plugin driving OpenCode per image, …) leave
        // dozens of throwaway cwds under the system temp dir and drown the project list. Hide temp rows
        // unless something keeps them relevant — a live/busy conversation, or the user having opened the
        // dir themselves (recent). Sessions stay on disk; only the list denoises.
        // A directory that no longer exists — a worktree removed with `git worktree remove`, a deleted
        // project — keeps its transcripts under ~/.claude/projects forever, and the row stayed on the list
        // until someone deleted that folder by hand (user feedback, 2026-10-07). Nothing can be opened there
        // (validateWorkdir refuses it), so the row goes; the records stay on disk and the row returns the
        // moment the directory does. A live/busy conversation keeps its row: that is the daemon's own state,
        // and a cwd pulled out from under a running process must stay reachable so it can be stopped.
        fun keep(e: DirectoryEntry): Boolean = e.open || e.busy || (directoryExists(e.path) && (e.recent ||
            !(tempNoiseRoots?.let { TempDirs.isUnderSystemTemp(e.path, it) } ?: TempDirs.isUnderSystemTemp(e.path))))
        // issue #188: the App's agent filter needs PROJECT-level provenance, not just the backend of any
        // currently-live session. Keep it additive on DirectoryEntry so each client can apply its own
        // persisted filter without turning that preference into daemon-global state.
        val externalAgentsByKey = HashMap<String, MutableSet<AgentKind>>()
        codex.keys.forEach { cwd ->
            externalAgentsByKey.getOrPut(ProjectPaths.canonicalKey(cwd)) { linkedSetOf() }.add(AgentKind.CODEX)
        }
        opencode.keys.forEach { cwd ->
            externalAgentsByKey.getOrPut(ProjectPaths.canonicalKey(cwd)) { linkedSetOf() }.add(AgentKind.OPENCODE)
        }
        kimi.keys.forEach { cwd ->
            externalAgentsByKey.getOrPut(ProjectPaths.canonicalKey(cwd)) { linkedSetOf() }.add(AgentKind.KIMI)
        }
        zcode.keys.forEach { cwd ->
            externalAgentsByKey.getOrPut(ProjectPaths.canonicalKey(cwd)) { linkedSetOf() }.add(AgentKind.ZCODE)
        }
        antigravity.keys.forEach { cwd ->
            externalAgentsByKey.getOrPut(ProjectPaths.canonicalKey(cwd)) { linkedSetOf() }.add(AgentKind.ANTIGRAVITY)
        }
        dsh.keys.forEach { cwd ->
            externalAgentsByKey.getOrPut(ProjectPaths.canonicalKey(cwd)) { linkedSetOf() }.add(AgentKind.DSH)
        }
        // merge every external source; keys keep each source's raw spelling here — grouped canonically below
        val allExternal = HashMap<String, Long>()
        codex.forEach { (cwd, mtime) -> allExternal.merge(cwd, mtime, ::maxOf) }
        opencode.forEach { (cwd, mtime) -> allExternal.merge(cwd, mtime, ::maxOf) }
        kimi.forEach { (cwd, mtime) -> allExternal.merge(cwd, mtime, ::maxOf) }
        zcode.forEach { (cwd, mtime) -> allExternal.merge(cwd, mtime, ::maxOf) }
        dsh.forEach { (cwd, mtime) -> allExternal.merge(cwd, mtime, ::maxOf) }
        antigravity.forEach { (cwd, mtime) -> allExternal.merge(cwd, mtime, ::maxOf) }
        // issue #281: a linked worktree row gets its "part of <repo>" caption. Read off the `.git` file,
        // no git process — see WorktreeMarks. Display only: grouping and transcript attribution are
        // untouched, because different checkouts are genuinely different cwds.
        if (allExternal.isEmpty()) return dev.ccpocket.daemon.git.WorktreeMarks.stamp(claude.filter(::keep))
        val known = claude.mapTo(HashSet()) { ProjectPaths.canonicalKey(it.path) }
        // spelling variants of one dir collapse into a group; the group's mtime is its max
        val externalByKey = allExternal.entries.groupBy({ ProjectPaths.canonicalKey(it.key) }, { it.value })
        val externalOnly = allExternal.entries
            .sortedByDescending { it.value } // the newest variant's spelling becomes the row identity
            .distinctBy { ProjectPaths.canonicalKey(it.key) }
            .filter { (cwd, _) -> ProjectPaths.canonicalKey(cwd) !in known }
            .map { (cwd, _) ->
                val key = ProjectPaths.canonicalKey(cwd)
                val live = liveNorm[key].orEmpty().sortedByDescending { it.executing }
                DirectoryEntry(
                    path = cwd,
                    name = Path.of(cwd).fileName?.toString() ?: cwd,
                    isDir = true,
                    hasSessions = true,
                    recent = cwd in recents,
                    lastModified = externalByKey[key]?.max() ?: 0L,
                    open = live.isNotEmpty(),
                    executing = live.any { it.executing },
                    busy = key in busyNorm,
                    activeSessionId = live.firstOrNull()?.sessionId,
                    activeSessionTitle = live.firstOrNull()?.title,
                    activeSessions = live,
                    sessionAgents = (externalAgentsByKey[key].orEmpty() + live.map { it.agent })
                        .distinct().sortedBy { it.displayOrder() },
                )
            }
        // a dir with both histories sorts by whichever agent wrote last
        val merged = claude.map { e ->
            val key = ProjectPaths.canonicalKey(e.path)
            val extM = externalByKey[key]?.max() ?: 0L
            e.copy(
                lastModified = maxOf(e.lastModified, extM),
                sessionAgents = (e.sessionAgents + externalAgentsByKey[key].orEmpty() + e.activeSessions.map { it.agent })
                    .distinct().sortedBy { it.displayOrder() },
            )
        }
        return dev.ccpocket.daemon.git.WorktreeMarks.stamp(
            (merged + externalOnly).filter(::keep).sortedByDescending { it.lastModified },
        )
    }

    /** Directories with Claude history, newest-first, deduped per cwd. [liveNorm] = daemon conversations
     *  keyed by [ProjectPaths.canonicalKey] (from [listDirectories]). */
    private fun claudeDirectories(busyCwds: Set<String>, liveNorm: Map<String, List<ActiveSession>>, includeProgress: Boolean): List<DirectoryEntry> {
        val projects = projectsRoot()
        if (!projects.isDirectory()) return emptyList()
        val dirs = Files.newDirectoryStream(projects).use { it.toList() }.filter { it.isDirectory() }
        val now = nowMillis()
        // open = a claude process is alive here (idle or active); executing = a session here is mid-turn;
        // busy = a daemon conversation here has running background work (keep it "active" even when idle).
        // lsof reports resolved real paths while a transcript may record a symlink spelling. Match by the
        // same canonical identity the cross-backend merge uses, or a real terminal Claude can disappear
        // from the Active section solely because it was launched through a symlink.
        val liveCwdKeys = liveClaudeCwds().mapTo(HashSet()) { ProjectPaths.canonicalKey(it) }
        val processes = if (includeProgress) ClaudeSessionProcesses.read(projects.resolveSibling("sessions"), claudeStarted)
            .groupBy { ProjectPaths.canonicalKey(it.cwd) } else emptyMap()
        return dirs.mapNotNull { dir -> scanProject(dir) }
            .map { (cwd, mtime, newest) ->
                val osOpen = ProjectPaths.canonicalKey(cwd) in liveCwdKeys
                // the daemon's own conversations here carry EXACT turn state (isExecuting) — the mtime window
                // below can't see turn boundaries, which kept "running" on for ~30s after a turn finished.
                // Claude ones get their title/branch from their own transcript; Codex rollouts live outside
                // ~/.claude/projects, so those rows fall back to the client's generic label.
                val key = ProjectPaths.canonicalKey(cwd)
                val registrations = processes[key].orEmpty().groupBy { it.id }
                val owned = liveNorm[key].orEmpty()
                val known = owned.filter { it.agent == AgentKind.CLAUDE }.mapTo(hashSetOf()) { it.sessionId }
                val exact = owned.distinctBy { it.agent to it.sessionId } + registrations.filterKeys { it !in known }.map { (id, entries) ->
                    ActiveSession(id, executing = entries.any { it.busy })
                }
                val mapped = exact.mapNotNull { s ->
                    if (s.agent != AgentKind.CLAUDE) return@mapNotNull s
                    val file = newest.resolveSibling("${s.sessionId}.jsonl")
                    val children = linkedSetOf<String>()
                    var ended = false
                    val sum = runCatching { TranscriptScanner.summarizeActive(file, children) { ended = it } }.getOrNull()
                    if (sum == null && s.sessionId !in known) return@mapNotNull null
                    val child = includeProgress && ClaudeSessionProcesses.childActive(file, children, now)
                    // A stale SDK busy flag can outlive end_turn. The daemon's own lifecycle always wins.
                    val executing = if (s.sessionId in known) s.executing else
                        s.executing && !ended && sum?.progress?.completed != true && now - (sum?.progress?.at ?: sum?.lastModified ?: 0) in 0..600_000
                    s.copy(
                        title = sum?.title ?: s.title, gitBranch = sum?.gitBranch ?: s.gitBranch,
                        executing = executing, childActive = child,
                        progress = sum?.progress.takeIf { includeProgress },
                        processCount = registrations[s.sessionId]?.size ?: 1,
                    )
                }
                // Older CLIs: use conversation activity (not bookkeeping writes) only when
                // no verified process identified the external session.
                val candidate = if (osOpen && registrations.isEmpty()) externalCandidate(newest.parent, newest, mtime) else null
                val external = if (candidate != null && candidate.first.fileName.toString().removeSuffix(".jsonl") !in known) {
                    var ended = false
                    runCatching { TranscriptScanner.summarizeActive(candidate.first) { ended = it } }.getOrNull()
                        ?.takeIf { it.sessionId !in known }
                        ?.let {
                            ActiveSession(
                                it.sessionId, it.title,
                                executing = !ended && now - it.lastModified < ACTIVE_WINDOW_MS,
                                gitBranch = it.gitBranch, progress = it.progress.takeIf { includeProgress },
                                executingAuthoritative = false,
                            )
                        }
                } else null
                val active = (mapped + listOfNotNull(external)).sortedByDescending { it.executing || it.childActive }
                val first = active.firstOrNull()
                DirectoryEntry(
                    path = cwd,
                    name = Path.of(cwd).fileName?.toString() ?: cwd,
                    isDir = true,
                    hasSessions = true,
                    recent = cwd in recents,
                    lastModified = mtime,
                    open = osOpen || active.isNotEmpty(),
                    executing = active.any { it.executing || it.childActive },
                    busy = ProjectPaths.canonicalKey(cwd) in busyCwds,
                    activeSessionId = first?.sessionId,
                    activeSessionTitle = first?.title,
                    gitBranch = first?.gitBranch,
                    activeSessions = active,
                    sessionAgents = (listOf(AgentKind.CLAUDE) + active.map { it.agent })
                        .distinct().sortedBy { it.displayOrder() },
                )
            }
            .sortedByDescending { it.lastModified }
            // keep the newest entry per cwd — canonical, since two project dirs can record variant
            // spellings of one real dir (e.g. a claude launched via a symlinked path)
            .distinctBy { ProjectPaths.canonicalKey(it.path) }
    }

    /** Search newest writes first. Once even the next file's mtime predates the best activity,
     *  older files cannot win under the normal append-only transcript clock. */
    private fun externalCandidate(projectDir: Path, newest: Path, newestMtime: Long): Pair<Path, Long> {
        val recent = runCatching {
            Files.newDirectoryStream(projectDir, "*.jsonl").use { files ->
                files.mapNotNull { file -> runCatching { file to file.getLastModifiedTime().toMillis() }.getOrNull() }
                    .sortedByDescending { it.second }
            }
        }.getOrDefault(emptyList())
        var best: Pair<Path, Long>? = null
        for ((file, mtime) in recent) {
            if (best != null && mtime < best.second) break
            val activityTime = TranscriptScanner.activity(file)?.atMillis
                ?: runCatching { TranscriptScanner.summarize(file)?.lastModified }.getOrNull()
                ?: continue
            if (best == null || activityTime > best.second) best = file to activityTime
        }
        return best ?: (newest to newestMtime)
    }

    /** The dir's home `cwd` (from its newest transcript — [ProjectPaths.homeCwd], which honours a session that
     *  claude moved into this folder), that transcript's mtime, and the transcript file. */
    private fun scanProject(projectDir: Path): Triple<String, Long, Path>? {
        val newest = Files.newDirectoryStream(projectDir, "*.jsonl").use { it.toList() }
            .maxByOrNull { it.getLastModifiedTime().toMillis() } ?: return null
        val mtime = newest.getLastModifiedTime().toMillis()
        return ProjectPaths.homeCwd(newest)?.let { Triple(it, mtime, newest) }
    }

    /** Whether [path] (any recorded spelling — tilde, symlink, variant separators) is a directory right now. */
    private fun directoryExists(path: String): Boolean =
        runCatching { Path.of(ProjectPaths.expandTilde(path)).isDirectory() }.getOrDefault(false)

    fun validateWorkdir(path: String): Path? {
        val p = runCatching { Path.of(ProjectPaths.expandTilde(path)).toRealPath() }.getOrNull() ?: return null
        return if (p.isDirectory() && p.isReadable()) p else null
    }

    /**
     * List the immediate children of [subPath] (relative to [workdir]) for the composer's `@`-file
     * completion (issue #75) and the working-directory file browser. Directories first, then
     * case-insensitive by name; names only, capped at [limit] with a truncated flag. The target is
     * `toRealPath()`-canonicalized and MUST stay inside the (also canonical) workdir — a `..` or symlink
     * escape returns null — so the feature can reference the session's own project files and nothing
     * wider. Returns null when the workdir isn't a readable dir or the resolved child dir escapes /
     * doesn't exist / isn't readable.
     *
     * [filter] == [PATH_FILTER_SMART] hides what a BROWSER should not open with — see [smartVisible].
     * Any other value, null included, lists everything: that is what `@`-completion and the folder picker
     * have always received, and neither may lose sight of dot-directories.
     */
    suspend fun listPathEntries(
        workdir: String,
        subPath: String,
        limit: Int,
        filter: String? = null,
    ): Pair<List<PathEntry>, Boolean>? {
        val root = validateWorkdir(workdir) ?: return null
        // resolve against the canonical root, then re-canonicalize: toRealPath() collapses `..` and follows
        // symlinks, and startsWith(root) rejects anything that lands outside the project subtree.
        val target = runCatching { root.resolve(subPath).normalize().toRealPath() }.getOrNull() ?: return null
        if (!target.startsWith(root)) return null
        if (!target.isDirectory() || !target.isReadable()) return null
        val children = runCatching { Files.newDirectoryStream(target).use { it.toList() } }.getOrNull() ?: return null
        val all = children.mapNotNull { p -> p.fileName?.toString()?.let { name -> PathEntry(name, p.isDirectory()) } }
        // BEFORE the cap, never after: one `node_modules` holds more names than [limit] allows, so a
        // filter applied to the truncated page would hand the browser 500 rows of exactly the noise it
        // asked to be spared and none of the project's own files.
        val visible = if (filter == PATH_FILTER_SMART) smartVisible(target, all) else all
        val sorted = visible.sortedWith(compareByDescending<PathEntry> { it.isDir }.thenBy { it.name.lowercase() })
        val cap = limit.coerceIn(1, 2_000)
        return sorted.take(cap) to (sorted.size > cap)
    }

    /**
     * The browser's view of one directory: no dot-prefixed entries, and nothing `.gitignore` excludes.
     *
     * The two rules are deliberately unequal. The dot rule is local and total — it needs no process and
     * therefore always applies, which is what makes `.git` (and every editor's state directory) invisible
     * even on a machine with no git at all. The gitignore rule is best-effort: [GitIgnoreProbe] answers
     * null for a non-repository, a missing git, or a probe that took too long, and null means "show
     * them" — a listing must never fail or stall over a nicety. Dots are dropped FIRST so the probe is
     * handed the smaller batch (and never `.git` itself, which no `.gitignore` mentions).
     */
    private suspend fun smartVisible(dir: Path, all: List<PathEntry>): List<PathEntry> {
        val visible = all.filterNot { it.name.startsWith(".") }
        val ignored = dev.ccpocket.daemon.git.GitIgnoreProbe.ignored(dir, visible.map { it.name }) ?: return visible
        return visible.filterNot { it.name in ignored }
    }

    /**
     * The machine's filesystem roots in native form ("/" on Unix; "C:\", "D:\" … on Windows) — the #176
     * root switcher's source, riding as [dev.ccpocket.protocol.PathEntries.roots] on the owner's "~"
     * home-anchor reply. Enumeration only, no readability probe: touching an unready removable drive can
     * block for seconds on Windows, and a root that turns out unreadable simply answers ok=false when the
     * picker lists it (the same error row any unreadable folder gets).
     */
    fun listFsRoots(): List<String> =
        runCatching { FileSystems.getDefault().rootDirectories.map { it.toString() } }.getOrDefault(emptyList())

    /**
     * Like [validateWorkdir], but for STARTING A NEW PROJECT (issue #7 follow-up): if [path] doesn't exist yet,
     * create it as a single new leaf directory under an already-existing, writable parent, then return its real
     * path. Only one level is created (no `mkdir -p` of a deep tree) and the parent must already be a writable
     * directory — so a typo'd path fails fast instead of materialising a stray tree. An existing readable
     * directory behaves exactly like [validateWorkdir]; returns null when the path is unusable (it exists but
     * isn't a readable dir, the parent is missing or not writable, or creation failed).
     *
     * A paired phone can already create folders through the approval-gated terminal (issue #3), so creating the
     * one named project directory here adds no new trust boundary.
     */
    fun validateOrCreateWorkdir(path: String): Path? {
        validateWorkdir(path)?.let { return it }                       // already a readable directory → done
        val raw = runCatching { Path.of(ProjectPaths.expandTilde(path)).normalize() }.getOrNull() ?: return null
        if (raw.exists()) return null                                  // exists but not a readable dir (e.g. a file)
        val leaf = raw.fileName ?: return null                         // need a leaf name to create
        val parent = raw.parent?.let { p -> runCatching { p.toRealPath() }.getOrNull() } ?: return null
        if (!parent.isDirectory() || !parent.isWritable()) return null // parent must already exist & be writable
        return runCatching { Files.createDirectory(parent.resolve(leaf)).toRealPath() }.getOrNull()
    }
}
