package dev.ccpocket.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.jvm.JvmInline

/**
 * The legacy autonomy ladder shared by every backend and older cc-pocket peer. Claude Code also has
 * backend-specific modes (currently `auto`); those ride the additive string fields on OpenSession /
 * SwitchMode / SessionLive instead of growing this enum. Already-shipped peers hard-fail on unknown enum
 * values, while they safely ignore an unknown trailing field.
 */
@Serializable
enum class PermissionMode {
    @SerialName("default") DEFAULT,
    @SerialName("acceptEdits") ACCEPT_EDITS,
    @SerialName("plan") PLAN,
    @SerialName("bypassPermissions") BYPASS_PERMISSIONS,
}

/** Claude Code 2.1.218's classifier-driven permission mode. It is a permission mode, not reasoning effort. */
const val CLAUDE_PERMISSION_MODE_AUTO = "auto"

/** Outcome of a remote permission prompt. Maps to control_response behavior allow|deny. */
@Serializable
enum class Decision {
    @SerialName("allow") ALLOW,
    @SerialName("deny") DENY,
}

/**
 * Which agent CLI backs a session. Serialized in [OpenSession]/[SessionLive]/[SessionSummary];
 * the default CLAUDE is what an older peer (App or daemon) implies when it omits the field, so adding
 * this stays wire-backward-compatible.
 */
@Serializable
enum class AgentKind {
    @SerialName("claude") CLAUDE,
    @SerialName("codex") CODEX,
    @SerialName("opencode") OPENCODE,
    @SerialName("kimi") KIMI,
    @SerialName("zcode") ZCODE,
    @SerialName("dsh") DSH,
    @SerialName("antigravity") ANTIGRAVITY,
}

/**
 * User-facing display order for backends: Claude, Codex, Antigravity, then the rest.
 * [AgentKind]'s own enum declaration stays strictly append-only so ordinals never shift across builds.
 */
val AGENT_DISPLAY_ORDER: List<AgentKind> = listOf(
    AgentKind.CLAUDE,
    AgentKind.CODEX,
    AgentKind.ANTIGRAVITY,
    AgentKind.OPENCODE,
    AgentKind.KIMI,
    AgentKind.ZCODE,
    AgentKind.DSH,
)

/** Sort key following [AGENT_DISPLAY_ORDER], with any unlisted future constant placed at the tail. */
fun AgentKind.displayOrder(): Int = AGENT_DISPLAY_ORDER.indexOf(this).let { if (it >= 0) it else Int.MAX_VALUE }

/** OPENCODE's wire name, shared by [ClientCaps.supportsAgents] declarations on both ends — the
 *  daemon must not emit this enum value to a peer that never declared it (see ClientCaps). */
const val AGENT_WIRE_OPENCODE = "opencode"

/** KIMI's wire name (issue #206), same contract as [AGENT_WIRE_OPENCODE]: KIMI was added AFTER the
 *  baseline vocabulary, so the daemon must not emit `agent:"kimi"` to a peer whose [ClientCaps.supportsAgents]
 *  never listed it (an already-shipped client hard-fails the whole Envelope on the unknown enum). */
const val AGENT_WIRE_KIMI = "kimi"

/** ZCode's wire name (issue #228). Like other post-baseline agents, this must be declared in
 * [ClientCaps.supportsAgents] before the daemon can safely emit `agent:"zcode"` to an App. */
const val AGENT_WIRE_ZCODE = "zcode"

/** DeepSeek Harness's wire name (issue #255). Same post-baseline contract as the three above: an
 * already-shipped App hard-fails the WHOLE Envelope on an unknown enum value, so the daemon may only
 * emit `agent:"dsh"` to a peer whose [ClientCaps.supportsAgents] listed it. */
const val AGENT_WIRE_DSH = "dsh"
const val AGENT_WIRE_ANTIGRAVITY = "antigravity"

/** Local App records must never be resumed through agy acp, even if their UUID also exists in the CLI. */
const val ANTIGRAVITY_APP_PREFIX = "agy-app-"

/** Agent backends this daemon build knows how to route. Unlike [ClientCaps] (app -> daemon), this
 * list is advertised in [DaemonInfo] so a newer app never sends a post-baseline enum value to an
 * older daemon that would coerce it to Claude. Keep the baseline names too: the field is an honest
 * complete capability list even though current apps only need its ZCode bit for compatibility. */
val DAEMON_SUPPORTED_AGENT_WIRES = listOf(
    "claude",
    "codex",
    AGENT_WIRE_OPENCODE,
    AGENT_WIRE_KIMI,
    AGENT_WIRE_ZCODE,
    AGENT_WIRE_DSH,
    AGENT_WIRE_ANTIGRAVITY,
)

/** Last-resort Codex presets when the daemon cannot read Codex's own model cache. The normal picker is
 * populated dynamically; these current family ids only prevent an empty picker on a fresh/offline install. */
val CODEX_MODEL_IDS = listOf("gpt-5.6-sol", "gpt-5.6-terra", "gpt-5.6-luna")

/** Claude alias set — the ONE id family that is meaningless to the other backends. The picker rows send
 *  these bare aliases and let the CLI's own catalog resolve them (Opus 5 → 5.5 happened inside the CLI;
 *  we never pin a full id on the user's behalf). A concrete id only ever reaches `--model` when the user
 *  typed it in Custom — that explicit pick is honoured verbatim, on the official endpoint and gateways alike. */
val CLAUDE_MODEL_ALIAS_IDS = setOf("fable", "opus", "sonnet", "haiku")

