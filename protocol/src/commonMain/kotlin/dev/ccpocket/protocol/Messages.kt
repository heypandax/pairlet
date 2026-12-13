package dev.ccpocket.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ===========================================================================
//  phone  ->  daemon   (ToDaemon)
// ===========================================================================

/** List browsable directories: recents + children of an optional [root] (null => recents + defaults). */
@Serializable
@SerialName("pocket/dirs.list")
data class ListDirectories(
    val root: String? = null,
    /** Optional, bounded request for already-known threads that may have gone idle while away. */
    val follow: List<HomeThread> = emptyList(),
) : ToDaemon

const val HOME_THREAD_BATCH = 12

@Serializable
data class HomeThread(val workdir: String, val agent: AgentKind, val sessionId: String)

@Serializable
data class HomeUpdate(val thread: HomeThread, val progress: SessionProgress)

/** A separate, read-only stream. A page can never replace the directory list or open a project. */
@Serializable
@SerialName("pocket/home.list")
data class ListHomeHistory(
    val requestId: String,
    val cursor: String? = null,
    /** First page only. Check local shortcuts against explicit archive and managed-list exclusions. */
    val known: List<HomeThread> = emptyList(),
) : ToDaemon

const val HOME_HISTORY_KNOWN = 128
const val HOME_HISTORY_PAGE_SIZE = 30

@Serializable
data class HomeHistoryRow(val thread: HomeThread, val title: String, val progress: SessionProgress? = null)

@Serializable
@SerialName("pocket/home.page")
data class HomeHistoryPage(
    val requestId: String,
    val rows: List<HomeHistoryRow> = emptyList(),
    val nextCursor: String? = null,
    val hidden: List<HomeThread> = emptyList(),
    val failed: Boolean = false,
) : ToPhone

/** Pull the daemon-authoritative, account-wide pending approval queue.
 *
 * This is intentionally a separate additive frame instead of a field on [Directories]: approvals can
 * change while the user stays on the project/session list, and an older daemon can safely drop the
 * unknown request. Push remains a wake-up hint; this snapshot is the source of truth. Owner clients only
 * (restricted bridge/guest ingress deny it before [dev.ccpocket.daemon.server.RequestRouter]). */
@Serializable
@SerialName("pocket/approvals.list")
data object ListPendingApprovals : ToDaemon

/** List resumable sessions for a working directory (reads .jsonl headers; no claude launch). */
@Serializable
@SerialName("pocket/sessions.list")
data class ListSessions(val workdir: String) : ToDaemon

// ── session groups (issue #119): optional one-level `project → group → session` organization. Group
//    metadata lives on the daemon (consistent across clients); each mutation is answered by re-pushing the
//    workdir's [Sessions] list (with the updated [Sessions.groups] + per-row [SessionSummary.group]) so the
//    change reflects immediately. A daemon that predates these drops the unknown frame (the group op just
//    no-ops there — the client keeps its flat list). ──

/** phone -> daemon: create a new group named [name] under [workdir]. Reply: the re-pushed [Sessions]. */
@Serializable
@SerialName("pocket/group.create")
data class GroupCreate(val workdir: String, val name: String) : ToDaemon

/** phone -> daemon: rename group [groupId] under [workdir] to [name]. Reply: the re-pushed [Sessions]. */
@Serializable
@SerialName("pocket/group.rename")
data class GroupRename(val workdir: String, val groupId: String, val name: String) : ToDaemon

/** phone -> daemon: delete group [groupId] under [workdir]; its sessions fall back to ungrouped (the sessions
 *  are NOT deleted). Reply: the re-pushed [Sessions]. */
@Serializable
@SerialName("pocket/group.delete")
data class GroupDelete(val workdir: String, val groupId: String) : ToDaemon

/** phone -> daemon: file [sessionId] under [groupId] ([groupId] null = move it out of any group). Reply: the
 *  re-pushed [Sessions]. */
@Serializable
@SerialName("pocket/group.assign")
data class GroupAssign(val workdir: String, val sessionId: String, val groupId: String? = null) : ToDaemon

// ── session archive (issue #202): file a session away from the regular lists without deleting it. Daemon-
//    side truth like the groups above, so archiving on one client hides the row on every other. The daemon
//    FILTERS archived rows out of [Sessions] itself, which is why an old app gets the "tidied list" half of
//    the feature for free — it just has no entry point to browse or restore them. ──

/** phone -> daemon: archive (or, with [archived] false, restore) [sessionId] under [workdir]. Never touches
 *  the transcript — the session is only hidden from the regular listings. Reply: the re-pushed [Sessions] for
 *  [workdir] (the #119 refresh contract) — EXCEPT when [fromArchiveView], where the reply is the re-pushed
 *  [ArchivedSessions] instead: acting from the cross-project archive must not silently repoint the client's
 *  currently-listed directory to whatever project that row happened to belong to. Owner only; a guest's
 *  mutation is a silent no-op that still answers with its (re-filtered) list. */
@Serializable
@SerialName("pocket/session.archive")
data class SetSessionArchived(
    val workdir: String,
    val sessionId: String,
    val archived: Boolean,
    val fromArchiveView: Boolean = false,
) : ToDaemon

/** phone -> daemon: list EVERY archived session across all projects — the one cross-project entry point
 *  (issue #202). Bounded by construction: the daemon re-lists only the projects that actually hold an
 *  archived session, not every project on the machine. Owner only. Reply: one [ArchivedSessions]. */
@Serializable
@SerialName("pocket/sessions.archived.list")
data object ListArchivedSessions : ToDaemon

/**
 * phone -> daemon: rename session [sessionId] under [workdir] to [title] (issue #158). The daemon lands it
 * as Claude's OWN `custom-title` transcript record — appended by the live CLI itself (a `rename_session`
 * control_request) when the daemon is driving that session, or appended to the idle `.jsonl` directly in
 * the CLI's exact record shape — so the CLI and every client adopt it through the existing
 * custom-title → ai-title → firstPrompt fallback (#14). Claude sessions only (a Codex id has no transcript
 * under the project dir and fails cleanly). Reply: the re-pushed [Sessions] on success (the same refresh
 * contract as the group mutations), a [PocketError] (code `rename_failed`) on failure — including a session
 * live in ANOTHER client (terminal), which is refused rather than raced. A brand-new message type: an old
 * daemon can't decode it and drops the frame (clients hide the entry unless [Sessions.renameSupported]).
 */
@Serializable
@SerialName("pocket/session.rename")
data class RenameSession(val workdir: String, val sessionId: String, val title: String) : ToDaemon

/**
 * Fetch aggregated token usage over the last [days] local days (reads transcripts; no launch). Issue #26.
 *
 * [agent] narrows the whole aggregation to ONE backend (issue #258); null (the default) keeps the
 * all-backends total, i.e. exactly the pre-#258 behavior. Trailing optional with a default, so an old App
 * omits it and an old daemon drops the unknown key and answers with everything — the App's "All" chip.
 * A daemon predating this field silently ignores a narrowed request; there is no reverse capability for
 * it, so the App only offers the filter to a daemon new enough to advertise its agent vocabulary.
 */
@Serializable
@SerialName("pocket/usage.fetch")
data class FetchUsage(val days: Int = 7, val agent: AgentKind? = null) : ToDaemon

/** Open a session: resume (resumeId != null) or start new (resumeId == null). */
@Serializable
@SerialName("pocket/session.open")
data class OpenSession(
    val workdir: String,
    val resumeId: String? = null,
    val model: String? = null,
    val mode: PermissionMode = PermissionMode.DEFAULT,
    val effort: String? = null, // reasoning effort to relaunch under; restores the session's last setting on reopen
    val takeOver: Boolean = false, // true = resume/control even a session live in a terminal (vs observe)
    val agent: AgentKind = AgentKind.CLAUDE, // which backend to drive; default keeps older Apps (no field) on Claude
    /**
     * Incremental reattach (issue #147): the transcript cursor ([ConvoHistory.lastSeq]) this client is
     * already caught up to for [resumeId]'s transcript — the daemon then replays only the DELTA past it
     * (a [ConvoHistory] with `delta = true`) instead of the full tail window, turning a reconnect's
     * ~550KB replay into a few KB. Null (the default) = "replay in full": a first open, a client that
     * dropped its transcript, or an OLD client that predates the field. 0 = also "replay in full" BUT
     * declares the client understands `delta = true` frames — an observe view then tails with deltas
     * instead of re-sending the whole window on every write. The daemon safely falls back to
     * a FULL replay whenever the cursor can't be honored (seq older than / past the on-disk transcript,
     * a /clear'd or forked session, a late patch that mutated already-delivered rows). Mixed versions:
     * an OLD daemon ignores the unknown key (ignoreUnknownKeys) and replays in full — exactly today's
     * behavior; an OLD client never sends it. The reconnect outbox dedupe (keep only the NEWEST
     * OpenSession per (workdir, resumeId)) stays correct: the newest open carries the freshest cursor.
     */
    val lastEventSeq: Long? = null,
    /**
     * Backend-native permission-mode id when it cannot be represented by the legacy [mode] enum.
     * Currently `"auto"` for Claude Code; [mode] stays DEFAULT as the safe fallback for an older daemon.
     */
    val permissionMode: String? = null,
    /** Backend-native service tier. Codex `"priority"` = Fast, `"default"` = standard speed, null follows the CLI. */
    val serviceTier: String? = null,
    /**
     * Extended-thinking toggle (Claude): null (the default) = don't touch it — the CLI's own default
     * (incl. the user's global `alwaysThinkingEnabled`) decides; true → `--thinking enabled`;
     * false → `--thinking disabled`. Orthogonal to [effort] on purpose (issue #345: a gateway whose
     * models reject thinking content fails a high-effort session with "Content block is not a thinking
     * block", while effort=max + thinking off works — the same two controls the VS Code extension
     * exposes). Trailing optional so old daemons drop it (back to CLI default) and old Apps never send it.
     */
    val thinking: Boolean? = null,
    /**
     * Backend-native AGENT preset id for a NEW session (issue #333; DeepSeek Harness `agentPreset.select`
     * — standard / minimal / a user-authored preset). A different axis from [mode]/[permissionMode]
     * (sandbox+approval) and from [model]: it is the persona/toolset the backend boots the session with,
     * selectable only before the first output. Null (the default) = the backend's own default; ignored on
     * a resume ([resumeId] != null) because the session already has one. Trailing optional: an old
     * daemon drops the key (backend default, exactly today), an old App never sends it.
     */
    val agentPreset: String? = null,
    val diagnostic: DiagnosticContext? = null,
    /**
     * Read-only open regardless of writer detection (docs/design/DOTS-SESSION-OBSERVABILITY.md §4.3): the daemon
     * tails [resumeId]'s existing native record and never resumes, forks or launches it — even when it holds no
     * live writer, even when this daemon itself drives the session (an independent observe subscription is minted).
     * Requires [resumeId]; without a readable record the open fails with [ObservationErrors.OBSERVE_UNAVAILABLE]
     * instead of creating a session. Send it only to a daemon advertising [DaemonInfo.supportsSessionObservationV1]:
     * an older daemon drops the unknown key and would open normally. Trailing optional; an old App never sends it.
     */
    val observeOnly: Boolean = false,
) : ToDaemon

/** Restart the live conversation's claude process under a new cwd. */
@Serializable
@SerialName("pocket/session.switchDir")
data class SwitchDirectory(val convoId: String, val workdir: String) : ToDaemon

/** Send a user turn into a live conversation. [promptId] is a client-minted id the daemon echoes back
 *  as a [PromptAck] once the turn is handed to the agent — the delivery receipt (issue #66). It also
 *  dedupes retries: a resend with the same id is acked again but not double-delivered. Null from older
 *  clients → no ack (an old daemon ignores the unknown field the same way). */
@Serializable
@SerialName("pocket/prompt")
data class SendPrompt(
    val convoId: String,
    val text: String,
    val images: List<ImageData> = emptyList(),
    val promptId: String? = null,
    val diagnostic: DiagnosticContext? = null,
) : ToDaemon

/**
 * A base64 image: a prompt attachment on the way up (downscaled on the phone to fit the relay frame cap), and
 * the pictures a history row or a tool result carries on the way down.
 *
 * [ref] (lean history, 2026-10): non-null ONLY on a daemon → client image, and only for a connection that
 * declared [ClientCaps.supportsImagePreviews]. It means [base64] is a reduced PREVIEW sized for the chat
 * tile, and names the full version the daemon serves on demand ([FetchImage] → [ImageContent]). The value is
 * [ImageRefs.of] the full image's bytes, so a client holding the same picture locally (the prompt it just
 * sent) can recognise it without downloading anything. Null — every uplink image, every image an old daemon
 * sends, and any image already small enough to ship whole — means [base64] IS the picture. Trailing optional
 * both ways: an old daemon never sets it, an old client never declares the capability and so never sees one.
 */
@Serializable
data class ImageData(val mediaType: String, val base64: String, val ref: String? = null)

/** Resolve a pending permission prompt. askId == the Anthropic request_id (1:1). */
@Serializable
@SerialName("pocket/verdict")
data class PermissionVerdict(
    val convoId: String,
    val askId: String,
    val decision: Decision,
    val updatedInput: String? = null,
    val message: String? = null,
    val remember: Boolean = false, // ALLOW + remember => add an allow-rule so future matches auto-allow this session
    // AskUserQuestion only (the ask carried questions): the user's picks, keyed by the EXACT question text;
    // value = the chosen option label, comma-joined labels for multiSelect, or free "Other…" text.
    val answers: Map<String, String>? = null,
    // AskUserQuestion only: a freeform reply INSTEAD of answering the structured questions
    // (claude renders it as "The user responded: …").
    val response: String? = null,
    // ── approval design M2 (trailing optionals: an old daemon ignores all three — safe, strictly narrower) ──
    // ALLOW only: the grant scope the user chose — "once" (null = legacy allow-once), "task" (auto-allow
    // matching actions until the task ends), "session". Sent only when the ask offered it via
    // [PermissionAsk.grantOptions]; an old daemon ignoring it degrades to allow-once. New clients express
    // the legacy "always allow" as grantScope="session"; `remember` stays for old daemons only.
    val grantScope: String? = null,
    // DENY only: "换种安全方式" — the user wants the agent to retry under constraints rather than hearing a
    // bare refusal. The daemon phrases the structured deny message from [constraints]; an old daemon
    // ignoring both delivers the plain deny [message], which is a safe degrade.
    val retrySafer: Boolean = false,
    val constraints: List<String>? = null,
    val diagnostic: DiagnosticContext? = null,
) : ToDaemon

/** Switch the live conversation's permission mode (relaunches claude with --resume + the new mode).
 *  [permissionMode] carries a backend-native mode such as Claude `"auto"`; [mode] remains the legacy
 *  fallback/security rank so older peers keep a safe, decodable value. */
@Serializable
@SerialName("pocket/mode.switch")
data class SwitchMode(
    val convoId: String,
    val mode: PermissionMode,
    val permissionMode: String? = null,
) : ToDaemon

/** Switch a backend-native service tier for subsequent turns. Null lets the CLI decide, including on resume. */
@Serializable
@SerialName("pocket/serviceTier.switch")
data class SwitchServiceTier(
    val convoId: String,
    val serviceTier: String? = null,
) : ToDaemon

/** Drop a session allow-rule (rule == null clears them all) so it prompts again next time.
 * [requestId] is additive: a new daemon answers with [ApprovalGrantMutationResult], allowing a new app
 * to update its local rule list only after the daemon confirms the security state changed. */
@Serializable
@SerialName("pocket/rule.clear")
data class ClearAllowRule(
    val convoId: String,
    val rule: String? = null,
    val requestId: String? = null,
) : ToDaemon

/** Interrupt the current turn. */
@Serializable
@SerialName("pocket/turn.cancel")
data class CancelTurn(val convoId: String) : ToDaemon

/** Stop one background job (a backgrounded shell / sub-agent / monitor) from the phone's task panel
 *  (issue #80). [jobId] is the job's originating tool_use id — the [BackgroundJob.id] the daemon put on
 *  the wire. The daemon interrupts the agent's in-flight work for this conversation and marks that job
 *  killed. A brand-new message type: an old daemon can't decode it and drops the frame (the same
 *  runCatching-at-decode path every other newer message relies on), so the stop just no-ops there. */
@Serializable
@SerialName("pocket/job.stop")
data class StopBackgroundJob(val convoId: String, val jobId: String) : ToDaemon

/** Tear down a live conversation (clean kill of the process group). Without [force] a busy
 *  conversation (turn in flight / background jobs / unanswered ask) survives — the sender only
 *  detaches its own view (issue #55). [force] = the user explicitly chose to stop it (e.g. an
 *  account-switch blocker row): kill it busy or not. An old daemon ignores the flag — detach-only. */
@Serializable
@SerialName("pocket/session.close")
data class CloseSession(val convoId: String, val force: Boolean = false) : ToDaemon

/** One chunk of a voice capture. Chunks of a recording share [captureId]; daemon reassembles by [idx]. */
@Serializable
@SerialName("pocket/audio.chunk")
data class AudioChunk(
    val convoId: String,
    val captureId: String,   // phone-generated, one per recording (fresh per retry)
    val idx: Int,            // 0-based
    val last: Boolean,       // true on the final chunk -> transcription starts once 0..idx are all present
    val mediaType: String,   // "audio/mp4" (AAC m4a) | "audio/wav" (desktop PCM)
    val base64: String,
) : ToDaemon

/** Abandon a capture (user cancelled mid-upload); the daemon drops buffered chunks + any running job. */
@Serializable
@SerialName("pocket/audio.cancel")
data class AudioCancel(val convoId: String, val captureId: String) : ToDaemon

/**
 * One chunk of a regular file upload (issue #90). Unlike an inline [ImageData] (base64 folded into the
 * model message, never written to disk) a picked file — PDF/CSV/code/Office/… — is chunk-streamed to the
 * paired computer and LANDED in the session's workspace so the agent can Read it BY PATH. Chunks of one
 * file share [captureId]; the daemon reassembles by [idx] and writes the bytes to
 * `<cwd>/.ccpocket/inbox/<captureId>/<name>`.
 *
 * Shape mirrors [AudioChunk] and adds two fields: [name] rides on EVERY chunk so reassembly stays
 * stateless, and [totalBytes] (set on idx 0, 0 = unknown) lets the daemon reject an over-cap upload
 * before it buffers a single byte. A daemon that predates this frame can't decode the unknown "t" and
 * drops it (the runCatching-at-decode path every newer message relies on) — so a new phone MUST arm an
 * upload timeout and surface an "update the computer's cc-pocket" state rather than hang forever.
 */
@Serializable
@SerialName("pocket/file.chunk")
data class FileChunk(
    val convoId: String,
    val captureId: String,   // phone-generated, one per file (fresh per retry)
    val idx: Int,            // 0-based
    val last: Boolean,       // true on the final chunk -> landing happens once 0..idx are all present
    val name: String,        // the picked file's display name; the daemon sanitizes it to a safe basename
    val mediaType: String,   // best-effort MIME ("application/pdf" | "text/csv" | "application/octet-stream" | …)
    val base64: String,
    val totalBytes: Long = 0, // full file size, carried on idx 0 (0 = unknown) -> early over-cap rejection
) : ToDaemon

