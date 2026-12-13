package dev.ccpocket.app.ui.session

import dev.ccpocket.app.data.focusSection
import dev.ccpocket.app.data.managedRowKey
import dev.ccpocket.protocol.ActiveSession
import dev.ccpocket.protocol.ObservedProgress
import dev.ccpocket.protocol.ObservedStates
import dev.ccpocket.protocol.SessionSummary

/**
 * The Sessions/Chat state vocabulary — pure, Compose-free, unit-testable (Mobile UI 2.0 · A Master Core v1).
 *
 * Sessions and Chat must agree on the state of the same session in the same frame (Proofs · implementation
 * review checklist), so the priority ladder lives HERE once instead of being re-derived inside two sets of
 * composable conditionals. The renderers read a [SurfaceState] and draw its mark, tone and label; they never
 * re-decide what the session is doing.
 *
 * The ladder is deliberately wider than what today's protocol can produce — see [sessionState].
 */

/**
 * The one state a session may claim. Declaration order IS the priority order
 * (Proofs · "Approval required › Answer required › Failure › Running › New result › Complete").
 *
 * [NEW_RESULT] comes from an explicit turn end beyond the local read position or an authoritative
 * work-to-idle transition. Tentative questions affect list placement only, never [SurfaceState.action].
 */
enum class SurfaceState {
    APPROVAL, ANSWER, FAILURE, RUNNING, NEW_RESULT, COMPLETE,

    /** A read-only OBSERVED session whose native record says its turn waits for input — in the Dot app, never here:
     *  attention-toned like [ANSWER] but with NO action (docs/design/DOTS-SESSION-OBSERVABILITY.md §4.4). */
    WAITING_EXTERNAL,

    /** A read-only OBSERVED session with no proven turn state (activity only, or an unknown vocabulary value): shown
     *  as unknown — never promoted to running by `live`, never settled to complete by silence. */
    UNKNOWN,
}

/** The non-color half of a state (foundations · "Status marks"): the shape carries it in greyscale too.
 *  Fill IS the ladder among the round marks: filled [DOT] still running, [HALF_DOT] settled but unseen,
 *  hollow [RING] settled and seen. */
enum class StateMark { DIAMOND, SQUARE, DOT, HALF_DOT, RING }

/** The color ROLE. Resolved to a live `Tok` slot at the call site, so both palettes stay reactive. */
enum class StateTone { ATTENTION, DANGER, RUNNING, NEUTRAL }

/** The intent behind a row's action. Only an intervention state offers one — everything else is read-only. */
enum class StateAction { REVIEW, ANSWER }

val SurfaceState.mark: StateMark
    get() = when (this) {
        SurfaceState.APPROVAL, SurfaceState.ANSWER -> StateMark.DIAMOND
        SurfaceState.FAILURE -> StateMark.SQUARE
        SurfaceState.RUNNING -> StateMark.DOT
        // #239: a result you have not opened yet is half-filled, not a second hollow ring. Sharing
        // Complete's ring left the two settled states separable by colour alone, which is exactly the
        // signalling the vocabulary forbids — the written label was carrying it unaided in greyscale.
        SurfaceState.NEW_RESULT -> StateMark.HALF_DOT
        SurfaceState.COMPLETE -> StateMark.RING
        SurfaceState.WAITING_EXTERNAL -> StateMark.DIAMOND
        SurfaceState.UNKNOWN -> StateMark.RING
    }

val SurfaceState.tone: StateTone
    get() = when (this) {
        SurfaceState.APPROVAL, SurfaceState.ANSWER, SurfaceState.NEW_RESULT -> StateTone.ATTENTION
        SurfaceState.FAILURE -> StateTone.DANGER
        SurfaceState.RUNNING -> StateTone.RUNNING
        SurfaceState.COMPLETE -> StateTone.NEUTRAL
        SurfaceState.WAITING_EXTERNAL -> StateTone.ATTENTION
        SurfaceState.UNKNOWN -> StateTone.NEUTRAL
    }

/** Only a real pending intervention gets an action — the tap hands the decision to its own owner surface
 *  (Secure Approval / QuestionCard), so a row never becomes a second place a request can be answered. */
val SurfaceState.action: StateAction?
    get() = when (this) {
        SurfaceState.APPROVAL -> StateAction.REVIEW
        SurfaceState.ANSWER -> StateAction.ANSWER
        else -> null
    }

/** Which half of the list owns this state. Anything that still needs the user's attention stays in Active;
 *  that includes a newly completed result until the session is successfully opened. */
val SurfaceState.pinsToActive: Boolean get() = this != SurfaceState.COMPLETE && this != SurfaceState.UNKNOWN

/**
 * One pending intervention, already resolved to real facts by the caller: a `fleetAttention()` row's real
 * `sessionId`/`workdir` plus its real ask's `isQuestion`.
 *
 * A plain value rather than the fleet row itself, so this mapper stays free of the fleet/Compose layer and
 * a test can state the exact truth it wants to exercise.
 */
data class SessionAttention(val sessionId: String?, val workdir: String?, val isQuestion: Boolean)