/** OpenCode model ids must include their provider prefix, e.g. "opencode/deepseek-v4-flash-free". */
fun isOpenCodeModelId(model: String?): Boolean = model?.trim()?.let { '/' in it && it.substringBefore('/').isNotBlank() && it.substringAfter('/').isNotBlank() } == true

/**
 * Whether SENDING [model] to [agent] can work at all. Deliberately a MINIMAL blocklist, not a
 * classifier: the daemon is the model source of truth (configs/caches carry ids like "o3" or
 * gateway "vendor/model" that no shape heuristic can place), and an over-eager guard here rejected
 * daemon-reported models and locked the picker. Only two facts are hard:
 *  - OpenCode hangs silently on anything that isn't provider/model;
 *  - Claude aliases (opus/sonnet/...) are meaningless to the non-Claude backends.
 * Everything else passes — a genuinely wrong id fails loudly on the daemon side instead.
 */
fun isModelCompatibleWithAgent(agent: AgentKind, model: String?): Boolean {
    val m = model?.trim().orEmpty()
    if (m.isEmpty()) return false
    return when (agent) {
        AgentKind.OPENCODE -> isOpenCodeModelId(m)
        AgentKind.CODEX -> m.lowercase() !in CLAUDE_MODEL_ALIAS_IDS
        // KIMI (issue #206): pass any non-empty id but reject the Claude alias family — a stale persisted
        // claude default (opus/sonnet/…) is meaningless to kimi and would launch it against a bad --model.
        // V8 can tighten this once the real `kimi provider catalog list` id shape is known.
        AgentKind.KIMI -> m.lowercase() !in CLAUDE_MODEL_ALIAS_IDS
        // ZCode's app-server takes a strict {providerId, modelId} reference. The daemon exposes that
        // as "provider/model", so a bare/stale id must fall back to ZCode's configured main model.
        AgentKind.ZCODE -> m.indexOf('/').let { it > 0 && it < m.lastIndex }
        // DSH: the daemon advertises "provider/model" ids, but a bare name saved by an older app must still
        // reach it — the daemon migrates it only when exactly one provider offers that name, and refuses to
        // send otherwise. So only the Claude alias family is blocked here, like KIMI.
        AgentKind.DSH, AgentKind.ANTIGRAVITY -> m.lowercase() !in CLAUDE_MODEL_ALIAS_IDS
        AgentKind.CLAUDE -> true // gateway users run arbitrary ids, slashed OpenRouter-style included
    }
}

/** [model] when it can be SENT to [agent], else null — for seeding outbound opens; never for
 *  filtering what the daemon REPORTS back (daemon truth renders as-is). */
fun compatibleModelForAgent(agent: AgentKind, model: String?): String? =
    model?.trim()?.takeIf { isModelCompatibleWithAgent(agent, it) }

/** One assistant content piece (closed set for M0: text | thinking). tool_use is a [ToolEvent]. */
@Serializable
sealed interface StreamPiece {
    @Serializable
    @SerialName("text")
    data class Text(val text: String) : StreamPiece

    @Serializable
    @SerialName("thinking")
    data class Thinking(val text: String) : StreamPiece
}

/** Lifecycle phase of a surfaced tool invocation. */
@Serializable
enum class ToolPhase {
    @SerialName("start") START,
    @SerialName("result") RESULT,
}

/**
 * From `result.usage`. Field names are ours (camelCase); the daemon's StreamParser maps the
 * snake_case Anthropic keys. Cache fields are present on many real results, optional here.
 */
@Serializable
data class TokenUsage(
    val inputTokens: Long,
    val outputTokens: Long,
    val cacheCreationInputTokens: Long? = null,
    val cacheReadInputTokens: Long? = null,
) {
    /**
     * Tokens occupying the model's context window after this turn: the prompt the model saw (fresh
     * input + the cached prefix) PLUS the reply it just wrote — that reply is in the conversation
     * and is prompt-side from the next turn on, so omitting it under-reports right after a long
     * response. The single definition of "context occupancy" — the daemon seeds it on resume, the
     * phone shows it live, both read it from here. Computed (no backing field) so it never crosses
     * the wire.
     */
    val contextTokens: Long get() = inputTokens + outputTokens + (cacheReadInputTokens ?: 0) + (cacheCreationInputTokens ?: 0)
}

/**
 * Built by the daemon's TranscriptScanner from `~/.claude/projects/<key>/<sid>.jsonl`.
 * `title` prefers the user's `custom-title` rename, else the `ai-title` record, else a truncated
 * [firstPrompt]; `messageCount` counts real user turns only (excludes tool-result turns).
 */