/** Abandon a file upload (user cancelled / retrying); the daemon drops buffered chunks + the partial
 *  file on disk. Mirrors [AudioCancel]. A daemon that predates this drops the frame — the stale partial
 *  is reaped by the inbox's own expiry sweep instead. */
@Serializable
@SerialName("pocket/file.cancel")
data class FileUploadCancel(val convoId: String, val captureId: String) : ToDaemon

/**
 * phone -> daemon: run a one-off shell command in [workdir] (the active session's cwd) to check the
 * environment from afar (e.g. `git status`, `node -v`). The daemon gates it through the same approval
 * UI as the Bash tool — auto-run only in bypass mode or for a remembered rule; dangerous commands always
 * prompt. The reply is a single [ShellResult] (not streamed). A daemon that predates this drops it.
 */
@Serializable
@SerialName("pocket/shell.run")
data class RunShellCommand(
    val convoId: String,
    val command: String,
    val workdir: String,
    val timeoutMs: Long = 30_000,
) : ToDaemon

/**
 * phone -> daemon: list the files this session created/edited, extracted from the session's own
 * transcript (Claude tool_use inputs / Codex patch envelopes) — so it works for historical sessions
 * too, not just the live one. Keyed on the persistent (workdir, sessionId) identity like
 * [ListSessions]. The reply is one [SessionFiles]. A daemon that predates this drops it.
 */
@Serializable
@SerialName("pocket/files.list")
data class ListSessionFiles(
    val workdir: String,
    val sessionId: String,
    val agent: AgentKind = AgentKind.CLAUDE,
) : ToDaemon

/**
 * phone -> daemon: read one file of the session's project. The daemon serves (issue #133):
 *   - any path sitting canonically INSIDE [workdir] (`..`/symlink escapes are refused — the same
 *     containment red line as [ExportFile]), so the files the composer's `@`-completion can name
 *     are also viewable; and
 *   - paths OUTSIDE the tree only when the session's own transcript shows this session changed
 *     them (the pre-#133 changed-set gate, kept for absolute-path edits) — never an arbitrary read.
 * The (workdir, sessionId) pair must still name a real transcript, anchoring the read to a session
 * the client can already see. Reply is one [FileContent] — unless [allowChunks] (issue #134):
 * a NEW client sets it true to declare it can reassemble a [FileContentChunk] stream, letting
 * binaries over the single-frame cap through (up to [MAX_CHUNKED_READ_BYTES]). A trailing
 * optional: an OLD daemon ignores the unknown key (single-frame behavior, oversized files still
 * refuse), an OLD client omits it (a new daemon never chunks at it — its one-frame world stands).
 */
@Serializable
@SerialName("pocket/file.read")
data class ReadFile(
    val workdir: String,
    val sessionId: String,
    val path: String,
    val agent: AgentKind = AgentKind.CLAUDE,
    val allowChunks: Boolean = false,
    val diagnostic: DiagnosticContext? = null,
) : ToDaemon

/**
 * phone -> daemon: export ONE file the session did NOT change out to the phone (issue #67 v2 / #79 — the
 * Bash/script-generated documents and read-only files [ReadFile]'s changed-set gate leaves unreachable).
 * This deliberately widens past [ReadFile], so it is gated to keep the "no arbitrary-path read" red line:
 *   - if [path] IS in the session's changed set, it is served straight away (already reachable via [ReadFile]);
 *   - otherwise the daemon requires the file to sit canonically INSIDE [workdir] (a `..`/symlink escape is
 *     refused with a readable reason, never served) AND raises an owner [PermissionAsk] ("Export {path} to
 *     phone?") — the SAME approval firewall the Bash quick-terminal uses. The owner can "Allow once" or
 *     remember the workspace; an unanswered ask times out to deny. The reply is one [FileContent] (served,
 *     or ok=false carrying why it was refused/denied). [convoId] scopes the approval + routes the ask to the
 *     live conversation, exactly like [RunShellCommand]. A daemon that predates this drops the frame — the
 *     client times out to its "update the computer" state.
 */
@Serializable
@SerialName("pocket/file.export")
data class ExportFile(
    val convoId: String,
    val workdir: String,
    val sessionId: String,
    val path: String,
    val agent: AgentKind = AgentKind.CLAUDE,
    val diagnostic: DiagnosticContext? = null,
) : ToDaemon

/** [ListPathEntries.filter]'s one non-default value: the file BROWSER's view of a directory — dot-prefixed
 *  entries and anything `.gitignore` excludes are dropped. A NAMED policy rather than a pair of booleans,
 *  for the same reason [GIT_OPS] holds names: the daemon matches it exactly and treats every other value
 *  (including a future one) as "no filter", so a newer app can never have a policy it asked for silently
 *  reinterpreted as a different one. */
const val PATH_FILTER_SMART = "smart"

/**
 * phone -> daemon: list the immediate children (files + subdirs) of [subPath] under [workdir], for the
 * composer's `@`-file completion (issue #75) and the working-directory file browser. [subPath] is a path
 * RELATIVE to the session's cwd ([workdir]) using the daemon host's separator (empty = the cwd itself);
 * the daemon resolves it inside [workdir] and refuses anything that escapes the tree. Names only — no
 * contents — so it is a strictly smaller read surface than [ReadFile], scoped to the session's own project
 * directory. The reply is one [PathEntries], capped at [limit] entries. A daemon that predates this drops
 * it (the completer just shows nothing).
 *
 * [filter] (trailing optional) picks the visibility policy:
 *  - null / absent — every child, the behaviour every shipped client already depends on. `@`-completion
 *    and the folder picker both MUST see dot-directories, so this stays the default forever.
 *  - [PATH_FILTER_SMART] — the browser's view. The daemon drops the hidden/ignored children BEFORE [limit]
 *    applies, which is the whole point: filtering afterwards would still let one `node_modules` spend the
 *    entire page on entries nobody wanted.
 *
 * Both mixed-version directions are harmless. An old app never sends the key, so a new daemon runs the
 * unfiltered path it always ran. A new app's key is dropped by an old daemon (ignoreUnknownKeys) and the
 * browser simply shows the noise it would have hidden — degraded, never broken, and never a wrong answer.
 */
@Serializable
@SerialName("pocket/path.list")
data class ListPathEntries(
    val workdir: String,
    val subPath: String = "",
    val limit: Int = 500,
    val filter: String? = null,
) : ToDaemon

/**
 * phone -> daemon: the line-level diff of one file the session touched, rebuilt from the same
 * transcript that backs [ListSessionFiles] (Claude structuredPatch hunks / Codex patch envelopes)
 * — NOT from disk, so it needs no read surface beyond [ReadFile]'s. Reply is one [FileDiff].
 * A daemon that predates this drops it; the client times out to its "update the daemon" state.
 */
@Serializable
@SerialName("pocket/diff.read")
data class ReadFileDiff(
    val workdir: String,
    val sessionId: String,
    val path: String,
    val agent: AgentKind = AgentKind.CLAUDE,
) : ToDaemon

/** phone -> daemon: query the daemon-host CLI's login state (`claude auth status`). Reply is one
 *  [AuthState]. A daemon that predates this drops it — the client shows no account info then. */
@Serializable
@SerialName("pocket/auth.fetch")
data object FetchAuthStatus : ToDaemon

/**
 * phone -> daemon: start a login / account switch (`claude auth login`). If already logged in the
 * daemon logs out first — this is the "switch account" gesture, and `auth login` over a live
 * credential is not a verified path. Refused (AuthState.error + [AuthState.blockers]) while any
 * conversation is mid-task (executing turn / background jobs): swapping credentials under an agent
 * actively talking to the API breaks it. Idle-but-open conversations are closed automatically
 * instead (they resume from disk under the new account). The daemon replies with [AuthState]
 * (loginPending + loginUrl), the browser opens on the daemon host, and the user pastes the code
 * back via [AuthLoginCode].
 *
 * [force] = the user saw the blocker list and chose "stop them & switch": the daemon also closes
 * the mid-task conversations (their process trees — background shells included — die; transcripts
 * persist and resume like any cold session) before starting the login. An old daemon ignores the
 * unknown flag and just refuses again — never destructive on downgrade.
 */
@Serializable
@SerialName("pocket/auth.login")
data class AuthLogin(val console: Boolean = false, val force: Boolean = false) : ToDaemon

/** phone -> daemon: the OAuth authorization code the user copied from the browser. */
@Serializable
@SerialName("pocket/auth.code")
data class AuthLoginCode(val code: String) : ToDaemon

/** phone -> daemon: abandon a pending login (kills the CLI child; logged-out state stands). */
@Serializable
@SerialName("pocket/auth.login.cancel")
data object AuthLoginCancel : ToDaemon

/** phone -> daemon: `claude auth logout`. Same mid-task guard + idle auto-close as [AuthLogin]. */
@Serializable
@SerialName("pocket/auth.logout")
data object AuthLogout : ToDaemon

/**
 * client -> daemon: set (or, with [enabled] null, just query) whether the daemon asks the relay to
 * push "turn complete" alerts to phones — lets someone working AT the computer silence their phone
 * without unpairing. Reply is one [PushPrefs]. A daemon that predates this drops it — the client
 * hides the toggle then.
 */
@Serializable
@SerialName("pocket/push.prefs.set")
data class SetPushPrefs(val enabled: Boolean? = null) : ToDaemon

/**
 * client -> daemon: set (or, with every field null, just query) the owner's approval preferences. Reply is
 * one [ApprovalPrefs]. A daemon that predates this drops the frame — no reply arrives and the client hides
 * the setting, which is why the reply (not an optimistic local write) is the source of truth.
 *
 * [noAutoDeny] (issue #201): whether the owner's OWN approval asks wait for a manual decision instead of
 *   auto-denying after the usual window.
 * [fullControlExpiryMs] (issue #220): how long the owner's manually-entered Full Control lasts before it
 *   auto-reverts to the default ask-driven mode. 0 = never expires (the new default — a manual Full Control
 *   is a deliberate authorization, so it persists until the user leaves it or the session ends). A positive
 *   value re-arms the old safety net at the chosen duration; the revert surfaces a visible in-session notice
 *   (never a silent badge flip). Tail-appended and optional so a pre-#220 client simply never sets it.
 */
@Serializable
@SerialName("pocket/approval.prefs.set")
data class SetApprovalPrefs(
    val noAutoDeny: Boolean? = null,
    val fullControlExpiryMs: Long? = null,
) : ToDaemon

// ── API presets (issue #113): named env overrides for third-party API users ──
// Every pocket/presets.* request is answered by one [PresetsState]. A daemon that predates these
// silently drops them (undecodable frame) — the client shows an "update the daemon" line instead,
// and MUST NOT offer the token-bearing create/edit form until a [PresetsState] reply proves the
// daemon understands presets (so a plaintext token is never fired at a peer that can't store it).

/** client -> daemon: list the saved presets (masked) + which one is active. */
@Serializable
@SerialName("pocket/presets.fetch")
data object FetchPresets : ToDaemon

/**
 * client -> daemon: create ([id] null) or update ([id] set) one preset. [token] is WRITE-ONLY: the
 * plaintext rides this frame over the E2E channel, is stored on the daemon, and only ever comes back
 * as [PresetSummary.tokenMask]. On update, a null [token] keeps the stored one ("leave blank to keep").
 * [tokenVar] picks which env var carries it ([PresetEnv.TOKEN_VARS]). Validation failures come back
 * as [PresetsState.error] with [PresetsState.fieldError] naming the offending field.
 */
@Serializable
@SerialName("pocket/presets.save")
data class SavePreset(
    val id: String? = null,
    val name: String,
    val baseUrl: String,
    val tokenVar: String = PresetEnv.AUTH_TOKEN,
    val token: Secret? = null,
    val model: String? = null,
    val smallFastModel: String? = null,
) : ToDaemon

/** client -> daemon: delete a preset. Deleting the ACTIVE one deactivates first — same switch
 *  semantics as [ActivatePreset] (mid-task sessions refuse via blockers, idle ones are closed). */
@Serializable
@SerialName("pocket/presets.delete")
data class DeletePreset(val id: String, val force: Boolean = false) : ToDaemon

/**
 * client -> daemon: make [id] the active preset (null = deactivate, back to the computer's own env /
 * login). New sessions launch with the preset's env injected; sessions already open keep the endpoint
 * they started with. Switch semantics mirror [AuthLogin]: refused with [PresetsState.blockers] while
 * any conversation is mid-task (its running process holds the OLD env for its next turn), idle-but-open
 * conversations are closed automatically (they cold-resume under the new env). [force] = the user saw
 * the blocker list and chose "stop all & switch".
 */
@Serializable
@SerialName("pocket/presets.activate")
data class ActivatePreset(val id: String? = null, val force: Boolean = false) : ToDaemon

// ---- RETIRED (2026-10, folder sharing #115 removed) — 已下线，仅为兼容保留. The pocket/share.* types below are
//      kept unchanged so older apps still decode; a new daemon answers ListShares with an empty ShareListing,
//      CreateShare/RevokeShare with `unsupported`, and sends no share frame except ShareEnded (see there). ----
// ---- folder-share (issue #115): OWNER-only control plane. These are a full-power device gesture —
//      the daemon handles them only for an interactive OWNER device, NEVER a scoped guest or a headless
//      bridge (a guest re-sharing the owner's machine is exactly the escalation the scope prevents). A
//      guest's capability whitelist omits them, and the daemon double-checks the sender is full-power. ----

/** RETIRED (2026-10, folder sharing #115 removed) — 已下线，仅为兼容保留: a new daemon answers `unsupported`.
 * owner -> daemon: mint a scoped, expiring folder-share invite. The daemon mints a pairing ticket over
 * its relay link, records a GUEST intent binding [path]+[tier]+lifetime to that ticket, and returns a
 * [ShareCreated] carrying the redeemable [ShareInvite]. [expiresInSec] is the SHARE lifetime (the guest
 * is cut when it lapses); the redeem ticket has its own short TTL. A daemon that predates this drops the
 * frame (the owner's app times out to "update the daemon").
 */
@Serializable
@SerialName("pocket/share.create")
data class CreateShare(
    val path: String,
    val tier: AccessTier = AccessTier.COLLABORATE,
    val expiresInSec: Long = 7 * 24 * 3600,
    val label: String? = null, // an optional nickname for the guest, shown on the owner's management page
) : ToDaemon

/** RETIRED (2026-10, folder sharing #115 removed) — 已下线，仅为兼容保留: a new daemon answers an empty [ShareListing].
 *  owner -> daemon: list the folders I've shared + who is using them (the management page). Reply: [ShareListing]. */
@Serializable
@SerialName("pocket/share.list")
data object ListShares : ToDaemon

/** RETIRED (2026-10, folder sharing #115 removed) — 已下线，仅为兼容保留: a new daemon answers `unsupported`.
 *  owner -> daemon: revoke a share by its guest [deviceId] — cuts the guest's live link NOW and deletes
 *  the credential (the ticket is already spent; the key dies). Reply: [ShareRevoked]. */
@Serializable
@SerialName("pocket/share.revoke")
data class RevokeShare(val deviceId: String) : ToDaemon

// ---- headless bridge control plane (issue #91 follow-up): OWNER-only, on exactly the same footing as
//      the folder-share plane above — a guest/bridge whitelist omits every frame here, so a bridge can
//      never mint or inspect another bridge (self-escalation), and the daemon only reaches this dispatch
//      from its full-power-owner branch. Until now this plane was CLI-only (`pair --headless`,
//      `bridges`), which put the whole feature behind a terminal. ----

/**
 * owner -> daemon: mint a bridge credential (the wire twin of `pair --headless`). The daemon mints a
 * headless pairing ticket over its relay link, records a BRIDGE intent binding [workdirs] + caps to that
 * ticket, and replies [BridgeCreated] with the redeemable blob. Null caps = the daemon's defaults.
 * A daemon that predates this drops the frame (the owner's app times out to "update the daemon").
 */
@Serializable
@SerialName("pocket/bridge.create")
data class CreateBridge(
    val name: String,
    val workdirs: List<String>,
    val maxSessions: Int? = null,
    val opensPerMin: Int? = null,
    val promptsPerMin: Int? = null,
    /** The permission-mode ceiling to grant. Defaults to the STRICTEST ([AccessTier.REVIEW]: every
     *  dangerous action prompts the owner) — a bridge relays prompts from anyone in a chat, so silent
     *  edits must be opted into, not inherited. Never reaches bypassPermissions at any tier. */
    val tier: AccessTier = AccessTier.REVIEW,
    /**
     * Owner-configured Bash allow-list (issue #91 follow-up "一次授权跑完全程"): command prefixes that run
     * with ZERO owner interaction on a bridge session, so a whitelisted multi-step task isn't chopped up by
     * a per-command phone prompt in an async IM channel. Only ever WIDENS the tiny built-in read-only set —
     * it can never override the DANGEROUS deny-list, and a command carrying shell metacharacters
     * (redirect/pipe/chain/expansion) still routes to the owner's phone regardless (see BridgeCommandPolicy).
     * Empty/absent = the pre-existing behaviour (only provably read-only commands auto-run). The daemon holds
     * this in its own bridge spec (the credential holder can't write it), so it stays an owner-only grant.
     */
    val allowedCommands: List<String> = emptyList(),
    /**
     * Non-null = the daemon MANAGES the adapter process for this bridge (starts it, restarts it, keeps it
     * alive across reboots) instead of the owner running it themselves.
     *
     * This must be decided HERE rather than in a later [ConfigureBridgeRunner], because the daemon does not
     * retain the minted ticket (only its hash, as a pairing intent) — the plaintext exists for exactly this
     * one reply. So the daemon can only hand a credential to a runner at mint time. The upside: when
     * managed, [BridgeCreated.credential] is null and the owner never handles the ticket at all.
     */
    val runner: BridgeRunnerSpec? = null,
) : ToDaemon

/** owner -> daemon: list my bridges + their activity and runner state (the management page). Reply: [BridgeListing]. */
@Serializable
@SerialName("pocket/bridge.list")
data object ListBridges : ToDaemon

/** owner -> daemon: revoke a bridge by [name] — cuts its live link NOW, deletes the credential, and stops
 *  its runner if one is managed. Reply: [BridgeRevoked]. */
@Serializable
@SerialName("pocket/bridge.revoke")
data class RevokeBridge(val name: String) : ToDaemon

/**
 * owner -> daemon: UPDATE the managed runner of an already-managed bridge [name] — rotate the IM app
 * secret, set the admin open_id after the bootstrap round-trip, point at a moved checkout, toggle
 * autostart. The daemon restarts the process if it was running. Reply: [BridgeRunnerStatus].
 *
 * This cannot ATTACH a runner to a bridge minted without one: the daemon no longer holds that bridge's
 * ticket (see [CreateBridge.runner]), so it has nothing to authenticate a new process with. Attaching
 * after the fact means revoking and re-creating. [spec]'s env replaces the stored env wholesale.
 */