/** A session plus the single state it is allowed to claim. */
data class SessionRowUi(
    val session: SessionSummary,
    val state: SurfaceState,
    val active: ActiveSession? = null,
    val possibleQuestion: Boolean = false,
    val tag: String? = null,
) {
    val section get() = focusSection(
        action != null || state == SurfaceState.FAILURE || state == SurfaceState.WAITING_EXTERNAL,
        possibleQuestion, state == SurfaceState.RUNNING, state == SurfaceState.NEW_RESULT,
    )
    val mark: StateMark get() = if (possibleQuestion) StateMark.DIAMOND else state.mark
    val tone: StateTone get() = if (possibleQuestion) StateTone.ATTENTION else state.tone
    val action: StateAction? get() = state.action
}

/** The Active/Recent partition. Order inside each half is the daemon's own (never re-sorted by state). */
data class SessionSplit(val active: List<SessionRowUi>, val recent: List<SessionRowUi>)

/**
 * The intervention waiting on [summary], if any.
 *
 * Requires BOTH identifiers to be present and to match: a row that names no session, or names one in another
 * project, is not evidence that THIS session is blocked. Under-reporting is harmless (opening the session
 * still surfaces its own modal); a false "Approval required" on the wrong row is not.
 *
 * A session with both kinds pending resolves to the approval — the security gate outranks the question.
 */
fun attentionFor(summary: SessionSummary, attention: List<SessionAttention>): SessionAttention? =
    attentionFor(summary.sessionId, summary.cwd, attention)

internal fun attentionFor(sessionId: String, cwd: String, attention: List<SessionAttention>): SessionAttention? {
    val mine = attention.filter {
        !it.sessionId.isNullOrBlank() && it.sessionId == sessionId &&
            !it.workdir.isNullOrBlank() && it.workdir == cwd
    }
    return mine.firstOrNull { !it.isQuestion } ?: mine.firstOrNull()
}

/**
 * Select the ONE state [summary] may claim.
 *
 * [failed] remains a degradation seam because `SessionSummary` carries no authoritative failure field.
 * The repository supplies [newResult]. Neither modified times nor wording determine completion.
 */
fun sessionState(
    summary: SessionSummary,
    attention: SessionAttention?,
    failed: Boolean? = null,
    newResult: Boolean? = null,
    /** null = no directory truth available, so fall back to SessionSummary's compatibility flags. */
    currentlyWorking: Boolean? = null,
): SurfaceState = when {
    attention != null && !attention.isQuestion -> SurfaceState.APPROVAL
    attention != null -> SurfaceState.ANSWER
    failed == true -> SurfaceState.FAILURE
    // a read-only OBSERVED member answers from its native record alone: the daemon's process truth and the
    // `live || busy` compatibility flags describe writers, and this session's writer is not ours to judge
    observedState(summary) != null -> observedState(summary)!!
    currentlyWorking == true -> SurfaceState.RUNNING
    newResult == true -> SurfaceState.NEW_RESULT
    currentlyWorking == false -> SurfaceState.COMPLETE
    summary.busy || (summary.live && summary.progress?.completed != true) -> SurfaceState.RUNNING
    else -> SurfaceState.COMPLETE
}

/**
 * The one state a read-only observed member may claim from its [ObservedProgress], or null when the row is not an
 * observed member (or carries no snapshot). An unknown vocabulary value reads as [SurfaceState.UNKNOWN]; a stale
 * snapshot keeps its state (the meta line says "last recorded"); nothing here ever yields an actionable state.
 */
fun observedState(summary: SessionSummary): SurfaceState? {
    val observation = summary.observation ?: return null
    if (!observation.readOnly) return null
    val progress = observation.progress ?: return SurfaceState.UNKNOWN
    return when (ObservedStates.normalize(progress.state)) {
        ObservedStates.RUNNING -> SurfaceState.RUNNING
        ObservedStates.WAITING_INPUT -> SurfaceState.WAITING_EXTERNAL
        ObservedStates.IDLE, ObservedStates.CANCELLED -> SurfaceState.COMPLETE
        ObservedStates.FAILED -> SurfaceState.FAILURE
        else -> SurfaceState.UNKNOWN
    }
}

/** Classify a whole list, preserving the daemon's order. */
fun sessionRows(
    sessions: List<SessionSummary>,
    attention: List<SessionAttention>,
    newResults: Set<String> = emptySet(),
    currentlyWorking: Set<String>? = null,
    live: Map<String, ActiveSession> = emptyMap(),
    possible: (ActiveSession) -> Boolean = { false },
): List<SessionRowUi> {
    val tags = duplicateTags(sessions.map { it.managedRowKey() to it.title })
    return sessions.map { summary ->
        val key = summary.managedRowKey()
        val active = live[key]?.takeUnless { summary.observation?.readOnly == true }
        val state = sessionState(
            summary, attentionFor(summary, attention),
            newResult = summary.sessionId in newResults,
            currentlyWorking = active?.let { it.executing || it.busy || it.childActive }
                ?: currentlyWorking?.let { summary.sessionId in it },
        )
        val hint = active != null && (state == SurfaceState.COMPLETE || state == SurfaceState.NEW_RESULT) &&
            (active.progress?.at ?: 0) >= (summary.progress?.at ?: 0) && possible(active)
        SessionRowUi(summary, state, active, hint, tags[key])
    }
}

/** Split classified rows into the Active and Recent halves, each keeping its incoming order. */
fun splitSessions(rows: List<SessionRowUi>): SessionSplit =
    SessionSplit(
        active = rows.filter { it.state.pinsToActive || it.possibleQuestion },
        recent = rows.filterNot { it.state.pinsToActive || it.possibleQuestion },
    )