@Serializable
data class SessionSummary(
    val sessionId: String,
    val title: String,
    val firstPrompt: String,
    val messageCount: Int,
    val cwd: String,
    val lastModified: Long,
    val gitBranch: String? = null,
    val version: String? = null,
    val live: Boolean = false, // transcript written very recently — a session running right now
    val busy: Boolean = false, // has running background work (bg bash / subagent / monitor) — keep it "active" even when idle
    val agent: AgentKind? = null, // which backend owns this transcript (null = older daemon → phone assumes Claude)
    val model: String? = null, // the LAST assistant turn's model id (null = older daemon / no turn yet) — list rows show its alias
    // The [SessionGroup] id this session is filed under (issue #119), or null = ungrouped. Daemon-side truth,
    // stamped by the daemon per row; a trailing optional — an old daemon omits it (every row reads ungrouped),
    // an old app ignores it (renders today's flat list).
    val group: String? = null,
    // Lineage of a session this daemon branched on the user's explicit request (issue #282): the
    // sessionId this one was FORKED from, i.e. the original is still a peer in the list and both are
    // meant to be visible. The CLI writes NO blood line of its own into a forked transcript (probed on
    // 2.1.228: the parent id appears nowhere in the copy), so this is the daemon's own journal talking
    // — see the daemon's RewindLineage store. Exactly one of [forkedFrom]/[rewindOf] is ever set, and
    // only on the CHILD row. Trailing optional both ways: an old daemon omits it (rows read as ordinary
    // unrelated sessions), an old app ignores it and renders today's flat list.
    val forkedFrom: String? = null,
    // The other half of [forkedFrom]: the sessionId this one REWOUND — the original was replaced rather
    // than branched from, so the list must not grow. Clients derive the fold from the list itself: an
    // entry that some other entry names in its [rewindOf] is the superseded original and belongs in the
    // collapsed "rewound" group, which keeps the visible count unchanged across a rewind. Deliberately
    // NOT a "collapsed" flag on the original — a flag would need a second write to a row the daemon may
    // not be scanning, while the child's own pointer is written once and reads the same to every client.
    val rewindOf: String? = null,
    /**
     * Read-only observation of this session (docs/design/DOTS-SESSION-OBSERVABILITY.md): its Pairlet-own binding
     * and the latest turn progress the daemon could prove from the native record. Null = not an observed member,
     * an older daemon, or a connection that did not declare [ClientCaps.supportsSessionObservationV1]. Trailing
     * optional both ways; never an authorization input on the client.
     */
    val observation: SessionObservation? = null,
    val progress: SessionProgress? = null,
)

/** Short visible assistant text. Only an explicit turn end supplies a completion, never file activity.
 * [possibleQuestion] is a display hint, never an approval or a request to send input. */
@Serializable
data class SessionProgress(
    val text: String,
    val at: Long,
    val completed: Boolean = false,
    val possibleQuestion: Boolean = false,
    /** Last actual user message, independent of tool/stream timestamps. Missing on legacy peers. */
    val userAt: Long? = null,
)

/**
 * One optional session GROUP within a project (issue #119): `project → group → session`, scheme A (a session
 * is in 0 or 1 group). Lives on the daemon (see the daemon's SessionGroups store) so grouping is consistent
 * across every paired client. [id] is a daemon-minted stable key; [order] is the insertion order the client
 * lists groups by. Rides the session-list frame as a trailing optional (an old app never sees it).
 */
@Serializable
data class SessionGroup(val id: String, val name: String, val order: Int)

/**
 * One file a session created/edited, as recorded in its transcript (see ListSessionFiles).
 * [op] is the LAST operation seen: "write" | "edit" | "delete" | "notebook"; [edits] counts how
 * many tool calls touched the path. Ordered newest-touched first by the daemon.
 * [adds]/[dels] total the +/− lines across the session's ops on this path (Claude structuredPatch /
 * Codex patch envelopes); null when the transcript carries no line-level data for it — the client
 * shows the counts only when present, so frames from an older daemon still decode as "no stats".
 */
@Serializable
data class ChangedFile(
    val path: String,
    val op: String = "edit",
    val edits: Int = 1,
    val adds: Int? = null,
    val dels: Int? = null,
)

/** Extensions both peers treat as images: the daemon serves them as base64 [FileContent] (no text
 *  diff exists), and the clients disable the Diff tab / skip the [ReadFileDiff] request for them.
 *  One set so the two sides can't drift. */
val IMAGE_FILE_EXTENSIONS: Set<String> = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")

fun isImageFile(path: String): Boolean = path.substringAfterLast('.', "").lowercase() in IMAGE_FILE_EXTENSIONS

/** One filesystem entry returned by the daemon's DirectoryService. */
@Serializable
data class DirectoryEntry(
    val path: String,
    val name: String,
    val isDir: Boolean,
    /** true if resumable agent history exists for this dir. */
    val hasSessions: Boolean = false,
    /** true if in the recents list. */
    val recent: Boolean = false,
    /** newest transcript mtime under this dir — used to sort projects newest-first. */
    val lastModified: Long = 0,
    /** a claude process is alive in this dir (open session — may be idle, waiting for input). */
    val open: Boolean = false,
    /** actively executing right now: a process here that wrote output very recently. */
    val executing: Boolean = false,
    /** the live session here has running background work — keep it "active" even when the turn is idle. */
    val busy: Boolean = false,
    /** for open/executing dirs: the live session to jump straight into (tap resumes it directly). */
    val activeSessionId: String? = null,
    val activeSessionTitle: String? = null,
    /** git branch of the active session, shown inline on the live row. */
    val gitBranch: String? = null,
    /** ALL live sessions here, executing-first (a dir can host several). The single activeSessionId/Title/
     *  gitBranch above stay populated with the first one so an older app keeps working. */
    val activeSessions: List<ActiveSession> = emptyList(),
    // ---- RETIRED (2026-10, folder sharing #115 removed) — 已下线，仅为兼容保留: a new daemon never sets the three
    //      fields below; they stay so the shape decodes unchanged both ways. ----
    // ---- folder-share (issue #115): set ONLY on a GUEST's project rows (the daemon stamps them when it
    //      returns the shared root to a scoped guest). All trailing optionals — an old daemon omits them
    //      (a guest never sees a shared row), an old app ignores them (renders a plain local row). ----
    /** owner label for a guest's shared folder — the "shared by panda" caption; null = an ordinary local dir. */
    val sharedBy: String? = null,
    /** when this share expires (epoch ms) — drives the "6d left" caption on the guest's shared row. */
    val shareExpiresAt: Long? = null,
    /** the access tier the owner granted this share (Review / Collaborate / Autonomous) — the guest's badge. */
    val shareTier: AccessTier? = null,
    /** Backends with resumable history in this directory (issue #188). A trailing additive field: an old
     *  daemon omits it and the new app treats empty as "unknown" (keeps the row); an old app ignores it.
     *  Live sessions remain separately authoritative in [activeSessions]. */
    val sessionAgents: List<AgentKind> = emptyList(),
    /** issue #281: this directory is a LINKED git worktree, and this is the path of the repository's main
     *  worktree it belongs to (null = an ordinary directory, or a main worktree itself). Purely a display
     *  fact — the row gets a "⎇ part of <repo>" caption so nobody opens a linked checkout believing it is
     *  a separate project. It changes NO grouping: different checkouts are different cwds and therefore
     *  different `~/.claude/projects` directories, and TranscriptScanner's attribution stays untouched.
     *  A trailing optional: an old daemon omits it (rows render exactly as before), an old app ignores it. */
    val worktreeOf: String? = null,
)