@Serializable
@SerialName("pocket/bridge.runner.configure")
data class ConfigureBridgeRunner(
    val name: String,
    val spec: BridgeRunnerSpec,
    /**
     * True = overlay [spec]'s NON-BLANK env values onto the stored env instead of replacing it wholesale.
     * This exists for the edit form: the owner types ONLY what changes (say, FEISHU_ADMIN_OPEN_ID after
     * the bot's bootstrap echo) — they cannot retype the app secret because it is never echoed back out.
     *
     * Mixed-version honesty: an OLD daemon ignores this field and replaces wholesale, which can drop keys
     * the app didn't resend. That loss is immediately visible — the [BridgeRunnerStatus] reply's
     * [BridgeRunnerState.envKeys] no longer lists them — so the client can tell the owner to re-enter,
     * rather than the secret silently vanishing.
     */
    val mergeEnv: Boolean = false,
    /**
     * New PROJECT allow-list for the bridge, or null = leave it unchanged (issue #91). Editing this widens
     * or narrows what the bot may touch — a bridge's authority, not runner config, so it rides here as an
     * explicit override rather than in [BridgeRunnerSpec]. Only a BUILT-IN (in-process) bridge keeps its
     * spec daemon-side; an external bridge's scope is fixed by its redeemed credential (revoke + re-create
     * to change it). The daemon re-validates each path (existing absolute dir) before it becomes authority.
     * Absent on an OLD daemon → ignored → the allow-list simply stays as-is (safe).
     */
    val workdirs: List<String>? = null,
    /**
     * New Bash command allow-list for the bridge, or null = leave it unchanged (issue #91 "一次授权跑完全程").
     * Same override semantics as [workdirs]: an explicit list REPLACES the stored one; null keeps it. Like
     * the project allow-list this is a bridge's AUTHORITY, not runner config, so it rides here rather than in
     * [BridgeRunnerSpec], and only a BUILT-IN (in-process) bridge keeps its spec daemon-side. Absent on an
     * OLD daemon → ignored → the command allow-list stays as-is (safe).
     */
    val allowedCommands: List<String>? = null,
) : ToDaemon

/** owner -> daemon: start / stop / restart bridge [name]'s managed runner. Reply: [BridgeRunnerStatus].
 *  Unknown [action] is refused rather than guessed. */
@Serializable
@SerialName("pocket/bridge.runner.control")
data class ControlBridgeRunner(val name: String, val action: String) : ToDaemon

/** owner -> daemon: drop the managed runner for [name] (stops it; keeps the bridge credential).
 *  Reply: [BridgeRunnerStatus] with a cleared state. */
@Serializable
@SerialName("pocket/bridge.runner.detach")
data class DetachBridgeRunner(val name: String) : ToDaemon

const val RUNNER_KIND_FEISHU = "feishu"
const val RUNNER_START = "start"
const val RUNNER_STOP = "stop"
const val RUNNER_RESTART = "restart"

// ===========================================================================
//  daemon  ->  phone   (ToPhone)
// ===========================================================================

/** daemon -> client: the current push preference — the single reply to every [SetPushPrefs]. */
@Serializable
@SerialName("pocket/push.prefs")
data class PushPrefs(val enabled: Boolean) : ToPhone

/** daemon -> client: the current approval preferences — the single reply to every [SetApprovalPrefs]
 *  (issue #201). Its ARRIVAL is the client's capability gate: a daemon that predates #201 never sends one,
 *  so the setting stays hidden rather than silently doing nothing.
 *  [fullControlExpiryMs] (issue #220): the owner's Full Control expiry duration in ms; 0 = never expires
 *  (the default). Tail-appended with a 0 default so a pre-#220 client decodes the frame and just ignores it. */
@Serializable
@SerialName("pocket/approval.prefs")
data class ApprovalPrefs(
    val noAutoDeny: Boolean,
    val fullControlExpiryMs: Long = 0L,
) : ToPhone

/**
 * daemon -> phone: the CLI's auth state — the single reply to every pocket/auth.* request and pushed
 * again when a pending login resolves. The client renders the LATEST one; it never builds its own
 * login state machine. [loginPending]+[loginUrl] mean a login child is waiting for the browser
 * dance / pasted code. [error] is a user-facing refusal (live sessions, spawn failure); the other
 * fields still carry the actual current state alongside it. When the refusal is the mid-task guard,
 * [blockers] itemizes the offending conversations so the client can render them actionably (stop /
 * force-switch) instead of a dead-end string; an old daemon just leaves it empty.
 */
@Serializable
@SerialName("pocket/auth.state")
data class AuthState(
    val loggedIn: Boolean = false,
    val email: String? = null,
    val orgName: String? = null,
    val subscriptionType: String? = null, // e.g. "max" / "pro" — shown as the plan badge
    val authMethod: String? = null,       // e.g. "claude.ai" / "console"
    // non-null when a key/env var authenticates (e.g. "ANTHROPIC_API_KEY"): the CLI still reports
    // authMethod "claude.ai" + loggedIn, but email/plan are null and `claude auth login/logout` can't
    // override the key, so the client explains that instead of offering a dead account switch (#73).
    val apiKeySource: String? = null,
    val loginPending: Boolean = false,
    val loginUrl: String? = null,
    val error: String? = null,
    val blockers: List<AuthBlocker> = emptyList(),
) : ToPhone

/**
 * daemon -> client: the presets truth — the single reply to every pocket/presets.* request. Tokens
 * appear ONLY as masks ([PresetSummary.tokenMask]); there is no frame that carries one back out.
 * [error] is a user-facing refusal (validation, mid-task guard); the list still reflects the actual
 * stored state alongside it. [fieldError] names the offending [SavePreset] field ("name" | "baseUrl" |
 * "token") so the form can mark it inline. When the refusal is the mid-task guard, [blockers] itemizes
 * the working conversations — same rendering as the OAuth account-switch refusal card.
 */
@Serializable
@SerialName("pocket/presets.state")
data class PresetsState(
    val presets: List<PresetSummary> = emptyList(),
    val activeId: String? = null,
    val error: String? = null,
    val fieldError: String? = null,
    val blockers: List<AuthBlocker> = emptyList(),
) : ToPhone

@Serializable
@SerialName("pocket/dirs")
data class Directories(
    val entries: List<DirectoryEntry>,
    val root: String? = null,
    /** Never mix historical updates into activeSessions or claim a process is still running. */
    val updates: List<HomeUpdate> = emptyList(),
    val homeHistoryAvailable: Boolean = false,
) : ToPhone

@Serializable
@SerialName("pocket/sessions")
data class Sessions(
    val workdir: String,
    val items: List<SessionSummary>,
    // The project's session groups (issue #119), ordered — the client renders the group headers from this and
    // files each row under [SessionSummary.group]. A trailing optional: an old daemon omits it (the client shows
    // no groups, a flat list), an old app ignores it. Re-pushed after every pocket/group.* mutation.
    val groups: List<SessionGroup>? = null,
    // This daemon handles [RenameSession] and this connection may send it (owner only — false for a guest,
    // issue #158). A trailing optional: an old daemon omits it → false → clients hide their rename entry
    // instead of sending a frame that would be silently dropped; an old app ignores it.
    val renameSupported: Boolean = false,
    // This daemon handles [SetSessionArchived]/[ListArchivedSessions] and this connection may send them
    // (owner only — false for a guest, issue #202). A trailing optional: an old daemon omits it → false →
    // clients hide every archive affordance rather than firing frames that would be dropped; an old app
    // ignores it (and still benefits, since the archived rows are already filtered out of [items]).
    val archiveSupported: Boolean = false,
) : ToPhone

/** daemon -> phone: every archived session across all projects, newest-archived first (issue #202). Each row's
 *  [SessionSummary.cwd] names its project, so the client groups by that instead of needing a second index.
 *  Re-pushed after a [SetSessionArchived] that carried `fromArchiveView`. */
@Serializable
@SerialName("pocket/sessions.archived")
data class ArchivedSessions(val items: List<SessionSummary> = emptyList()) : ToPhone

/**
 * Aggregated token usage (issue #26). [tokensToday]/[requestsToday]/[cacheHitPct]/[costUsdToday] are for the
 * current local day; [days] is the per-day trend (oldest→newest, last element = today); [models] is the by-model
 * breakdown (desc by tokens). Cost comes from the transcript's own costUSD (null when none is recorded).
 * [hours] is the 24 hourly buckets (00:00→23:00) of TODAY, filled only for the Today range by a newer daemon;
 * null from an older daemon (the phone then hides the Today trend area) and null for the 7d/30d ranges.
 * [prevWindowTokens] is the total of the PREVIOUS equal-width window (span 1 → yesterday, 7 → the 7 days
 * before the window, 30 → the 30 days before), so the hero delta compares like-for-like windows (issue #128).
 * A trailing optional: an old daemon omits it (the app shows no delta), an old app ignores it.
 * [requestsWindow]/[cacheHitPctWindow]/[costUsdWindow] are the SAME-WINDOW counterparts of the three today
 * sub-metrics (issue #174), spanning the whole requested range ([days]); for a span-1 reply they simply mirror
 * the today values. [costUsdWindow] keeps [costUsdToday]'s semantics: null unless a transcript costUSD was
 * actually seen (Max/Pro subscriptions and Codex record none). Trailing optionals: an old daemon omits them
 * (the app falls back to the today values + "· today" label), an old app ignores them.
 */
@Serializable
@SerialName("pocket/usage")
data class Usage(
    val days: List<UsageDay> = emptyList(),
    val models: List<UsageModel> = emptyList(),
    val tokensToday: Long = 0,
    val requestsToday: Long = 0,
    val cacheHitPct: Int? = null,
    val costUsdToday: Double? = null,
    val hours: List<UsageDay>? = null,
    val prevWindowTokens: Long? = null,
    val requestsWindow: Long? = null,
    val cacheHitPctWindow: Int? = null,
    val costUsdWindow: Double? = null,
    /**
     * The raw numerator/denominator behind [cacheHitPctWindow] (issue #323), in tokens: the window's
     * accumulated cache-read total and (input + cache-read) themselves. Sent so a reader can trace the
     * percentage back to the columns it was computed from instead of having to take a bare number on
     * faith — this page aggregates EVERY backend it scanned, and a cache-poor one legitimately drags the
     * mix far below what a single Anthropic-heavy account sees.
     * NOTE: the denominator deliberately EXCLUDES cache-creation — tokens spent WRITING the cache were
     * never a hit opportunity. That is this page's one consistent reading; a rate that also counts
     * cache-creation in its denominator (a lower number) is a different metric, not a correction of this
     * one. Trailing optionals: an old daemon omits them (the client drops the line), an old app ignores
     * them. Non-null exactly when [cacheHitPctWindow] is, so the three never disagree about the window.
     */
    val cacheReadTokensWindow: Long? = null,
    val cacheBaseTokensWindow: Long? = null,
) : ToPhone

/**
 * The conversation is live. sessionId is backfilled once claude reports system.init.
 * [mode] is the daemon's ACTUAL permission mode — the phone reconciles its badge from it.
 * Null when observing: the terminal owns that session, the daemon doesn't know its mode.
 * [executing] is whether a turn is in flight RIGHT NOW — the phone resets its streaming/■
 * state from it on (re)attach. Null = sender predates the field (or observing): keep local state.
 * [model]/[effort] are the daemon's actual model + reasoning-effort for this session (for the
 * header + session-info sheet). [contextWindow] is the token capacity; null => the phone derives
 * it from [model]. [contextUsed] seeds the usage statusline on resume (tokens the last completed
 * turn left in the window) so it shows before the first new turn; null => unknown, the phone waits
 * for the next [TurnDone]. All are re-announced on every relaunch (mode/model/effort switch).
 */
@Serializable
@SerialName("pocket/session.live")
data class SessionLive(
    val convoId: String,
    val workdir: String,
    val sessionId: String? = null,
    val observing: Boolean = false,
    val mode: PermissionMode? = null,
    val executing: Boolean? = null,
    val model: String? = null,
    val effort: String? = null,
    val contextWindow: Long? = null,
    val contextUsed: Long? = null, // resume-time seed for the usage statusline (null = older daemon / no prior turn)
    val agent: AgentKind? = null, // which backend drives this session (null = older daemon → phone assumes Claude)
    // ≥2 consecutive turns produced only failures/`<synthetic>` placeholders (live-observed or read from
    // the resumed transcript's tail) — the session is likely past its context window and every send just
    // bloats the transcript (issue #65). Clients warn + gate the next send; old clients ignore the field.
    val degraded: Boolean = false,
    // The external trigger source that opened this conversation — the bridge credential's name (issue #91,
    // e.g. "feishu-bot"), so clients can label it "via feishu-bot". Null = opened by an interactive
    // device (today's behavior) or an older daemon; old clients ignore the field.
    val origin: String? = null,
    /** Backend-native permission mode (currently Claude `"auto"`); null means use legacy [mode]. */
    val permissionMode: String? = null,
    /** Backend-native service tier (Codex `"priority"` = Fast, `"default"` = standard speed); null follows the CLI. */
    val serviceTier: String? = null,
    /** Daemon-authoritative display title. Additive so older peers ignore it and older daemons decode as null. */
    val title: String? = null,
    /**
     * The session's extended-thinking toggle as the daemon has it baked into the running launch (null =
     * CLI default, true = `--thinking enabled`, false = `--thinking disabled`; issue #345). Re-announced
     * on every relaunch together with mode/model/effort. Additive: older peers ignore it, older daemons
     * decode it as null.
     */
    val thinking: Boolean? = null,
    /**
     * The backend-native agent preset the session runs under (issue #333, DeepSeek Harness), for the
     * session-info surface. Null = backend default / not applicable / older daemon. Additive both ways.
     */
    val agentPreset: String? = null,
    val diagnostic: DiagnosticContext? = null,
    /** Informational session limitation, never model output or prompt-delivery evidence.
     * Additive: older clients ignore it; older daemons omit it. */
    val notice: String? = null,
    /** True: contextUsed is a current snapshot, including null = unknown after compaction.
     * False/absent preserves older daemons' seed-only semantics. */
    val contextUsedAuthoritative: Boolean = false,
    /** One-shot harness summary carried by a full live snapshot. Old clients ignore it, without
     * interpreting it as assistant output or settling a pending prompt. Null on ordinary announces. */
    val compactSummary: String? = null,
    /**
     * For a read-only observe view (docs/design/DOTS-SESSION-OBSERVABILITY.md): the member's binding, whether this
     * view is read-only by policy, and the latest proven turn progress. Re-announced on every observe tick. Null =
     * an ordinary session, an older daemon, or a peer that did not declare [ClientCaps.supportsSessionObservationV1]
     * (such a peer still gets `observing = true` + [notice]). Trailing optional both ways.
     */
    val observation: SessionObservation? = null,
) : ToPhone

/** A streamed assistant content piece. seq is monotonic per convo for ordering. */
@Serializable
@SerialName("pocket/chunk")
data class AssistantChunk(val convoId: String, val seq: Long, val piece: StreamPiece) : ToPhone

/** A tool invocation surfaced to the UI (original; no Anthropic schema crosses the wire).
 *
 *  Sub-agent visibility (issue #77) rides three OPTIONAL fields — an old daemon omits them (the
 *  client renders today's flat card) and an old client ignores them:
 *  [toolUseId] is the originating tool_use id, so a client can correlate a Task/Agent card's START
 *  with its later RESULT. [parentToolUseId] is set when this tool ran INSIDE a sub-agent — clients
 *  fold such events into the parent's card as progress instead of a top-level row. [output] rides
 *  the RESULT phase only: the tool's final text (for a sub-agent, its report), capped daemon-side.
 *  The daemon emits RESULT only for sub-agent (Task/Agent) calls today — every other tool stays
 *  START-only, exactly the pre-#77 stream. */
@Serializable
@SerialName("pocket/tool")
data class ToolEvent(
    val convoId: String,
    val seq: Long,
    val phase: ToolPhase,
    val tool: String,
    val inputPreview: String? = null,
    val ok: Boolean? = null,
    val toolUseId: String? = null,
    val parentToolUseId: String? = null,
    val output: String? = null,
    /**
     * Images the tool RESULT carried (issue #332: a Playwright/MCP screenshot returned as an
     * `{"type":"image"}` block). Rides the RESULT phase only. For a non-sub-agent tool a RESULT is emitted
     * when it carried at least one image, or — to a connection that declared
     * [ClientCaps.supportsToolOutcomes] — as a bare [outcomeOnly] frame; the pre-#332 stream (START-only
     * for ordinary tools) is otherwise unchanged. The daemon downscales each image to a wire-safe thumbnail before
     * sending (bounded edge, bounded bytes, bounded count per result) — the full-resolution file, when the
     * tool also wrote one inside the workdir, stays reachable through [ReadFile]. Same [ImageData] shape as
     * the uplink. Trailing optional both ways: an old daemon never sends it (today's card), an old client
     * ignores it.
     */
    val images: List<ImageData> = emptyList(),
    /**
     * This RESULT exists only to report [ok] for an ORDINARY tool (2026-09-15, issue #380 live folding): no
     * output, no images — the card it patches keeps whatever it already shows. The daemon sends these only
     * to connections whose [ClientCaps.supportsToolOutcomes] is true; everyone else keeps the START-only
     * stream for plain tools. Trailing optional: an old daemon never sets it, an old client ignores it, and a
     * client that did receive one merely patches the card's outcome — which is what RESULT always meant.
     */
    val outcomeOnly: Boolean = false,
) : ToPhone

/** The tool names the Claude CLI uses for a sub-agent call — "Task" through 2.1.x, "Agent" on
 *  current CLIs. One predicate shared by daemon (tracking) and clients (card rendering) so the
 *  two sides can't drift on the alias list. */
fun isSubagentTool(tool: String): Boolean = tool == "Task" || tool == "Agent"

/** The CLI's Workflow orchestration tool (one call fans out to dozens of agents — issue #106).
 *  Shared daemon+clients so the card dispatch and the tracker can't drift. */
fun isWorkflowTool(tool: String): Boolean = tool == "Workflow"

/** OpenCode's `question` ask-the-user tool (mapped name is the capitalized raw name). OpenCode runs
 *  fully automatic with no interaction protocol, so phase 1 (issue #210) surfaces it as a READ-ONLY
 *  question card instead of a raw JSON tool row — the daemon sends the parsed questions untruncated in
 *  the tool preview, the client renders the card. Shared so the daemon preview and the client card
 *  key on the exact same tool name. */
fun isOpenCodeQuestionTool(tool: String): Boolean = tool == "Question"

