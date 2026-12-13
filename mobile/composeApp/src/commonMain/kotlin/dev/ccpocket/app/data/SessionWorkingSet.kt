package dev.ccpocket.app.data

import dev.ccpocket.protocol.ActiveSession
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.SessionProgress
import dev.ccpocket.protocol.DirectoryEntry

/**
 * The cross-project session WORKING SET (issue #165): the handful of sessions a user is actually moving
 * between right now, assembled purely client-side from data the phone already has — the daemon's project
 * list (which sessions are alive) plus a local most-recently-opened memory. Completion visibility additionally
 * consumes the daemon's additive `executingAuthoritative` bit so a terminal mtime window cannot fake a result.
 *
 * Everything here is pure so the switcher's whole behavior — MRU order, the cap, running/recent dedupe,
 * the finished-while-away signal — is unit-testable without a link, a repo, or a composition. The
 * repository holds the state and calls into these; the UI reads [SessionWorkingSet].
 */

/** How many sessions the MRU remembers. Small on purpose: this is "what am I juggling", not a history. */
const val WORKING_SET_MAX = 10

/**
 * One remembered session: durable identity ([dirKey] + [sessionId]) plus the labels needed to render a row
 * without any live data, because the whole point is showing sessions whose project isn't loaded right now.
 * [at] is when it was last opened ON THIS DEVICE (epoch ms) — the MRU sort key.
 */
data class WorkingSetEntry(
    val dirKey: String,
    val sessionId: String,
    val title: String,
    val project: String,
    val at: Long,
    val agent: AgentKind? = null,
)

/** A session the daemon reports as alive right now, lifted out of the project list. */
data class RunningSession(
    val dirKey: String,
    val sessionId: String,
    val title: String,
    val project: String,
    val agent: AgentKind?,
    /** mid-turn right now (vs merely holding background work) — lets a row say "running" vs "active". */
    val executing: Boolean,
    /** Whether an executing/busy transition is safe to use as a completion edge (#239). */
    val workStateAuthoritative: Boolean,
    val progress: SessionProgress? = null,
    val possibleQuestion: Boolean = false,
    val childActive: Boolean = false,
    val processCount: Int = 1,
)

/** One switcher row. [current] marks the session on screen; [running] and [unseen] drive its badges. */
data class SessionSwitcherItem(
    val dirKey: String,
    val sessionId: String,
    val title: String,
    val project: String,
    val running: Boolean,
    val executing: Boolean,
    val current: Boolean,
    val unseen: Boolean,
    val agent: AgentKind? = null,
    /** when this device last opened it (epoch ms); 0 for a running session never opened here. */
    val lastOpenedAt: Long = 0,
    val progress: SessionProgress? = null,
    val possibleQuestion: Boolean = false,
    val childActive: Boolean = false,
    val processCount: Int = 1,
    val pending: Boolean = false,
) {
    val section get() = focusSection(pending, possibleQuestion, executing, unseen)
}

/** A question can still be outstanding after its reply was read. Surfaces choose whether to
 * show seen questions, but all expire and disarm on new activity in exactly the same way. */
internal fun ActiveSession.recentQuestion(now: Long): SessionProgress? = progress?.takeIf {
    !executing && !busy && !childActive && it.completed && it.possibleQuestion &&
        now - it.at in -60_000..86_400_000 && hasQuestionEvidence(it.text)
}

/** Display priority only. POSSIBLE never enters the approval queue. */
enum class FocusSection { PENDING, POSSIBLE, WORKING, RESULT, LATER, OPEN }

fun focusSection(pending: Boolean, possible: Boolean, working: Boolean, unseen: Boolean) = when {
    pending -> FocusSection.PENDING
    working -> FocusSection.WORKING
    possible -> FocusSection.POSSIBLE
    unseen -> FocusSection.RESULT
    else -> FocusSection.OPEN
}

/**
 * The switcher's whole read-model. [running] and [recent] are disjoint (running wins) and BOTH exclude
 * [current], so [otherCount] is exactly "how many other sessions could I jump to" — the top-bar chip's
 * number. [attention] is the chip's badge: something happened somewhere else that you haven't seen.
 */
data class SessionWorkingSet(
    val running: List<SessionSwitcherItem>,
    val recent: List<SessionSwitcherItem>,
    val current: SessionSwitcherItem?,
    val otherCount: Int,
    val attention: Boolean,
)