/** One filesystem child under a session's cwd, for the composer's `@`-file completion ([PathEntries],
 *  issue #75). Name + a directory flag only — the client composes the relative path itself using the
 *  daemon host's separator, so this carries no path and no contents. */
@Serializable
data class PathEntry(val name: String, val isDir: Boolean)

/** One live session in a project dir — [DirectoryEntry.activeSessions]. The daemon knows its own
 *  conversations' turn state exactly; [executing] for a terminal-launched claude falls back to the
 *  wrote-recently heuristic and therefore must not be used to infer a completion edge. */
@Serializable
data class ActiveSession(
    val sessionId: String,
    val title: String? = null,
    /** mid-turn right now (authoritative for daemon-driven sessions). */
    val executing: Boolean = false,
    /** has running background work — stays "active" even when the turn is idle. */
    val busy: Boolean = false,
    val gitBranch: String? = null,
    /** which backend owns it — a tap must resume with the right CLI. */
    val agent: AgentKind = AgentKind.CLAUDE,
    /** the external bridge credential that opened it (issue #91), e.g. "feishu-bot" — clients show
     *  "via feishu-bot" on the live row. Null = interactive/local session or an older daemon. */
    val origin: String? = null,
    /** True only when [executing] came from a daemon-owned conversation's real turn lifecycle. False for
     *  terminal transcript-mtime heuristics and old daemons; clients may under-report completions in that
     *  case, but must never invent one when a recency window expires (#239). */
    val executingAuthoritative: Boolean = false,
    val progress: SessionProgress? = null,
    /** Recent activity in an async child is not a daemon-owned background job. */
    val childActive: Boolean = false,
    val processCount: Int = 1,
)

/**
 * One bucket in the usage trend (issue #26): a short [label] (e.g. "Mon", or "14:00" for an hourly
 * bucket) and its total tokens. [date] is the bucket's ISO yyyy-MM-dd — a newer daemon fills it so the
 * 30d heatmap can place the day on a weekday grid; null from an older daemon, the client falls back to
 * parsing [label]. A trailing optional field, so old↔new frames still round-trip.
 */
@Serializable
data class UsageDay(val label: String, val tokens: Long, val date: String? = null)

/** One model's slice of usage: the [model] id, its [tokens], and which [agent] it belongs to (for the color). */
@Serializable
data class UsageModel(val model: String, val tokens: Long, val agent: AgentKind = AgentKind.CLAUDE)

/** What kind of background work a [BackgroundJob] is. */
@Serializable
enum class JobKind {
    @SerialName("bash") BASH_BACKGROUND, // a Bash tool call with run_in_background=true
    @SerialName("subagent") SUBAGENT,    // a Task tool call (sub-agent)
    @SerialName("monitor") MONITOR,      // a Monitor tool call (polls until a condition)
}

/** Lifecycle of a [BackgroundJob]. RUNNING jobs keep their session "active" (see [DirectoryEntry.busy]). */
@Serializable
enum class JobStatus {
    @SerialName("running") RUNNING,
    @SerialName("done") DONE,
    @SerialName("failed") FAILED,
    @SerialName("killed") KILLED,
}

/**
 * One background job tracked by the daemon for a conversation: a backgrounded shell, a sub-agent,
 * or a monitor. [id] is the originating tool_use id; [label] is a human summary (command / desc).
 */
@Serializable
data class BackgroundJob(
    val id: String,
    val kind: JobKind,
    val label: String,
    val status: JobStatus,
    val startedAt: Long,
    val lastUpdate: Long,
)

/** Why an [AuthBlocker] conversation refuses a credential swap. Decoded tolerantly: a value only a
 *  NEWER daemon knows degrades to [UNKNOWN] instead of failing the whole AuthState decode (which the
 *  runCatching at every decode site would silently drop — a login button that just goes dead). */
@Serializable(with = AuthBlockReasonSerializer::class)
enum class AuthBlockReason(internal val wire: String) {
    /** A user turn is streaming right now. */
    EXECUTING("executing"),

    /** Idle between turns, but background work (bg shells / sub-agents / monitors) is still running —
     *  the agent process holding the old credential must stay alive for it. */
    BACKGROUND_JOBS("background_jobs"),

    /** Decode fallback for a newer peer's value — render a generic "still working" row. Never encoded. */
    UNKNOWN("unknown"),
}