/** A permission prompt the phone must resolve. askId == Anthropic request_id. */
@Serializable
@SerialName("pocket/ask")
data class PermissionAsk(
    val convoId: String,
    val askId: String,
    val tool: String,
    val inputPreview: String,
    val mode: PermissionMode? = null,
    val title: String = "",            // human verb, e.g. "Run command" / "Write file"
    val rule: String? = null,          // the scope "Always allow" would remember, e.g. "git status" / "Edit"
    val danger: Boolean = false,       // destructive tool (rm, force-push…): nudge to "Allow once"
    val dangerNote: String? = null,    // e.g. "delete files"
    val diff: String? = null,          // unified-diff text for a file-change approval (Codex patch) — phone renders it as +/- lines
    // AskUserQuestion: the parsed questions — a new phone renders a question card and answers via
    // PermissionVerdict.answers/response; an old phone ignores this field and shows the generic
    // allow/deny card (a bare allow makes claude synthesize "the user did not answer").
    val questions: List<AskQuestion>? = null,
    // One-off human decision (plan approval, questions): "always allow / remember" must not be offered.
    // Mirrors the daemon's ToolMeta.neverRemember, which stays enforced server-side; this flag only
    // drives client UI. Old daemons omit it — clients fall back through [oneOff].
    val neverRemember: Boolean = false,
    // How many seconds the daemon will wait for the verdict before it auto-denies and withdraws this card
    // (issue #100). The phone counts its local "no response" fallback against THIS, so a long daemon-side
    // window (the product's whole premise is "you're away from the computer") no longer collides with a
    // hardcoded 30s client countdown. Null from a pre-#100 daemon → the phone keeps its legacy 30s; old
    // phones ignore the field.
    val timeoutSec: Int? = null,
    // ── approval design M2 (trailing optionals: a pre-M2 daemon omits both, an old phone ignores both) ──
    // The daemon-side task this ask belongs to (rotates with each top-level user prompt): lets the client
    // label "allow for this task" honestly and lets an autorun chip point back at its task.
    val taskId: String? = null,
    // The grant scopes the daemon will honor for THIS ask, in recommendation order — tolerant wire strings
    // ("once" / "task" / "session"), NOT an enum, so a future scope degrades to ignored instead of a
    // frame drop. Null ⇒ pre-M2 daemon: the client renders the legacy buttons and rides `remember`.
    // A non-null list, INCLUDING empty, is also the client's implicit capability gate for
    // [ApprovalAttentionHeartbeat] — a daemon that sends this field understands heartbeats even when it
    // offers no standing scope; one that omits it would answer "unsupported".
    val grantOptions: List<String>? = null,
    // This ask does NOT auto-deny (issue #201): instead of timing out, the daemon RENEWS its window —
    // a daily reminder, bounded by a 7-day hard floor — so someone away from the computer is never
    // "denied on their behalf". [timeoutSec] still carries the CURRENT window (86400), so an old phone
    // draws a slow-but-correct ring and, because the daemon re-emits the same ask on every renewal,
    // that ring keeps refreshing in place. A new client hides the ring and shows a "waiting for you"
    // badge instead. Old daemons omit this ⇒ false ⇒ exactly the pre-#201 behavior. Bridge/guest asks
    // never set it — an approver who isn't the session's owner keeps a bounded window.
    val noAutoDeny: Boolean = false,
) : ToPhone

/** One row in [PendingApprovals]. [expiresAt] is epoch millis from the daemon's real deadline, so a
 * snapshot fetched halfway through an approval does not restart the phone's countdown. Context fields are
 * optional: older/new sources that only know the ask still render safely, while account-wide inboxes can
 * explain which project/session originated it. */
@Serializable
data class PendingApproval(
    val ask: PermissionAsk,
    val expiresAt: Long? = null,
    val workdir: String? = null,
    val sessionId: String? = null,
    val origin: String? = null,
)

/** Daemon-authoritative account-wide approval snapshot. A fresh empty list is the only signal that the
 * floating approval entry should disappear; clients keep their last-known rows while reconnecting. */
@Serializable
@SerialName("pocket/approvals")
data class PendingApprovals(val items: List<PendingApproval> = emptyList()) : ToPhone

/** Whether this ask is a one-off decision the UI must not offer to remember. The daemon's flag is the
 *  source of truth; the tool-name check covers daemons that predate [PermissionAsk.neverRemember] —
 *  kept HERE so neither client re-encodes the legacy literal. */
val PermissionAsk.oneOff: Boolean
    get() = neverRemember || tool == "ExitPlanMode" || tool == "exit_plan_mode"

/** Whether this ask is an AskUserQuestion (the model asking the user to choose), not a permission gate — the
 *  UI renders it as a question card instead of an allow/deny card. Kept HERE so every call site reads one
 *  predicate instead of re-testing `questions != null` across both clients. */
val PermissionAsk.isQuestion: Boolean get() = questions != null

/** The daemon retired a pending ask — dismiss / finalize the card. Sent when the agent withdrew it
 *  (claude's control_cancel_request), when the approval window timed out (issue #100 — the ONE path the
 *  phone otherwise can't observe, since from the CLI's view a timed-out request is already answered and no
 *  cancel ever comes), or when the session closes. [reason] tells the phone which terminal state to render;
 *  it is a trailing optional so a pre-#100 daemon omits it (decodes to [AskWithdrawnReason.WITHDRAWN]) and
 *  an old phone ignores it (ignoreUnknownKeys) and keeps just dismissing the card. */
@Serializable
@SerialName("pocket/ask.withdrawn")
data class AskWithdrawn(
    val convoId: String,
    val askId: String,
    val reason: AskWithdrawnReason = AskWithdrawnReason.WITHDRAWN,
) : ToPhone

// ── approval design M2: task grants, autorun audit chips, attention lease ─────────────────────────
// All frames below are NEW types: an old peer that doesn't know the @SerialName drops the single frame
// (envelope-tolerant decode) and everything else keeps working. The daemon additionally only sends the
// ToPhone ones to clients that declared [ClientCaps.supportsApprovalV2]; clients only send the ToDaemon
// ones after evidence of a new daemon (an ask that carried [PermissionAsk.grantOptions]).

/** daemon -> client: an action executed WITHOUT a card because a task/session grant covered it — the
 * "自动执行现场可见" audit event. Clients render a light chip in the conversation stream with a
 * "tighten" affordance ([RevokeGrant]). [actionSummary] is pre-redacted daemon-side (same trimming rules
 * as History: no stdout, no file bodies, no secrets); duplicate [eventId]s must be idempotent client-side. */
@Serializable
@SerialName("pocket/approval.autorun")
data class AuthorizedActionRecorded(
    val convoId: String,
    val eventId: String,
    val actionSummary: String,
    val basis: String,           // tolerant wire string: "task-grant" | "session-rule" | ...
    val decidedAt: Long,
    val taskId: String? = null,
    val matchedGrantId: String? = null,
    val tool: String? = null,
) : ToPhone

/** client -> daemon: the user is LOOKING at this approval card right now (app foreground, card visible).
 * Pauses the ask's no-response budget for a short lease (re-sent ~every 30s while visible; lease ~60s).
 * NEVER authorization: it only extends reading time — authority, risk, grants and the absolute deadline
 * (24h) are untouched, and a heartbeat for a terminal ask is dropped. Only sent for asks that carried
 * [PermissionAsk.grantOptions] — a pre-M2 daemon silently drops the unknown frame type, so the gate is
 * belt-and-braces; what it really pins is that the daemon release which starts sending grantOptions
 * also routes this frame. */
@Serializable
@SerialName("pocket/approval.attention")
data class ApprovalAttentionHeartbeat(
    val convoId: String,
    val askId: String,
    val visible: Boolean = true,
) : ToDaemon

/** client -> daemon: revoke one grant — the autorun chip's "收紧后续授权". Only affects actions the
 * coordinator has not started yet; never a promise to roll back completed side effects. The daemon
 * validates the grant belongs to [convoId] (which upstream guards vetted the sender against). */
@Serializable
@SerialName("pocket/grant.revoke")
data class RevokeGrant(
    val convoId: String,
    val grantId: String,
    /** Optional for wire compatibility; a new daemon echoes it in [ApprovalGrantMutationResult]. */
    val requestId: String? = null,
) : ToDaemon

/** daemon -> client: authoritative acknowledgement for [RevokeGrant] or [ClearAllowRule]. No rule,
 * command or path is echoed: [requestId] is the opaque client correlation key. Old clients drop this
 * additive frame; new clients talking to an old daemon simply keep their local state unchanged. */
@Serializable
@SerialName("pocket/grant.mutation.result")
data class ApprovalGrantMutationResult(
    val requestId: String,
    val convoId: String,
    val success: Boolean,
    val error: String? = null,
) : ToPhone

/** One redacted approval-history row (§18.2 P2-2): the rule-level summary, basis and decision — never
 * stdout, file bodies, diffs, prompts, full commands or secrets. */
@Serializable
data class ApprovalHistoryItem(
    val eventId: String,
    val at: Long,
    val convoId: String,
    val source: String,          // tolerant wire string: "AGENT"/"SHELL"/"EXPORT"/"BRIDGE_REQUEST"/…
    val tool: String,
    val summary: String,
    val basis: String,           // "user-decision" | "task-grant" | "session-rule" | "bypass-permissions" | …
    val decision: String,        // "ALLOW"/"DENY"/"TIMED_OUT"/"WITHDRAWN"/"auto"
    val taskId: String? = null,
    val grantId: String? = null,
)

/** client -> daemon (§18.2 P2-2): pull the newest approval-history page — the recoverable counterpart
 * of the live autorun chips (offline clients and daemon restarts don't lose the trail). Owner-only. */
@Serializable
@SerialName("pocket/approval.history.fetch")
data class FetchApprovalHistory(val limit: Int = 100) : ToDaemon

/** daemon -> client: the newest-first history page answering [FetchApprovalHistory]. */
@Serializable
@SerialName("pocket/approval.history")
data class ApprovalHistoryPage(val items: List<ApprovalHistoryItem> = emptyList()) : ToPhone

/** daemon -> client (M3 advisory): an async risk update for a STILL-PENDING ask. The client updates the
 * card's risk badge in place WITHOUT resetting the daemon-given deadline (re-sending the ask would
 * wrongly restart the client countdown — SMART-APPROVAL §八). [risk] is a tolerant wire string
 * ("low"/"medium"/"high"/"unknown"): HIGH means "risk found", UNKNOWN means "could not assess reliably" —
 * the UI must not conflate them. Updates arriving after the ask's terminal state are dropped client-side. */
@Serializable
@SerialName("pocket/approval.risk")
data class PermissionRiskUpdated(
    val convoId: String,
    val askId: String,
    val risk: String,
    val reason: String? = null,
    val reasonCodes: List<String>? = null,
    val assessedAt: Long? = null,
) : ToPhone

/** Turn finished. finalText is the result text (if any); usage is token accounting (if present).
 *  [error] non-null = the turn FAILED and finalText (if any) is not a real answer: the CLI reported
 *  is_error, or every API call failed and it wrote a `<synthetic>` placeholder reply (issue #65 —
 *  previously swallowed, rendering as a normal-looking bubble). Clients show it as an error row;
 *  old clients ignore the field and keep today's behavior.
 *
 *  [usageLimitResetAt] (issue #137, riding #138's usage-limit detection): when [error] reads as a
 *  usage/rate-limit refusal AND the CLI's error text carries the window's reset moment (the
 *  `…usage limit reached|<unix-epoch>` wording), this is that moment as EPOCH MILLIS — the client
 *  then offers one-tap "auto-continue when the limit resets" (a [ScheduleCreate] one-shot back at
 *  this session). Null whenever the error isn't a limit hit or no epoch could be parsed — the
 *  client shows no button then (graceful degrade). A trailing optional both ways: an old daemon
 *  omits it (null — no button), an old phone ignores the unknown key (ignoreUnknownKeys). */
@Serializable
@SerialName("pocket/turn.done")
data class TurnDone(
    val convoId: String,
    val finalText: String? = null,
    val usage: TokenUsage? = null,
    val error: String? = null,
    val usageLimitResetAt: Long? = null,
    // The daemon clock, like SessionProgress.at. Avoid a late directory poll marking a viewed result unread.
    val endedAt: Long? = null,
) : ToPhone

/** daemon -> phone: delivery receipt for a [SendPrompt] that carried a promptId — emitted the moment
 *  the turn is handed to the agent (or handled as a daemon slash command). The client flips its
 *  "sending…" marker to delivered. Old phones drop the unknown frame; old daemons never send it —
 *  the client then falls back to first-stream-evidence, exactly today's behavior (issue #66). */
@Serializable
@SerialName("pocket/prompt.ack")
data class PromptAck(val convoId: String, val promptId: String) : ToPhone

/** An error surfaced to the phone. convoId null = connection-level.
 *
 *  [repair] (dsh incomplete-install auto-repair): non-null when this error was caused by a broken agent
 *  CLI install that the daemon can fix by reinstalling it — the app shows a one-tap "repair" button that
 *  sends [AgentRepairStart]. Trailing optional both ways: an old daemon never sends it, an old app ignores
 *  the unknown key (no button, graceful degrade). Only a client that understands [AgentRepairProgress]
 *  acts on it, and that client is exactly the one that sends [AgentRepairStart]. */
@Serializable
@SerialName("pocket/error")
data class PocketError(
    val code: String,
    val message: String,
    val convoId: String? = null,
    val repair: AgentRepairOffer? = null,
    /** Identifies a prompt refused before delivery, so the client retains its unsent retry. */
    val promptId: String? = null,
) : ToPhone

/** An offer to auto-repair a broken agent CLI install. Rides [PocketError.repair] when a turn/session
 *  died because the agent's install is missing files (e.g. dsh's `npm i -g` dropped a nested dependency
 *  and Node crashes with `ERR_MODULE_NOT_FOUND` / `Cannot find package` / `failed to import loader entry`).
 *  [reason] is a short human explanation; [command] is the exact shell the daemon will run, shown in the
 *  confirm affordance so the tap is never a blind action. */
@Serializable
data class AgentRepairOffer(
    val agent: AgentKind,
    val reason: String,
    val command: String,
)

/** daemon -> phone: progress of an [AgentRepairStart]. [line] is a stdout/stderr tail line to show live
 *  (null on pure status ticks); [done] flips true when the reinstall finished, [ok] whether it succeeded,
 *  [error] the failure summary when it did not. Sent only to the client that asked (the reply to its
 *  [AgentRepairStart]) — an old client that never sends the request never receives this, and one that does
 *  necessarily understands it. */
@Serializable
@SerialName("pocket/agent.repair.progress")
data class AgentRepairProgress(
    val convoId: String,
    val agent: AgentKind = AgentKind.DSH,
    val line: String? = null,
    val done: Boolean = false,
    val ok: Boolean = false,
    val error: String? = null,
) : ToPhone

/**
 * daemon -> phone: a [SendPrompt] referenced a conversation the daemon no longer holds (idle-reaped
 * while the link was down, or lost to a daemon restart). The phone auto-reopens the session and
 * resends the prompt instead of spinning forever. Older daemons silently dropped these; older phones
 * ignore this frame (unknown type) and behave as before — both directions stay wire-compatible.
 */
@Serializable
@SerialName("pocket/session.gone")
data class SessionGone(val convoId: String) : ToPhone

/**
 * device -> daemon, direct-LAN transport only: the opening claim naming the paired device, sent as
 * the first TEXT frame on the socket. The daemon looks up the device's paired static key and runs
 * the same Noise handshake as the relay data plane (unknown deviceIds are dropped). Consumed by the
 * transport layer — never routed to request handling.
 */
@Serializable
@SerialName("pocket/lan.hello")
data class LanHello(val deviceId: String) : ToDaemon

/**
 * daemon -> phone, sent once after each E2E session establishes (relay or LAN): where this daemon
 * can also be reached directly. [lanUrl] is a `ws://` URL on the daemon's LAN interface (loopback
 * when bound conservatively), null when the direct listener is disabled — the phone then clears any
 * stored address. The phone persists it per binding and tries it before the relay on later connects.
 * [hostname] is the daemon host's OS computer name — the client adopts it as the binding's default
 * display name until the user sets a nickname (so a computer reads as "Pandas-MacBook-Pro", not a
 * truncated account-id hash — issue #62). Null when unresolved or from a daemon that predates it.
 * [gatewayBaseUrl] is the third-party `ANTHROPIC_BASE_URL` the daemon's claude launches would use
 * (active preset → process env → user settings.json), null when unset or pointing at the official
 * `api.anthropic.com` (issue #139) — the client then surfaces the gateway model presets first in its
 * model picker. Trailing optional both ways: an old daemon omits it (no gateway hint, presets stay
 * collapsed), an old app ignores it. Re-evaluated per handshake, so activating a preset shows up on
 * the next connect.
 *
 * Version visibility (issue #200): [daemonVersion] is what this daemon actually runs, [latestVersion]
 * the newest published release its daily check has seen (null until the first successful check, and on
 * dev builds that never check), and [updateCommand] the ONE line that updates THIS install — which
 * differs by how it was installed (`cc-pocket-daemon update` for an installer-managed tree, the brew /
 * scoop upgrade command for a package-manager copy, the installer one-liner otherwise). Sending the
 * command rather than a kind keeps the decision on the side that can actually see the install layout.
 * Releases ship in lockstep, so the app also compares [latestVersion] against ITS own version — that
 * is how a phone with no GitHub access of its own learns it is behind. All three are trailing optional:
 * an older daemon omits them (the app shows "unknown" and skips the nudge), an older app ignores them.
 * [supportedAgents] is the reverse of [ClientCaps.supportsAgents]: a new daemon advertises the agent
 * enum values it can accept, while an old daemon's missing field decodes to an empty list. Clients use
 * that deny-by-omission default only for newly-added agents whose enum an older daemon could coerce;
 * baseline agents retain their existing compatibility behavior. An old app ignores the added key.
 *
 * [supportsUsageAgentFilter] (issue #258) is its OWN flag rather than something inferred from
 * [supportedAgents], because the two shipped in different releases: [supportedAgents] went out with
 * v1.7.7, [FetchUsage.agent] came after it. A v1.7.7 daemon therefore advertises the full agent
 * vocabulary AND silently drops the agent key — inferring the filter from a non-empty [supportedAgents]
 * would show the App a Kimi chip that answers with every backend's tokens under a Kimi label. Same
 * deny-by-omission contract as [bridgeControl]: absent → false → the App hides the filter entirely.
 *
 * [supportsPromptRecovery] means this daemon retains prompts after acknowledging the stdin write and
 * re-delivers any prompt the agent never consumed. A client connected to such a daemon must not infer
 * "swallowed" from a quiet first-token window and offer a blind resend: large contexts can legitimately
 * stay silent, while a fresh-id resend can execute the same request twice. Absent/false preserves the
 * legacy client's second-stage fallback for older daemons that do not own this recovery.
 */
