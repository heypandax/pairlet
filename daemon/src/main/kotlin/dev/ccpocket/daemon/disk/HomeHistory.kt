package dev.ccpocket.daemon.disk

import dev.ccpocket.daemon.session.SessionScan
import dev.ccpocket.protocol.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import java.util.UUID

internal data class HomeIndex(val rows: List<HomeHistoryRow>, val hidden: List<HomeThread> = emptyList())

/** One immutable ordering per owner connection. Cursors expire on refresh or reconnect.
 * Do not keep a backlog of expensive scans if the phone retries while a cold scan is in flight. */
internal class HomeHistory {
    @Volatile var projects: List<DirectoryEntry>? = null
    private val lock = Mutex()
    private var token = ""
    private var snapshot: List<HomeHistoryRow> = emptyList()

    fun page(request: ListHomeHistory, build: (List<DirectoryEntry>) -> HomeIndex): HomeHistoryPage {
        val failure = HomeHistoryPage(request.requestId.take(128), failed = true)
        if (request.requestId.length !in 1..128 || !lock.tryLock()) return failure
        try {
            val cursor = request.cursor
            var hidden = emptyList<HomeThread>()
            val start = if (cursor == null) {
                val index = build(projects ?: return failure)
                snapshot = index.rows
                hidden = index.hidden
                token = UUID.randomUUID().toString()
                0
            } else {
                if (token.isEmpty() || cursor.substringBefore(':') != token) return failure
                cursor.substringAfter(':').toIntOrNull()?.takeIf { it in 1 until snapshot.size } ?: return failure
            }
            val end = minOf(start + HOME_HISTORY_PAGE_SIZE, snapshot.size)
            return HomeHistoryPage(request.requestId, snapshot.subList(start, end).toList(),
                if (end < snapshot.size) "$token:$end" else null, hidden)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return failure
        } finally {
            lock.unlock()
        }
    }
}

private fun HomeHistoryRow.time() = maxOf(progress?.userAt ?: 0L, progress?.takeIf { it.completed }?.at ?: 0L)
// Same tie breaker as the client's managedRowKeyOf, including rows without a clock.
private fun HomeThread.sortKey() = if (agent == AgentKind.CLAUDE) sessionId else "${agent.name.lowercase()}:$sessionId"
private fun String.clipHome(limit: Int) = take(limit).trimEnd { it.isHighSurrogate() }

/** Read the same visible projects as the directory list. Never migrate, register or open a
 * project here. READY is an allowlist. Only an explicit exclusion suppresses a local shortcut,
 * since an incomplete scan is not proof that a recently used conversation disappeared. */
internal fun homeHistoryIndex(
    projects: List<DirectoryEntry>,
    known: List<HomeThread>,
    resolve: (String) -> String,
    scan: (String, AgentKind) -> SessionScan,
    archives: (String) -> Set<String>,
    store: ManagedSessionStore?,
): HomeIndex {
    val rows = mutableListOf<HomeHistoryRow>()
    val hidden = mutableListOf<HomeThread>()
    // Paths supplied by the client are for matching only. Resolve only roots the daemon listed.
    val shortcuts = known.take(HOME_HISTORY_KNOWN).groupBy { it.workdir }
    for (project in projects) {
        val wd = resolve(project.path)
        val key = ProjectPaths.canonicalKey(wd)
        val archived = archives(wd)
        val state = when (val read = store?.read(wd)) {
            is ManagedProjectRead.Loaded -> read.state
            is ManagedProjectRead.Missing, null -> null
            else -> continue // no trustworthy membership information
        }
        val members = state?.members.orEmpty().associateBy { it.key.agent to it.key.nativeSessionId }
        fun excluded(agent: AgentKind, id: String): Boolean {
            val member = members[agent to id]
            return id in archived || member?.observation?.readOnly == true ||
                (state?.migration(agent) == ManagedMigrationState.READY && member == null)
        }
        // Live rows can arrive independently of the phone's bounded shortcut check.
        // Archiving a session hides it even while its process keeps running.
        val live = project.activeSessions.map { HomeThread(project.path, it.agent, it.sessionId) }
        val local = shortcuts[project.path].orEmpty() + live
        local.filterTo(hidden) { excluded(it.agent, it.sessionId) }
        for (agent in project.sessionAgents.distinct()) {
            val items = scan(wd, agent).items.filter {
                it.sessionId.isNotBlank() && !excluded(agent, it.sessionId) &&
                    (it.cwd.isBlank() || ProjectPaths.canonicalKey(it.cwd) == key)
            }
            // A replacement only folds its predecessor when the replacement is itself visible.
            val superseded = items.mapNotNull { it.rewindOf }.toSet()
            local.filterTo(hidden) { it.agent == agent && it.sessionId in superseded }
            for (item in items) {
                val id = item.sessionId
                if (id in superseded) continue
                val progress = item.progress?.let { it.copy(text = if (it.completed) it.text.clipHome(240) else "") }
                rows += HomeHistoryRow(HomeThread(project.path, agent, id), item.title.clipHome(160), progress)
            }
        }
    }
    return HomeIndex(rows.sortedWith(compareByDescending<HomeHistoryRow> { it.time() }
        .thenBy { it.thread.sortKey() }.thenBy { it.thread.workdir })
        .distinctBy { it.thread.agent to it.thread.sessionId }, hidden.distinct())
}