private object AuthBlockReasonSerializer : KSerializer<AuthBlockReason> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("AuthBlockReason", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: AuthBlockReason) = encoder.encodeString(value.wire)
    override fun deserialize(decoder: Decoder): AuthBlockReason {
        val s = decoder.decodeString()
        return AuthBlockReason.entries.firstOrNull { it.wire == s } ?: AuthBlockReason.UNKNOWN
    }
}

/** Why a pending ask was retired ([AskWithdrawn.reason], issue #100). Decoded tolerantly like
 *  [AuthBlockReason]: a value only a newer daemon knows degrades to [UNKNOWN] (the phone then just
 *  dismisses the card, the pre-#100 behavior) instead of the runCatching at every decode site dropping
 *  the whole frame and stranding the card. */
@Serializable(with = AskWithdrawnReasonSerializer::class)
enum class AskWithdrawnReason(internal val wire: String) {
    /** The agent moved on / interrupted (claude's control_cancel_request) or the session closed — dismiss
     *  the card with no drama. The DEFAULT, so a pre-#100 daemon's frame (no reason key) reads as this and
     *  every phone keeps today's "just vanish" behavior. */
    WITHDRAWN("withdrawn"),

    /** The approval window elapsed before the user answered — the phone flips the card to its terminal
     *  "timed out / auto-denied" state instead of silently vanishing, so a returning user sees what happened
     *  rather than a card that looks like it went through. */
    TIMED_OUT("timed_out"),

    /** Decode fallback for a newer peer's value — treat like [WITHDRAWN] (dismiss). Never encoded. */
    UNKNOWN("unknown"),
}

private object AskWithdrawnReasonSerializer : KSerializer<AskWithdrawnReason> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("AskWithdrawnReason", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: AskWithdrawnReason) = encoder.encodeString(value.wire)
    override fun deserialize(decoder: Decoder): AskWithdrawnReason {
        val s = decoder.decodeString()
        return AskWithdrawnReason.entries.firstOrNull { it.wire == s } ?: AskWithdrawnReason.UNKNOWN
    }
}

/** One conversation blocking an account switch/logout (AuthState.blockers) — enough for the client
 *  to name it, explain why, and offer to stop it (CloseSession force / AuthLogin force). */
@Serializable
data class AuthBlocker(
    val convoId: String,
    val sessionId: String? = null,      // null pre-first-turn (no transcript yet)
    val cwd: String,
    val reason: AuthBlockReason,
    val jobLabels: List<String> = emptyList(), // running background-job labels (BACKGROUND_JOBS only)
)

// ── API presets (issue #113) ──────────────────────────────────────────────

/** The env vars an API preset may set on a session launch — the single source of truth for both the
 *  daemon (injection + scrubbing) and the clients (field labels / the AUTH_TOKEN|API_KEY toggle). */
object PresetEnv {
    const val BASE_URL = "ANTHROPIC_BASE_URL"
    const val AUTH_TOKEN = "ANTHROPIC_AUTH_TOKEN"
    const val API_KEY = "ANTHROPIC_API_KEY"
    const val MODEL = "ANTHROPIC_MODEL"
    const val SMALL_FAST_MODEL = "ANTHROPIC_SMALL_FAST_MODEL"
    // scrub-only (a preset never SETS it): a proxy user's daemon service env often carries
    // ANTHROPIC_CUSTOM_HEADERS="Authorization: Bearer <real cred>". Left in place, an active preset
    // would ship that credential to its OWN third-party base URL — a cross-endpoint secret leak.
    const val CUSTOM_HEADERS = "ANTHROPIC_CUSTOM_HEADERS"

    /** Valid [PresetSummary.tokenVar] / token-var choices (a preset's token is one or the other). */
    val TOKEN_VARS: List<String> = listOf(AUTH_TOKEN, API_KEY)

    /** Every var an active-preset launch SCRUBS before applying its own — superset of what a preset
     *  sets, so no stale ambient auth (a leftover key, or [CUSTOM_HEADERS] bound to a different
     *  endpoint) survives into the preset's child process. Single source of truth for the scrub. */
    val SCRUBBED: List<String> = listOf(BASE_URL, AUTH_TOKEN, API_KEY, MODEL, SMALL_FAST_MODEL, CUSTOM_HEADERS)
}

/** A write-only secret riding client → daemon (a preset's API token). Serializes as a plain JSON
 *  string; [toString] redacts so an accidentally logged frame can't spill it. Never sent daemon → client. */
@Serializable
@JvmInline
value class Secret(val value: String) {
    override fun toString(): String = "«redacted»"
}

/**
 * One saved API endpoint preset as the CLIENT sees it — the daemon-side plaintext token is reduced to
 * [tokenMask] before it ever reaches a frame (secrets red line: tokens are write-only, stored on the
 * computer, never sent back). [tokenVar] is one of [PresetEnv.TOKEN_VARS]; kept a plain string (like
 * [AuthState.apiKeySource]) so a future var name degrades to display text instead of failing the decode.
 */
@Serializable
data class PresetSummary(
    val id: String,
    val name: String,
    val baseUrl: String,
    val tokenVar: String = PresetEnv.AUTH_TOKEN,
    /** Short prefix + last 4, middle elided (e.g. `sk-…••••3f9a`) — derived on the daemon, never reversible. */
    val tokenMask: String = "",
    val model: String? = null,          // ANTHROPIC_MODEL override (optional model routing)
    val smallFastModel: String? = null, // ANTHROPIC_SMALL_FAST_MODEL override
)

/** One option of an [AskQuestion]: a short label (what gets sent back as the answer) + a one-line description. */
@Serializable
data class AskOption(val label: String, val description: String? = null)