@Serializable
@SerialName("pocket/daemon.info")
data class DaemonInfo(
    val lanUrl: String? = null,
    val hostname: String? = null,
    val gatewayBaseUrl: String? = null,
    // capability advertisement (issue #91): this daemon understands the bridge control plane. ABSENT from an
    // older daemon's DaemonInfo → decodes to false → the management page can say "update your daemon" up front
    // instead of sending a bridge frame that just times out on a build that never learned it.
    val bridgeControl: Boolean = false,
    val daemonVersion: String? = null,
    val latestVersion: String? = null,
    val updateCommand: String? = null,
    val supportedAgents: List<String> = emptyList(),
    val supportsUsageAgentFilter: Boolean = false,
    val supportsPromptRecovery: Boolean = false,
    /**
     * Capability advertisement (issue #348): the backends whose SUBSCRIPTION allowance this daemon can
     * read via [ClaudeQuotaGet.agent] — [AgentKind] wire names, e.g. `["claude","codex"]`. A client
     * sends a non-Claude quota request ONLY for a name listed here: an older daemon ignores the unknown
     * `agent` key and would answer a Codex request with the CLAUDE allowance, mis-attributed. ABSENT
     * (older daemon) decodes to empty = "Claude only, legacy behaviour"; it never means "no quota".
     */
    val quotaAgents: List<String> = emptyList(),
    val supportsDiagnostics: Boolean = false,
    /**
     * Capability advertisement (issue #362): this daemon owns the per-computer project-pin list
     * ([SyncProjectPins] / [ProjectPinsState]). ABSENT (older daemon) decodes to false: the client keeps
     * its per-computer pins and pending intent locally and sends no pin frame to that daemon.
     */
    val supportsProjectPins: Boolean = false,
    /**
     * Capability advertisement (issue #360): this daemon serves the managed session list and explicit import
     * ([ListManagedSessions] / [EnableManagedSessions] / [DiscoverSessions] / [ImportSession] /
     * [RemoveManagedSession]) for the [AgentKind] wire names in [managedAgents]. A client sends a
     * managed.* request only when this is true AND its agent is listed. ABSENT (older daemon) decodes to
     * false / empty: the client keeps the legacy [Sessions] list and shows no import entry.
     */
    val supportsManagedSessions: Boolean = false,
    val managedAgents: List<String> = emptyList(),
    /**
     * Capability advertisement (voice memo → tasks): [voiceMemoVersion] is the HIGHEST memo contract this
     * daemon serves, and it serves every one below it too (0 = none) — a client uses the feature when the
     * value is at least its own [VoiceMemoLimits.VERSION]. [voiceMemoAgents] the organiser adapters it can launch
     * (`"claude"`, `"codex"`, …), in the daemon's order of preference; EMPTY is fine — the memo is then
     * transcribed only, and the to-dos are written by hand. [voiceMemoStatus] is a [VoiceMemoStatus] word for
     * the LOCAL transcription prerequisites; `ready` means the binaries and model files are in place — it is
     * not a promise that any agent's account is signed in. A client records when version and status allow it;
     * a status word it does not recognise reads as "not usable". ABSENT (older daemon) decodes to 0 / empty / "unknown".
     */
    val voiceMemoVersion: Int = 0,
    val voiceMemoAgents: List<String> = emptyList(),
    val voiceMemoStatus: String = "unknown",
    /**
     * Capability advertisement (docs/design/DOTS-SESSION-OBSERVABILITY.md): this daemon honours
     * [OpenSession.observeOnly], [ImportSession.observation] and [SetSessionObservation], persists read-only
     * bindings and refuses control requests on bound sessions server-side. ABSENT (older daemon) decodes to false:
     * the client shows no observation entry and never sends `observeOnly` (it would be silently ignored).
     */
    val supportsSessionObservationV1: Boolean = false,
    /**
     * Capability advertisement (voice input v2, see TranscriptRefine.kt): the [AgentKind] wire names whose one-shot
     * transcript refiner this daemon can launch right now, e.g. `["claude"]`. A LOCAL check — the CLI is present and
     * launchable — never a promise that its account is signed in. EMPTY is the ordinary answer on a machine without
     * one; ABSENT (older daemon) decodes to empty. Either way the phone sends no [TranscriptRefine] and its ✓ keeps
     * landing dictation in the composer.
     */
    val transcriptRefineAgents: List<String> = emptyList(),
    /**
     * Capability advertisement (lean history, docs/design/SLOW-LINK-RESILIENCE.md §6): this daemon honours
     * [ClientCaps.supportsImagePreviews] and [ClientCaps.supportsShortHistoryWindow] — previews with
     * [FetchImage], and history frames (first window AND older pages) bounded by bytes. ABSENT (older daemon)
     * decodes to false: its older-history pages are still up to a hundred full rows each, so a client must not
     * fetch several of them on its own to fill a short window.
     */
    val supportsLeanHistory: Boolean = false,
    /** Null = old daemon. "remote" = owner can request an idle, managed POSIX service update;
     *  "manual" = this install must retain its existing package-manager/developer update workflow. */
    val daemonUpdateMode: String? = null,
    /** New connections pause control while installation/restart is in progress. */
    val daemonUpdateInProgress: Boolean = false,
) : ToPhone

@Serializable
enum class ChatRole {
    @SerialName("user") USER,
    @SerialName("assistant") ASSISTANT,
    @SerialName("tool") TOOL,
}

/** One (question → answer) an AskUserQuestion resolved, reconstructed from a replayed transcript so a
 *  resumed/observed session shows the compact "answered" row instead of the raw tool JSON (issue #110).
 *  [question] is blank for a freeform reply. */
@Serializable
data class QuestionAnswer(val question: String, val answer: String)

/** One past message in a resumed session's transcript. [error] marks an assistant record that was a
 *  `<synthetic>` API-failure placeholder, not a real reply (issue #65) — clients render it as an error
 *  row; old clients ignore the flag and show the placeholder text as before.
 *  [ok]/[output] land on a sub-agent (Task/Agent) TOOL row only (issue #77): the completed run's
 *  outcome + capped final report, so a replayed transcript keeps the expandable card. Optional both
 *  ways — an old daemon omits them, an old client ignores them.
 *  [answers] lands on an AskUserQuestion TOOL row only (issue #110): the (question → answer) pairs the
 *  user picked, so a replayed transcript shows the same compact answered row the live path leaves
 *  behind instead of the raw questions JSON. Optional both ways — an old daemon omits it (the row falls
 *  back to a plain tool card), an old client ignores it. */
@Serializable
data class HistoryMessage(
    val role: ChatRole,
    val text: String,
    val tool: String? = null,
    val error: Boolean = false,
    val ok: Boolean? = null,
    val output: String? = null,
    val answers: List<QuestionAnswer>? = null,
    /** A Workflow TOOL row's run id (issue #106) — lets the replayed card bind to the
     *  [WorkflowRun] pushed separately via [WorkflowUpdate]. Trailing optional both ways:
     *  old daemons omit it (the card renders as a plain tool row), old clients ignore it. */
    val workflowRunId: String? = null,
    /** Images the row carried. On a USER row (issue #254): the prompt's attachments. On a TOOL row
     *  (issue #332): the images the tool's RESULT returned (a browser screenshot), downscaled by the
     *  daemon exactly like the live [ToolEvent.images]. The transcript stores them inline as
     *  base64 (`{"type":"image","source":{"type":"base64",…}}`) — whether they were pasted at the
     *  computer or uplinked by this daemon — so the phone can render the same turn the computer sees
     *  instead of a text-only (or entirely empty) bubble. Same [ImageData] shape the uplink
     *  [SendPrompt] uses, so the client decodes it with the code it already has. Trailing optional both
     *  ways: an old daemon omits the key (decodes to an empty list — today's text-only replay), an old
     *  client ignores it. Byte-capped by the replay budget, NOT by the sender — see [imagesTruncated]. */
    val images: List<ImageData> = emptyList(),
    /** True when the replay budget dropped some (or all) of this row's images to keep the `ConvoHistory`
     *  frame under the relay's 4 MiB cap — the client says so in place rather than silently showing
     *  fewer tiles than the computer has. Trailing optional both ways: old daemons omit it (false = no
     *  claim either way, which is what a daemon that never carried images means), old clients ignore it. */
    val imagesTruncated: Boolean = false,
    /** This row's transcript cursor — the source `.jsonl` line it was parsed from, the SAME numbering
     *  as [ConvoHistory.firstSeq]/[ConvoHistory.lastSeq]. Carried per row (issue #282) so the client can
     *  name a point in the history when it asks for a rewind/fork: [RewindSession.anchorSeq] is this
     *  value, and the daemon re-derives the row from disk and refuses on a mismatch rather than cutting
     *  at whatever now sits there. Trailing optional both ways: an old daemon omits it (the client sees
     *  null and hides the rewind entry entirely — the capability probe is the field's own absence), an
     *  old client ignores it. Null from any backend whose replay has no line-addressable transcript. */
    val seq: Long? = null,
    /** The transcript chain-entry uuid of this row — filled on USER rows only (issue #282), because a
     *  rewind anchor is always "this message of mine and everything after it". The daemon translates it
     *  into the CLI's `--resume-session-at` anchor (the row's own parentUuid) and never trusts the value
     *  blind: [RewindSession] carries uuid AND [seq], and both must still agree with the file. Trailing
     *  optional both ways: an old daemon omits it (no rewind entry, same probe as [seq]), an old client
     *  ignores it. Null on ASSISTANT/TOOL rows and on backends other than Claude. */
    val uuid: String? = null,
    /** Claude-generated continuation summary, not a user-authored prompt. Old peers ignore it. */
    val compactSummary: Boolean = false,
)

/**
 * daemon -> phone: the prior transcript of a resumed session, sent once after [SessionLive].
 *
 * Incremental reattach (issue #147) rides four TRAILING OPTIONALS — an old daemon omits them (a plain
 * full replay, exactly today's frame) and an old phone ignores them (and, since it never sends
 * [OpenSession.lastEventSeq], never receives a `delta = true` frame it couldn't interpret):
 *  - [lastSeq]: the daemon's transcript cursor after this replay (the source `.jsonl` line count at
 *    read time). The client stores it per session and echoes it back as [OpenSession.lastEventSeq] on
 *    the next reattach. Null = the daemon predates #147 (the client then never asks for a delta).
 *  - [firstSeq]: the cursor of the FIRST included message — the `beforeSeq` anchor a
 *    [FetchHistoryPage] uses to lazy-load older history. Null when the replay is empty.
 *  - [delta]: true = [messages] CONTINUE the client's transcript after the cursor it sent (append/merge
 *    at the tail — never a wipe/replace). Only ever true in reply to an open that carried a honorable
 *    lastEventSeq. false (default) keeps today's semantics: a full window that replaces/merges
 *    wholesale, and an EMPTY non-delta replay is still the daemon's explicit /clear wipe.
 *  - [hasMore]: messages older than [firstSeq] exist on disk — the client may offer "load earlier".
 */
@Serializable
@SerialName("pocket/history")
data class ConvoHistory(
    val convoId: String,
    val messages: List<HistoryMessage>,
    val lastSeq: Long? = null,
    val firstSeq: Long? = null,
    val delta: Boolean = false,
    val hasMore: Boolean = false,
    val diagnostic: DiagnosticContext? = null,
) : ToPhone

/**
 * phone -> daemon: lazy-load one page of history OLDER than [beforeSeq] (a [ConvoHistory.firstSeq] /
 * [ConvoHistoryPage.firstSeq] the client already holds) for a live conversation — the scroll-to-top
 * pagination behind the first screen's ~100-row window (issue #147). The reply is one
 * [ConvoHistoryPage], sent ONLY to the requesting client (never fanned out — other attached clients
 * didn't ask and would prepend rows they may already have). A daemon that predates this drops the
 * unknown frame (runCatching-at-decode); the client arms a reply deadline and stops offering the
 * load-earlier affordance. An old phone never sends it.
 */
@Serializable
@SerialName("pocket/history.page")
data class FetchHistoryPage(
    val convoId: String,
    val beforeSeq: Long,
    val limit: Int = 100,
) : ToDaemon

/**
 * daemon -> phone: one page of older history — [FetchHistoryPage]'s single reply. [messages] are the
 * newest `limit` rows strictly BEFORE the requested seq, in chronological order — the client PREPENDS
 * them. [firstSeq] anchors the next page; [hasMore] = rows older than that still exist. Same
 * frame-budget guard as [ConvoHistory] (a page can never blow the relay cap). An old phone drops the
 * unknown frame harmlessly; an old daemon never sends it.
 */
@Serializable
@SerialName("pocket/history.older")
data class ConvoHistoryPage(
    val convoId: String,
    val messages: List<HistoryMessage>,
    val firstSeq: Long? = null,
    val hasMore: Boolean = false,
) : ToPhone

// ── session rewind / fork (issue #282, docs/design/REWIND-FORK.md) ─────────────────────────────

/**
 * phone -> daemon: rewind or fork [convoId]'s session at one of its own past user messages.
 *
 * [anchorUuid] is the [HistoryMessage.uuid] of the USER row the person long-pressed and [anchorSeq] its
 * [HistoryMessage.seq]; together they mean "drop this message and everything after it". Both travel
 * because either alone can be stale: a uuid that moved lines, or a line whose occupant changed, must
 * fail loudly instead of cutting somewhere the user did not point at. The daemon re-reads the file,
 * requires uuid AND seq to agree, and only then translates the pair into the CLI's chain anchor (the
 * row's parentUuid — "keep up to my parent"). The client never sees or sends that translated anchor.
 *
 * [mode] is `"rewind"` or `"fork"` — the underlying launch is IDENTICAL (`--resume <sid>
 * --resume-session-at <anchor> --fork-session`), and the two differ only in how the ORIGINAL session is
 * then filed: a rewind's original folds away under [SessionSummary.rewindOf], a fork's stays in place
 * under [SessionSummary.forkedFrom]. A plain String rather than an enum, per this protocol's tolerant
 * wire-string convention: an unknown value from a newer client is refused with a reason instead of
 * failing the whole frame's decode.
 *
 * [dryRun] = true asks ONLY for the [RewindPreview] count ("N turns, M tool calls will be dropped") and
 * changes nothing; the confirmation sheet cannot be skipped, so the client always sends the dry run
 * first and the real one only after the person taps through. A NEW message type, wire-safe both ways:
 * an old daemon can't decode the unknown discriminator and silently DROPS the frame (its inbound
 * decodes are runCatching-wrapped; no reply ever comes) — but a client only reaches this at all when
 * the row carried [HistoryMessage.seq]/[HistoryMessage.uuid], which the same old daemon never sends.
 * An old phone never sends it.
 */
@Serializable
@SerialName("pocket/session.rewind")
data class RewindSession(
    val convoId: String,
    val anchorSeq: Long,
    val anchorUuid: String,
    val mode: String,
    val dryRun: Boolean = false,
) : ToDaemon

/**
 * daemon -> phone: the dry-run answer to a [RewindSession] with `dryRun = true` — what the cut would
 * cost, sent ONLY to the asking client.
 *
 * [dropTurns] counts the user turns that would leave the context (the anchor message included) and
 * [dropToolCalls] the tool calls in them, both counted on the MAIN chain exactly as the transcript
 * replay renders it — so the sheet's numbers match what the person can scroll back and see, rather
 * than a sub-agent-inflated total they have no way to check.
 *
 * [ok] = false means the cut is refused and [reason] says why in machine-readable form (`not_idle`,
 * `unsupported`, `stale`, `no_convo`, `first_message`, `bad_mode`); the counts are then meaningless and
 * the client shows the reason instead of the sheet. [reason] is null when [ok] is true. An old phone
 * drops the unknown frame harmlessly; an old daemon never sends it.
 */
@Serializable
@SerialName("pocket/session.rewindPreview")
data class RewindPreview(
    val convoId: String,
    val dropTurns: Int,
    val dropToolCalls: Int,
    val ok: Boolean,
    val reason: String? = null,
) : ToPhone

/**
 * daemon -> phone: the result of an executed [RewindSession] (`dryRun = false`), sent ONLY to the
 * asking client. [convoId] is the ORIGINAL conversation the request named, so a client can match the
 * answer even when the rewind failed and nothing new exists.
 *
 * On success [newConvoId] is the conversation the client should switch to. [newSessionId] is normally
 * NULL and that is not a failure: the branch is opened lazily, exactly like any other open, so the CLI
 * has not minted the forked session id yet — it arrives with the first turn's `SessionLive`, which is
 * also when the daemon journals the lineage that later fills [SessionSummary.forkedFrom]/[rewindOf].
 * Keeping it lazy is what makes "a fork is never implicit" true all the way down: back out without
 * typing and no transcript, no session row and no ledger entry were ever created. A daemon that DOES
 * know the id early (a future eager path) may fill it; clients must not require it.
 *
 * On failure [ok] = false with the same machine-readable [reason] vocabulary as [RewindPreview] plus
 * `launch_failed`, and NOTHING has changed — the original conversation is still the live one and the
 * client stays on it. Trailing optionals both ways; an old phone drops the unknown frame harmlessly.
 */
@Serializable
@SerialName("pocket/session.rewindDone")
data class RewindDone(
    val convoId: String,
    val ok: Boolean,
    val newConvoId: String? = null,
    val newSessionId: String? = null,
    val reason: String? = null,
) : ToPhone

/** The two [RewindSession.mode] values this daemon understands. Kept as strings on the wire (see
 *  [RewindSession.mode]); anything else is answered with [RewindRefusal.BAD_MODE]. */
object RewindMode {
    const val REWIND = "rewind"
    const val FORK = "fork"
}

/**
 * The `reason` vocabulary of [RewindPreview] / [RewindDone] — shared so the client branches on a value
 * instead of matching prose, and so a LATER daemon can add a reason without an older client rendering
 * it wrong: anything unrecognised must fall back to a generic "couldn't rewind" message.
 */
object RewindRefusal {
    /** The named conversation is not live here (idle-reaped, or the daemon restarted). */
    const val NO_CONVO = "no_convo"
    /** Not a plain Claude owner conversation: another backend (no truncated-resume support exists), or
     *  a bridge / guest / handoff-granted session, which must not branch someone else's work. */
    const val UNSUPPORTED = "unsupported"
    /** [RewindSession.mode] was neither [RewindMode.REWIND] nor [RewindMode.FORK]. */
    const val BAD_MODE = "bad_mode"
    /** A turn is executing, background work is running, an ask is unanswered, or a prompt is still
     *  queued — the session has to be at a standstill before its history can be cut. */
    const val NOT_IDLE = "not_idle"
    /** Something outside this daemon is writing the transcript right now (a terminal `claude --resume`). */
    const val EXTERNAL_WRITER = "external_writer"
    /** No transcript on disk for this session yet — nothing to branch from. */
    const val NO_TRANSCRIPT = "no_transcript"
    /** The (uuid, seq) pair no longer names the same row: the client's replay is out of date and must be
     *  reloaded before trying again. Never resolved to a nearby row — see [RewindSession]. */
    const val STALE = "stale"
    /** The anchor is the session's first message; cutting before it is a new session, not a rewind. */
    const val FIRST_MESSAGE = "first_message"
    /** The branch conversation could not be created. Nothing changed; the original is still live. */
    const val LAUNCH_FAILED = "launch_failed"
}

/** One slash command the composer can offer. [name] has no leading "/". */
@Serializable
data class SlashCommand(
    val name: String,
    val description: String = "",
    val argumentHint: String? = null,  // e.g. "<name>" / "[instructions]"; null = takes no arguments
    val source: CommandSource = CommandSource.BUILTIN,
)

/** Where a slash command was discovered — shown as a small tag in the composer menu. */
@Serializable
enum class CommandSource {
    @SerialName("builtin") BUILTIN,
    @SerialName("user") USER,       // ~/.claude/commands/*.md
    @SerialName("project") PROJECT, // <workdir>/.claude/commands/*.md
    @SerialName("skill") SKILL,     // ~/.claude/skills/<name>/ or <workdir>/.claude/skills/<name>/
}

/** daemon -> phone: the slash commands available to this conversation, sent after [SessionLive]. */
@Serializable
@SerialName("pocket/commands")
data class CommandList(val convoId: String, val commands: List<SlashCommand>) : ToPhone

// ── installed skills/plugins catalog (issue #132): the desktop browse page ──────────────────────

/**
 * phone -> daemon: request this machine's installed skills + plugins for the browse page (issue #132).
 * [workdir] additionally scans that project's `.claude/skills`; null = the user-level catalog only.
 * A NEW message type — wire-safe both ways: an old daemon can't decode the unknown discriminator and
 * silently DROPS the frame (its inbound decodes are runCatching-wrapped; no reply ever comes), so the
 * client arms a reply deadline and shows an "update the daemon" state; an old phone never sends it.
 */
@Serializable
@SerialName("pocket/skills.fetch")
data class FetchSkillCatalog(val workdir: String? = null) : ToDaemon