/** Last path segment of a project dir, separator-agnostic (a Windows daemon's paths use '\'). */
fun projectLabelOf(dirKey: String): String {
    val trimmed = dirKey.trimEnd('/', '\\')
    if (trimmed.isEmpty()) return dirKey
    val cut = maxOf(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'))
    return if (cut in 0 until trimmed.lastIndex) trimmed.substring(cut + 1) else trimmed
}

/**
 * Record an open: newest first, one entry per session, capped at [limit]. Re-opening a remembered session
 * MOVES it to the head (and refreshes its labels) instead of duplicating it — the previous session must be
 * findable at a stable place, which only holds if the list is a true MRU.
 */
fun mruTouch(list: List<WorkingSetEntry>, entry: WorkingSetEntry, limit: Int = WORKING_SET_MAX): List<WorkingSetEntry> =
    (listOf(entry) + list.filterNot { it.sessionId == entry.sessionId }).take(limit)

/**
 * The sessions the daemon says are alive, one row per session — the SAME rule the home screen's ACTIVE
 * section uses (`open || busy` at the project level, then one row per [DirectoryEntry.activeSessions]),
 * with the legacy single-session fields as the fallback for an older daemon that omits the array.
 */
fun runningSessions(
    dirs: List<DirectoryEntry>,
    possibleQuestion: (ActiveSession) -> Boolean = { false },
): List<RunningSession> =
    dirs.filter { it.open || it.busy }.flatMap { e ->
        val project = e.name.ifBlank { projectLabelOf(e.path) }
        if (e.activeSessions.isNotEmpty()) {
            e.activeSessions.map { s ->
                RunningSession(
                    dirKey = e.path, sessionId = s.sessionId,
                    title = s.title?.takeIf { it.isNotBlank() } ?: project,
                    project = project, agent = s.agent, executing = s.executing || s.busy || s.childActive,
                    // busy is always daemon-owned; executing needs the explicit source bit because a
                    // terminal Claude row may only mean "its transcript changed in the last 30 seconds".
                    workStateAuthoritative = s.busy || (s.executingAuthoritative && (!s.childActive || s.executing)),
                    progress = s.progress, possibleQuestion = possibleQuestion(s),
                    childActive = s.childActive, processCount = s.processCount,
                )
            }
        } else {
            // older daemon: only the single activeSessionId/Title pair. Its agent is unknowable here —
            // null, so a tap falls back to the resume path's own Claude default rather than inventing one.
            listOfNotNull(
                e.activeSessionId?.let { sid ->
                    RunningSession(
                        dirKey = e.path, sessionId = sid,
                        title = e.activeSessionTitle?.takeIf { it.isNotBlank() } ?: project,
                        project = project, agent = null, executing = e.executing || e.busy,
                        // Older scalar-only daemons cannot attribute either project-level flag to this
                        // session. Keep the row switchable, but fail closed for completion inference.
                        workStateAuthoritative = false,
                    )
                },
            )
        }
    }.distinctBy { it.sessionId }

/** Sessions doing real work now. Keep this separate from [runningSessions]: that broader list also contains
 * live-but-idle conversations for quick switching, while completion visibility needs an actual work edge. */
fun workingSessions(dirs: List<DirectoryEntry>): List<RunningSession> =
    runningSessions(dirs).filter { it.executing && it.workStateAuthoritative }

/**
 * Fold one project-list refresh into the finished-while-away set. A result is created only for the
 * intersection of the previously-authoritative WORKING baseline and sessions that are authoritatively
 * SETTLED now. An absent row or an executing row whose source is unknown is UNKNOWN, not finished: both
 * disarm the old baseline without inventing a result, so an old daemon's busy -> transcript-mtime sequence
 * cannot flash a false completion. The session on screen is never marked — you watched it finish.
 * Deliberately client-side and best-effort: a missed edge means one missing mark, never an invented one.
 */
fun markFinishedAway(
    prevWorking: Set<String>,
    nowAuthoritativelySettled: Set<String>,
    currentSessionId: String?,
    unseen: Set<String>,
): Set<String> {
    val finished = prevWorking.intersect(nowAuthoritativelySettled) - setOfNotNull(currentSessionId)
    return if (finished.isEmpty()) unseen else unseen + finished
}

/**
 * Assemble the switcher in MRU order, excluding current and deduplicating recent against open.
 * The sheet groups these rows by priority without changing the switch-back order.
 * Only real pending requests enter [approvals]. A tentative question can light the chip independently.
 */
fun buildWorkingSet(
    running: List<RunningSession>,
    mru: List<WorkingSetEntry>,
    currentSessionId: String?,
    currentDirKey: String? = null,
    currentTitle: String? = null,
    unseen: Set<String> = emptySet(),
    approvals: Set<String> = emptySet(),
): SessionWorkingSet {
    val runningById = running.associateBy { it.sessionId }
    val mruById = mru.associateBy { it.sessionId }

    val current = currentSessionId?.let { sid ->
        val r = runningById[sid]
        val m = mruById[sid]
        SessionSwitcherItem(
            dirKey = r?.dirKey ?: m?.dirKey ?: currentDirKey ?: "",
            sessionId = sid,
            title = currentTitle?.takeIf { it.isNotBlank() }
                ?: m?.title ?: r?.title ?: projectLabelOf(currentDirKey ?: ""),
            project = r?.project ?: m?.project ?: projectLabelOf(currentDirKey ?: ""),
            running = r != null, executing = r?.executing == true,
            current = true, unseen = false, // the session you're looking at is seen by definition
            agent = r?.agent ?: m?.agent, lastOpenedAt = m?.at ?: 0, progress = r?.progress,
        )
    }

    val runningItems = running.filterNot { it.sessionId == currentSessionId }.map { r ->
        val m = mruById[r.sessionId]
        SessionSwitcherItem(
            dirKey = r.dirKey, sessionId = r.sessionId,
            // Prefer fresh transcript titles after a rename. Retain MRU labels for scalar-only peers.
            title = if (r.progress != null && r.title != r.project) r.title else m?.title?.takeIf { it.isNotBlank() } ?: r.title,
            project = r.project, running = true, executing = r.executing,
            current = false, unseen = r.sessionId in unseen,
            agent = r.agent ?: m?.agent, lastOpenedAt = m?.at ?: 0,
            progress = r.progress, possibleQuestion = r.possibleQuestion, pending = r.sessionId in approvals,
            childActive = r.childActive, processCount = r.processCount,
        )
    }
        // Most-recently-visited first, same rule `recent` follows — so "the session I just came from" is
        // the top row whether or not it happens to be running. Sorting only `recent` left the ordering
        // conditional on something the user can't see (whether the daemon still calls it alive): step out
        // of a session that is still working and it jumped into RUNNING at a position decided by the
        // project list. Sessions this device never opened have at = 0 and settle at the bottom in the
        // daemon's own order (a stable sort keeps it) — there is no visit to rank them by.
        .sortedByDescending { it.lastOpenedAt }

    val shown = runningItems.map { it.sessionId }.toSet() + setOfNotNull(currentSessionId)
    val recentItems = mru.filterNot { it.sessionId in shown }.map { m ->
        SessionSwitcherItem(
            dirKey = m.dirKey, sessionId = m.sessionId, title = m.title, project = m.project,
            running = false, executing = false, current = false, unseen = m.sessionId in unseen,
            agent = m.agent, lastOpenedAt = m.at, pending = m.sessionId in approvals,
        )
    }

    val others = runningItems + recentItems
    return SessionWorkingSet(
        running = runningItems,
        recent = recentItems,
        current = current,
        otherCount = others.size,
        attention = others.any { it.unseen || it.possibleQuestion } || approvals.any { it != currentSessionId },
    )
}

// ── persistence (SecureStore, same dependency-free encoding the pinned/session-params stores use) ──────
// TSV per line, labels last and sanitized: titles come from prompts and may contain anything, so tabs and
// newlines are flattened to spaces on write rather than escaped — the labels are display-only.

private fun flat(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

fun encodeWorkingSet(list: List<WorkingSetEntry>): String =
    list.joinToString("\n") { e ->
        listOf(e.dirKey, e.sessionId, e.at.toString(), e.agent?.name ?: "", flat(e.project), flat(e.title)).joinToString("\t")
    }

fun decodeWorkingSet(raw: String?): List<WorkingSetEntry> {
    raw ?: return emptyList()
    return raw.lineSequence().mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        val t = line.split('\t')
        if (t.size < 6) return@mapNotNull null
        val at = t[2].toLongOrNull() ?: return@mapNotNull null
        WorkingSetEntry(
            dirKey = t[0], sessionId = t[1], at = at,
            agent = t[3].takeIf { it.isNotEmpty() }?.let { n -> AgentKind.entries.firstOrNull { it.name == n } },
            project = t[4], title = t[5],
        )
    }.filter { it.dirKey.isNotEmpty() && it.sessionId.isNotEmpty() }.take(WORKING_SET_MAX).toList()
}