/**
 * One question of an AskUserQuestion call (Claude asking the user, tool schema: 1–4 questions,
 * 2–4 options each). [header] is a short chip label (≤12 chars). The phone renders a question card
 * and answers with [PermissionVerdict.answers] keyed by the exact [question] text.
 */
@Serializable
data class AskQuestion(
    val question: String,
    val header: String? = null,
    val multiSelect: Boolean = false,
    val options: List<AskOption> = emptyList(),
)

// ── Workflow orchestration (issue #106) ─────────────────────────────────────────────────────────
// A Workflow tool call fans out to DOZENS of agents grouped into phases — an orchestration-level
// run, not one more sub-agent. The daemon tracks it from the CLI's `system/task_progress` events
// (whose `workflow_progress` array snapshots every agent) and, for finished historical runs, from
// the on-disk manifest `<sessionDir>/workflows/<runId>.json` (written once, at completion —
// probed on CLI 2.1.206).

/**
 * Lifecycle of ONE agent inside a Workflow run. Mapped daemon-side from the CLI's wire states
 * (`start`/`progress`/`done`/`error`): a `start` with no startedAt is QUEUED, a started/progressing
 * agent is RUNNING. Decoded tolerantly — a value only a newer daemon knows degrades to [UNKNOWN]
 * instead of failing the whole [WorkflowUpdate] decode (which the runCatching at every decode site
 * would silently drop — a card that just stops updating).
 */
@Serializable(with = WorkflowAgentStateSerializer::class)
enum class WorkflowAgentState(internal val wire: String) {
    QUEUED("queued"),
    RUNNING("running"),
    DONE("done"),
    FAILED("failed"),

    /** Decode fallback for a newer peer's value — render as a muted/indeterminate row. Never encoded. */
    UNKNOWN("unknown"),
}

private object WorkflowAgentStateSerializer : KSerializer<WorkflowAgentState> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("WorkflowAgentState", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: WorkflowAgentState) = encoder.encodeString(value.wire)
    override fun deserialize(decoder: Decoder): WorkflowAgentState {
        val s = decoder.decodeString()
        return WorkflowAgentState.entries.firstOrNull { it.wire == s } ?: WorkflowAgentState.UNKNOWN
    }
}

/** Terminal/live status of a whole Workflow run (the CLI task's own states + UNKNOWN fallback). */
@Serializable(with = WorkflowRunStatusSerializer::class)
enum class WorkflowRunStatus(internal val wire: String) {
    RUNNING("running"),
    COMPLETED("completed"),
    FAILED("failed"),

    /** Aborted mid-run (user kill / process death). */
    KILLED("killed"),

    /** Decode fallback for a newer peer's value. Never encoded. */
    UNKNOWN("unknown"),
}

private object WorkflowRunStatusSerializer : KSerializer<WorkflowRunStatus> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("WorkflowRunStatus", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: WorkflowRunStatus) = encoder.encodeString(value.wire)
    override fun deserialize(decoder: Decoder): WorkflowRunStatus {
        val s = decoder.decodeString()
        return WorkflowRunStatus.entries.firstOrNull { it.wire == s } ?: WorkflowRunStatus.UNKNOWN
    }
}

/** One declared phase of a Workflow run (the script's `meta.phases`, seeded by the CLI at launch;
 *  `phase()` calls can add more mid-run). Phase STATUS is derived client-side from its agents. */
@Serializable
data class WorkflowPhaseInfo(val index: Int, val title: String)

/**
 * One agent of a Workflow run — a snapshot row, sized for the progress tree (previews are CLI-capped;
 * the FULL prompt/result are fetched on demand via GetWorkflowAgentDetail when a row is opened).
 */
@Serializable
data class WorkflowAgentSnap(
    val index: Int,                    // 1-based agent() call index — stable identity within the run
    val label: String,
    val state: WorkflowAgentState,
    val phaseIndex: Int? = null,       // groups the row under a phase; null = unphased (client groups as "Phase 0")
    val queuedAt: Long? = null,
    val startedAt: Long? = null,
    val durationMs: Long? = null,
    val error: String? = null,         // FAILED: first line renders as the row's danger caption
    val resultPreview: String? = null, // one-line return preview (journal row)
    val promptPreview: String? = null, // collapsed Prompt block seed (detail sheet fetches the full text)
    val lastToolName: String? = null,  // RUNNING: current activity, e.g. the tool it's inside
    val agentId: String? = null,       // key for on-demand detail reads (journal/agent-<id>.jsonl)
    val model: String? = null,
    val cached: Boolean = false,       // resume replayed this result from the journal cache — no new run
)

/**
 * One Workflow run — the orchestration container the phone/desktop render as a chat card +
 * progress tree. Pushed whole on every state transition ([WorkflowUpdate]); agent identity is
 * (runId, index) so clients reconcile in place.
 */
@Serializable
data class WorkflowRun(
    val runId: String,                 // "wf_…" — also the on-disk directory name
    val name: String,                  // meta.name, e.g. "release-pipeline"
    val status: WorkflowRunStatus,
    val toolUseId: String? = null,     // originating Workflow tool_use — correlates the chat card (live)
    val phases: List<WorkflowPhaseInfo> = emptyList(),
    val agents: List<WorkflowAgentSnap> = emptyList(),
    val startedAt: Long = 0,
    val durationMs: Long? = null,      // terminal only
    val finalResult: String? = null,   // terminal: the script's return value (daemon-capped preview)
    val error: String? = null,         // FAILED: the script/run error
)