/** Where an installed skill was discovered. */
@Serializable
enum class SkillScope {
    @SerialName("user") USER,       // ~/.claude/skills/<name>/
    @SerialName("project") PROJECT, // <workdir>/.claude/skills/<name>/
}

/** One installed skill with browse-page detail — the composer autocomplete keeps the lighter
 *  [SlashCommand]. Every field beyond [name] is optional-with-default so the shape can grow
 *  tail-first without breaking older peers. */
@Serializable
data class SkillInfo(
    val name: String,
    val description: String = "",
    val scope: SkillScope = SkillScope.USER,
    /** The remaining top-level frontmatter scalars (argument-hint, allowed-tools, license, …) —
     *  [description] is surfaced separately and excluded here. */
    val meta: Map<String, String> = emptyMap(),
    /** SKILL.md body after the frontmatter, capped daemon-side (~4KB); [truncated] marks a longer original. */
    val excerpt: String = "",
    val truncated: Boolean = false,
    /** Absolute path of the skill directory on the daemon's machine (display only). */
    val path: String? = null,
)

/** One installed Claude Code plugin (`~/.claude/plugins`), manifest-derived. Everything beyond
 *  [name] is optional so a plugin with a missing or partial manifest still lists. */
@Serializable
data class PluginInfo(
    val name: String,
    val description: String = "",
    val version: String? = null,
    /** The marketplace half of the install ledger's "name@marketplace" key. */
    val marketplace: String? = null,
    /** The ledger's install scope, raw ("user" / "project"). */
    val scope: String? = null,
    val author: String? = null,
    val homepage: String? = null,
    /** Command names the plugin ships (manifest `commands`), no leading "/". */
    val commands: List<String> = emptyList(),
    /** README.md excerpt, capped like [SkillInfo.excerpt]. */
    val excerpt: String = "",
    val truncated: Boolean = false,
    /** The plugin's install directory on the daemon's machine (display only). */
    val path: String? = null,
)

/** daemon -> phone: the machine's installed skills + plugins — [FetchSkillCatalog]'s single reply. */
@Serializable
@SerialName("pocket/skills")
data class SkillCatalog(
    val skills: List<SkillInfo> = emptyList(),
    val plugins: List<PluginInfo> = emptyList(),
) : ToPhone

/**
 * daemon -> phone: the conversation's background jobs (backgrounded shells, sub-agents, monitors),
 * pushed whenever the set or any status changes. An empty list clears the in-chat indicator.
 */
@Serializable
@SerialName("pocket/jobs")
data class BackgroundJobs(val convoId: String, val jobs: List<BackgroundJob>) : ToPhone

/**
 * daemon -> phone: one Workflow run's full snapshot (issue #106), pushed on every state transition
 * (agent started/finished/failed, phase reached, run settled) and replayed once per finished run
 * when a session is resumed/reattached. Clients key runs by [WorkflowRun.runId] and reconcile
 * agents by index. Old phones drop the unknown frame — the chat keeps its plain Workflow tool row.
 */
@Serializable
@SerialName("pocket/workflow")
data class WorkflowUpdate(val convoId: String, val run: WorkflowRun) : ToPhone

/**
 * phone -> daemon: fetch ONE workflow agent's full prompt + return for the detail sheet — snapshots
 * only carry CLI-capped previews. The daemon reads the run's on-disk journal/transcript
 * (`subagents/workflows/<runId>/`) and answers with [WorkflowAgentDetail]. Old daemons drop the
 * unknown frame; the client's sheet then keeps showing the previews it already has.
 */
@Serializable
@SerialName("pocket/workflow.agent.fetch")
data class GetWorkflowAgentDetail(
    val convoId: String,
    val runId: String,
    val agentIndex: Int,
    val agentId: String? = null,
) : ToDaemon

/** daemon -> phone: the full prompt/result text for one workflow agent ([GetWorkflowAgentDetail]).
 *  Either side may be null when the on-disk record is gone (run dir cleaned) — the sheet keeps its
 *  previews. [result] is the agent's return value (pretty-printed when it was structured JSON). */
@Serializable
@SerialName("pocket/workflow.agent")
data class WorkflowAgentDetail(
    val convoId: String,
    val runId: String,
    val agentIndex: Int,
    val prompt: String? = null,
    val result: String? = null,
) : ToPhone

/** daemon -> phone: result of transcribing a voice capture. ok=false carries a user-facing [error]. */
@Serializable
@SerialName("pocket/transcript")
data class Transcript(
    val convoId: String,
    val captureId: String,
    val text: String = "",
    val ok: Boolean = true,
    val error: String? = null, // e.g. "whisper-cli not found — brew install whisper-cpp"
) : ToPhone

/**
 * daemon -> phone: a file upload settled — the single reply to a completed (failed, or refused)
 * [FileChunk] stream, mirroring [Transcript]. On success [path] is the landing path RELATIVE to the
 * session's cwd (`.ccpocket/inbox/<captureId>/<name>`, daemon-host separators) — the client references
 * it with the composer's `@`-token (the #75 mechanism) so the agent Reads the file by path; no new
 * daemon read surface is involved. [name] is the sanitized basename actually written (may differ from
 * [FileChunk.name] — clients display/reference THIS one). ok=false carries a user-facing [error] and
 * nothing was landed. A phone that predates this drops the unknown frame; a NEW phone that never gets
 * one (old daemon dropped the chunks) times out to its "update the computer's cc-pocket" state.
 */
@Serializable
@SerialName("pocket/file.uploaded")
data class FileUploaded(
    val convoId: String,
    val captureId: String,
    val ok: Boolean = true,
    val path: String? = null,
    val name: String? = null,
    val size: Long = 0,
    val error: String? = null,
) : ToPhone

/**
 * daemon -> phone: an in-flight [FileChunk] stream made progress — [receivedChunks] contiguous chunks
 * (0 until receivedChunks) and [receivedBytes] raw bytes are on the computer's disk.
 *
 * Why it exists: the phone's send() only QUEUES a chunk on the transport outbox, so "every chunk handed
 * over" happened long before the bytes crossed a phone uplink — a 100 MB video still had tens of MB in
 * flight when the old 20 s "last chunk → receipt" deadline expired, so large uploads failed every time.
 * These receipts let the phone (a) time out on lack of PROGRESS instead of wall-clock after the last
 * enqueue, (b) show real progress, and (c) bound how far it runs ahead of the computer. A phone that
 * predates this drops the unknown frame; a daemon that predates it never sends one, and the phone falls
 * back to a size-scaled deadline.
 */
@Serializable
@SerialName("pocket/file.progress")
data class FileUploadProgress(
    val convoId: String,
    val captureId: String,
    val receivedChunks: Int,
    val receivedBytes: Long,
) : ToPhone

/** Hard per-file cap for [FileChunk] uploads, enforced daemon-side (early, via [FileChunk.totalBytes],
 *  and again on actual bytes written) and pre-checked client-side at pick time. One shared constant so
 *  the attach sheet's "up to 200 MB" caption and the daemon's refusal can't drift. */
const val MAX_UPLOAD_BYTES: Long = 200L * 1024 * 1024

/** daemon -> phone: the result of a [RunShellCommand]. stdout/stderr are capped server-side. */
@Serializable
@SerialName("pocket/shell.result")
data class ShellResult(
    val convoId: String,
    val command: String,
    val exitCode: Int,
    val stdout: String = "",
    val stderr: String = "",
    val timedOut: Boolean = false,
    val denied: Boolean = false,   // approval denied (or timed out) → the command was not run
    val error: String? = null,     // a spawn/system error (e.g. bad workdir), distinct from a non-zero exit
) : ToPhone

/** daemon -> phone: reply to [ListSessionFiles]. Matched client-side on (workdir, sessionId). */
@Serializable
@SerialName("pocket/files")
data class SessionFiles(
    val workdir: String,
    val sessionId: String,
    val files: List<ChangedFile> = emptyList(),
    val error: String? = null, // transcript not found / unreadable — files is empty then
) : ToPhone

/** daemon -> phone: reply to [ListPathEntries] — the children under (workdir, subPath). Matched
 *  client-side on (workdir, subPath). [truncated] = more children than [ListPathEntries.limit] existed
 *  and the tail was dropped. On failure (subPath escaped the workdir / not a readable dir) [ok] is
 *  false, [error] carries why, and [entries] is empty.
 *
 *  [roots] (issue #176, trailing optional): the daemon machine's filesystem roots in native form
 *  ("/" on Unix; "C:\", "D:\" … on Windows), populated ONLY on an OWNER's reply to the "~" home-anchor
 *  listing (the #152 folder browser's opening request) — the picker's root switcher feeds off it, and
 *  browsing a chosen root then rides the ordinary [ListPathEntries] with that root as the workdir
 *  (validateWorkdir already accepts any absolute path). An old daemon never sets it, so a new app sees
 *  the default empty list and hides the switcher (the manual-path escape hatch still covers off-home);
 *  an old app ignores the unknown key (ignoreUnknownKeys). Guest replies never carry it — their "~"
 *  anchor is denied outright by GuestGuard and the router additionally gates on the owner. */
@Serializable
@SerialName("pocket/path.entries")
data class PathEntries(
    val workdir: String,
    val subPath: String,
    val entries: List<PathEntry> = emptyList(),
    val truncated: Boolean = false,
    val ok: Boolean = true,
    val error: String? = null,
    val roots: List<String> = emptyList(),
) : ToPhone

/**
 * daemon -> phone: reply to [ReadFile]. Exactly one of [text]/[base64] is set on success: text for
 * anything decodable as UTF-8, base64 for images and other binaries (office documents ride this
 * channel to the client's native viewer / share sheet — issues #67/#79, [mediaType] says what it
 * is). Text is capped server-side ([truncated] + [totalBytes] tell the phone it's looking at a
 * prefix); base64 payloads arrive whole or fail with [error] — a truncated docx is corrupt — so
 * one file still can't blow the 4 MiB relay frame.
 */
@Serializable
@SerialName("pocket/file.content")
data class FileContent(
    val workdir: String,
    val sessionId: String,
    val path: String,
    val ok: Boolean = true,
    val error: String? = null,     // not in the session's changed set / gone from disk / too large
    val text: String? = null,
    val base64: String? = null,
    val mediaType: String? = null, // e.g. "image/png" when base64 is set
    val truncated: Boolean = false,
    val totalBytes: Long = 0,
    val diagnostic: DiagnosticContext? = null,
) : ToPhone

/**
 * daemon -> phone: one piece of a chunked [ReadFile] reply (issue #134) — the read-direction mirror
 * of [FileChunk]. Sent ONLY when the request carried [ReadFile.allowChunks] and the file is a binary
 * payload (image/document/unknown-binary) over the single-frame cap; text stays capped single-frame
 * and small binaries keep riding one [FileContent]. Chunks arrive IN ORDER on the E2E channel,
 * identity-keyed like [FileContent] (workdir, sessionId, path); [mediaType]/[totalBytes] ride EVERY
 * chunk so reassembly stays stateless. Every chunk's [base64] encodes [READ_CHUNK_RAW_BYTES] raw
 * bytes (a multiple of 3) except the last, so the CONCATENATION of the base64 strings in idx order
 * is itself valid base64 of the whole file — the client needs no per-chunk decode. A failure
 * mid-stream arrives as a plain ok=false [FileContent] for the same identity, superseding the
 * partial. An OLD phone never receives these (it never sets allowChunks); if one ever leaks, the
 * unknown frame is dropped harmlessly.
 */
@Serializable
@SerialName("pocket/file.content.chunk")
data class FileContentChunk(
    val workdir: String,
    val sessionId: String,
    val path: String,
    val idx: Int,            // 0-based, contiguous
    val last: Boolean,       // true on the final chunk -> the client assembles + renders
    val base64: String,
    val mediaType: String? = null,
    val totalBytes: Long = 0,
    val diagnostic: DiagnosticContext? = null,
) : ToPhone

/** Hard total cap for a chunked [ReadFile] (issue #134) — generous for office documents while still
 *  bounding what one tap can pull across the relay. One shared constant so the daemon's refusal and
 *  any client-side caption can't drift. */
const val MAX_CHUNKED_READ_BYTES: Long = 50L * 1024 * 1024

/** Raw bytes per [FileContentChunk] (384 KiB -> 512 KiB of base64 per frame, comfortable margin under
 *  the relay's 4 MiB frame cap with JSON + E2E overhead). MUST stay a multiple of 3: that's what makes
 *  the per-chunk base64 strings concatenable without a decode (see [FileContentChunk]). */
const val READ_CHUNK_RAW_BYTES: Int = 384 * 1024

/**
 * daemon -> phone: reply to [ReadFileDiff]. [diff] is unified-diff text: `@@ -a,b +c,d @@` hunk
 * headers followed by ` `/`+`/`-`-prefixed lines, one hunk group per tool call in transcript
 * order (line numbers are as-of-that-edit; hunks are NOT merged across calls). Codex hunks may
 * carry `@@ -0,0 +0,0 @@` when the patch envelope had no line numbers. Capped server-side like
 * [FileContent] ([truncated] set when the tail was dropped).
 */
@Serializable
@SerialName("pocket/diff.content")
data class FileDiff(
    val workdir: String,
    val sessionId: String,
    val path: String,
    val ok: Boolean = true,
    val error: String? = null,  // not in the session's changed set / no line-level data in transcript
    val diff: String? = null,
    val adds: Int = 0,
    val dels: Int = 0,
    val truncated: Boolean = false,
) : ToPhone

// ---- folder-share (issue #115): OWNER-side replies — RETIRED (2026-10), 已下线，仅为兼容保留 ----

/** RETIRED (2026-10, folder sharing #115 removed) — 已下线，仅为兼容保留: a new daemon never sends it.
 *  daemon -> owner: the reply to [CreateShare]. On success [invite] carries the redeemable [ShareInvite]
 *  (the app renders it as a QR / copyable blob for the guest); on failure [error] says why (e.g. a phone
 *  pairing is mid-flight, bad path, relay offline). */
@Serializable
@SerialName("pocket/share.created")
data class ShareCreated(
    val ok: Boolean,
    val invite: ShareInvite? = null,
    val error: String? = null,
) : ToPhone

/** RETIRED (2026-10, folder sharing #115 removed) — 已下线，仅为兼容保留: a new daemon sends it only empty.
 *  daemon -> owner: the reply to [ListShares] — my active shares + their activity (the management page). */
@Serializable
@SerialName("pocket/share.listing")
data class ShareListing(val items: List<ShareInfo> = emptyList()) : ToPhone

/** RETIRED (2026-10, folder sharing #115 removed) — 已下线，仅为兼容保留: a new daemon never sends it.
 *  daemon -> owner: the reply to [RevokeShare]. [ok] false + [error] when the deviceId wasn't a share. */
@Serializable
@SerialName("pocket/share.revoked")
data class ShareRevoked(val deviceId: String, val ok: Boolean, val error: String? = null) : ToPhone

// ---- headless bridge control plane (issue #91 follow-up): OWNER-side replies ----

/**
 * daemon -> owner: the reply to [CreateBridge]. On failure [error] says why (duplicate name, non-absolute
 * workdir, relay offline, adapter wouldn't start).
 *
 * On success exactly ONE of these is set, and which one is the whole UX difference:
 *  - [credential]: an UNMANAGED bridge — hand this blob to an adapter you run yourself, before its short
 *    TTL lapses.
 *  - [runner]: a MANAGED bridge — the daemon already injected the credential into the process it started,
 *    so the ticket never leaves the machine and the owner has nothing to copy.
 */
@Serializable
@SerialName("pocket/bridge.created")
data class BridgeCreated(
    val ok: Boolean,
    val credential: BridgeCredential? = null,
    val error: String? = null,
    val runner: BridgeRunnerState? = null,
) : ToPhone

/** daemon -> owner: the reply to [ListBridges] — my bridges, their activity, and any managed runner. */
@Serializable
@SerialName("pocket/bridge.listing")
data class BridgeListing(val items: List<BridgeInfo> = emptyList()) : ToPhone

/** daemon -> owner: the reply to [RevokeBridge]. [ok] false + [error] when [name] wasn't a bridge. */
@Serializable
@SerialName("pocket/bridge.revoked")
data class BridgeRevoked(val name: String, val ok: Boolean, val error: String? = null) : ToPhone

/** daemon -> owner: the reply to [ConfigureBridgeRunner] / [ControlBridgeRunner] / [DetachBridgeRunner].
 *  [state] is the runner's state AFTER the request (null once detached). */
@Serializable
@SerialName("pocket/bridge.runner.status")
data class BridgeRunnerStatus(
    val name: String,
    val ok: Boolean,
    val error: String? = null,
    val state: BridgeRunnerState? = null,
) : ToPhone

/**
 * RETIRED (2026-10, folder sharing #115 removed) — 已下线，仅为兼容保留. Still SENT, once: when a new daemon retires
 * the guest credentials an older one left behind, a guest online at that moment gets this with [REASON_REVOKED],
 * so an old guest app shows "Access ended". Nothing else uses it.
 *
 * daemon -> GUEST (issue #115 follow-up): this device's folder share just ended — the precise "why"
 * behind the disconnect that follows, so the guest terminal can light "Access ended · revoked"
 * instead of a bare connection drop. [reason] is [REASON_REVOKED] (the owner cut it) or
 * [REASON_EXPIRED] (the share lapsed); render unknown future values as a generic ending.
 *
 * Delivery is BEST-EFFORT: the daemon seals it right BEFORE pruning the guest credential and asking
 * the relay to force-close the socket, so it can lose that race (or the guest can simply be offline).
 * The guest must still survive on the fallback path — credential dead → auth refused on reconnect →
 * generic "access ended". An OLD app drops the unknown frame (tolerant envelope decode) and keeps
 * today's disconnect-only behavior. New fields must be TRAILING OPTIONALS (wire compat).
 */
@Serializable
@SerialName("pocket/share.ended")
data class ShareEnded(
    val reason: String = REASON_REVOKED,
    /** owner's computer name for "%s ended this share" — the guest already learned it from the invite
     *  ([ShareInvite.ownerLabel]), so this leaks nothing new. Null = generic "the owner". */
    val ownerLabel: String? = null,
) : ToPhone {
    companion object {
        const val REASON_REVOKED = "revoked"
        const val REASON_EXPIRED = "expired"
    }
}

// ── scheduled tasks (issue #137): one-shot & simple-repeat prompts the daemon fires on its own clock ──
// Wire compat, all four directions:
//  - NEW app → OLD daemon: the daemon can't decode the unknown "t" and silently DROPS the frame (its
//    inbound decodes are runCatching-wrapped; no reply ever comes) — the client arms a reply deadline
//    and shows its "update the computer's cc-pocket" state instead of a spinner.
//  - OLD app → NEW daemon: an old app never sends pocket/schedule.*, so nothing changes for it.
//  - NEW daemon → OLD app: [ScheduleState] is only ever sent in reply to a schedule request, which an
//    old app never makes; if one ever leaks, the unknown frame is dropped harmlessly (tolerant decode).
//  - OLD daemon → NEW app: never sends these — silence is the client's only signal (the deadline above).
// Management plane: NOT admitted for restricted credentials — GuestCaps/BridgeCaps are whitelists, so
// every pocket/schedule.* frame is denied-by-default for a guest/bridge (pinned by their exhaustive tests).

/**
 * How a schedule repeats. Exactly ONE of the two fields is set (both null = one-shot, expressed by
 * [ScheduleCreate.repeat] being null instead):
 *  - [intervalMs]: fixed interval from the previous planned fire time (e.g. 24h = "daily at roughly
 *    the first run's time"), floor-guarded daemon-side ([MIN_SCHEDULE_INTERVAL_MS]);
 *  - [dailyAtMinute]: every day at this minute-of-day (0..1439) in the DAEMON HOST's local timezone —
 *    the daemon is the machine that fires, so its wall clock is the one that means anything.
 */
@Serializable
data class ScheduleRepeat(
    val intervalMs: Long? = null,
    val dailyAtMinute: Int? = null,
)

/**
 * client -> daemon: create one scheduled prompt delivery (issue #137). At [runAtMs] (epoch millis,
 * the FIRST fire for a repeating schedule) the daemon injects [prompt] into the target session —
 * resuming [resumeId] under [workdir] when set (the "限额重置后自动继续" case), else starting a fresh
 * session there — through the SAME open/queue path an interactive prompt takes (mid-turn sends queue
 * into the running turn; a session live in an outside terminal refuses and the miss is recorded).
 * The reply is one [ScheduleState] carrying the full updated list. Persisted on the daemon
 * (~/.cc-pocket/schedules.json): survives restarts; a fire missed while the daemon was down runs
 * late within its grace window, else is marked missed (one-shot) / skipped forward (repeat).
 */
@Serializable
@SerialName("pocket/schedule.create")
data class ScheduleCreate(
    val workdir: String,
    val prompt: String,
    val runAtMs: Long,
    val repeat: ScheduleRepeat? = null,
    val resumeId: String? = null,
    val agent: AgentKind = AgentKind.CLAUDE,
    val model: String? = null,
    val mode: PermissionMode = PermissionMode.DEFAULT,
    val label: String? = null, // short display name; null = the client renders the prompt preview
    // A1 (#137): a client-chosen id. When set (and free), the daemon ADOPTS it as the new schedule's
    // id, so the client can later cancel by an id it already holds — no wait for the ScheduleState
    // reply, no fragile "reverse-lookup by label + nextRunAtMs" (which the daemon's runAtMs=maxOf(...,now)
    // clamp breaks once the reset moment is in the past). Tail-optional: an OLD daemon ignores it and
    // mints its own UUID; an OLD app never sends it.
    val clientId: String? = null,
) : ToDaemon

/** client -> daemon: list this machine's schedules. Reply: one [ScheduleState]. */
@Serializable
@SerialName("pocket/schedule.list")
data object ScheduleList : ToDaemon

/** client -> daemon: delete schedule [id] (one-shot or repeating; a settled one-shot may also be
 *  cleared this way). Unknown ids are a no-op. Reply: one [ScheduleState] (the updated list). */
@Serializable
@SerialName("pocket/schedule.cancel")
data class ScheduleCancel(val id: String) : ToDaemon

/** One schedule as the client sees it. [nextRunAtMs] is the daemon's computed next fire (null = a
 *  one-shot that already settled — [lastOutcome] says how). [lastOutcome] is "ok", "missed", or a
 *  short user-facing error from the last fire attempt; null = never fired yet. Fields beyond [id]
 *  default so the shape can grow tail-first without breaking older peers. */
@Serializable
data class ScheduleInfo(
    val id: String,
    val workdir: String = "",
    val prompt: String = "",
    val repeat: ScheduleRepeat? = null,
    val resumeId: String? = null,
    val agent: AgentKind = AgentKind.CLAUDE,
    val label: String? = null,
    val nextRunAtMs: Long? = null,
    val lastRunAtMs: Long? = null,
    val lastOutcome: String? = null,
)

/** daemon -> client: the schedules truth — the single reply to every pocket/schedule.* request.
 *  [error] is a user-facing refusal of the request that prompted this reply (validation, bad
 *  workdir); the list still reflects the actual stored state alongside it (same contract as
 *  [PresetsState]). Never pushed unsolicited, so an old app can only ever see it by asking. */
@Serializable
@SerialName("pocket/schedule.state")
data class ScheduleState(
    val items: List<ScheduleInfo> = emptyList(),
    val error: String? = null,
) : ToPhone

/** Floor for [ScheduleRepeat.intervalMs], enforced daemon-side and mirrored by client forms so the
 *  two can't drift — a runaway sub-minute repeat would hammer sessions in a loop. */
const val MIN_SCHEDULE_INTERVAL_MS: Long = 60_000L

// ── client capability declaration ───────────────────────────────────────

/** The wire's frame ceiling: the relay's `MAX_FRAME` and the `maxFrameSize` every current transport
 *  configures. A client that can really receive a message this large says so in [ClientCaps.maxFrameBytes]. */
const val WIRE_MAX_FRAME_BYTES: Long = 4L * 1024 * 1024

/** What the daemon assumes a client accepts until it declares [ClientCaps.maxFrameBytes]: Apple's
 *  `NSURLSessionWebSocketTask.maximumMessageSize` default. Shipped iOS builds run a Ktor whose Darwin engine
 *  never applied our 4 MiB `maxFrameSize` (KTOR-6963, fixed in Ktor 3.3.2), so that 1 MiB is what actually
 *  bounded them — a bigger history replay dropped the phone's link on every reopen. Android and desktop
 *  builds could always take the full [WIRE_MAX_FRAME_BYTES]; until they declare it they just get the
 *  smaller windows too. */
const val LEGACY_CLIENT_MAX_FRAME_BYTES: Long = 1L * 1024 * 1024

/** client -> daemon, once right after connect: which OPTIONAL wire vocabulary this client build
 *  understands. Old builds decode an UNKNOWN enum value as a whole-Envelope failure and silently
 *  drop the frame (their PocketJson predates coerceInputValues) — so the daemon must NOT emit
 *  `agent:"opencode"` into lists an undeclared client will receive, or that client loses its whole
 *  session/project list. Until this frame arrives the daemon filters those rows out (claude/codex
 *  entries flow as always); an old daemon receiving this frame just drops it — additive both ways.
 *  [supportsAgents] carries wire names ("opencode"), so future AgentKind additions reuse the frame. */
@Serializable
@SerialName("pocket/client.caps")
data class ClientCaps(
    val supportsAgents: List<String> = emptyList(),
    // approval design M2 (trailing optional): the client decodes the new approval frames
    // (AuthorizedActionRecorded / PermissionRiskUpdated). The daemon must not send them to an
    // undeclared peer — an already-shipped client drops unknown frame types silently, but gating
    // here keeps the wire quiet and the contract explicit.
    val supportsApprovalV2: Boolean = false,
    val supportsDiagnostics: Boolean = false,
    // issue #362 (trailing optional): this connection decodes pocket/pins.state. The daemon never sends
    // that frame — not even a reply — to a connection that did not declare it, per connection.
    val supportsProjectPins: Boolean = false,
    // issue #360 (trailing optional): this connection decodes pocket/managed.state and pocket/managed.discovered.
    // The daemon never sends either — not even a reply — to a connection that did not declare it.
    val supportsManagedSessions: Boolean = false,
    // issue #380 live folding (trailing optional): this connection wants a RESULT frame for EVERY finished
    // tool (ok only — [ToolEvent.outcomeOnly]), not just sub-agents and image results. Undeclared
    // connections keep the START-only stream for ordinary tools.
    val supportsToolOutcomes: Boolean = false,
    /** Largest E2E-sealed WebSocket message this client can receive, in bytes. 0 (an old build never sends
     *  the field) = unknown, which the daemon treats as [LEGACY_CLIENT_MAX_FRAME_BYTES]; a build whose
     *  transport really accepts [WIRE_MAX_FRAME_BYTES] declares that and gets full-size history windows,
     *  tool images and file bodies. Declaring more than the transport takes is the iOS failure this exists
     *  to prevent, so the claim must track the Ktor engine it ships with. */
    val maxFrameBytes: Long = 0,
    // voice memo → tasks (trailing optional): this connection decodes pocket/memo.state. The daemon never
    // sends that frame — not even a reply — to a connection that did not declare it.
    val supportsVoiceMemo: Boolean = false,
    // read-only session observation (trailing optional): this connection decodes [SessionObservation] on session
    // rows, managed entries and SessionLive. The daemon leaves those fields null for a connection that did not
    // declare it (such a peer still gets the legacy `observing` + notice for a read-only open).
    val supportsSessionObservationV1: Boolean = false,
    // voice input v2 (trailing optional): this connection decodes pocket/transcript.refined. The daemon neither runs a
    // refine for, nor sends that frame to, a connection that did not declare it (see TranscriptRefine.kt).
    val supportsTranscriptRefine: Boolean = false,
    // lean history (trailing optional, docs/design/SLOW-LINK-RESILIENCE.md §6): this connection renders an
    // image whose [ImageData.ref] is set as a preview and fetches the full picture itself ([FetchImage]) when
    // the user opens it. The daemon sends previews only to a connection that declared this; everyone else
    // keeps the full-size thumbnails.
    val supportsImagePreviews: Boolean = false,
    // lean history (trailing optional): this connection pages older history ON ITS OWN when the window it
    // was given does not fill the screen, so the daemon may answer an open with a first window bounded by
    // bytes (the newest rows only, `hasMore = true`) and keep its older-history pages small. A client that
    // only pages when the reader scrolls to the top must NOT declare it: a window too short to scroll would
    // strand it there.
    val supportsShortHistoryWindow: Boolean = false,
    // Owner-only excerpts on directory and session listings.
    val supportsSessionProgress: Boolean = false,
) : ToDaemon

// ── agent model listing ─────────────────────────────────────────────────

/** phone -> daemon: run the auto-repair offered by [PocketError.repair] — reinstall the agent CLI so its
 *  missing files come back, after which the next prompt relaunches it clean. The daemon streams
 *  [AgentRepairProgress] back to the asking client. Only a client that renders the offer sends this; an
 *  old daemon drops the unknown frame (no repair, the manual reinstall path in the message still stands). */
@Serializable
@SerialName("pocket/agent.repair")
data class AgentRepairStart(
    val convoId: String,
    val agent: AgentKind = AgentKind.DSH,
) : ToDaemon

/** client -> daemon: fetch the model list for one backend from the Mac daemon. */
@Serializable
@SerialName("pocket/models.fetch")
data class FetchModels(
    val agent: AgentKind = AgentKind.CLAUDE, // default keeps older peers on Claude, like every agent field
    val workdir: String? = null,
    /**
     * The user pressed refresh: bypass the daemon's catalog reuse window and re-check the backend now (an
     * in-flight check is joined, never duplicated). Trailing + defaulted: an old daemon drops the unknown
     * key and answers as it always did; an old app never sends it. This is a Pairlet-side flag only — it is
     * NOT forwarded as a parameter of any backend RPC (Codex `model/list` has no such parameter).
     */
    val forceRefresh: Boolean = false,
    /**
     * Client-chosen correlation token, echoed verbatim as [ModelsList.requestId] on EVERY frame this request
     * produces (the Envelope id does not survive into the handler). A client that changed environment or
     * binding after sending drops frames whose token it no longer expects — `catalog.scope` alone cannot tell
     * a late A-answer from a fresh one on the same connection.
     *
     * Sending it also OPTS IN to the Codex two-frame delivery (cached rows flagged `catalog.refreshing`, then
     * the check's outcome). Without it the daemon assumes a client that reconciles capabilities from the
     * first frame it sees, and answers Codex with ONE frame — the check's result — exactly as older daemons
     * did. Trailing + defaulted: an old daemon drops the key; an old app never sends it.
     */
    val requestId: String? = null,
) : ToDaemon

/** daemon -> client: the model list for the requested backend.
 *  [models] is raw ids in the order the picker should present them.
 *  [error] is set when the daemon couldn't inspect the backend. */
@Serializable
@SerialName("pocket/models.list")
data class ModelsList(
    val agent: AgentKind = AgentKind.CLAUDE, // default keeps older peers on Claude, like every agent field
    val models: List<String> = emptyList(),
    val error: String? = null,
    /** #167: gateway model ids. Normally these are the authoritative `/v1/models` answer; when that
     *  endpoint fails, a new daemon may fall back to real ids observed in local Claude transcripts.
     *  [gatewayModelsSource] tells a new client which source produced the rows.
     *
     *  Trailing + defaulted, so the wire stays compatible both ways: an older daemon simply never
     *  sends it and the client falls back to its seed table (today's behaviour), while an older client
     *  ignores it. Empty means "no usable answer", never "the gateway has no models". */
    val gatewayModels: List<String> = emptyList(),
    /** `"gateway"` for `/v1/models`, `"history"` for transcript fallback, null for old daemon/no rows. */
    val gatewayModelsSource: String? = null,
    /** Backend-wide reasoning levels when they are not model-specific (Claude CLI's accepted levels). */
    val supportedEfforts: List<String> = emptyList(),
    /** Backend-native permission mode ids advertised by the installed CLI (e.g. Claude `"auto"`). */
    val permissionModes: List<String> = emptyList(),
    /** Per-model capabilities sourced from the installed backend's own cache/protocol. */
    val modelCapabilities: List<ModelCapabilities> = emptyList(),
    /**
     * The backend's permission-mode vocabulary as PRESET ROWS, daemon-advertised so the pickers stop
     * baking each backend's mode set into the App (PR #296 review: a codex CLI that adds/drops a preset
     * forced four UI sites through app-store review in lockstep with the daemon, and version skew showed
     * modes the backend rejects). Same two-way degradation as [gatewayModels]: trailing + defaulted, an
     * older daemon simply never sends it and the App falls back to its built-in table, an older App
     * ignores it. Empty means "not advertised" (→ fallback), never "this backend has no modes".
     */
    val modePresets: List<AgentModePreset> = emptyList(),
    /**
     * Whether this backend accepts a session-level extended-thinking toggle (Claude's `--thinking
     * enabled|disabled`, issue #345). The App shows its Thinking switch only when true — sending
     * [OpenSession.thinking] to a daemon that never advertised support would be silently dropped
     * (the field wouldn't exist there), showing "off" while the CLI still thinks. Trailing + defaulted
     * both ways, like [gatewayModels]: an older daemon never sends it (no switch shown), an older App
     * ignores it. False means "not advertised", never "thinking is impossible".
     */
    val supportsThinkingToggle: Boolean = false,
    /**
     * The backend's AGENT presets (issue #333; DeepSeek Harness `agentPreset.list`: standard / minimal /
     * PTC / creative / user-authored) — a THIRD axis next to [modePresets] (sandbox+approval) and
     * [models], chosen at session start via [OpenSession.agentPreset]. Same degradation contract as
     * [modePresets]: trailing + defaulted, an older daemon never sends it (the App shows no preset row),
     * an older App ignores it. Empty means "not advertised", never "this backend has no presets".
     */
    val agentPresets: List<AgentPresetInfo> = emptyList(),
    /**
     * Where [models]/[modelCapabilities] came from and how fresh they are (Codex catalog cache, 2026-10).
     * Null from an older daemon = "compatibility mode": the client shows the rows but cannot claim they were
     * confirmed against the current account, and must not persist them as a trusted catalog. Trailing +
     * defaulted both ways: an older app skips the unknown object.
     */
    val catalog: ModelCatalogMeta? = null,
    /** [FetchModels.requestId] echoed back, on the immediate frame AND on the final one; null when the request
     *  carried none (or from an older daemon). Trailing + defaulted. */
    val requestId: String? = null,
    /** Effective config/read model for this workdir, if resolved. A capability hint, never a model pin. */
    val configuredModel: String? = null,
    /** Accepts [STANDARD_SERVICE_TIER] to override a CLI configured for Fast. Old daemons filter it out. */
    val supportsStandardSpeed: Boolean = false,
) : ToPhone

/** Explicitly disable Fast. A missing serviceTier lets Codex inherit the thread or CLI settings. */
const val STANDARD_SERVICE_TIER = "default"

// ── model catalog provenance (Codex catalog cache, 2026-10) ──────────────────────────────────────────

/** [ModelCatalogMeta.source]: the installed CLI's `model/list` answered for a CONFIRMED signed-in account
 *  (`account/read` returned a ChatGPT account with an identity). The only source whose rows may be persisted
 *  as "this account's catalog". */
const val MODEL_CATALOG_SOURCE_DYNAMIC = "dynamic"

/** [ModelCatalogMeta.source]: `model/list` answered, but the account behind it could NOT be confirmed: the
 *  CLI reported an account without an identity (API-key or Bedrock accounts expose only their `type`), a
 *  ChatGPT account without an email, `account/read` failed, or the provider needs no OpenAI login. The rows
 *  are the CLI's answer for this install + provider, scoped by what IS known — never by a guessed identity. */
const val MODEL_CATALOG_SOURCE_DYNAMIC_UNCONFIRMED = "dynamic-unconfirmed"

/** [ModelCatalogMeta.source]: `model/list` answered, but the CLI reported no account at all — on codex-cli
 *  0.155.1 that call then serves the CLI's own BUILT-IN list without any error (probed 2026-10-05), so the
 *  rows are real CLI knowledge but not the account's catalog. */
const val MODEL_CATALOG_SOURCE_CLI_BUILTIN = "cli-builtin"

/** [ModelCatalogMeta.source]: parsed from the CLI's local `models_cache.json`; [ModelCatalogMeta.upstreamAt]
 *  carries that file's own `fetched_at` when present. */
const val MODEL_CATALOG_SOURCE_FILE = "file"

/** [ModelCatalogMeta.source]: a refresh FAILED and the previous successful result is being kept;
 *  [ModelsList.error] says why. */
const val MODEL_CATALOG_SOURCE_LAST_GOOD = "last-good"

/** [ModelCatalogMeta.source]: nothing could be read; the rows are Pairlet's own [CODEX_MODEL_IDS]. */
const val MODEL_CATALOG_SOURCE_BUILTIN = "builtin"

/**
 * Provenance of one [ModelsList]. Every field is optional/defaulted and [source] is a TOLERANT String (a
 * value only a newer daemon knows renders as "unknown source", never a decode failure).
 *
 * The three timestamps are deliberately distinct and must not be collapsed: [checkedAt] is when THIS daemon
 * last asked its source, [changedAt] when the semantic content last differed from the previous answer, and
 * [upstreamAt] when the source itself says the data was fetched from the vendor — null when the source does
 * not say (the app-server RPC does not). Re-reading an old file never advances [upstreamAt].
 */
@Serializable
data class ModelCatalogMeta(
    val source: String = "",
    /**
     * Opaque, non-reversible marker of the environment the rows belong to (daemon-minted: a hash over the
     * CLI's reported account type/plan/identity, the CLI build, and the effective `model_provider`/`profile`
     * as Codex resolves them for the request's workdir — never a token, never an email in clear).
     * A client keys its persisted cache on it next to the binding identity; a different value means a
     * different Codex environment, whose old rows are a preview at best. Null = the daemon could not scope
     * the rows (built-in fallback).
     */
    val scope: String? = null,
    /** Hash of the normalised semantic content (ids, names, visibility, order, efforts, tiers, upgrade hints).
     *  Equal versions mean "nothing changed": clients update the check time and leave selection/scroll alone. */
    val contentVersion: String? = null,
    val checkedAt: Long? = null,
    val changedAt: Long? = null,
    val upstreamAt: Long? = null,
    /** True on an IMMEDIATE answer from the daemon's cache while a background check is still running for the
     *  same request; a second [ModelsList] with `refreshing=false` follows (success, unchanged or failed). */
    val refreshing: Boolean = false,
    /** The CLI build the rows were read from, when known (a version change invalidates client caches). */
    val cliVersion: String? = null,
)