// ===========================================================================
//  folder-share (issue #115): owner grants a scoped, expiring folder credential to a guest
//  RETIRED (2026-10) — 已下线，仅为兼容保留: [ShareInvite] and [ShareInfo] are kept only so older peers
//  decode. [AccessTier] is NOT retired: bridges ([CreateBridge.tier]) and the daemon's tier clamp use it.
// ===========================================================================

/**
 * Still live (bridges grant it — [CreateBridge.tier]); the folder-share wording below is historical.
 *
 * The autonomy tier an owner grants a folder share — the OWNER-facing name for the daemon-enforced
 * permission-mode CEILING a guest session runs under (never [PermissionMode.BYPASS_PERMISSIONS]; a
 * scoped guest can't put the daemon into "approve nothing"). Ordered least→most autonomous.
 *
 * Decoded TOLERANTLY (like [AuthBlockReason]): a tier only a NEWER peer knows degrades to the SAFEST
 * ([REVIEW]) instead of failing the whole frame — a scoped credential must never fall OPEN on a
 * version skew, and the runCatching at every decode site would otherwise silently drop the frame.
 */
@Serializable(with = AccessTierSerializer::class)
enum class AccessTier(internal val wire: String) {
    /** Most cautious: every tool action on the guest's session prompts the guest (mode DEFAULT). */
    REVIEW("review"),

    /** Recommended middle: edits inside the shared folder auto-apply; shell / network / dangerous
     *  actions still prompt the guest (mode ACCEPT_EDITS). */
    COLLABORATE("collaborate"),

    /** Least cautious (owner sees a warning): same ACCEPT_EDITS ceiling — shell is STILL never silent,
     *  because a scoped credential can never reach bypassPermissions. Kept distinct for the owner's
     *  labelling; the mode clamp is identical to [COLLABORATE] in v1. */
    AUTONOMOUS("autonomous"),

    /** Decode fallback for a newer peer's tier — clamped to the safest behaviour. Never encoded. */
    UNKNOWN("unknown");

    companion object {
        /** The permission-mode ceiling this tier clamps a guest session to. Never BYPASS_PERMISSIONS. */
        fun ceiling(tier: AccessTier): PermissionMode = when (tier) {
            REVIEW, UNKNOWN -> PermissionMode.DEFAULT
            COLLABORATE, AUTONOMOUS -> PermissionMode.ACCEPT_EDITS
        }
    }
}

private object AccessTierSerializer : KSerializer<AccessTier> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("AccessTier", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: AccessTier) = encoder.encodeString(value.wire)
    override fun deserialize(decoder: Decoder): AccessTier {
        val s = decoder.decodeString()
        return AccessTier.entries.firstOrNull { it.wire == s } ?: AccessTier.UNKNOWN
    }
}

/**
 * RETIRED (2026-10, folder sharing #115 removed) — 已下线，仅为兼容保留: a new daemon never mints one.
 *
 * A self-contained folder-share invite (issue #115). The owner's daemon mints it and returns it to the
 * owner's app inside a [dev.ccpocket.protocol.ShareCreated]; the app renders it as a QR / copyable blob
 * the owner hands to the guest OUT OF BAND (like today's pairing QR — the relay never sees it, so the
 * shared path never leaks server-side). The guest app decodes it, shows the accept-preview, then redeems
 * [ticket] through the ordinary `/v1/pair/redeem`.
 *
 * Carries only what the guest needs to redeem + preview — [folderName] is the BASENAME for display, never
 * the absolute path (which stays on the owner's machine); the daemon enforces the real root.
 */
@Serializable
data class ShareInvite(
    val relay: String,
    val accountId: String,
    val daemonPub: String,     // owner daemon's X25519 static pub (base64url) — the guest's E2E handshake identity
    val ticket: String,        // single-use pairing ticket; also the first-handshake PSK the daemon binds the scope to
    val folderName: String,    // basename of the shared folder, for the guest's preview + shared row
    val tier: AccessTier,
    val expiresAt: Long,       // share expiry, epoch ms — the guest sees "6d left" and is cut at this instant
    val ttlSec: Int,           // how long the REDEEM ticket itself is valid (short; distinct from the share expiry)
    val ownerLabel: String? = null, // owner's computer name for "shared by <label>"; null = fall back to accountId
)

/**
 * RETIRED (2026-10, folder sharing #115 removed) — 已下线，仅为兼容保留: a new daemon lists none.
 *
 * One folder the owner has shared, for the owner's management page ([dev.ccpocket.protocol.ShareListing]).
 * The owner sees WHO is using it and can revoke; approvals still go to the GUEST (this is an activity view,
 * not an approval inbox). [online]/[activeSessions] give the "active now" pulse; [lastActiveAt] the "idle" state.
 */
@Serializable
data class ShareInfo(
    val deviceId: String,       // the guest credential id — the revoke handle
    val path: String,           // the shared folder (owner sees the real path — it is theirs)
    val tier: AccessTier,
    val createdAt: Long,
    val expiresAt: Long,
    val guestLabel: String? = null,   // a nickname the owner set for this guest; null = "someone"
    val lastActiveAt: Long? = null,    // newest activity under this share; null = never used yet
    val online: Boolean = false,       // a guest session is live right now (the "active now" pulse dot)
    val activeSessions: Int = 0,        // how many live guest sessions under this share
    val revoked: Boolean = false,       // history rows (issue #115 "Share Endings" — Revoked/Expired)
    val expired: Boolean = false,
)

/**
 * The single-use blob an adapter redeems to become a bridge ([dev.ccpocket.protocol.BridgeCreated]) —
 * the wire twin of what `pair --headless` prints. Same shape the adapter already reads from disk, so the
 * owner's app can hand it over by writing this verbatim.
 *
 * [ticket] is a SECRET with a short [ttlSec]: it is E2E-sealed in transit and must land at 0600.
 */
@Serializable
data class BridgeCredential(
    val name: String,
    val accountId: String,
    val daemonPub: String,     // owner daemon's static pub (base64url) — the adapter's E2E handshake identity
    val ticket: String,        // single-use, short-lived; spent on the adapter's first connect
    val relay: String,
    val workdirs: List<String>,
    val ttlSec: Int,
)

/**
 * One bridge on the owner's management page ([dev.ccpocket.protocol.BridgeListing]).
 *
 * A bridge exists in two stages: MINTED (a ticket was issued, nobody redeemed it yet — [deviceId] null,
 * [pendingTicket] true) and LIVE (redeemed; [deviceId] is the revoke handle). A minted-but-unredeemed row
 * disappears on its own when the ticket lapses, which is why the page must not present it as a failure.
 */
@Serializable
data class BridgeInfo(
    val name: String,
    val workdirs: List<String> = emptyList(),
    val deviceId: String? = null,       // null = minted, not yet redeemed
    val pendingTicket: Boolean = false, // a ticket is outstanding and still unexpired
    val online: Boolean = false,        // the adapter's link is up right now
    val activeSessions: Int = 0,
    val maxSessions: Int = 0,
    val createdAt: Long = 0,
    val lastActiveAt: Long? = null,     // newest activity via this bridge; null = never used
    val runner: BridgeRunnerState? = null, // null = no managed process (the owner runs the adapter themselves)
    /** The granted permission-mode ceiling — what this bridge can do WITHOUT asking the owner.
     *  REVIEW = nothing dangerous is silent. Shown on the row because it is the security-relevant fact. */
    val tier: AccessTier = AccessTier.REVIEW,
    /** BRIDGE only (issue #91): the owner-configured Bash commands that auto-run without a phone prompt.
     *  Echoed back so the edit form can pre-fill it. Empty for a bridge whose owner whitelisted none, and
     *  from an OLD daemon that predates the field (safe: the edit form shows an empty list). */
    val allowedCommands: List<String> = emptyList(),
)

/**
 * How to run a bridge's adapter, when the daemon manages it ([dev.ccpocket.protocol.CreateBridge.runner]).
 *
 * [scriptPath] EMPTY (the default posture for kind "feishu") = the daemon's BUILT-IN adapter: an
 * in-process client, no python, no checkout, nothing for the owner to install. Non-empty = a custom
 * external adapter script the daemon runs and supervises — the escape hatch for other IMs, forks, or
 * adapters living outside this machine's daemon distribution. A daemon that predates the built-in engine
 * treats empty as "script not found" and says so — error, not silence.
 *
 * [env] carries the adapter's IM credentials (FEISHU_APP_ID / FEISHU_APP_SECRET / FEISHU_ADMIN_OPEN_ID).
 * It is a SECRET: E2E-sealed in transit, stored 0600, and never echoed back — [BridgeRunnerState] returns
 * only [BridgeRunnerState.envKeys]. The daemon injects the bridge's own cc-pocket credential separately;
 * it is never part of this map.
 */
@Serializable
data class BridgeRunnerSpec(
    val scriptPath: String,
    val env: Map<String, String> = emptyMap(),
    val kind: String = RUNNER_KIND_FEISHU,
    /** interpreter for [scriptPath]; null = the daemon resolves python3 off its own PATH. */
    val interpreter: String? = null,
    val autostart: Boolean = true,
)

/**
 * The state of a daemon-managed adapter process ([dev.ccpocket.protocol.ConfigureBridgeRunner]).
 *
 * The configured env never comes back out — there is no map here to put it in, only [envKeys], so the
 * page can show WHICH vars are set without revealing them. [lastError] + [logTail] are how a
 * misconfigured adapter explains itself without the owner opening a terminal, which is much of the point
 * of managing the process at all.
 *
 * Note what that does NOT promise: [logTail] is the adapter's own stdout/stderr verbatim, so an adapter
 * that prints its own config, or dies with a traceback rendering os.environ, puts its secret in here. The
 * containment is that this frame is OWNER-only (both restricted credential kinds deny it), so it reaches
 * exactly the person who supplied the secret — not that the bytes are known-clean.
 */
@Serializable
data class BridgeRunnerState(
    val kind: String,
    val scriptPath: String,
    val interpreter: String? = null,
    val autostart: Boolean = true,
    val running: Boolean = false,
    val pid: Int? = null,
    val startedAt: Long? = null,
    val exitCode: Int? = null,        // last exit, when it stopped on its own
    val lastError: String? = null,
    val envKeys: List<String> = emptyList(),  // names only — never values
    val logTail: List<String> = emptyList(),
    // OWNER BYPASS (issue #91): the CONFIGURED owner's OWN messages run without approval. A display flag so
    // the edit form can pre-fill its toggle — NOT a secret. Absent on an older daemon → false (feature off).
    val ownerBypass: Boolean = false,
    // NON-OWNER NO-APPROVAL (issue #198): the owner's MASTER enable for skipping the per-request approval card
    // on requests from OTHER chat members. On its own it changes nothing — the owner still has to mark each
    // chat with /trust — so this flag means "allowed to be trusted", not "trusted". Same display-flag role as
    // [ownerBypass]: absent on an older daemon → false (feature off).
    val noApproval: Boolean = false,
)