/**
 * One advertised agent-preset row (issue #333). [id] is the backend's own stable key (the exact value
 * [OpenSession.agentPreset] sends back); [label]/[detail] are display copy the daemon takes from the
 * backend verbatim — the App renders them as-is, so a preset it has never heard of still shows up
 * readable. [custom] marks a user-authored preset (found in the backend's own preset directory) as
 * opposed to a shipped one; [recommended] marks the backend's default. All fields but [id] default, so
 * a future field is a trailing optional and a sparse row still decodes.
 */
@Serializable
data class AgentPresetInfo(
    val id: String,
    val label: String = id,
    val detail: String? = null,
    val custom: Boolean = false,
    val recommended: Boolean = false,
)

/**
 * One advertised permission-mode preset row. [mode] deliberately stays within the existing
 * [PermissionMode] enum — a NEW enum value would hard-fail the whole Envelope on already-shipped peers
 * (the AgentKind lesson), so future backend modes must map onto one of the four wire values; what this
 * type lets the daemon move without an App release is the SET (count/order), [danger]/[recommended]
 * emphasis, and the copy fallback. [id] is the stable semantic key the App maps to localized copy
 * ("cautious"/"balanced"/"autonomous"/"full"); for an id the App doesn't know it renders [label]/[detail]
 * verbatim — a new preset degrades to plain English, never to invisible or wrongly-localized.
 */
@Serializable
data class AgentModePreset(
    // defaulted so coerceInputValues can rescue a FUTURE unknown mode value as a Default-mode row
    // (danger/label intact) instead of hard-failing the whole ModelsList Envelope on shipped phones
    val mode: PermissionMode = PermissionMode.DEFAULT,
    val id: String,
    val label: String,
    val detail: String? = null,
    val danger: Boolean = false,
    val recommended: Boolean = false,
)

/** One model's dynamic reasoning and service-tier capability. Unknown/older peers ignore this whole field. */
@Serializable
data class ModelCapabilities(
    val model: String,
    val reasoningEfforts: List<String> = emptyList(),
    val defaultReasoningEffort: String? = null,
    val serviceTiers: List<ModelServiceTier> = emptyList(),
    // ── Codex catalog cache (2026-10): display/visibility facts keyed by the EXECUTION id [model]. All trailing
    //    + defaulted; an older peer ignores them and a sparse row still decodes. ──
    /** Human display name (Codex `displayName`); null = show [model]. Never used to build an execution id. */
    val displayName: String? = null,
    /** Hidden from the default picker upstream. Hidden rows stay OUT of [ModelsList.models] but are kept here so
     *  a saved/active id that the vendor since hid can still be recognised and explained. */
    val hidden: Boolean = false,
    /** The backend's own default row (Codex `isDefault`). Informational — never substituted for a null choice. */
    val isDefault: Boolean = false,
    /** Upstream's suggested successor (Codex `upgrade` / `upgradeInfo.model`). A HINT: the row stays selectable
     *  and nothing migrates automatically. */
    val upgradeTo: String? = null,
    /** Catalog default service tier id for this model, when the backend declares one. */
    val defaultServiceTier: String? = null,
)

/** A selectable backend service tier. For Codex 0.145.0, `priority` is displayed as “Fast”. */
@Serializable
data class ModelServiceTier(
    val id: String,
    val name: String = id,
    val description: String? = null,
)

// ===========================================================================
//  control plane  <->  relay   (ToRelay; carried in Envelope{to=RELAY} TEXT frames)
//
//  The relay parses ONLY these. App content travels as opaque, end-to-end
//  encrypted BINARY frames the relay forwards without decoding (zero-knowledge).
//  All byte-valued fields below are base64url(no-pad) of raw bytes.
// ===========================================================================

@Serializable
enum class Role {
    @SerialName("daemon") DAEMON,
    @SerialName("device") DEVICE,
}

// ---- daemon login: signed-challenge over its Ed25519 static key ----

/** daemon -> relay: opening claim. accountId MUST equal base32(sha256(ed25519Pub)). */
@Serializable
@SerialName("pocket/daemon.hello")
data class DaemonHello(val accountId: String, val ed25519Pub: String, val protoV: Int = 1) : ToRelay

/** The [DaemonHello.protoV] from which a daemon understands headless bridge devices (issue #91).
 *  The relay replays a headless [DevicePaired] ONLY to daemons at or above this version: an older
 *  daemon has no bridges store, would file the announced key into its full-power device allow-list,
 *  and a bridge credential would silently escalate to a complete device on downgrade. */
const val PROTO_V_HEADLESS: Int = 2

/** The [Attached.relayProtoV] from which a RELAY understands [NotifyPush.deviceId] — a push aimed at ONE
 *  device instead of the account's interactive fan-out (SESSION-HANDOFF-IMPLEMENTATION-REVIEW §3.4).
 *
 *  The daemon MUST gate the offer push on this: an older relay silently ignores the unknown `deviceId`
 *  key and falls back to the ACCOUNT-level fan-out, which would deliver the collaborator's offer alert to
 *  the OWNER's own phone. Not sending at all is the honest degradation — the recipient still discovers the
 *  offer on its next connect/foreground pull.
 *
 *  The offer push went with session handoff (RETIRED 2026-10, 已下线，仅为兼容保留): a new daemon sends no
 *  targeted push; the constant stays for the relay's capability level and the daemon's defensive write gate. */
const val PROTO_V_TARGETED_PUSH: Int = 3

/** The [Attached.relayProtoV] from which a relay sends [DeviceReplayComplete] after the complete
 * attach-time device snapshot. New daemons use this barrier instead of guessing that a replay has
 * settled after a wall-clock delay. */
const val PROTO_V_ATTACH_REPLAY_COMPLETE: Int = 4

/** The [Attached.relayProtoV] from which a relay ACKNOWLEDGES push registration: every [RegisterPush]
 *  that carries a [RegisterPush.requestId] is answered with a [PushRegistrationResult] naming that id.
 *
 *  Before this there was no receipt at all — the device queued the frame, called itself registered, and
 *  a relay-side store failure (or a row that no longer existed) left the account silently push-less
 *  forever. A client MUST gate "wait for the verdict" on this version: against an older relay no answer
 *  is ever coming, so waiting would mean retrying until the budget is gone. Absent (0) = degrade to
 *  "written, unconfirmed" and re-confirm once the relay announces this. */
const val PROTO_V_PUSH_ACK: Int = 5

/** relay -> daemon: a single-use nonce to sign (bound to this socket, short TTL). */
@Serializable
@SerialName("pocket/challenge")
data class Challenge(val nonce: String, val serverTimeMs: Long) : ToRelay

/** daemon -> relay: Ed25519 signature over "ccpocket/daemon-auth/v1"|0x00|accountId|nonce. */
@Serializable
@SerialName("pocket/daemon.auth")
data class DaemonAuth(val sig: String) : ToRelay

// ---- device login: bearer credential issued at pairing ----

/** device -> relay: opening claim. secret is checked against stored sha256(secret). */
@Serializable
@SerialName("pocket/device.hello")
data class DeviceHello(val deviceId: String, val secret: String, val protoV: Int = 1) : ToRelay

// ---- handshake result ----

/** relay -> peer: authenticated and bound to accountId; binary data plane is now live.
 *
 *  [relayProtoV] is the RELAY's own capability level — the mirror of [DaemonHello.protoV], which only ever
 *  travelled daemon→relay. 0 = "this relay predates capability announcement" (an old relay simply omits the
 *  key), so every feature gated on it fails CLOSED. See [PROTO_V_TARGETED_PUSH]. */
@Serializable
@SerialName("pocket/attached")
data class Attached(val role: Role, val accountId: String, val relayProtoV: Int = 0,
    val connectionId: DiagnosticId? = null, val peerConnectionId: DiagnosticId? = null) : ToRelay

/** relay -> peer: auth/handshake failed; the relay closes the socket after this. */
@Serializable
@SerialName("pocket/auth.error")
data class AuthError(val code: String, val message: String? = null) : ToRelay

// ---- pairing (only an authenticated daemon may mint) ----

/** daemon -> relay: mint a short-lived, single-use pairing ticket. Carries the daemon's E2E public
 *  key so the relay can serve it to a phone that pairs by short code — which is every interactive pairing
 *  today: the daemon's QR encodes only that code, so the phone pins the key this relay hands it.
 *  [headless] (issue #91) is the AUTHORITATIVE bridge marker: the MINTING daemon knows whether it is
 *  issuing a bridge ticket, so the relay stamps the flag onto the ticket and later onto the redeemed
 *  device — never trusting the redeeming client's self-declared [PairRedeem.headless]. Old daemons omit
 *  it (mint a phone ticket, as before); old relays ignore it (the device then rides PairRedeem.headless,
 *  which is why that field remains).
 *
 *  [collaborator] is the SAME authoritative-at-mint idea for a Collaborator Link inbox
 *  (SESSION-HANDOFF-IMPLEMENTATION-REVIEW §3.4). A collaborator credential is minted headless — it must
 *  never count as "a person is watching this account" nor receive the owner's session pushes — but unlike a
 *  bridge it IS a phone in someone's pocket, so the relay must let it register its own push token and be
 *  addressed by [NotifyPush.deviceId]. Two orthogonal markers, not one three-valued one: `headless` keeps
 *  meaning "invisible to presence / excluded from the account fan-out" for both, and `collaborator` only
 *  re-opens the two doors an inbox needs. An old relay ignores the key → the link still works, just with no
 *  offer push (the daemon's capability gate refuses to send one anyway).
 *
 *  The Collaborator Link is RETIRED (2026-10, 已下线). The [collaborator] marker itself is NOT: the #367
 *  execution-link mint still sets it, so it stays a live field under its historical name. */
@Serializable
@SerialName("pocket/pair.begin")
data class PairBegin(
    val e2ePub: String,
    val headless: Boolean = false,
    val collaborator: Boolean = false,
) : ToRelay

/** relay -> daemon: the raw ticket plus a short 6-digit code to scan or type on the phone. A current relay
 *  issues the code only for an interactive pairing (no [PairBegin.headless] / [PairBegin.collaborator]
 *  marker) and sends an empty [code] otherwise; restricted mints never read it. */
@Serializable
@SerialName("pocket/pair.ticket")
data class PairTicket(val ticket: String, val expiresInSec: Int, val code: String) : ToRelay

/** relay -> daemon: a device redeemed a ticket. [devicePubKey] is the daemon's only source for that key:
 *  it allow-lists the key on this announce when one of its own (unexpired) interactive tickets is still
 *  armed (the first handshake also tries that ticket as a PSK, though an owner device may complete it
 *  without, #161). The relay minted the ticket and supplies the key, so this trusts the relay; owners
 *  verify afterwards by comparing pairing fingerprints. */
@Serializable
@SerialName("pocket/device.paired")
data class DevicePaired(val deviceId: String, val devicePubKey: String) : ToRelay

/** relay -> daemon: the attach-time [DevicePaired] snapshot is complete. Reconciliation MUST happen
 * only after this marker; a missing marker means the snapshot is incomplete and local devices must be
 * retained. This is a control-plane barrier, not a device pairing event. */
@Serializable
@SerialName("pocket/device.replayComplete")
data object DeviceReplayComplete : ToRelay

/** daemon -> relay: revoke a device; the relay marks it revoked and force-closes its socket. */
@Serializable
@SerialName("pocket/device.revoke")
data class RevokeDevice(val deviceId: String) : ToRelay

/** relay -> daemon: a device was just revoked — prune it from the local paired allow-list NOW. Without
 *  this the direct-LAN gate (which trusts that list) would keep honoring a revoked device's key until
 *  the next attach-replay reconcile. Older daemons ignore the unknown frame (replay covers them). */
@Serializable
@SerialName("pocket/device.revoked")
data class DeviceRevoked(val deviceId: String) : ToRelay

/** relay -> peer: the other end's online/offline transition. */
@Serializable
@SerialName("pocket/peer.presence")
data class PeerPresence(val online: Boolean, val connectionId: DiagnosticId? = null) : ToRelay

/** peer -> relay: application-level liveness probe. The relay echoes [Pong] with the same [ts].
 *  Getting the echo proves the relay *application* (not merely the TCP socket) is alive — this
 *  catches half-open/zombie links that the transport's TCP ping cannot. */
@Serializable
@SerialName("pocket/ping")
data class Ping(val ts: Long) : ToRelay

/** relay -> peer: echo of a [Ping]. */
@Serializable
@SerialName("pocket/pong")
data class Pong(val ts: Long) : ToRelay

// ---- push notifications (wake an offline phone via APNs/FCM) ----

/**
 * device -> relay: register (or refresh) this device's push token so the relay can wake it while its
 * socket is offline. [platform] selects the relay-side sender — "apns"/"apns_sandbox" (iOS, by build
 * env) or "fcm" (Android via Firebase); future domestic-vendor channels ("xiaomi"/"huawei"/…) slot in
 * here. An empty [token] de-registers (the user turned notifications off). Re-sent on every reconnect.
 *
 * [requestId] opts this registration into a RECEIPT: a relay at [PROTO_V_PUSH_ACK] or above answers with
 * a [PushRegistrationResult] carrying the same id, so the device learns whether the token actually landed
 * instead of assuming it did. Absent (the original wire shape, and every frame an old client sends) = the
 * relay stores as before and stays silent; `null` is never encoded (explicitNulls=false), so an old
 * relay's parse and an old client's bytes are both untouched.
 */
@Serializable
@SerialName("pocket/push.register")
data class RegisterPush(val platform: String, val token: String, val requestId: String? = null) : ToRelay

/** The verdict for ONE [RegisterPush]. Deliberately coarse: the device only ever decides between
 *  "confirmed", "stop asking" and "try again", and a finer vocabulary would tempt the relay into
 *  narrating its storage layer to a client that cannot act on it. */
@Serializable
enum class PushRegistrationOutcome {
    /** The token is now stored for this device. */
    @SerialName("stored") STORED,
    /** The registration carried a blank token and the device is now de-registered. */
    @SerialName("cleared") CLEARED,
    /** This identity may not register (or the request was malformed) — retrying cannot help. */
    @SerialName("rejected") REJECTED,
    /** The relay tried and could not store it — retrying later may help. */
    @SerialName("failed") FAILED,
}

/**
 * relay -> device: the verdict for ONE [RegisterPush] that carried a [RegisterPush.requestId].
 *
 * [requestId] echoes the request's id verbatim; a device MUST ignore a result whose id it does not
 * recognize (a receipt for a superseded attempt must never confirm the current one). [code] is a
 * fixed, closed vocabulary — "forbidden" (this identity may not register), "no_device" (the row is
 * gone), "store_failed" (storage raised), "bad_request" (blank platform / oversized token) — and
 * carries NOTHING else: no exception text, no SQL, and never the token.
 */
@Serializable
@SerialName("pocket/push.register.result")
data class PushRegistrationResult(
    val requestId: String,
    val result: PushRegistrationOutcome,
    val code: String? = null,
) : ToRelay

/**
 * daemon -> relay: a notify-worthy event happened (a turn finished). The relay pushes [title]/[body]
 * to the account's registered tokens ONLY if no device socket is live. Unlike the opaque data plane,
 * this label is cleartext to the relay by design — it becomes the lock-screen alert text.
 *
 * [workdir]/[sessionId] (nullable for wire-compat with older daemons) ride along as routing data so a
 * tapped notification can deep-link straight into that session — they travel as APNs custom keys / FCM
 * data, not in the visible alert text.
 */
@Serializable
@SerialName("pocket/push.notify")
data class NotifyPush(
    val title: String,
    val body: String,
    val workdir: String? = null,
    val sessionId: String? = null,
    // issue #91: an [urgent] notify (a bridge conversation needs the OWNER's approval) is pushed even
    // when an interactive device socket is live — unlike an ordinary turn-complete, the ask is NOT on
    // the data plane of whatever conversation that phone is viewing, so suppressing it would strand the
    // approval until it times out to deny. Old relays ignore the field (they gate on deviceCount==0 as
    // before → an online-but-elsewhere phone misses it, degrading to the timeout).
    val urgent: Boolean = false,
    /**
     * TARGETED delivery (§3.4): non-null = send ONLY to this device (which the relay verifies belongs to
     * this account), gated on THAT device's own liveness rather than the account's interactive socket
     * count. This is how a Collaborator Link inbox — deliberately excluded from the account fan-out — is
     * reachable at all.
     *
     * DANGEROUS ON AN OLD RELAY: it ignores the unknown key and fans out to the ACCOUNT, i.e. the owner's
     * own phone. Senders MUST gate on [PROTO_V_TARGETED_PUSH] from [Attached.relayProtoV] and simply not
     * send when it is absent.
     *
     * RETIRED with session handoff (2026-10, 已下线，仅为兼容保留): a new daemon never sets it.
     */
    val deviceId: String? = null,
    /**
     * RETIRED with session handoff (2026-10, 已下线，仅为兼容保留): a new daemon never sets it.
     *
     * Routing for a targeted OFFER push (§3.4): the opaque handoff id, and nothing else. It deep-links the
     * woken app into its offer inbox (`ccpocket://handoff?id=…`) where the real, END-TO-END-ENCRYPTED offer
     * is pulled with `ListHandoffs()`. Deliberately carried INSTEAD of [workdir]/[sessionId], which are
     * cleartext to the relay and would leak the initiator's project path.
     */
    val handoffId: String? = null,
    /** §18.2 P2-4: notification CATEGORY hint ("approval" | null=turn-complete). Lets the phone route to
     * a dedicated notification channel (own sound/vibration) and iOS set a category — content stays as
     * minimized as ever (no command/file/diff rides any push). Old relays ignore the unknown key. */
    val kind: String? = null,
) : ToRelay

// ---- pairing redeem (REST DTOs over POST /v1/pair/redeem; not Frames) ----

/** device -> relay (HTTP body): redeem a scanned ticket, registering its X25519 static pubkey.
 *  [headless] is a LEGACY / fallback hint (issue #91): a NEW relay ignores it and derives the
 *  authoritative bridge marker from the TICKET (stamped by the minting daemon via [PairBegin.headless]),
 *  so a client that redeems a bridge ticket while lying `headless=false` cannot escape the relay-side
 *  presence/push/replay handling. The field is only consulted by an OLD relay that predates ticket-side
 *  marking. Either way the daemon enforces the capability restriction independently, anchored to the
 *  pairing ticket. */
@Serializable
data class PairRedeem(val ticket: String, val devicePubKey: String, val headless: Boolean = false)

/** relay -> device (HTTP body): the issued device credential + the account it is bound to. */
@Serializable
data class PairCredential(val deviceId: String, val credential: String, val accountId: String)

/** device -> relay (HTTP body): resolve a short pairing code typed by the user. */
@Serializable
data class PairCodeResolve(val code: String)

/** relay -> device (HTTP body): the pairing payload behind a code (relay is the one being asked). */
@Serializable
data class PairCodePayload(val accountId: String, val daemonPub: String, val ticket: String)
