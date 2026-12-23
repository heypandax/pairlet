package dev.ccpocket.app.data

import dev.ccpocket.app.telemetry.ProductFeature
import dev.ccpocket.app.telemetry.ProductFeatures
import dev.ccpocket.app.telemetry.Coverage
import dev.ccpocket.app.telemetry.ProductOutcome
import dev.ccpocket.app.telemetry.ProductResult
import dev.ccpocket.protocol.HistoryComplete
import dev.ccpocket.protocol.HistoryApplied
import dev.ccpocket.protocol.PocketJson

import dev.ccpocket.observability.OperationTrace
import dev.ccpocket.observability.Outcome
import dev.ccpocket.observability.ResultQuality
import dev.ccpocket.observability.Diagnostics
import dev.ccpocket.observability.ErrorPath
import dev.ccpocket.observability.ErrorCode
import dev.ccpocket.observability.Stage as DiagnosticStage
import dev.ccpocket.observability.SafeMetrics

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import dev.ccpocket.app.APP_VERSION
import dev.ccpocket.app.epochMillis
import dev.ccpocket.app.AppUpdateRoute
import dev.ccpocket.app.appUpdateRoute
import dev.ccpocket.app.update.VersionStatus
import dev.ccpocket.app.net.DirectE2EConnection
import dev.ccpocket.app.net.DirectUnreachableException
import dev.ccpocket.app.net.DirectEligibility
import dev.ccpocket.app.net.NetworkSnapshot
import dev.ccpocket.app.net.directEligibility
import dev.ccpocket.app.net.RepathController
import dev.ccpocket.app.net.RepathTrigger
import dev.ccpocket.app.net.tcpReachable
import dev.ccpocket.app.net.localNetworkSnapshot
import dev.ccpocket.app.net.RelayAuthException
import dev.ccpocket.app.net.DeadLinkException
import dev.ccpocket.app.net.DepositOutcome
import dev.ccpocket.app.net.RelayControlDial
import dev.ccpocket.app.net.RelayE2EConnection
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import dev.ccpocket.app.pairing.BindingRole
import dev.ccpocket.app.pairing.IncomingLink
import dev.ccpocket.app.pairing.PairFailure
import dev.ccpocket.app.pairing.PairedDaemon
import dev.ccpocket.app.pairing.Pairing
import dev.ccpocket.app.pairing.classifyPairFailure
import dev.ccpocket.app.pairing.parseIncomingLink
import dev.ccpocket.app.pairing.wireReason
import dev.ccpocket.app.push.FailReason
import dev.ccpocket.app.push.PairingKey
import dev.ccpocket.app.push.PairingLink
import dev.ccpocket.app.push.PushDismissal
import dev.ccpocket.app.push.PushRegistrar
import dev.ccpocket.app.push.PushUiStatus
import dev.ccpocket.app.push.PushTokens
import dev.ccpocket.app.push.SubmitOutcome
import dev.ccpocket.app.push.TriggerReason
import dev.ccpocket.app.lock.AppLockController
import dev.ccpocket.app.lock.createBiometrics
import dev.ccpocket.app.theme.AccentTheme
import dev.ccpocket.app.theme.ThemeMode
import dev.ccpocket.app.ui.sameDirPath
import dev.ccpocket.app.ui.appendVoiceTranscript
import dev.ccpocket.app.secure.SecureStore
import dev.ccpocket.app.telemetry.TelEvent
import dev.ccpocket.app.telemetry.TelKey
import dev.ccpocket.app.telemetry.Telemetry
import dev.ccpocket.protocol.AskWithdrawn
import dev.ccpocket.protocol.AskWithdrawnReason
import dev.ccpocket.protocol.AssistantChunk
import dev.ccpocket.protocol.Attached
import dev.ccpocket.protocol.AuthError
import dev.ccpocket.protocol.BackgroundJob
import dev.ccpocket.protocol.GetWorkflowAgentDetail
import dev.ccpocket.protocol.BackgroundJobs
import dev.ccpocket.protocol.ChangedFile
import dev.ccpocket.protocol.AddWorktree
import dev.ccpocket.protocol.FetchGitStatus
import dev.ccpocket.protocol.GIT_OPS
import dev.ccpocket.protocol.GIT_OP_FETCH
import dev.ccpocket.protocol.GIT_OP_REVERT
import dev.ccpocket.protocol.GIT_OP_WORKTREE_ADD
import dev.ccpocket.protocol.GIT_OP_WORKTREE_REMOVE
import dev.ccpocket.protocol.GIT_TWO_STEP_OPS
import dev.ccpocket.protocol.GitAction
import dev.ccpocket.protocol.GitActionPreview
import dev.ccpocket.protocol.GitActionResult
import dev.ccpocket.protocol.GitDiff
import dev.ccpocket.protocol.GitStatus
import dev.ccpocket.protocol.ListWorktrees
import dev.ccpocket.protocol.ReadGitDiff
import dev.ccpocket.protocol.RemoveWorktree
import dev.ccpocket.protocol.WorktreeList
import dev.ccpocket.protocol.CLAUDE_QUOTA_NO_TOKEN
import dev.ccpocket.protocol.CLAUDE_QUOTA_OK
import dev.ccpocket.protocol.ClaudeQuota
import dev.ccpocket.protocol.ClaudeQuotaGet
import dev.ccpocket.protocol.ClearAllowRule
import dev.ccpocket.protocol.CloseSession
import dev.ccpocket.protocol.AccessTier
import dev.ccpocket.protocol.BridgeCreated
import dev.ccpocket.protocol.BridgeCredential
import dev.ccpocket.protocol.BridgeInfo
import dev.ccpocket.protocol.BridgeListing
import dev.ccpocket.protocol.BridgeRevoked
import dev.ccpocket.protocol.BridgeRunnerSpec
import dev.ccpocket.protocol.BridgeRunnerStatus
import dev.ccpocket.protocol.ConfigureBridgeRunner
import dev.ccpocket.protocol.ControlBridgeRunner
import dev.ccpocket.protocol.CreateBridge
import dev.ccpocket.protocol.ListBridges
import dev.ccpocket.protocol.RevokeBridge
import dev.ccpocket.protocol.CommandList
import dev.ccpocket.protocol.SlashCommand
import dev.ccpocket.protocol.LARGE_CONTEXT_WINDOW
import dev.ccpocket.protocol.contextWindowFor
import dev.ccpocket.protocol.ConvoHistory
import dev.ccpocket.protocol.ConvoHistoryPage
import dev.ccpocket.protocol.FetchHistoryPage
import dev.ccpocket.protocol.FetchImage
import dev.ccpocket.protocol.ImageContent
import dev.ccpocket.protocol.Decision
import dev.ccpocket.protocol.HistoryMessage
import dev.ccpocket.protocol.ImageData
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import dev.ccpocket.protocol.Directories
import dev.ccpocket.protocol.DirectoryEntry
import dev.ccpocket.protocol.ExportFile
import dev.ccpocket.protocol.Frame
import dev.ccpocket.protocol.FileChunk
import dev.ccpocket.protocol.FileContent
import dev.ccpocket.protocol.FileContentChunk
import dev.ccpocket.protocol.FileDiff
import dev.ccpocket.protocol.FileUploadCancel
import dev.ccpocket.protocol.FileUploaded
import dev.ccpocket.protocol.FileUploadProgress
import dev.ccpocket.protocol.MAX_UPLOAD_BYTES
import dev.ccpocket.protocol.isImageFile
import dev.ccpocket.protocol.ListDirectories
import dev.ccpocket.protocol.ListHomeHistory
import dev.ccpocket.protocol.HomeHistoryPage
import dev.ccpocket.protocol.ListPendingApprovals
import dev.ccpocket.protocol.ListPathEntries
import dev.ccpocket.protocol.ListSessionFiles
import dev.ccpocket.protocol.ListSessions
import dev.ccpocket.protocol.ListArchivedSessions
import dev.ccpocket.protocol.SetSessionArchived
import dev.ccpocket.protocol.ArchivedSessions
import dev.ccpocket.protocol.PathEntries
import dev.ccpocket.protocol.PathEntry
import dev.ccpocket.protocol.ReadFile
import dev.ccpocket.protocol.ReadFileDiff
import dev.ccpocket.protocol.SessionFiles
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.AgentRepairStart
import dev.ccpocket.protocol.AgentRepairProgress
import dev.ccpocket.protocol.CLAUDE_PERMISSION_MODE_AUTO
import dev.ccpocket.protocol.OpenSession
import dev.ccpocket.protocol.PeerPresence
import dev.ccpocket.protocol.ApprovalAttentionHeartbeat
import dev.ccpocket.protocol.ApprovalGrantMutationResult
import dev.ccpocket.protocol.AuthorizedActionRecorded
import dev.ccpocket.protocol.PermissionAsk
import dev.ccpocket.protocol.PermissionRiskUpdated
import dev.ccpocket.protocol.RevokeGrant
import dev.ccpocket.protocol.PendingApproval
import dev.ccpocket.protocol.PendingApprovals
import dev.ccpocket.protocol.PermissionMode
import dev.ccpocket.protocol.PermissionVerdict
import dev.ccpocket.protocol.isQuestion
import dev.ccpocket.protocol.PROTO_V_PUSH_ACK
import dev.ccpocket.protocol.PocketError
import dev.ccpocket.protocol.PushRegistrationResult
import dev.ccpocket.protocol.PromptAck
import dev.ccpocket.protocol.RegisterPush
import dev.ccpocket.protocol.RunShellCommand
import dev.ccpocket.protocol.ScheduleCancel
import dev.ccpocket.protocol.ScheduleCreate
import dev.ccpocket.protocol.ScheduleInfo
import dev.ccpocket.protocol.ScheduleList
import dev.ccpocket.protocol.ScheduleRepeat
import dev.ccpocket.protocol.ScheduleState
import dev.ccpocket.protocol.SendPrompt
import dev.ccpocket.protocol.ShellResult
import dev.ccpocket.protocol.SessionGone
import dev.ccpocket.protocol.SessionLive
import dev.ccpocket.protocol.DaemonInfo
import dev.ccpocket.protocol.SessionSummary
import dev.ccpocket.protocol.SessionProgress
import dev.ccpocket.protocol.AuthLogin
import dev.ccpocket.protocol.AuthLoginCancel
import dev.ccpocket.protocol.AuthLoginCode
import dev.ccpocket.protocol.AuthLogout
import dev.ccpocket.protocol.AuthState
import dev.ccpocket.protocol.compatibleModelForAgent
import dev.ccpocket.protocol.isModelCompatibleWithAgent
import dev.ccpocket.protocol.ActivatePreset
import dev.ccpocket.protocol.DeletePreset
import dev.ccpocket.protocol.FetchAuthStatus
import dev.ccpocket.protocol.FetchModels
import dev.ccpocket.protocol.AGENT_WIRE_DSH
import dev.ccpocket.protocol.AGENT_WIRE_ANTIGRAVITY
import dev.ccpocket.protocol.AGENT_WIRE_KIMI
import dev.ccpocket.protocol.AGENT_WIRE_OPENCODE
import dev.ccpocket.protocol.AGENT_WIRE_ZCODE
import dev.ccpocket.protocol.DAEMON_SUPPORTED_AGENT_WIRES
import dev.ccpocket.protocol.ClientCaps
import dev.ccpocket.protocol.FetchPresets
import dev.ccpocket.protocol.ModelsList
import dev.ccpocket.protocol.ModelCapabilities
import dev.ccpocket.protocol.ModelServiceTier
import dev.ccpocket.protocol.STANDARD_SERVICE_TIER
import dev.ccpocket.protocol.MODEL_CATALOG_SOURCE_DYNAMIC
import dev.ccpocket.protocol.MODEL_CATALOG_SOURCE_DYNAMIC_UNCONFIRMED
import dev.ccpocket.protocol.MODEL_CATALOG_SOURCE_BUILTIN
import dev.ccpocket.protocol.MODEL_CATALOG_SOURCE_LAST_GOOD
import dev.ccpocket.protocol.FetchSkillCatalog
import dev.ccpocket.protocol.FetchUsage
import dev.ccpocket.protocol.SkillCatalog
import dev.ccpocket.protocol.PresetsState
import dev.ccpocket.protocol.SavePreset
import dev.ccpocket.protocol.Secret
import dev.ccpocket.protocol.Sessions
import dev.ccpocket.protocol.DiscoveredSessions
import dev.ccpocket.protocol.ListManagedSessions
import dev.ccpocket.protocol.ManagedSessionsState
import dev.ccpocket.protocol.Usage
import dev.ccpocket.protocol.StreamPiece
import dev.ccpocket.protocol.StopBackgroundJob
import dev.ccpocket.protocol.JobStatus
import dev.ccpocket.protocol.SwitchMode
import dev.ccpocket.protocol.SwitchServiceTier
import dev.ccpocket.protocol.ToolEvent
import dev.ccpocket.protocol.WorkflowAgentDetail
import dev.ccpocket.protocol.WorkflowRun
import dev.ccpocket.protocol.WorkflowUpdate
import dev.ccpocket.protocol.ToolPhase
import dev.ccpocket.protocol.Transcript
import dev.ccpocket.protocol.TranscriptRefine
import dev.ccpocket.protocol.TranscriptRefined
import dev.ccpocket.protocol.AudioCancel
import dev.ccpocket.protocol.AudioChunk
import dev.ccpocket.protocol.CancelTurn
import dev.ccpocket.protocol.TurnDone
import dev.ccpocket.protocol.SetPushPrefs
import dev.ccpocket.protocol.PushPrefs
import dev.ccpocket.protocol.SetApprovalPrefs
import dev.ccpocket.protocol.ApprovalPrefs
import dev.ccpocket.protocol.SessionGroup
import dev.ccpocket.protocol.GroupCreate
import dev.ccpocket.protocol.GroupRename
import dev.ccpocket.protocol.RenameSession
import dev.ccpocket.protocol.RewindDone
import dev.ccpocket.protocol.RewindMode
import dev.ccpocket.protocol.RewindPreview
import dev.ccpocket.protocol.RewindRefusal
import dev.ccpocket.protocol.RewindSession
import dev.ccpocket.protocol.GroupDelete
import dev.ccpocket.protocol.GroupAssign
import dev.ccpocket.app.isPreviewMode
import dev.ccpocket.app.resources.Res
import dev.ccpocket.app.resources.memo_new_session_offline
import dev.ccpocket.app.resources.new_session_attachments_staged
import dev.ccpocket.app.resources.preview_cmd_title
import dev.ccpocket.app.resources.preview_cmd_note
import dev.ccpocket.app.resources.status_conn_lost
import dev.ccpocket.app.resources.status_connecting
import dev.ccpocket.app.resources.status_disconnected
import dev.ccpocket.app.resources.status_failed
import dev.ccpocket.app.resources.status_invalid_link
import dev.ccpocket.app.resources.status_feature_retired
import dev.ccpocket.app.resources.status_pair_failed
import dev.ccpocket.app.resources.status_pairing
import dev.ccpocket.app.resources.status_reconnecting
import dev.ccpocket.app.resources.voice_audio_engine
import dev.ccpocket.app.resources.voice_daemon_unreachable
import dev.ccpocket.app.resources.voice_dictation_failed
import dev.ccpocket.app.resources.voice_interrupted
import dev.ccpocket.app.resources.voice_no_response
import dev.ccpocket.app.resources.voice_no_speech
import dev.ccpocket.app.resources.voice_record_failed
import dev.ccpocket.app.resources.voice_speech_unavailable
import dev.ccpocket.app.resources.voice_transcribe_failed
import dev.ccpocket.app.voice.AUDIO_CHUNK_B64
import dev.ccpocket.app.voice.DictationEvent
import dev.ccpocket.app.voice.DictationFail
import dev.ccpocket.app.voice.NativeDictation
import dev.ccpocket.app.voice.RecordedAudio
import dev.ccpocket.app.voice.VOICE_MAX_MS
import dev.ccpocket.app.voice.VoicePermissionDenied
import dev.ccpocket.app.voice.VoiceRecorder
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import io.ktor.client.HttpClient
import dev.ccpocket.app.media.PickedFile
import dev.ccpocket.app.media.compressImage
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** §18.1 P1-3: askId is only unique per agent connection — every client-side approval table keys on
 *  the (convoId, askId) composite, mirroring the daemon coordinator's ledger key. */
data class ApprovalKey(val convoId: String, val askId: String)

/** A local mutation is pending until the daemon explicitly confirms it. Nothing in [allowRules] is
 * removed merely because bytes were queued to a socket. */
private data class PendingGrantMutation(
    val convoId: String,
    val eventId: String? = null,
    val rule: String? = null,
    val clearAll: Boolean = false,
)

/** The tool name every backend's transcript replay files an AskUserQuestion under (the daemon's own
 *  `TranscriptReplay.ASK_TOOL` / `DshTranscriptReplay.ASK_TOOL`, and the live `AskQuestions.TOOL`). It is
 *  a display key on the wire, not an enum, so the client matches the same literal. */
internal const val ASK_QUESTION_TOOL = "AskUserQuestion"

/** How long an [OpenSession] may go unanswered before the surface that asked stops saying "Opening…" and
 *  says it failed instead (issue #41 / #235). Long enough for a cold resume, short enough that nobody sits
 *  watching a spinner past the point they decide it is broken.
 *
 *  ONE constant for the focused chat and the desktop's split columns (issue #311): a column's window was
 *  documented as "matches the focused chat's own", which a literal `8000` on the other side could not
 *  actually keep. Tuning it now moves both, which is the only honest meaning of "matches". */
internal const val SESSION_OPEN_TIMEOUT_MS = 8_000L

/** The SECOND budget an open gets, after the silent auto-resend (issue #340). Deliberately shorter than
 *  the first: by the time it is armed the link has claimed Ready for a full window AND the request has
 *  been replayed, so this is only about not making a genuinely wedged open cost 16s of spinner before it
 *  admits it. */
internal const val SESSION_OPEN_RETRY_TIMEOUT_MS = 4_000L

/** What an open gets after its first deadline when the link claimed Ready but NOTHING has come down it since the
 *  request went out (docs/design/SLOW-LINK-RESILIENCE.md 3.2): 8s + 12s = 20s in all, and no replay. On a link
 *  that delivers in order the answer is then either still in flight behind a big frame — a replay would only
 *  queue behind the same frame and make the daemon read and send the same window again — or it was swallowed by
 *  a zombie link, which swallows a replay just the same and which the silence watchdog rebuilds on its own. */
internal const val SESSION_OPEN_SILENT_LINK_TIMEOUT_MS = 12_000L

/** How long the composer's notice explains a greyed-out "+" in the chat header ([PocketRepository.noteNewSessionUnavailable]). */
internal const val NEW_SESSION_NOTICE_MS = 4_000L

/** `target` of new_session_entry / new_session_result: the chat header's "+" — the one entry that reports them. */
internal const val NEW_SESSION_FROM_HEADER = "header"

/**
 * Why an open gave up (issue #340) — the two worlds one blind 8s deadline could not tell apart.
 *
 * [LINK]: the connection was not [ConnPhase.Ready], so nothing we sent could have arrived and nothing we
 * resend would either — or it claimed Ready, but nothing at all came down it after the request was sent
 * (SLOW-LINK-RESILIENCE 3.2): the answer is stuck in the link or was lost by it. Either way the computer is
 * very probably fine; the honest thing to name is the link.
 * [COMPUTER]: the link claimed Ready, kept carrying the daemon's other answers, and the request still went
 * unanswered — for a resume, even after being replayed once. This is the only case that has ever deserved
 * "the computer didn't respond".
 */
enum class OpenFailure { LINK, COMPUTER }

/** A failed read-only observation bind / unbind, tied to the session it was asked for ([PocketRepository.sessionObservationError]). */
data class ObservationBindFailure(val sessionId: String, val error: dev.ccpocket.app.ui.session.ManagedSessionsError)

sealed interface ChatItem {
    /** [pending] = sent from this device but the daemon hasn't echoed any evidence back yet (stream
     *  chunk / tool event / turn end). Stays true while the link is down so the UI can say so —
     *  frames queue in the transport outbox indefinitely and would otherwise look "sent" (issue #41).
     *  [promptId] ties the bubble to its [dev.ccpocket.protocol.PromptAck] receipt; [delivered] flips
     *  when that ack lands — the explicit "the computer has it" marker (issue #66). */
    data class User(
        val text: String,
        /** Decoded attachment bytes. Filled on send from this device, and — since issue #254 — also
         *  from a replayed transcript, so a prompt typed AT THE COMPUTER shows its images here too
         *  (before, every replayed user row was text-only and an image-only prompt read as blank). */
        val images: List<ByteArray> = emptyList(),
        val pending: Boolean = false,
        val promptId: String? = null,
        val delivered: Boolean = false,
        /** Set on a bubble a voice memo dispatched: the to-do as the user confirmed it. [text] stays the
         *  text actually sent (fixed prefix included) so a replayed transcript row still matches it. */
        val memoTodo: String? = null,
        /** Files uploaded to the session's workspace inbox and referenced by this turn (issue #90) —
         *  rendered as file chips with their `@` landing path. Client-side only (unlike [images],
         *  the transcript has no record of them). */
        val files: List<SentFile> = emptyList(),
        /** The replay budget shed some of this turn's images to keep the history frame under the relay
         *  cap (issue #254) — the renderers say so in place instead of showing fewer tiles silently. */
        val imagesTruncated: Boolean = false,
        /** This turn's transcript coordinates, replayed straight off [HistoryMessage] (issue #282).
         *  Present TOGETHER or not at all, and only on rows a new daemon replayed from a Claude
         *  transcript — a locally-composed bubble has none until the history comes back. Both being
         *  non-null IS the rewind capability probe: no coordinates, no rewind/fork entry, which is what
         *  keeps the affordance off older daemons and off every non-Claude backend without a version
         *  check. Never invented client-side: a guessed anchor would cut somewhere the daemon can't
         *  verify. */
        val seq: Long? = null,
        val uuid: String? = null,
        val compactSummary: Boolean = false,
        /** Lean history: for each of [images], the daemon's ref when that picture is a PREVIEW whose full
         *  version can be fetched (`ImageData.ref`), else null. Empty when none of them is a preview — every
         *  locally composed bubble, and everything from a daemon or a connection without previews. */
        val imageRefs: List<String?> = emptyList(),
    ) : ChatItem
    data class Assistant(val text: String) : ChatItem

    /** Extended reasoning, rendered as a collapsible row. [seconds] lands when thinking finishes (null while streaming). */
    data class Thinking(val text: String, val seconds: Int? = null) : ChatItem
    /** A tool card. The sub-agent (Task/Agent) fields (issue #77) light up only with a new daemon:
     *  [taskId] correlates the card with its later RESULT/progress events; [ok] is the run's outcome
     *  (null = running or unknown); [output] the sub-agent's final report (expandable);
     *  [childCount]/[lastChild] summarize the inner tool calls folded into this card. */
    data class Tool(
        val tool: String,
        val preview: String,
        val taskId: String? = null,
        val ok: Boolean? = null,
        val output: String? = null,
        val childCount: Int = 0,
        val lastChild: String? = null,
        /** A replayed Workflow card's run id (issue #106) — binds it to [PocketRepository.workflowRuns].
         *  Live cards bind via [taskId] == the run's originating tool_use id instead. */
        val workflowRunId: String? = null,
        /** Decoded thumbnails the tool's RESULT returned (issue #332) — a browser screenshot, a `Read`
         *  of a PNG. Empty for the overwhelming majority of tools, which return only text. Populated
         *  live by the RESULT event that lands on this same [taskId], and on replay from the row's own
         *  `HistoryMessage.images`; both are already downscaled by the daemon. */
        val images: List<ByteArray> = emptyList(),
        /** The daemon's replay budget shed some of the result's pictures — rendered even with an empty
         *  [images], so "there was a screenshot you can't see" never reads as "there was no screenshot". */
        val imagesTruncated: Boolean = false,
        /** Lean history: per-picture preview refs, same contract as [User.imageRefs]. */
        val imageRefs: List<String?> = emptyList(),
        /** This row's transcript cursor when it was replayed (`HistoryMessage.seq`) — where the daemon can read
         *  a previewed picture's full version back from. Null on a card that only ever arrived live. */
        val seq: Long? = null,
    ) : ChatItem
    data class Sys(val text: String, val isError: Boolean = true) : ChatItem
    data class RuleChip(val rule: String) : ChatItem // "Always allowing X this session" confirmation

    /** Approval design M2 §9.6: an action auto-ran under a task/session grant — the in-stream audit
     *  chip ("自动执行 · <rule> · 依据"). [grantId] non-null enables "收紧" (RevokeGrant); a
     *  session-rule hit tightens via ClearAllowRule([summary]) instead. Daemon-redacted summary only. */
    data class AutoRun(
        val eventId: String,
        val summary: String,
        val basis: String,       // "task-grant" | "session-rule" | tolerant future values
        val tool: String? = null,
        val grantId: String? = null,
        val at: Long = 0L,
        val tightening: Boolean = false,
        val tightened: Boolean = false,
    ) : ChatItem

    /** The compact transcript row left behind after answering an AskUserQuestion card:
     *  (question → answer) pairs; a freeform reply is a single ("" → response) pair. */
    data class QuestionsAnswered(val items: List<Pair<String, String>>) : ChatItem

    /** Claude withdrew its questions (control_cancel) — muted one-liner where the card used to be. */
    data object QuestionsWithdrawn : ChatItem

    /**
     * A replayed AskUserQuestion that NOBODY ever answered — issue #321.
     *
     * The live, answerable card is a [dev.ccpocket.protocol.PermissionAsk]; this is its historical
     * counterpart, and until now the two were indistinguishable on screen: an unanswered question replayed
     * as a plain [Tool] row whose preview happened to be the question text, so it read as "a question I
     * can see but cannot complete" — exactly the report. dsh makes it bite hardest (its turns wait on an
     * unanswered question forever), but the shape is backend-agnostic: any interrupted Claude turn leaves
     * the same row behind.
     *
     * [text] is the question text the daemon carried on the row, rendered read-only and clearly labelled
     * as unanswered. A card that cannot be answered must SAY so rather than look like one that can.
     */
    data class QuestionsUnanswered(val text: String) : ChatItem

    /** OpenCode's `question` tool surfaced as a READ-ONLY question card (issue #210, phase 1): the
     *  parsed questions + options, rendered like the AskUserQuestion card but non-interactive with a
     *  "作答暂不支持" note. OpenCode runs fully automatic — there is no answer channel yet, so this
     *  replaces the raw JSON tool row without pretending it can be answered. */
    data class OpenCodeQuestion(val questions: List<dev.ccpocket.protocol.AskQuestion>) : ChatItem

    /** A live turn finished here — muted "✓ done · 42s" divider so turn boundaries stay visible after
     *  the streaming caret stops. Appended on TurnDone only, never present in replayed history. */
    data class TurnEnded(val seconds: Int? = null) : ChatItem
}

enum class ImgState { Compressing, Ready, Rejected }

/** One quick-terminal command and its [ShellResult] (null while awaiting approval/result). Issue #3. */
data class TerminalEntry(val command: String, val result: ShellResult? = null)

/** A refused session rename (issue #158): [sessionId] is the row that asked, [message] the daemon's
 *  reason — surfaced on the sessions list (the asking row), never in a chat transcript. */
data class RenameRefusal(val sessionId: String, val message: String)

/**
 * A localizable status line: the UI resolves [res] (and substitutes [arg] for %1$s when present).
 * Keeping the resource key — not resolved text — in state means the line re-renders in the right
 * language even though it was set outside composition.
 */
data class StatusMsg(val res: StringResource, val arg: String? = null)

/**
 * The single source of truth for what the connection UI shows. Driven by REAL transport/relay events
 * (Attached, PeerPresence, the first Directories reply, AuthError) — never set optimistically.
 *  - [Connecting] first attempt (skeleton during a short grace window)
 *  - [Reconnecting] was Ready, link dropped — keep the old list under a slim banner
 *  - [RelayUnreachable] never reached the relay within the grace window — "can't reach server"
 *  - [ComputerOffline] relay reached (Attached) but the daemon is offline (PeerPresence=false)
 *  - [PairingInvalid] relay rejected our credential (AuthError) — re-pair
 *  - [Ready] Attached + daemon online + Directories received
 */
enum class ConnPhase { Connecting, Reconnecting, RelayUnreachable, ComputerOffline, PairingInvalid, Ready }

/** A photo staged in the composer: [bytes] are the current JPEG for the thumbnail; [state] drives the tray UI. */
class PendingImage(val id: Long, val bytes: ByteArray, val state: ImgState)

/** Upload lifecycle of a staged file (issue #90). Files upload BEFORE send — the bytes land in the
 *  session's workspace inbox and the send merely references the landed path — unlike photos, which
 *  ride inline in the prompt frame. One file uploads at a time; the rest wait [Queued]. */
enum class FileUpState { Queued, Uploading, Landed, Failed }

/**
 * A file staged in the composer (issue #90). [bytes] are retained until landed so a retry can
 * re-stream (cleared on land to release memory). [captureId] is minted fresh per attempt;
 * [path]/[landedName] arrive with the daemon's [dev.ccpocket.protocol.FileUploaded] receipt —
 * the path is what the sent prompt references as an `@`-token.
 */
data class PendingFile(
    val id: Long,
    val name: String,
    val size: Long,
    val bytes: ByteArray,
    val mediaType: String,
    val state: FileUpState,
    val progress: Float = 0f,
    val captureId: String? = null,
    val path: String? = null,
    val landedName: String? = null,
    val error: String? = null,
    // A local playback handle for a picked video (issue #98) — survives the byte-eviction on land so a
    // just-sent video's card can play it back on this device; null for non-video / where the platform
    // picker had no stable URI. Never uploaded — client-side only.
    val localUri: String? = null,
)

/**
 * A file that already landed in the workspace inbox, as referenced by a sent turn
 * ([ChatItem.User.files]). [mediaType] routes the render — a `video/` MIME draws the video card instead
 * of the file chip (issue #98); it defaults to "" so older call sites keep the chip. [durationSecs] fills
 * the duration pill when known (null → the pill is omitted; v1 never probes it client-side).
 * [localUri] is a platform playback handle for the freshly-picked video on THIS device (the card is
 * client-side + ephemeral, so it only ever exists in the session that picked it) — null after the
 * bytes are gone / on any other viewer, which the player degrades to "open it on the computer".
 */
data class SentFile(
    val name: String,
    val size: Long,
    val path: String,
    val mediaType: String = "",
    val durationSecs: Int? = null,
    val localUri: String? = null,
)

/** A connect that never reached Attached within the deadline (silent pre-attach hang). Surfaced as a
 *  normal failure so the backoff reconnect kicks in — NOT a CancellationException (which would read as
 *  an intentional teardown and skip the retry). */
class ConnectWedgedException : Exception("connect wedged: no attach within timeout")

/**
 * State hub: consumes inbound [Frame]s into observable Compose state, exposes user actions.
 *
 * [pinnedTo] makes this a fleet SATELLITE: an instance bound to one specific computer, running the same
 * battle-tested connection stack (reconnect/backoff/heartbeat/watchdog) but never reading or writing the
 * global active binding — the [FleetCoordinator] keeps exactly one such link per non-active binding so
 * every paired machine stays live at once. Satellites are passive data links: the UI never routes pairing,
 * switching, settings writes, or session-opening through them today, and they skip push registration
 * (the platform push singleton stays owned by the primary until the per-machine policy work).
 */
class PocketRepository(
    private val scope: CoroutineScope,
    private val pinnedTo: PairedDaemon? = null,
    /** Where project pins live (issue #362). Tests hand in a registry over a temp directory. */
    internal val projectPinRegistry: dev.ccpocket.app.pins.ProjectPinRegistry = dev.ccpocket.app.pins.ProjectPinRegistry.shared,
) {
    private val relay = RelayE2EConnection()
    private val directE2E = DirectE2EConnection()
    internal var useRelay = false // internal for tests (mirrors promptReceiptTimeoutMs)
    // direct-first routing: a failed direct attempt silently falls back to the relay and cools down,
    // so a dead stored address costs one 3s probe per minute, not one per reconnect tick. Both maps are
    // per ACCOUNT — this repo switches bindings, and machine A's failed probe must not gate machine B's.
    private val directCooldownUntil = HashMap<String, Long>()
    // addresses that ANSWERED the handshake with the wrong daemon key (a remote daemon advertising its
    // own 127.0.0.1 reaches a DIFFERENT local daemon here) — dead for this binding, don't re-dial or
    // re-persist them; the daemon re-teaches a good address via DaemonInfo if it ever gets one
    private val badDirectUrl = HashMap<String, String>()
    private var directAttemptInFlight = false
    private var firstTicket: String? = null // pairing ticket, used as PSK on the first relay connect only
    private var inboundJob: Job? = null     // persistent collector over the transport's inbound flow
    private var connectJob: Job? = null     // the socket loop; returns/throws when the link dies
    private var retryJob: Job? = null       // scheduled auto-reconnect
    internal var retryAttempts = 0          // internal for tests (#144 — the backoff-ladder reset rule)
    private var controlJob: Job? = null     // collects relay control frames (Attached/PeerPresence/AuthError)
    private var deafJob: Job? = null        // #146: collects the E2E transports' deaf-link signals (mid-turn force re-handshake)
    private var graceJob: Job? = null       // silent window before showing RelayUnreachable
    private var listWaitJob: Job? = null    // post-attach wait for the first list before assuming the computer is offline
    private var connectWatchdog: Job? = null // forces a retry if a connect wedges pre-attach (no socket error)
    private var listWaitRetried = false     // one deaf-link re-handshake per episode (see startListWait); reset on Ready
    private var lastTransportLaunchAt = 0L  // #143: reconnect triggers inside the coalesce window merge into the in-flight attempt
    internal var transportLaunches = 0      // test seam: counts real (non-coalesced) launchTransport runs
    private var linkStableJob: Job? = null  // #144: clears the retry-backoff ladder only once the link stays up stableLinkResetMs
    internal var stableLinkResetMs = STABLE_LINK_RESET_MS // test seam
    private var presenceProbeJob: Job? = null // #145: healthy-link re-sync probe armed by a daemon-comeback presence edge
    internal var presenceProbeMs = LIST_WAIT_MS           // test seam
    internal var linkHealthOverride: (() -> Boolean)? = null // test seam for transportHealthy()
    internal var downlinkFramesOverride: (() -> Long)? = null // test seam for downlinkFrames()
    private var directoriesRev = 0          // bumped on every Directories reply — the #145 probe's "did the computer answer" check
    // per-session connection bookkeeping (plain vars; [phase]/[directoriesLoaded] hold the observable truth)
    private var attachedThisSession = false // relay Attached seen (or, direct mode, socket + first Directories)
    private var diagnosticConnectionId: String? = null
    private var daemonOffline = false       // explicit: got PeerPresence(false), or the post-attach list-wait elapsed
    private var pairingInvalid = false      // relay AuthError -> needs re-pair, never auto-retry
    private var hadReadyThisSession = false // reached Ready at least once -> a later drop shows Reconnecting
    private var relayDeadlinePassed = false // grace elapsed without attaching -> RelayUnreachable
    private var reconnectGraceJob: Job? = null // brief hold before showing the Reconnecting banner on a blip (#28)
    private var reconnectGracePassed = false   // that hold elapsed -> the Reconnecting banner may show
    // a ConvoHistory was just merged (issue #107): the very next stream event may be the block the
    // replay's disk read already caught (chunks parsed during the read race its ConvoHistory on the
    // wire) — one-shot flag; consumed by the first AssistantChunk/ToolEvent, reset at turn boundaries

    // ── push notifications: register the device's APNs/FCM token so the relay can wake it while offline ──
    // This link is one PAIRING among several (primary computer, every fleet satellite); the device-wide token
    // and the retry/confirm state machine live in the shared [PushRegistrar], which drives each of them
    // through [PairingLink]. The repository's whole job here is transport:
    // "write this frame and tell me what the relay said".
    private val pushDesired = MutableStateFlow(false)
    private val pushConnected = MutableStateFlow(false)
    private var attachedPushKey: PairingKey? = null
    // Register only after Attached chooses a live route. A helper opened during an unconfirmed direct
    // attempt can overlap its fallback relay and supersede that business connection (#404, A-3).
    internal var directLinkUp: () -> Boolean = { directE2E.connected }
    internal var pushDial: suspend (PairedDaemon, RegisterPush, Long) -> DepositOutcome =
        { p, f, ackMs -> RelayControlDial.deposit(p, f, ackMs) }
    /** Test seam: a coordinator of this test's own, instead of the process-wide one. */
    internal var registrarOverride: PushRegistrar? = null
    /** The process-wide push coordinator. Resolved lazily so merely CONSTRUCTING a repository (a fleet
     *  satellite, a demo instance) never decides which scope the singleton lives on. */
    private val registrar: PushRegistrar get() = registrarOverride ?: PushRegistrar.shared(scope)
    /** Task-complete push toggle (persisted, default on); the single source of truth the Settings switch binds to. */
    val notificationsOn = mutableStateOf(SecureStore.getString(K_NOTIFY) != "0")

    /** One-time data-disclosure acceptance (App Review 5.1.2(i)); false gates the ENTIRE UI behind
     *  [dev.ccpocket.app.ui.PrivacyConsentScreen]. Existing installs see the gate once after updating. */
    val privacyConsented = mutableStateOf(SecureStore.getString(K_PRIVACY_CONSENT) == "1")
    fun acceptPrivacyConsent() {
        SecureStore.putString(K_PRIVACY_CONSENT, "1")
        privacyConsented.value = true
    }

    /** Persisted default execution mode (Settings binds to it; the new-session picker pre-selects it).
     *  Applies to new sessions AND resumes (issue #50) — a resumed session no longer revives its old mode. */
    val defaultMode = mutableStateOf(
        SecureStore.getString(K_DEFAULT_MODE)?.let { s -> PermissionMode.entries.firstOrNull { it.name == s } } ?: PermissionMode.DEFAULT,
    )
    /** Backend-native companion to [defaultMode]. `auto` is valid only for Claude and keeps DEFAULT as
     *  its legacy fallback/security rank. */
    val defaultPermissionMode = mutableStateOf(
        SecureStore.getString(K_DEFAULT_PERMISSION_MODE)?.takeIf { it == CLAUDE_PERMISSION_MODE_AUTO },
    )

    /** The new-session Full-access confirmation was accepted once on this device. From then on a Start on
     *  Full access goes straight through — the step informs, and a user who has read it has been informed.
     *  One-way: nothing clears it. The mid-session mode switch keeps its own confirmation regardless. */
    val fullAccessConfirmed = mutableStateOf(SecureStore.getString(K_FULL_ACCESS_CONFIRMED) == "1")
    fun acknowledgeFullAccess() {
        if (fullAccessConfirmed.value) return
        SecureStore.putString(K_FULL_ACCESS_CONFIRMED, "1")
        fullAccessConfirmed.value = true
    }

    /** Persisted default reasoning effort for NEW Claude sessions (null = the model's own default). Resumed
     *  sessions keep their own. Before per-agent defaults this key was shared by every backend; construction
     *  migrates that historical value to each new scoped key, then this original key remains Claude's source
     *  of truth. Stored as "" for the null/default choice (SecureStore can't hold null). */
    val defaultEffort = mutableStateOf(SecureStore.getString(K_DEFAULT_EFFORT)?.takeIf { it.isNotEmpty() })
    /** Every non-Claude backend owns a separate effort value, just like its model. Kept private so old call
     *  sites that bind [defaultEffort] continue to mean Claude until they explicitly become agent-aware. */
    private val defaultCodexEffort = mutableStateOf(loadScopedDefaultEffort(K_DEFAULT_CODEX_EFFORT))
    private val defaultOpenCodeEffort = mutableStateOf(loadScopedDefaultEffort(K_DEFAULT_OPENCODE_EFFORT))
    private val defaultKimiEffort = mutableStateOf(loadScopedDefaultEffort(K_DEFAULT_KIMI_EFFORT))
    private val defaultZCodeEffort = mutableStateOf(loadScopedDefaultEffort(K_DEFAULT_ZCODE_EFFORT))
    private val defaultDshEffort = mutableStateOf(loadScopedDefaultEffort(K_DEFAULT_DSH_EFFORT))
    private val defaultAntigravityEffort = mutableStateOf(SecureStore.getString(K_DEFAULT_ANTIGRAVITY_EFFORT)?.takeIf(String::isNotEmpty))

    /**
     * One-time compatibility migration from the build where every backend read the same effort preference.
     * Each absent scoped key copies that value regardless of which agent happened to be selected at upgrade:
     * changing the selected agent did not change the old preference's scope. Absence and an explicit empty
     * value remain intentionally different: only an ABSENT scoped key may copy the legacy value; `""` means
     * the user explicitly chose the CLI default and must never be repopulated. The legacy key remains untouched
     * because it becomes Claude's source of truth after the split.
     */
    private fun loadScopedDefaultEffort(key: String): String? {
        SecureStore.getString(key)?.let { return it.takeIf(String::isNotEmpty) }
        // Key absence is the one-shot migration gate. Close it during THIS construction even when there is
        // nothing to copy: otherwise a user who starts this build on Claude, later switches to Codex, and
        // relaunches would make the then-current Claude value look like pre-split Codex history.
        val migrated = SecureStore.getString(K_DEFAULT_EFFORT)
        SecureStore.putString(key, migrated ?: "")
        return migrated?.takeIf(String::isNotEmpty)
    }

    fun defaultEffortFor(agent: AgentKind): String? = when (agent) {
        AgentKind.CLAUDE -> defaultEffort.value
        AgentKind.CODEX -> defaultCodexEffort.value
        AgentKind.OPENCODE -> defaultOpenCodeEffort.value
        AgentKind.KIMI -> defaultKimiEffort.value
        AgentKind.ZCODE -> defaultZCodeEffort.value
        AgentKind.DSH -> defaultDshEffort.value
        AgentKind.ANTIGRAVITY -> defaultAntigravityEffort.value
    }
    /** Default Codex service tier for new sessions (`priority` = Fast); null follows the account default. */
    val defaultServiceTier = mutableStateOf(SecureStore.getString(K_DEFAULT_SERVICE_TIER)?.takeIf { it.isNotEmpty() })

    /** Persisted default model for NEW Claude sessions (null = the CLI's own default). Kept on the original
     *  storage key so existing installs retain their choice when per-agent defaults are introduced. */
    val defaultModel = mutableStateOf(SecureStore.getString(K_DEFAULT_MODEL)?.takeIf { it.isNotEmpty() })

    /** Backend-scoped defaults: a Claude alias must never leak into Codex/OpenCode, and switching the default
     *  agent in Settings must not erase the choice the user made for another backend. */
    private val defaultCodexModel = mutableStateOf(SecureStore.getString(K_DEFAULT_CODEX_MODEL)?.takeIf { it.isNotEmpty() })
    private val defaultOpenCodeModel = mutableStateOf(SecureStore.getString(K_DEFAULT_OPENCODE_MODEL)?.takeIf { it.isNotEmpty() })
    private val defaultKimiModel = mutableStateOf(SecureStore.getString(K_DEFAULT_KIMI_MODEL)?.takeIf { it.isNotEmpty() })
    private val defaultZCodeModel = mutableStateOf(SecureStore.getString(K_DEFAULT_ZCODE_MODEL)?.takeIf { it.isNotEmpty() })
    /** DSH (issue #255) has no model switching in v1, so this stays null in practice. It exists anyway so the
     *  scoped-storage invariant holds structurally: nothing can fall through to another backend's key. */
    private val defaultDshModel = mutableStateOf(SecureStore.getString(K_DEFAULT_DSH_MODEL)?.takeIf { it.isNotEmpty() })
    private val defaultAntigravityModel = mutableStateOf(SecureStore.getString(K_DEFAULT_ANTIGRAVITY_MODEL)?.takeIf { it.isNotEmpty() })

    fun defaultModelFor(agent: AgentKind): String? = when (agent) {
        // stored verbatim: a bare alias follows the CLI's own resolution, a full id is the user's explicit pin
        AgentKind.CLAUDE -> defaultModel.value
        AgentKind.CODEX -> defaultCodexModel.value
        AgentKind.OPENCODE -> defaultOpenCodeModel.value
        AgentKind.KIMI -> defaultKimiModel.value
        AgentKind.ZCODE -> defaultZCodeModel.value
        AgentKind.DSH -> defaultDshModel.value
        AgentKind.ANTIGRAVITY -> defaultAntigravityModel.value
    }

    /** Persisted context-window override (tokens) used as the usage statusline's denominator, or null to follow
     *  the model-derived / daemon-reported window. Exists because the CLI never reports a CUSTOM model's real
     *  window, so [contextWindowFor] falls back to 200k and the % reads wrong (issue #60). Applied AHEAD of the
     *  daemon's SessionLive.contextWindow, which for Claude is never null.
     *
     *  FALLBACK TIER (issue #169): this is one value for EVERY model, which is wrong on its face — a window is a
     *  property of the model, not of the phone. Run a 256k gateway model and an official 200k Sonnet side by side
     *  and one of them is always measured against the other's denominator. [contextWindowOverrides] is the
     *  per-model answer and wins where it has an entry; this stays as the catch-all so the value existing users
     *  already typed keeps working untouched (no migration, no silent loss of a setting they can't see move). */
    val contextWindowOverride = mutableStateOf(SecureStore.getString(K_CONTEXT_WINDOW_OVERRIDE)?.toLongOrNull())

    /** Persisted PER-MODEL context-window overrides: normalized model id → tokens (issue #169). Keyed the same way
     *  [contextWindowFor] normalizes (trim + lowercase) so "DeepSeek-Chat" and "deepseek-chat" are one entry.
     *  Beats [contextWindowOverride]; absent entry falls through to it. */
    val contextWindowOverrides = mutableStateMapOf<String, Long>().also { m ->
        SecureStore.getString(K_CONTEXT_WINDOW_OVERRIDES).orEmpty().lineSequence().forEach { line ->
            val tab = line.indexOf('\t')
            if (tab <= 0) return@forEach // blank line or malformed — skip rather than poison the whole map
            val id = modelKey(line.substring(0, tab)) ?: return@forEach
            val tokens = line.substring(tab + 1).toLongOrNull()?.takeIf { it > 0 } ?: return@forEach
            m[id] = tokens
        }
    }

    /** Normalizer for [contextWindowOverrides] keys. Mirrors how [contextWindowFor] folds an id (trim + lowercase)
     *  so the override table and the window table agree on what counts as "the same model". Blank → null (no key). */
    private fun modelKey(model: String?): String? = model?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /** Public view of [modelKey] for UI that has to line a live model up against a table row (#171): Settings marks
     *  which row is currently in force, Session Info picks "set" vs "edit". One folding rule, one definition. */
    fun contextWindowKeyOf(model: String?): String? = modelKey(model)

    /** The denominator the user pinned for [model], most-specific first: a per-model entry beats the legacy
     *  catch-all. Null = no override, follow the daemon/model-derived window.
     *
     *  The catch-all YIELDS for a model whose window we positively know — [contextWindowFor] returning the large
     *  window is evidence (a `[1m]` marker, the known-1M table, an alias), never a fallback guess. That tier was
     *  typed for the gateway model whose window nobody can derive; letting it also answer for a native-1M Claude
     *  made an 852k / 1M Opus 5 session read "ctx 426%" — and because an override is exempt from the
     *  proven-usage upgrade, the occupancy that disproved the 200k could not correct it either. A per-model row
     *  still wins over everything: that one IS a statement about this model. */
    fun contextWindowOverrideFor(model: String?): Long? {
        modelKey(model)?.let { contextWindowOverrides[it] }?.let { return it }
        return contextWindowOverride.value?.takeIf { contextWindowFor(model) != LARGE_CONTEXT_WINDOW }
    }

    /** Persisted default agent backend for NEW sessions (Claude unless the user switched to Codex). Resumed
     *  sessions keep their own backend (the picker only seeds new ones). */
    val defaultAgent = mutableStateOf(
        SecureStore.getString(K_DEFAULT_AGENT)?.let { s -> AgentKind.entries.firstOrNull { it.name == s } } ?: AgentKind.CLAUDE,
    )

    /** Project + session agent filter: the SET of backends whose rows are shown; the full set = no filter
     *  (persisted, migrating the pre-#248 single value — see [parseAgentFilter]). Session rows were covered
     *  by #31; project rows consume DirectoryEntry.sessionAgents as of issue #188. */
    val agentFilter = mutableStateOf(parseAgentFilter(SecureStore.getString(K_AGENT_FILTER)))

    /** Projects screen: tree (drill-down) vs flat. Persisted (default flat). */
    val treeView = mutableStateOf(SecureStore.getString(K_VIEW_MODE) == "tree")

    /** Chat text scale (FONT_SCALE_MIN..MAX), persisted. 1.0 = the design's default sizes; bumped for eye comfort
     *  on small screens (issue #8). Threaded into every message via LocalFontScale. */
    val fontScale = mutableStateOf(
        SecureStore.getString(K_FONT_SCALE)?.toFloatOrNull()?.coerceIn(FONT_SCALE_MIN, FONT_SCALE_MAX) ?: 1f,
    )

    /** Appearance: follow the system, or force light/dark (issue #63). Persisted; passed straight to
     *  PocketTheme(mode = …), which resolves SYSTEM against isSystemInDarkTheme() at the app root. */
    val themeMode = mutableStateOf(ThemeMode.from(SecureStore.getString(K_THEME_MODE)))
    fun setThemeMode(mode: ThemeMode) {
        if (mode == themeMode.value) return
        themeMode.value = mode
        SecureStore.putString(K_THEME_MODE, mode.name)
    }

    /** Global accent source (issue #204): POCKET terracotta (default) or Codex teal. Persisted; passed to
     *  PocketTheme(accent = …) at the app root, which points Tok.accent at the chosen hue. */
    val accentTheme = mutableStateOf(AccentTheme.from(SecureStore.getString(K_ACCENT_THEME)))
    fun setAccentTheme(theme: AccentTheme) {
        if (theme == accentTheme.value) return
        accentTheme.value = theme
        SecureStore.putString(K_ACCENT_THEME, theme.name)
    }

    // Voice engine choice: route captures to the computer's whisper instead of on-device dictation —
    // whisper handles mixed-language speech (zh + embedded English terms) far better than the native
    // recognizer, at the cost of the live word-by-word transcript.
    val voiceWhisper = mutableStateOf(SecureStore.getString(K_VOICE_ENGINE) == "whisper")
    fun setVoiceWhisper(on: Boolean) {
        if (on == voiceWhisper.value) return
        voiceWhisper.value = on
        SecureStore.putString(K_VOICE_ENGINE, if (on) "whisper" else "")
    }

    // Voice input v2 (docs/design/VOICE-INPUT-V2-REVIEW.md §11): what ✓ does after dictation, per device. COMPOSE —
    // today's bar, the text lands unrefined — for everyone until the user turns SEND on in Settings, which first
    // needs the one-time disclosure ([voiceRefineAcked]).
    private val voiceAfterDictationState = mutableStateOf(VoiceAfterDictation.from(SecureStore.getString(K_VOICE_AFTER_DICTATION)))
    val voiceAfterDictation: State<VoiceAfterDictation> get() = voiceAfterDictationState

    /** Set what ✓ does. SEND is refused (false, nothing changes) until [acknowledgeVoiceRefineDisclosure] — the UI
     *  shows the disclosure sheet first, then calls acknowledge + set. Leaving SEND mid-capture makes that capture
     *  edit-only. */
    fun setVoiceAfterDictation(v: VoiceAfterDictation): Boolean {
        if (v == VoiceAfterDictation.SEND && !voiceRefineAckedState.value) return false
        if (v == voiceAfterDictationState.value) return true
        voiceAfterDictationState.value = v
        SecureStore.putString(K_VOICE_AFTER_DICTATION, v.wire)
        if (v == VoiceAfterDictation.COMPOSE) voiceDowngrade(VoiceDowngrade.EligibilityLost)
        return true
    }

    /** The "correct before sending" disclosure was accepted on this device. One-way; another device asks again. */
    private val voiceRefineAckedState = mutableStateOf(SecureStore.getString(K_VOICE_REFINE_ACK) == "1")
    val voiceRefineAcked: State<Boolean> get() = voiceRefineAckedState
    fun acknowledgeVoiceRefineDisclosure() {
        if (voiceRefineAckedState.value) return
        SecureStore.putString(K_VOICE_REFINE_ACK, "1")
        voiceRefineAckedState.value = true
    }

    /** App Lock (issue #109): the biometric gate state machine + its persisted enable/auto-lock prefs. Lazy so
     *  the desktop root and the repo unit tests — neither of which mounts the gate — never build the platform
     *  prompt (createBiometrics()); it is constructed the first time App() reads it on Android/iOS. */
    val appLock: AppLockController by lazy { AppLockController(scope, createBiometrics()) }

    /** Projects the user pinned to the top, newest pin first: the pins of the computer this repository speaks for
     *  (issue #362). An owner computer's list is owned by its daemon and shared by every paired client; no
     *  binding and the demo keep theirs on this device. Always a mirror of [pinLink]'s visible list. */
    val pinnedPaths = mutableStateListOf<String>()

    /** By the daemon's identity where it is known: a spelling the computer resolved to a pinned project is that pin. */
    fun isPinned(path: String): Boolean {
        val mirrored = path in pinnedPaths // read the observable mirror, so a composition re-reads when pins change
        return pinLink.isPinned(path) ?: mirrored
    }

    /** Toggle a project's pinned state — sent as an explicit pin or unpin of that one project, never a list. */
    fun togglePin(path: String) {
        if (pinLink.scopeKey == null) bindProjectPins() // released by disconnect(): rebind before acting
        pinLink.setPinned(path, !isPinned(path))
    }

    /** Point pins at the current binding: construction, pairing, switching, unpairing, a fleet promote, the demo. */
    private fun bindProjectPins() {
        migrateLegacyPins()
        pinLink.bind(paired.value, demoMode.value)
    }

    /** The pre-#362 device-global list ([K_PINNED]) is placed once, by the PRIMARY repository only — a satellite
     *  never decides where it belongs. The key itself is only read, never changed: it stays as the backup. */
    private fun migrateLegacyPins() {
        if (pinnedTo != null || demoMode.value) return
        projectPinRegistry.migrateLegacyIfNeeded(SecureStore.getString(K_PINNED), pairedList.toList(), paired.value)
    }

    // ── cross-project working set (issue #165) ───────────────────────────────────────────────────────
    // The switcher has to name sessions whose PROJECT isn't loaded right now, so "what was I just in" is
    // remembered locally (the daemon's list only knows what is alive). Same client-side, dependency-free
    // storage the pins use; all the rules live in SessionWorkingSet.kt as pure functions.

    /**
     * Sessions this device opened, newest first, capped at [WORKING_SET_MAX]. Persisted PER COMPUTER: a row
     * names its session by path + id on one machine, so carrying the list across a machine switch would
     * offer rows that open nothing there. Loaded by [loadWorkingSet] once [paired] exists (this property is
     * declared before it) and again on every switch.
     */
    private val workingSetMru = mutableStateListOf<WorkingSetEntry>()

    private fun workingSetKey(accountId: String? = paired.value?.accountId) = accountId?.let { K_WORKING_SET_PREFIX + it }

    /** (Re)point the switcher's memory at [accountId]'s sessions. */
    private fun loadWorkingSet(accountId: String? = paired.value?.accountId) = replace(
        workingSetMru,
        workingSetKey(accountId)?.let { decodeWorkingSet(SecureStore.getString(it)) } ?: emptyList(),
    )

    private var results = SessionResults()
    private var resultsAccount: String? = null
    private fun resultPositions(): SessionResults {
        val account = paired.value?.accountId.takeUnless { demoMode.value }
        if (account != resultsAccount) {
            results = SessionResults(
                account?.let { SecureStore.getString("session_results:$it") },
                account?.let { SecureStore.getString("session_choices:$it") },
                account?.let { SecureStore.getString("home_threads:$it") },
            )
            resultsAccount = account
            if (account != null) {
                results.migrate(decodeWorkingSet(SecureStore.getString(workingSetKey(account)!!)))
                saveHome()
            }
        }
        return results
    }

    internal val homeHistory: HomeHistory? get() = resultPositions().history.value
    internal val homeSessions: Map<String, HomeSession> get() {
        val state = resultPositions()
        return state.history.value?.merge(state.home) ?: state.home
    }

    private fun resetHomeHistory(waitForDirectories: Boolean = false) {
        val history = results.history
        history.value = history.value?.restart(waitForDirectories)
    }

    internal fun loadHomeHistory() {
        val state = resultPositions()
        val frame = state.requestHistory(newPromptId()) ?: return
        scope.launch {
            send(frame)
            delay(45_000)
            // A transport failure may be swallowed by send(). Ignore superseded requests.
            if (state.history.value?.pending == frame.requestId)
                state.history.value = state.history.value?.receive(HomeHistoryPage(frame.requestId, failed = true))
        }
    }

    private fun saveHome() {
        resultsAccount?.let { account ->
            results.homeChanges()?.let { SecureStore.putString("home_threads:$account", it) }
        }
    }

    private fun directoryRequest() = ListDirectories(follow = resultPositions().follow())

    internal fun toggleHomePin(key: String) {
        val state = resultPositions()
        val row = homeSessions[key] ?: return
        val order = if (row.pin > 0) 0L else (state.home.values.maxOfOrNull { it.pin } ?: 0L) + 1
        state.remember(row.copy(pin = order))
        saveHome()
    }

    internal fun removeFromHome(key: String) {
        val state = resultPositions()
        val row = homeSessions[key] ?: return
        // A poll can repeat this reply long after the process exits. Hide through the removal
        // time as well, so a previously unseen, older snapshot cannot undo the gesture.
        state.remember(row.copy(pin = 0, removedThrough = maxOf(row.at, epochMillis()), preview = null))
        if (state.edit(key) { it.copy(later = null) }) saveChoices()
        saveHome()
    }

    private fun noteHomeSend(convo: String) {
        val at = epochMillis()
        val state = resultPositions()
        val id = sessionKey.value
        if (id == null) {
            // Lazy launch has no native identity until SessionLive. Never attach to another convo.
            if (state.pendingSends.size >= 16) state.pendingSends.remove(state.pendingSends.keys.first())
            state.pendingSends[convo] = at
            return
        }
        state.track(workdir.value ?: return, sessionAgent.value ?: AgentKind.CLAUDE, id, chatTitle.value, sentAt = at)
        saveHome()
    }

    internal val sessionChoices: Map<String, SessionChoice> get() = resultPositions().choices

    private fun saveChoices() {
        resultsAccount?.let { SecureStore.putString("session_choices:$it", encodeChoices(results.choices.toMap())) }
    }

    internal fun setSessionAlias(agent: AgentKind, id: String, alias: String?) {
        if (resultPositions().edit(managedRowKeyOf(agent, id)) {
                it.copy(alias = alias?.trim()?.takeIf(String::isNotEmpty))
            }) saveChoices()
    }

    /** This is a local reminder only. It cannot resolve an approval or send a response. */
    internal fun markReply(agent: AgentKind, id: String, readThrough: Long?, change: (SessionChoice) -> SessionChoice) {
        val key = managedRowKeyOf(agent, id)
        val positions = resultPositions()
        if (!positions.edit(key, change)) return
        if (readThrough != null) {
            positions.seen(key, readThrough)
            unseenSessions.value = unseenSessions.value - id
            saveResults()
        }
        saveChoices()
    }

    private fun saveResults() {
        resultsAccount?.let { account ->
            results.changes()?.let { SecureStore.putString("session_results:$account", it) }
        }
    }

    private fun noteProgress(id: String, agent: AgentKind?, progress: dev.ccpocket.protocol.SessionProgress?) {
        if (progress == null) return
        val visible = inForeground && id == openSessionId() && (agent == null || sessionAgent.value == null || agent == sessionAgent.value)
        val key = managedRowKeyOf(agent, id)
        val positions = resultPositions()
        if (positions.clearSuperseded(key, progress)) saveChoices()
        val unread = positions.observe(key, progress, visible)
        if (unread && id !in unseenSessions.value) unseenSessions.value = unseenSessions.value + id
    }

    /** A tentative prompt belongs only to an open, idle session's most recent reply. */
    fun possibleQuestion(s: dev.ccpocket.protocol.ActiveSession): Boolean {
        val p = s.recentQuestion(epochMillis()) ?: return false
        val key = managedRowKeyOf(s.agent, s.sessionId)
        return sessionChoices[key]?.marked(p.at) != true && !resultPositions().hasSeen(key, p.at)
    }

    /** Actual results missed while away. Older daemons retain the in-memory work → idle fallback. */
    val unseenSessions = mutableStateOf<Set<String>>(emptySet())

    /** Session ids the LAST project list reported as actually working — the work→idle edge detector. */
    private var lastWorkingSessions: Set<String> = emptySet()
    /** Directory for each prior working id, retained across the edge so the visible project can re-list. */
    private var lastWorkingDirectories: Map<String, String> = emptyMap()

    /** The session identity the chat is actually showing, or null when no chat is open. [sessionKey] alone
     *  can't say this: it deliberately survives [backToBrowse] as the draft key, and a switcher opened from
     *  the project list must count that session as "other", not as "current". */
    private fun openSessionId(): String? = sessionKey.value?.takeIf { convoId.value != null }

    /**
     * The switcher's read-model (issue #165). Snapshot-observable end to end — it reads [directories], the
     * MRU, the unseen marks and the current session's identity, so any Compose surface re-derives when the
     * daemon re-lists, a session is opened, or a turn finishes elsewhere.
     */
    fun workingSet(): SessionWorkingSet = buildWorkingSet(
        running = runningSessions(directories.toList(), ::possibleQuestion),
        mru = workingSetMru.toList(),
        currentSessionId = openSessionId(),
        currentDirKey = workdir.value,
        currentTitle = chatTitle.value,
        unseen = unseenSessions.value,
        approvals = pendingApprovals.values.mapNotNullTo(mutableSetOf()) { it.sessionId },
    )

    /** Current work for display from the latest directory snapshot. This intentionally includes the
     * terminal-Claude mtime heuristic so its existing Running affordance remains visible; only
     * [noteWorkingSessions] uses the stricter authoritative subset to infer completion edges. */
    fun currentlyWorkingSessionIds(): Set<String> =
        runningSessions(directories.toList()).filterTo(mutableListOf()) { it.executing }
            .mapTo(mutableSetOf()) { it.sessionId }

    /**
     * Record an open at the head of the MRU and clear that session's unseen mark. Called from the daemon's
     * [SessionLive] announce (authoritative identity), from the first prompt of a brand-new session (which
     * is when its title finally exists), and optimistically by [switchToSession] so the sheet re-orders on
     * the tap rather than a round-trip later. The optimistic touch passes [markSeen]=false: a failed open
     * must not erase a result the user never saw. Idempotent — a re-touch just refreshes labels.
     */
    internal fun rememberOpenedSession(
        dirKey: String?,
        sessionId: String?,
        title: String?,
        agent: AgentKind?,
        markSeen: Boolean = true,
    ) {
        if (dirKey.isNullOrBlank() || sessionId.isNullOrBlank()) return
        val known = workingSetMru.firstOrNull {
            it.sessionId == sessionId && (agent == null || (it.agent ?: AgentKind.CLAUDE) == agent)
        }
        val project = directories.firstOrNull { it.path == dirKey }?.name?.takeIf { it.isNotBlank() }
            ?: known?.project?.takeIf { it.isNotBlank() }
            ?: projectLabelOf(dirKey)
        val label = title?.takeIf { it.isNotBlank() } ?: known?.title?.takeIf { it.isNotBlank() } ?: project
        val entry = WorkingSetEntry(dirKey, sessionId, label, project, epochMillis(), agent ?: known?.agent)
        replace(workingSetMru, mruTouch(workingSetMru.toList(), entry))
        // the demo walks fake projects — it may drive the switcher, but it must never write them into
        // the real store (same rule the rest of demo mode follows: no persistence, no network)
        if (!demoMode.value) workingSetKey()?.let { SecureStore.putString(it, encodeWorkingSet(workingSetMru.toList())) }
        if (markSeen) {
            val backend = entry.agent ?: AgentKind.CLAUDE
            val summary = sessions.firstOrNull {
                it.sessionId == sessionId && (it.agent ?: AgentKind.CLAUDE) == backend && sameDirPath(it.cwd, dirKey)
            }
            resultPositions().track(dirKey, backend, sessionId, title ?: summary?.title ?: known?.title, summary?.progress)
            saveHome()
            resultPositions().seen(managedRowKeyOf(agent ?: known?.agent, sessionId))
            saveResults()
            if (sessionId in unseenSessions.value) unseenSessions.value = unseenSessions.value - sessionId
        }
    }

    /** Fold a fresh project list into the finished-while-away marks. Only daemon-reported work
     *  (`executing || busy`) participates; a merely live/idle process is not a running task. Marks are
     *  retained even for sessions never opened on this client so a later Sessions list can surface them.
     *  A newer explicit transcript end also survives reconnect via SessionResults. */
    private fun noteWorkingSessions(updates: List<dev.ccpocket.protocol.HomeUpdate>) {
        val observedRows = runningSessions(directories.toList())
        val nowRows = observedRows.filter { it.executing && it.workStateAuthoritative }
        val now = nowRows.map { it.sessionId }.toSet()
        val settled = observedRows.filterTo(mutableListOf()) {
            !it.executing && it.workStateAuthoritative && it.progress?.completed != false
        }
            .mapTo(mutableSetOf()) { it.sessionId }
        val before = unseenSessions.value
        val state = resultPositions()
        for ((ref, progress) in updates) {
            val row = state.home[managedRowKeyOf(ref.agent, ref.sessionId)] ?: continue
            if (row.path != ref.workdir) continue
            state.remember(row.update(progress))
            noteProgress(row.id, row.agent, progress)
        }
        for (directory in directories) {
            if (!directory.open && !directory.busy) continue
            if (directory.activeSessions.isEmpty()) directory.activeSessionId?.let {
                state.track(directory.path, AgentKind.CLAUDE, it, directory.activeSessionTitle)
            }
            for (s in directory.activeSessions) {
                state.track(directory.path, s.agent, s.sessionId, s.title, s.progress)
                noteProgress(s.sessionId, s.agent, s.progress)
            }
        }
        saveHome()
        saveResults()
        val marked = markFinishedAway(lastWorkingSessions, settled, openSessionId(), unseenSessions.value)
        if (marked != unseenSessions.value) unseenSessions.value = marked
        val newlyFinished = marked - before
        val listedDir = sessionsDir.value
        if (listedDir != null && newlyFinished.isNotEmpty() && (newlyFinished.any { sameDirPath(lastWorkingDirectories[it], listedDir) } ||
                observedRows.any { it.sessionId in newlyFinished && sameDirPath(it.dirKey, listedDir) })) {
            // A session started on another client may not exist in our stale Sessions snapshot yet.
            // Refresh exactly on a completion edge so its NEW_RESULT row becomes renderable immediately.
            scope.launch { runCatching { send(ListSessions(listedDir)) } }
        }
        lastWorkingSessions = now
        lastWorkingDirectories = nowRows.associate { it.sessionId to it.dirKey }
    }

    /** The current surface has already shown this session settling, so a delayed directory snapshot must
     * not relabel it as unseen after a quick Back. If background work is still live, its next snapshot
     * re-enters the baseline and a later away-from-screen completion remains discoverable. */
    private fun noteCurrentSettledSeen(sessionId: String?) {
        sessionId ?: return
        lastWorkingSessions = lastWorkingSessions - sessionId
        lastWorkingDirectories = lastWorkingDirectories - sessionId
    }

    /** Composer draft persisted per conversation. Keyed most-durable-first: the real sessionId (stable across
     *  daemon reopens AND app restarts) → convoId (daemon-run-scoped) → workdir. #29 fixed the cross-session
     *  bleed with convoId keying, but convoIds are minted per open, so a draft rarely survived leave-and-reopen;
     *  [sessionKey] restores that durability. Blank/sending clears it. */
    fun draftFor(key: String?): String = key?.let { SecureStore.getString(K_DRAFT_PREFIX + it) } ?: ""

    fun saveDraft(key: String?, text: String) {
        key ?: return
        if (text.isBlank()) SecureStore.remove(K_DRAFT_PREFIX + key) else SecureStore.putString(K_DRAFT_PREFIX + key, text)
    }

    fun clearDraft(key: String?) { key?.let { SecureStore.remove(K_DRAFT_PREFIX + it) } }

    /** The active session's durable draft key (its real sessionId when known). Set optimistically from the
     *  resumeId on open; corrected by SessionLive. Null for a not-yet-materialized brand-new session. */
    val sessionKey = mutableStateOf<String?>(null)

    /** THE draft-key derivation — mobile App and the desktop model both key their composers off this;
     *  a private copy at either call site would silently fork draft storage when a key tier is added. */
    fun composerKey(): String? = sessionKey.value ?: convoId.value ?: workdir.value

    /** Composer CONTEXT generation — bumped once per [openSession]. [composerKey]'s chain flips IN PLACE
     *  while the user may be typing (a brand-new session's first SessionLive minting convoId/sessionId,
     *  a forked resume/lock-heal corrected from resumeId to the real id), so composers must key their
     *  LIVE text off this and only re-home the draft on a key flip: re-initializing from the persisted
     *  draft on every flip rolled the field back to a ≤400ms-stale snapshot mid-IME-composition, which
     *  on iOS committed the pinyin keyboard's space-segmented marked text as raw letters (#108/#93). */
    val composerEpoch = mutableStateOf(0)

    /** Carry a mid-typing draft onto [to] BEFORE the composer re-keys (a brand-new session's first init
     *  flips the key from convoId to the freshly-minted sessionId while the user may be typing). */
    private fun migrateDraft(to: String?) {
        to ?: return
        val from = composerKey() ?: return
        if (from == to) return
        // a dictation started under the old key follows its composer: text it cannot send lands under the new one
        voiceCapture?.let { if (it.draftKey == from) it.draftKey = to }
        val text = draftFor(from)
        if (text.isNotBlank() && draftFor(to).isBlank()) { saveDraft(to, text); clearDraft(from) }
    }

    /** Current tree drill-down path (null = root). Hoisted here (not screen-local) so it survives opening a
     *  session and returning — DirectoryScreen leaves the composition on that navigation. Not persisted. */
    val browsePath = mutableStateOf<String?>(null)

    /** A session a tapped push asked to open, held until the link is Ready (see [requestOpenSession]). */
    private var pendingOpen: dev.ccpocket.app.SessionRoute? = null

    /**
     * True from a successful explicit connect until the user disconnects/unpairs. While true, a dead
     * transport does NOT route back to the Connect screen — the UI stays put, shows a slim banner,
     * and the repo reconnects (backoff timer + app-foreground trigger).
     */
    val sessionActive = mutableStateOf(false)
    val connected = mutableStateOf(false)
    /** Monotonic count of [Attached] edges — every genuine (re)attach to the active daemon. The desktop
     *  Account pane keys its one-shot auth/presets fetch on this so a pane left open across a daemon restart
     *  re-fetches instead of stranding the pre-restart account (or a transient "claude CLI not found" captured
     *  mid-restart) until the user closes and reopens it. Note [connected] alone can't drive this: a daemon
     *  restart detected via relay PeerPresence re-handshakes without ever flipping [connected] false→true.
     *  Bumps only on the real attach edge, which the reconnect backoff ladder already rate-limits, so a
     *  flapping link can't spin the fetch. */
    val connGen = mutableStateOf(0)
    /** Single source of truth for the connection-state UI (see [ConnPhase]); driven by real events. */
    val phase = mutableStateOf(ConnPhase.Connecting)
    val status = mutableStateOf(StatusMsg(Res.string.status_disconnected))
    /** The active binding the transport talks to. Stays a single value so all transport code is unchanged. */
    val paired = mutableStateOf<PairedDaemon?>(pinnedTo ?: Pairing.active())
    /** Every bound computer (observable mirror of [Pairing.loadAll]); drives the device picker + settings list. */
    val pairedList = mutableStateListOf<PairedDaemon>().also { it.addAll(Pairing.loadAll()) }
    /** Pair-another-computer mode: routes to PairingScreen even though bindings already exist. */
    val addingDevice = mutableStateOf(false)
    /** No-pairing demo: when true, all I/O is short-circuited to local sample data (see [enterDemo]). */
    val demoMode = mutableStateOf(false)

    /** Project-pin sync for the computer this repository speaks for (issue #362) — [pinnedPaths] mirrors it. */
    private val pinLink = ProjectPinLink(projectPinRegistry, scope, onVisible = { replace(pinnedPaths, it) })

    /** The latest bounded, actionable pin-sync problem for this computer (null = none): e.g. changes kept on this
     *  device after re-pairing, a refusal from the computer, or a local storage failure. */
    val projectPinSyncIssue: androidx.compose.runtime.State<dev.ccpocket.app.pins.PinSyncIssue?> get() = pinLink.issue

    /** The pin-sync notice to show for this computer now (null = none, or dismissed). Carries no error text or path. */
    val projectPinIssueNotice: androidx.compose.runtime.State<PinIssueEvent?> get() = pinLink.notice

    /** Hide [shown]'s notice. The pins, the outbox and anything retained on this device are untouched. */
    fun dismissProjectPinIssue(shown: PinIssueEvent) = pinLink.dismiss(shown)

    /** The notice's retry: re-read this computer's pin storage and fetch its pins again. Not a reconnect. */
    fun retryProjectPins() = pinLink.retry()

    init {
        // #362: only the primary installs which binding speaks for each computer, from the pairing store itself and
        // once per process; satellites and later repositories merely acquire leases against it
        if (pinnedTo == null) projectPinRegistry.initializeAuthorityOnce { Pairing.loadAll() }
        bindProjectPins() // after paired/pairedList/demoMode exist: pins load from the bound computer's own scope
    }

    /** `demo=1` for the funnel events the demo also fires. [enterDemo] deliberately reuses the REAL state
     *  machine, so connected/session_opened/prompt_sent land whether or not a computer was ever paired —
     *  untagged, demo browsing read as activation (issue #278). Tag, don't suppress: demo usage is a metric
     *  of its own, and reports split on the parameter. */
    private fun demoTag(): Map<TelKey, Any> = if (demoMode.value) mapOf(TelKey.Demo to 1) else emptyMap()
    /** PREVIEW: brief connecting → end-to-end-encrypted opener shown before the demo project list. */
    val demoConnecting = mutableStateOf(false)
    val directories = mutableStateListOf<DirectoryEntry>()
    /** True once the first Directories of a session arrives — distinguishes "empty" from "still loading". */
    val directoriesLoaded = mutableStateOf(false)
    val refreshing = mutableStateOf(false)
    val sessions = mutableStateListOf<SessionSummary>()
    val sessionsDir = mutableStateOf<String?>(null)
    /** Custom session groups for [sessionsDir] (issue #119); empty = none / older daemon that omits them.
     *  Per-session membership rides on [SessionSummary.group] (a group id, or null = ungrouped). */
    val sessionGroups = mutableStateListOf<SessionGroup>()

    // ── #360 stage 2: the managed session list ─────────────────────────────────────────────────────────────
    // Negotiated per connection: nothing below sends a frame, or changes a row, unless THIS link's DaemonInfo advertised
    // supportsManagedSessions. The daemon's Sessions rows are kept as [legacySessions]; [sessions] is those rows with every
    // READY agent swapped for its managed list (see [mergeManagedSessions]). Any failed, refused or timed-out list read
    // drops the project back to the legacy rows — never to "no sessions".
    /** DaemonInfo.supportsManagedSessions on this connection; false = every legacy path, unchanged. */
    val daemonManagedSessions = mutableStateOf(false)
    /** DaemonInfo.supportsSessionObservationV1 on this connection (docs/design/DOTS-SESSION-OBSERVABILITY.md): read-only
     *  bindings and observe-only opens are offered only when true; an older daemon would silently ignore them. */
    val daemonSessionObservation = mutableStateOf(false)
    /** The open chat's observation snapshot from its latest SessionLive (null = a plain session / observe, or an older daemon). */
    val sessionObservation = mutableStateOf<dev.ccpocket.protocol.SessionObservation?>(null)
    /** A bind / unbind from the session-info sheet is in flight (one at a time). */
    val sessionObservationBusy = mutableStateOf(false)
    /** Why the last bind / unbind failed, and for WHICH session: the info sheet is opened per row, so an outcome
     *  without its session id would show under whichever session's sheet is opened next. Cleared on the next attempt. */
    val sessionObservationError = mutableStateOf<ObservationBindFailure?>(null)
    /** DaemonInfo.managedAgents, parsed; empty unless [daemonManagedSessions]. */
    val daemonManagedAgents = mutableStateOf<Set<AgentKind>>(emptySet())
    /** The listed project's accepted managed list; null = none accepted (legacy rows are showing). */
    val managedList = mutableStateOf<ManagedProjectList?>(null)
    /** Listed-project session ids whose native record a complete scan did not find ("original record unavailable"). */
    val managedMissing = mutableStateOf<Set<String>>(emptySet())
    /** The listed project's managed agents are waiting for their FIRST managed read on this link + computer: their
     *  rows are held back (an outside session must not flash in and vanish) and lists show a loading hint instead of
     *  "no sessions". Ends on arrival, failure or timeout — the latter two fall back to the legacy rows. */
    val managedListLoading = mutableStateOf(false)
    private var legacySessions: List<SessionSummary> = emptyList()
    /** Accepted lists of THIS connection + computer, by [managedKey]. Cleared on disconnect / computer switch. */
    private val managedByDir = HashMap<String, ManagedProjectList>()
    private class ManagedPending(val gen: Long, val workdir: String, val mutation: Boolean, val reply: kotlinx.coroutines.CompletableDeferred<Frame?>)
    private val managedPending = HashMap<String, ManagedPending>()
    /** Connection generation for managed.* replies: bumped on every DaemonInfo change of capability and every disconnect. */
    private var managedGen = 0L
    private var managedSeq = 0L
    private val managedFetches = HashMap<String, Job>()
    /** Every managed.* request is answered within this or treated as unanswered (an older daemon drops unknown frames). */
    internal var managedCallTimeoutMs = 15_000L
    /** One page of a managed list read (a large history scans slowly daemon-side). */
    internal var managedListPageTimeoutMs = 30_000L
    /** An enable: the daemon takes a complete scan before it commits READY. */
    internal var managedEnableTimeoutMs = 60_000L
    /** Longest the first-read loading state may hide managed agents' rows; past it the legacy rows show while the read goes on. */
    internal var managedLoadingMaxMs = 15_000L
    /** Listed-project [managedRowKey]s whose group placement is ambiguous across agents ("group unclear"). */
    val managedAmbiguous = mutableStateOf<Set<String>>(emptySet())
    /** A managed list accepted for a project that is no longer the listed one — see [ManagedAccepted]. */
    val managedAccepted = mutableStateOf<ManagedAccepted?>(null)
    /** The listed project read successfully before but its latest read failed: the list shown is the last accepted one
     *  (plus this app's own and running sessions) — lists say "couldn't refresh, showing the last result". */
    val managedListStale = mutableStateOf(false)
    /** Session ids this client saw announced by SessionLive on this link — created or opened from here. */
    private val managedSeenHere = HashSet<String>()
    /** An open without a resumeId is in flight: the next SessionLive names a session created here. */
    private var managedOpeningNew = false
    private var managedPriorSessionId: String? = null // the session we LEFT for a brand-new open: its late echo is not "created here"
    /** True when THIS connection may manage groups (issue #119): the daemon sent a groups array (owner on a
     *  group-aware daemon). Distinguishes it from the two "no groups" cases that both leave [sessionGroups]
     *  empty — a group-aware daemon with zero groups yet (show "+ New group" so the FIRST one is creatable)
     *  vs an older daemon that omits groups entirely (hide the affordance). */
    val groupsSupported = mutableStateOf(false)
    /** True when THIS connection may rename sessions (issue #158): the daemon stamped
     *  [Sessions.renameSupported] (owner on a rename-aware daemon). False — an older daemon —
     *  hides the rename entry instead of sending a frame the daemon would silently drop. */
    val renameSupported = mutableStateOf(false)
    /** True when THIS connection may archive sessions (issue #202): the daemon stamped
     *  [Sessions.archiveSupported] (owner on an archive-aware daemon). False — an older daemon —
     *  hides every archive affordance instead of firing frames the daemon would silently drop. */
    val archiveSupported = mutableStateOf(false)

    /** Every archived session across ALL projects (issue #202) — the cross-project archive view. Populated
     *  only by an explicit [listArchivedSessions]; each row's [SessionSummary.cwd] names its own project. */
    val archivedSessions = mutableStateListOf<SessionSummary>()
    val archivedRefreshing = mutableStateOf(false)

    /** The last archive/restore, for the confirmation toast (issue #202). The design deliberately offers the
     *  REVERSE VERB rather than an "Undo": the two directions are exact inverses, so the toast's action is
     *  the same call with the flag flipped — no undo stack, and the wording stays honest about what happens.
     *  [running] drives the "still running" note: a disappearing green dot is the one moment a user fears
     *  they killed the session, and archiving never stops anything. */
    data class ArchiveToast(
        val workdir: String,
        val sessionId: String,
        val title: String,
        val archived: Boolean,
        val running: Boolean,
        val at: Long,
        // the daemon refused this archive/restore (`archive_failed`): the same toast states the failure instead
        // of the optimistic confirmation, and its action retries the same verb
        val failed: Boolean = false,
    )

    val archiveToast = mutableStateOf<ArchiveToast?>(null)
    /** The last archive/restore asked for — what an `archive_failed` (which names no session) answers to. */
    private var archiveTarget: ArchiveToast? = null

    fun dismissArchiveToast() { archiveToast.value = null }
    /** The daemon's refusal of the LAST [renameSession] attempt (issue #158), keyed to the session it
     *  targeted. Renames are asked from the SESSIONS list, so the feedback belongs there — the most
     *  common refusal (renaming a terminal-held session from the sidebar) happens with no chat open at
     *  all, and whatever chat IS open is an unrelated session whose transcript must not absorb the
     *  error line. Cleared by the next attempt / [dismissRenameError]. */
    val renameError = mutableStateOf<RenameRefusal?>(null)
    private var renameTarget: String? = null // the sessionId the in-flight RenameSession asked about

    // ── session rewind / fork (issue #282, docs/design/REWIND-FORK.md) ──────────────────────────────

    /** The message a rewind/fork was asked about, held while the dry run is out and the confirmation
     *  sheet is up. [text] is the anchor's own wording — the composer is prefilled with it after a
     *  rewind, which is the whole point of the gesture ("say that again, differently"). */
    data class RewindTarget(val convoId: String, val seq: Long, val uuid: String, val text: String, val mode: String)

    /** What the confirmation sheet is showing. `null` = no sheet. [counts] is null while the dry run is
     *  in flight — the sheet opens immediately in a loading state rather than after a round trip, so the
     *  gesture feels answered even on a slow link. */
    data class RewindSheet(val target: RewindTarget, val counts: RewindCounts? = null, val submitting: Boolean = false)
    data class RewindCounts(val turns: Int, val toolCalls: Int)

    val rewindSheet = mutableStateOf<RewindSheet?>(null)

    /** The daemon's machine-readable refusal of the last rewind attempt (a [dev.ccpocket.protocol.RewindRefusal]
     *  value), surfaced as a transient bar. Never rendered raw — the UI maps known values to copy and
     *  falls back to a generic line for anything a newer daemon invents. */
    val rewindError = mutableStateOf<String?>(null)

    fun dismissRewindError() { rewindError.value = null }

    /** Where the OPEN conversation came from, when this app is the one that branched it (issue #282).
     *  Deliberately local and short-lived rather than read back off the session list: the branch has no
     *  transcript — and therefore no list row and no lineage ledger entry — until its first turn, so for
     *  the whole "rewound, now retype it" window the client's own memory is the only source there is.
     *  [convoId] scopes it: the banner shows only while that exact conversation is on screen. */
    data class SessionLineage(val convoId: String, val mode: String, val fromSessionId: String?, val fromTitle: String)

    val sessionLineage = mutableStateOf<SessionLineage?>(null)

    /** The cut that has been SENT and is waiting for its [dev.ccpocket.protocol.RewindDone].
     *  Deliberately outlives [rewindSheet]: the daemon opens the branch and announces it BEFORE it answers
     *  the request, so by the time the answer lands `convoId` may already be the branch's — matching the
     *  answer against the live conversation would drop it exactly when it succeeded. Cleared by the answer
     *  (or by a conversation switch, which orphans it). */
    private var rewindAwaiting: RewindTarget? = null
    /** The open conversation's stream. Extracted to [ChatTranscript] (issue #311) so the desktop's split
     *  panes assemble their extra conversations with the same code; the field stays the repository's own. */
    val transcript = ChatTranscript()
    val messages get() = transcript.messages

    /** Conversations the desktop keeps live BESIDE this one (issue #311). Empty everywhere else — the
     *  phone opens no panes — which is what makes [SidePanes.route] below a no-op on mobile. */
    // the 4th arg reads the live #122 capability (issue #329): a supportsPromptRecovery daemon owns prompt
    // redelivery, so a column must not arm its ack→turn watchdog and misreport a slow large-context turn.
    val sidePanes = SidePanes(scope, ::send, ::newPromptId, daemonOwnsPromptRecovery = { daemonOwnsPromptRecovery },
        diagnosticsSupported = { daemonDiagnostics && paired.value?.role == BindingRole.OWNER && !demoMode.value },
        productDimensions = ::productDimensions,
        receiptExpired = { cid, pid -> promptOutcomes.receiptExpired(cid, pid, appIsForeground.value) },
        responseExpired = { cid, pid, queued -> promptOutcomes.responseExpired(cid, pid, appIsForeground.value, queued) },
        handleLocalCommand = ::handleLocalSystemCommand,
        controlsBlocked = { daemonControlsBlocked })
    val pendingImages = mutableStateListOf<PendingImage>() // photos staged in the composer (pre-send)
    val pendingFiles = mutableStateListOf<PendingFile>()   // files staged/uploading into the workspace inbox (issue #90)
    private var fileUploadJob: Job? = null                 // the chunk-send loop of the ONE Uploading file
    private var fileAckDeadline: Job? = null               // last chunk sent → FileUploaded receipt guard
    // FileUploadProgress state of the ONE Uploading file: receivedChunks from the latest receipt (paces the
    // send loop), whether this daemon sends receipts at all, and whether the send loop has finished.
    private val uploadAcked = MutableStateFlow(0)
    private var uploadProgressSeen = false
    private var uploadSendDone = false
    private var pendingIdSeq = 0L
    val convoId = mutableStateOf<String?>(null)
    val workdir = mutableStateOf<String?>(null)
    val chatTitle = mutableStateOf<String?>(null)            // session title for the chat header (client-side)
    val pendingAsk = mutableStateOf<PermissionAsk?>(null)
    /** Ordered waiting room behind [pendingAsk] (approval design M1): a same-session ask arriving while a
     * card is already up QUEUES here instead of overwriting it — three back-to-back asks are shown one by
     * one, none lost. Invariant: non-empty only while [pendingAsk] is non-null (resolving pops the head). */
    private val askQueue = mutableListOf<PermissionAsk>()
    /** "n / m" for the current approval burst (1-based position, burst total) — null while only one card
     * is in flight, so the single-ask UI stays exactly as before. */
    val askQueueProgress = mutableStateOf<Pair<Int, Int>?>(null)
    /** M3 advisory risk per pending ask (composite key, P1-3) — updates the card badge in place, never
     * the daemon deadline. */
    val askRisk = mutableStateMapOf<ApprovalKey, PermissionRiskUpdated>()

    /** The current card's advisory risk LEVEL, if any (M3) — the desktop card's badge input. */
    fun riskFor(ask: PermissionAsk): String? = riskDetailFor(ask)?.risk

    /** The current card's FULL risk event (M3): level plus reason, reason codes and assessed time. The
     *  Secure Approval sheet renders the evidence, not just the badge — a level with no reason is a verdict
     *  the user can't check. */
    fun riskDetailFor(ask: PermissionAsk): PermissionRiskUpdated? = askRisk[ApprovalKey(ask.convoId, ask.askId)]

    /** issue #100: is THIS exact ask the one the daemon reported TIMED_OUT? Composite-matched (P1-3). */
    fun askTimedOut(ask: PermissionAsk): Boolean = timedOutAskId.value == ApprovalKey(ask.convoId, ask.askId)
    private var askBurstTotal = 0
    private var askBurstDone = 0
    /** Daemon-authoritative account-wide approval queue for this machine. Kept across transient reconnects;
     * only a fresh [PendingApprovals] replaces it, so a network blip never masquerades as "all clear".
     * §18.1 P1-3: keyed by the COMPOSITE [ApprovalKey] — askId alone is only unique per agent connection,
     * so two sessions both asking as "1" must stay two rows. */
    val pendingApprovals = mutableStateMapOf<ApprovalKey, PendingApproval>()
    // issue #100: the askId the daemon reported as TIMED_OUT — the permission sheet for THIS exact ask renders
    // its terminal "timed out / auto-denied" state instead of vanishing. Matched by id, so a stale value can
    // never bleed onto the next card (askIds are unique per request).
    val timedOutAskId = mutableStateOf<ApprovalKey?>(null)
    val slashCommands = mutableStateListOf<SlashCommand>()   // composer "/" autocomplete, pushed by the daemon
    val terminalEntries = mutableStateListOf<TerminalEntry>() // quick-terminal history for the active session (issue #3)
    val terminalBusy = mutableStateOf(false)                  // a shell command is awaiting approval/result
    val changedFiles = mutableStateListOf<ChangedFile>()      // files this session touched (issue #36) — filled on demand
    val changedFilesLoading = mutableStateOf(false)
    val changedFilesUnavailable = mutableStateOf(false)       // no reply (old daemon silently drops the frame) — distinct from "no files"
    val viewedFilePath = mutableStateOf<String?>(null)        // non-null = file viewer open (content may still be loading)
    val viewerDeferred = mutableStateOf(false)                // …but kept off screen: a tapped document heading straight for the native previewer (FileViewer.kt DocumentOpener)
    val viewedFile = mutableStateOf<FileContent?>(null)       // the loaded content; ok=false carries a user-facing error
    val viewedFileProgress = mutableStateOf<Pair<Long, Long>?>(null) // received/total bytes of an in-flight chunked read (#134 · 0714 A1 determinate bar)
    val viewedFileDiff = mutableStateOf<FileDiff?>(null)      // the loaded line-level diff; ok=false = none/too-old daemon
    val exportWaiting = mutableStateOf(false)                 // an ExportFile awaits the owner's approval/reply (issue #67 v2)

    // ── Git panel (issue #280) + worktrees (issue #281): owner-only, per-session surfaces ────────
    // Every request below is a NEW frame family, so an old daemon drops it silently — each one arms
    // an 8s deadline that lands in the honest "update the computer" state rather than spinning.
    val gitStatus = mutableStateOf<GitStatus?>(null)          // the repository's whole state (Screen A)
    val gitStatusLoading = mutableStateOf(false)
    val gitStatusUnavailable = mutableStateOf(false)          // no reply — the daemon predates pocket/git.*
    val gitDiff = mutableStateOf<GitDiff?>(null)              // the open file diff (Screen B); ok=false = none/too-old
    val gitDiffPath = mutableStateOf<String?>(null)           // non-null = the git diff screen is open
    val gitDiffStaged = mutableStateOf(false)                 // which side the Working|Staged control shows
    val gitBusyOp = mutableStateOf<String?>(null)             // the verb whose button spins; nothing ELSE locks (A4)
    val gitError = mutableStateOf<GitActionResult?>(null)     // the last failed action — drives the A5/A6 strip
    // A fetch changes nothing local, so without this the panel answers a successful fetch with silence
    // (issue #280 真机反馈 1). Cleared the moment the next verb starts — it is a receipt, not a state.
    val gitFetchNote = mutableStateOf<GitFetchReport?>(null)
    val gitPendingConfirm = mutableStateOf<GitActionPreview?>(null) // a two-step verb's preview → Screen D / C1-C2
    val worktrees = mutableStateOf<WorktreeList?>(null)       // every checkout of this repository (#281 Screen A)
    // the post-create receipt (#281 功能范围「在新建 worktree 中启动会话」, restored by #294 真机反馈):
    // a successful worktree.add answers with the created path, and the sheet it drives offers to open a
    // session there. A receipt, not a state — dismissed by hand or replaced by the next add.
    val worktreeCreated = mutableStateOf<WorktreeCreated?>(null)
    val worktreesLoading = mutableStateOf(false)
    val worktreesUnavailable = mutableStateOf(false)          // no reply — the daemon predates pocket/worktree.*
    val pathListing = mutableStateOf<PathEntries?>(null)     // latest @-file completion listing (issue #75); match its subPath before use
    val browseListing = mutableStateOf<PathEntries?>(null)   // latest anchored folder-browse listing (issue #152); match its (workdir, subPath) before use
    // ── 文件浏览「全部」视角的逐层缓存（文件浏览双视角）────────────────────────────────────────────
    // @ 补全用的是「最新一条回复」这种单槽语义（[pathListing]），树/下钻要的是「每层各留一份」，
    // 两者形状不同，所以给树一个独立的槽：key = '/'-keyed subPath（"" = workdir 本身），value = 那层
    // 的原始 [PathEntries]（entries + truncated 都要，截断提示按层显示）。同一层不重复请求，返回上层
    // / 切视角都直接命中缓存；面关闭时 [clearFileTree] 清空（下次打开重新读到最新磁盘状态）。
    val fileTree = mutableStateMapOf<String, PathEntries>()
    private val fileTreePending = mutableSetOf<String>()      // 已发出、还没回来的层——回复只在这里登记过才落进 [fileTree]
    // 手机上打开查看器会把文件 sheet 整个移出 composition（App 的全屏路由早于 sheet 就 return 了），
    // 所以「当前视角 + 当前所在层」不能用 sheet 内部的 remember——从查看器返回会掉回变更视角的根目录。
    // 放在这里跟着会话走：查看器来回一趟原地不动，换会话则复位。
    val filesAllView = mutableStateOf(false)                 // true = 全部视角（默认 false = 变更）
    val fileTreeSubPath = mutableStateOf("")                 // 全部视角当前所在层（'/'-keyed）
    val browseRoots = mutableStateOf<List<String>>(emptyList()) // #176: fs roots latched from the "~" home-anchor reply (empty on an old daemon → root switcher hidden)
    private var lastBrowseAnchor: String = BROWSE_HOME       // #176: anchor of the LATEST browseDirs request — a real fs root ("/", "C:\") routes its reply by matching this
    private var lastBrowseSub: String? = null                // subPath of the LATEST browseDirs request — only its reply may land in browseListing (#152 复核: stale out-of-order replies dropped)
    val mode = mutableStateOf(PermissionMode.DEFAULT)        // current execution/permission mode
    val permissionMode = mutableStateOf<String?>(null)       // backend-native mode: Claude `auto`
    val model = mutableStateOf<String?>(null)                // daemon's actual model for this session (header + info sheet)
    val sessionAgent = mutableStateOf<AgentKind?>(null)      // backend driving this session (Claude/Codex) — header badge
    val effort = mutableStateOf<String?>(null)               // reasoning effort: low|medium|high|xhigh|max (null = default)
    // extended thinking, INDEPENDENT of effort (issue #345): null = CLI default (incl. the user's global
    // alwaysThinkingEnabled), true/false = --thinking enabled/disabled baked at the next launch. Gateway
    // machines need it: models that reject thinking content fail high-effort turns otherwise.
    val thinking = mutableStateOf<Boolean?>(null)
    val serviceTier = mutableStateOf<String?>(null)          // Codex `priority` = Fast (independent from effort)

    /** The backend-native AGENT preset this session runs under (issue #333; dsh standard / minimal / …).
     *  READ-ONLY: it is chosen at session start and the backend locks it once the session produces output,
     *  so nothing in the App may offer to change it mid-session. Null = the backend's default, not
     *  applicable, or a daemon too old to say — all three render as "no preset row". */
    val sessionAgentPreset = mutableStateOf<String?>(null)
    val sessionOrigin = mutableStateOf<String?>(null)        // external trigger source, e.g. "feishu-bot" → header "via …" chip (issue #91)
    val contextWindow = mutableStateOf<Long?>(null)          // context capacity in tokens (derived from model if daemon omits it)
    val contextUsed = mutableStateOf<Long?>(null)            // ~tokens occupying the window (from the last turn's usage)

    /** Observed occupancy beyond the declared window PROVES a bigger one (beta-1M, or an alias the window
     *  table didn't know — a `/model fable` session once pinned the statusline at 100% mid-1M-session).
     *  The rule itself lives in ONE place — [dev.ccpocket.protocol.provenWindow] (daemon announce paths
     *  call it too); this is the phone's defensive re-check against old daemons. Codex sessions
     *  keep window=null (raw-token display) and are untouched.
     *
     *  An explicit user override is EXEMPT (issue #159): the rule infers a window from a declaration we
     *  guessed, but a hand-typed number isn't a guess — it's the user telling us the answer. Without this
     *  guard the inference outranks them: type 256000 for a gateway model, cross 256k, and the denominator
     *  silently becomes 1M — the percentage drops off a cliff and the setting looks broken. That made the
     *  custom field this issue asked for pointless, since the value it writes wouldn't survive use. */
    private fun upgradeWindowIfProven() {
        // #169: the exemption follows the EFFECTIVE override for the running model, not a single global flag —
        // otherwise a value typed for model A would also suppress the upgrade while model B is running.
        if (contextWindowOverrideFor(model.value) != null) return
        val win = contextWindow.value ?: return
        contextWindow.value = dev.ccpocket.protocol.provenWindow(win, contextUsed.value)
    }

    /** Re-derive the live statusline denominator from the current model + overrides, then let the proven-window
     *  rule have its say. Shared by both override setters so a mid-session change shows up immediately instead of
     *  waiting for the next SessionLive/relaunch (issue #60), and so the derive order lives in ONE place. */
    private fun reapplyContextWindow() {
        if (convoId.value == null) return
        val claudeish = (sessionAgent.value ?: AgentKind.CLAUDE) == AgentKind.CLAUDE
        contextWindow.value = contextWindowOverrideFor(model.value)
            ?: (if (claudeish) contextWindowFor(model.value) else null)
        upgradeWindowIfProven()
    }
    val backgroundJobs = mutableStateListOf<BackgroundJob>() // bg shells / sub-agents / monitors the daemon is tracking

    // ── Workflow orchestration (issue #106) ──────────────────────────────────────────────────────
    /** Workflow runs for the ACTIVE conversation, keyed by runId — live pushes and replayed finished
     *  manifests both land here; the chat card + progress tree render from this one map. */
    val workflowRuns = mutableStateMapOf<String, WorkflowRun>()

    /** On-demand full prompt/return per agent, keyed "runId#index" ([fetchWorkflowAgentDetail]). */
    val workflowAgentDetails = mutableStateMapOf<String, WorkflowAgentDetail>()

    /** Non-null = the full-screen workflow run view is open on this run. */
    val viewedWorkflowRunId = mutableStateOf<String?>(null)

    /** The run a chat Tool card binds to: live cards match the run's originating tool_use id;
     *  replayed cards carry the run id itself ([ChatItem.Tool.workflowRunId]). */
    fun workflowFor(item: ChatItem.Tool): WorkflowRun? =
        item.workflowRunId?.let { workflowRuns[it] }
            ?: item.taskId?.let { tid -> workflowRuns.values.firstOrNull { it.toolUseId == tid } }

    fun openWorkflow(runId: String) { useFeature(ProductFeature.WORKFLOW_RUN); viewedWorkflowRunId.value = runId }
    fun closeWorkflow() { viewedWorkflowRunId.value = null }

    /** Ask the daemon for one agent's full prompt/return (detail sheet). Cached per (run, index);
     *  an old daemon drops the frame silently — the sheet keeps showing the snapshot previews. */
    fun fetchWorkflowAgentDetail(runId: String, agentIndex: Int, agentId: String?) {
        val key = "$runId#$agentIndex"
        if (workflowAgentDetails.containsKey(key)) return
        val convo = convoId.value ?: return
        scope.launch { send(GetWorkflowAgentDetail(convo, runId, agentIndex, agentId)) }
    }
    val allowRules = mutableStateListOf<String>()            // "Always allow" scopes remembered this session
    private val pendingGrantMutations = mutableMapOf<String, PendingGrantMutation>()
    val switching = mutableStateOf(false)                    // a mode switch is relaunching the session
    val opening = mutableStateOf(false)                      // an OpenSession is in flight — one-tap entries disable on it (a double-tap would open two fresh sessions)
    // A chat→chat switch is in flight (issue #165). [openSession] nulls convoId while it waits for the
    // daemon, and the router falls to the session LIST whenever convoId is null — so without this the
    // switcher visibly bounced you out to a list for a beat before landing. Cleared wherever [opening] is.
    val switchingSession = mutableStateOf(false)
    val openTimedOut = mutableStateOf(false)                 // the daemon never answered an OpenSession within 8s — slim banner, auto-dismissed (issue #41)
    /** Which failure the [openTimedOut] banner is reporting (issue #340). Only meaningful WHILE that flag
     *  is true: it is written immediately before the flag is raised, and deliberately not cleared with it,
     *  so none of the five paths that lower the flag has to remember a second field to reset. */
    val openTimedOutReason = mutableStateOf(OpenFailure.COMPUTER)
    private var openGen = 0                                  // generation counter matching each openSession call to its own safety-net timer
    private var openDispatchedGen = 0                        // current generation has reached its OpenSession send (#235 identity handoff)
    private val appIsForeground = mutableStateOf(true)
    val inForeground: Boolean get() = appIsForeground.value
    private var connectionRecovery: ProductOutcome? = null
    private var connectionDiagnostic: OperationTrace? = null
    private var connectionDiagnosticEnded = false
    private val approvalOutcomes = ApprovalOutcomeTracker()
    private val promptOutcomes = PromptOutcomeTracker(scope, { appIsForeground.value }, { promptTurnTimeoutMs })
    private val backgroundOutcomes = BackgroundOutcomeTracker()
    fun exposeFeature(feature: ProductFeature) = ProductFeatures.expose(feature, productDimensions())
    /** [extra]: a fixed-vocabulary qualifier only ([TelKey.Target] / [TelKey.Result]) — never a path, id or text. */
    fun useFeature(feature: ProductFeature, extra: Map<TelKey, Any> = emptyMap()) =
        ProductFeatures.used(feature, productDimensions() + extra)
    private var daemonDiagnostics = false
    private var openObservation: SessionOpenObservation? = null
    private var historyDiagnosticDeadline: Job? = null
    val historyLayoutToken = mutableStateOf<String?>(null)
    val latestDiagnosticId = mutableStateOf<String?>(null)
    private fun productDimensions() = demoTag() + mapOf<TelKey, Any>(
        TelKey.UsageMode to if (demoMode.value) "demo" else "own",
        TelKey.Backend to (sessionAgent.value ?: AgentKind.CLAUDE).name.lowercase(),
    )
    val contentLayoutToken: String? get() = if (!appIsForeground.value) null else historyLayoutToken.value ?: promptOutcomes.layoutToken(convoId.value)
    fun sideContentLayoutToken(pane: SidePane): String? = if (!appIsForeground.value) null else pane.historyLayoutToken.value ?: promptOutcomes.layoutToken(pane.convoId.value)
    fun onSideContentLaidOut(pane: SidePane, token: String, hasVisibleContent: Boolean, lastVisibleContent: Int) {
        if (!appIsForeground.value) return
        if (pane.historyLayoutToken.value == token) pane.onHistoryLaidOut(token, hasVisibleContent)
        else pane.convoId.value?.let { promptOutcomes.visible(it, token, pane.messages, lastVisibleContent) }
    }
    fun onHistoryLaidOut(token: String, hasVisibleContent: Boolean, lastVisibleContent: Int = -1) {
        if (historyLayoutToken.value != token) {
            convoId.value?.let { promptOutcomes.visible(it, token, messages, lastVisibleContent) }
            return
        }
        val observation = openObservation ?: return
        if (historyLayoutToken.value != token || observation.context.traceId != token || observation.convoId != convoId.value) return
        observation.laidOut(hasVisibleContent)
        historyDiagnosticDeadline?.cancel(); historyDiagnosticDeadline = null
        historyLayoutToken.value = null
    }
    private var openDiagnostic: OperationTrace? = null
    private fun cancelOpenDiagnostic() {
        openObservation?.fail(ProductResult.CANCELLED, ErrorCode.CANCELLED)
        openObservation = null
        historyDiagnosticDeadline?.cancel(); historyDiagnosticDeadline = null
        historyLayoutToken.value = null
        openDiagnostic?.finish(Outcome.CANCELLED)
        openDiagnostic = null
    }
    private var openJob: Job? = null                         // owns both the state-switch worker and its 8s deadline
    /**
     * Explicit navigation fence (issue #226). [sessionKey] intentionally survives [backToBrowse] so a
     * draft keeps its durable key, but it therefore cannot also prove that the user still wants a chat
     * route. Once the user backs out, late SessionLive re-announces from that same session are background
     * state and must not bind [convoId] again. A later explicit [openSession] lowers the fence.
     *
     * Default false preserves the cold/test bootstrap seam where a first SessionLive establishes an
     * otherwise-unbound view; every real browse action raises it before any late frame can arrive.
     */
    private var sessionNavigationFenced = false

    /**
     * Issue #349 — the same fence, one route up: the workdir of the latest explicit "enter this project".
     * Set by [listSessions], the ONE entry point every user-initiated browse funnels through (phone project
     * rows, the desktop sidebar/RepoDesktopModel, FleetCoordinator's browse/focus, [switchToSession]), and
     * dropped whenever the user leaves the list ([backToDirectories], a push tap that jumps straight into a
     * chat, [disconnect], [demoteToSatellite]). Read only by [acceptsSessions].
     */
    private var browseIntentDir: String? = null
    /** The workdir of an in-flight BRAND-NEW OpenSession (resumeId == null), armed by [openSession] and
     *  disarmed when its SessionLive answer lands (or the open fails / times out). A brand-new session has
     *  no sessionId to recognize its announce by, so the #219 identity guard in the SessionLive handler
     *  matches the answer on this workdir instead. Resume opens never need it — their announce carries the
     *  resumed sessionId, which [sessionKey] already pins. */
    private var pendingNewOpenWd: String? = null

    /** One open request's full identity: everything [openSession] needs to REPLAY it (the desktop's retry)
     *  and enough to tell two requests apart (the no-op guard). Issue #235. */
    private data class OpenAttempt(
        val wd: String,
        val resumeId: String?,
        val startMode: PermissionMode,
        val title: String?,
        val agent: AgentKind?,
        val startPermissionMode: String?,
        val startModel: String?,
        /** issue #333 — NEW sessions only; see [openSession]. */
        val startAgentPreset: String? = null,
    )

    /** The open currently in flight, claimed SYNCHRONOUSLY by [openSession] before it launches (issue #235).
     *  [opening] alone could not gate a double-click: it was raised inside the coroutine, so two clicks in
     *  the same frame both got past it and the second one's CloseSession+OpenSession tore down the session
     *  the first had just landed. Released on every terminal path — the SessionLive answer, a PocketError,
     *  the 8s net, disconnect/demote — exactly where [pendingNewOpenWd] is, so a claim can never outlive
     *  the request that made it. (The wire carries no request id; releasing on any of those is the
     *  provably safe direction — an early release only re-enables a retry, it never opens anything.) */
    private var openInFlight: OpenAttempt? = null

    /** The last open asked for, kept PAST its terminal path so [retryOpen] can replay the same request —
     *  the desktop's open-failed pane offers a retry and must not silently re-open under other flags. */
    private var lastOpenAttempt: OpenAttempt? = null
    val autoFocusComposer = mutableStateOf(false)            // brand-new session: ChatScreen raises the keyboard once on landing (consumed there)
    val streaming get() = transcript.streaming
    /** Whether this conversation's daemon has been seen reporting tool outcomes live — see [ChatTranscript.toolOutcomesLive]. */
    val toolOutcomesLive get() = transcript.toolOutcomesLive
    val observing = mutableStateOf(false) // viewing a session running outside the daemon (read-only tail)
    private var currentSessionId: String? = null

    // ── incremental reattach + older-history paging (issue #147) ─────────────────────────────────────
    // The transcript cursor the last full/delta ConvoHistory left us at, and which session it belongs
    // to — echoed back as OpenSession.lastEventSeq on reconnect re-opens so the daemon replays only the
    // delta. In-memory only, by design: a delta is only meaningful while `messages` still holds the
    // transcript it continues; a fresh open always replays in full.
    private var historySeq: Long? = null
    private var historySeqSession: String? = null
    /** The rows the daemon REPLAYED into this conversation (full window + deltas + older pages, in order) —
     *  the transcript from [historyFirstSeq] up to [historySeq], with nothing the live stream added. Null
     *  whenever there is no cursor. Kept beside the cursor in lockstep, it is what a left session parks in
     *  [sessionCache]: the live list itself also holds rows no delta could ever line up with. */
    private var historyRows: List<ChatItem>? = null
    // older-history paging: the on-screen window's oldest cursor + whether more exists on disk
    private var historyFirstSeq: Long? = null
    val historyHasMore = mutableStateOf(false)
    val historyLoadingOlder = mutableStateOf(false)
    private var historyPageDeadline: Job? = null
    /** Alive for [HISTORY_PAGE_RESEND_MS] after an older-history request went out: while it is, asking for the
     *  SAME page again is a no-op. The spinner's deadline is 10 s, but a page that is merely slow is still on
     *  its way (and still accepted), and the callers that retry — the chat list re-evaluating as rows stream in,
     *  a reader nudging the top — must not hand a slow link the same 64 KB again every time something on screen
     *  changes. Cancelled the moment a page lands or the window is re-anchored. */
    private var historyPageCooldown: Job? = null
    /** The anchor (beforeSeq) of an outstanding older-history request, or null when none is in flight
     *  (issue #147). This — NOT [historyLoadingOlder] — is what gates an incoming [ConvoHistoryPage]:
     *  on a slow cross-border link the reply deadline may already have collapsed the spinner, yet the
     *  page is still a valid reply we must ACCEPT, not drop (the old bug: a page that took >10s was
     *  discarded and paging was permanently disabled). Cleared the moment a page lands (which dedupes a
     *  duplicate late fan-out) or the transcript/anchor is reset out from under it. An unsolicited page
     *  (null here) is dropped — the old `historyLoadingOlder` guard's role, now anchored on the request. */
    private var historyPageAnchor: Long? = null
    /**
     * Is [f] the reply to the older-history request that is outstanding right now? A page frame carries no
     * request id, but it does carry cursors, and a reply to "rows before X" can only hold rows before X.
     *
     * This is what makes a re-sent request safe. On a slow link the same page can be asked for twice (the
     * 30 s lost-page retry), and both replies arrive — the second one after the first has already moved the
     * anchor down and the NEXT page has been requested. Accepting it on "some request is outstanding" alone
     * prepended the same rows a second time and then threw the real next page away as unsolicited.
     */
    private fun answersOutstandingPage(f: ConvoHistoryPage): Boolean {
        val anchor = historyPageAnchor ?: return false
        if (f.messages.any { row -> row.seq?.let { it >= anchor } == true }) return false
        val first = f.firstSeq ?: return true // no cursor at all: an older daemon's shape, accepted as it always was
        // rows start strictly before the anchor; an empty page (a read failure that keeps the cursor) names the
        // very anchor it answered
        return if (f.messages.isEmpty()) first <= anchor else first < anchor
    }

    /** Bumped each time a FULL window replaces this conversation's history (an open, a reattach that could not
     *  continue as a delta, a long-absence delta the daemon turned into a first window). The chat list starts
     *  its short-window paging budget afresh on it: what the previous window's pages showed says nothing about
     *  this one. Like [historyPrependGen], a counter that only ever grows. */
    val historyWindowGen = mutableStateOf(0)

    /** How many rows the last page PREPENDED (read with [historyPrependGen]) — the chat list scrolls
     *  by this to keep the viewport anchored on the row the user was reading. */
    var lastHistoryPrependCount = 0
        private set
    val historyPrependGen = mutableStateOf(0)

    // ── lean history (docs/design/SLOW-LINK-RESILIENCE.md §6) ─────────────────────────────────────────
    /** Whether this app declares the lean-history capabilities: its chat pages a window that does not fill the
     *  screen and fetches a previewed picture's full version on open. The platform's answer; a test seam so the
     *  phone behaviour can be exercised on the desktop test runtime. Read when the capabilities are declared. */
    internal var leanHistory: Boolean = dev.ccpocket.app.supportsLeanHistory()

    /** The connected daemon advertised lean history (`DaemonInfo.supportsLeanHistory`): its older-history pages
     *  are bounded by bytes, so a window too short to scroll may fetch a few of them on its own. Against an
     *  older daemon a page is up to a hundred full rows, and the chat keeps to the single automatic page it
     *  always fetched. Follows the handshake like every other daemon capability. */
    val daemonLeanHistory = mutableStateOf(false)

    /** Full versions of pictures the daemon sent as previews, by their ref (`ImageData.ref`). Filled by
     *  [requestFullImage] when the viewer opens one; the viewer swaps the preview for it in place. A handful at
     *  most ([FULL_IMAGES_KEPT]) — the transcript on the computer is the store, this is only what is on screen. */
    val fullImages = mutableStateMapOf<String, ByteArray>()
    /** Refs with a [FetchImage] in flight → that request's id. A reply for any other id is stale and ignored. */
    val fullImagePending = mutableStateMapOf<String, String>()
    /** Refs the daemon could not produce (or did not answer in time). The viewer keeps the preview and says so;
     *  opening the picture again asks again. */
    val fullImageUnavailable = mutableStateMapOf<String, Boolean>()
    /** The refs in [fullImages], oldest first — which one makes room for the next. */
    private val fullImageOrder = ArrayDeque<String>()

    /**
     * The viewer is showing the picture [ref] stands for — fetch its full version unless it is already here or
     * on its way. [seq] is the row's transcript cursor (null on a card that only arrived live) and [index] the
     * picture's position on the row: with them the daemon can read the picture back off the transcript even
     * after a restart. One request per ref at a time; a daemon that never answers is given up on after
     * [FULL_IMAGE_TIMEOUT_MS] so the indicator cannot spin for ever, and the preview stays either way.
     */
    fun requestFullImage(ref: String, seq: Long?, index: Int) {
        val convo = convoId.value ?: return
        if (demoMode.value || ref in fullImages || ref in fullImagePending) return
        val requestId = newPromptId()
        fullImagePending[ref] = requestId
        fullImageUnavailable.remove(ref)
        scope.launch { send(FetchImage(convo, ref, seq = seq, index = index, requestId = requestId)) }
        scope.launch {
            delay(FULL_IMAGE_TIMEOUT_MS)
            if (fullImagePending[ref] == requestId) { fullImagePending.remove(ref); fullImageUnavailable[ref] = true }
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun onImageContent(f: ImageContent) {
        // only the reply to the request that is still outstanding for this ref: a late answer to one the
        // session switch (or the deadline) already retired must not resurrect state for a chat we left
        val outstanding = fullImagePending[f.ref] ?: return
        if (outstanding != f.requestId) return
        fullImagePending.remove(f.ref)
        val bytes = f.image?.let { runCatching { Base64.Default.decode(it.base64) }.getOrNull() }
        if (bytes == null) { fullImageUnavailable[f.ref] = true; return }
        // the oldest goes first once the bound is reached (the state map itself keeps no order)
        while (fullImageOrder.size >= FULL_IMAGES_KEPT) fullImages.remove(fullImageOrder.removeFirst())
        fullImageOrder.addLast(f.ref)
        fullImages[f.ref] = bytes
    }

    /** The cursor to ride an [OpenSession] re-open (issue #147): the stored seq only when the target
     *  session still matches the one it was recorded for AND we still hold its transcript; else 0 =
     *  "replay in full, but this client understands delta frames" (arms the observe tail's deltas).
     *  Never null from a new client — null is how an OLD client looks on the wire. */
    private fun lastEventSeqFor(sid: String?): Long =
        historySeq?.takeIf { sid != null && historySeqSession == sid && messages.isNotEmpty() } ?: 0L

    /** Forget the #147 cursors/paging — every place the transcript itself is dropped must call this,
     *  or a stale cursor would ask the daemon to continue a transcript we no longer hold. */
    private fun resetHistoryPaging() {
        historySeq = null; historySeqSession = null; historyFirstSeq = null; historyRows = null
        historyHasMore.value = false; historyLoadingOlder.value = false
        historyPageDeadline?.cancel(); historyPageDeadline = null
        historyPageCooldown?.cancel(); historyPageCooldown = null
        historyPageAnchor = null
        lastHistoryPrependCount = 0
        // the fetched full pictures belong to the transcript being dropped; an answer still on its way finds
        // no pending request and is ignored
        fullImages.clear(); fullImageOrder.clear(); fullImagePending.clear(); fullImageUnavailable.clear()
    }

    // ── recently left sessions, kept in memory for a delta reopen (session-open latency, plan #1) ────────
    /** The last few conversations this screen left: their replayed rows + cursor, so reopening one paints at
     *  once and asks only for the delta. Per computer by key, and cleared wherever the computer's identity
     *  goes ([disconnect] — which unpair, a cold switch, add-device and leaving the demo all run — plus
     *  [demoteToSatellite], [enterDemo] and a relay AuthError). Memory only. */
    private val sessionCache = SessionHistoryCache()

    /** Which computer a cached history belongs to: the binding's relay, account, pinned daemon key and this
     *  device's id (a re-pair mints a new device id, so even the same computer re-paired never matches an
     *  entry from before). The credential stays out of it. Null = nothing may be cached or served: no binding,
     *  or the demo, whose sessions are not any computer's. */
    private fun historyCacheIdentity(): String? =
        paired.value?.takeIf { !demoMode.value }?.let { "${it.relay}|${it.accountId}|${it.daemonPub}|${it.deviceId}" }

    /** Park the conversation being left in [sessionCache] — call right BEFORE [resetHistoryPaging] on a path
     *  that leaves a session for another view (open another, back to the list, stop). Only the replayed rows
     *  and their cursor go in ([historyRows]), never the live list, so streaming text, pending prompts and
     *  question/approval cards cannot be cached: a session left mid-turn parks its last replay, and the next
     *  open's delta (or full fallback, when a late outcome patched an already-cached row) brings the rest. */
    private fun stashHistory() {
        val rows = historyRows ?: return
        val sid = historySeqSession ?: return
        val seq = historySeq ?: return
        val identity = historyCacheIdentity() ?: return
        sessionCache.put(SessionHistoryCache.Key(identity, sid), rows, seq, historyFirstSeq, historyHasMore.value)
    }

    /** Test seam: how many sessions are parked, and their accounted size. */
    internal val sessionCacheSizeForTest: Pair<Int, Long> get() = sessionCache.size to sessionCache.totalBytes

    /** Scrolled to the top of the loaded window — fetch one page of OLDER history (issue #147). The
     *  deadline only COLLAPSES THE SPINNER (a stuck link shouldn't spin forever), it no longer disables
     *  paging: a daemon that predates paging silently drops the frame, but the affordance stays so the
     *  user can retry — while a slow cross-border reply that lands after the deadline is still accepted
     *  (gated on [historyPageAnchor], not the spinner) and prepended normally. */
    fun loadOlderHistory() {
        val convo = convoId.value ?: return
        val before = historyFirstSeq ?: return
        if (!historyHasMore.value || historyLoadingOlder.value) return
        // this very page was asked for moments ago and may still be in transit — see [historyPageCooldown]
        if (historyPageAnchor == before && historyPageCooldown?.isActive == true) return
        historyLoadingOlder.value = true
        historyPageAnchor = before // the request is outstanding until a page lands, even past the deadline
        scope.launch { send(FetchHistoryPage(convo, beforeSeq = before)) }
        historyPageCooldown?.cancel()
        historyPageCooldown = scope.launch { delay(HISTORY_PAGE_RESEND_MS) }
        historyPageDeadline?.cancel()
        historyPageDeadline = scope.launch {
            delay(10_000)
            if (historyLoadingOlder.value && !demoMode.value) Diagnostics.report(ErrorPath.HISTORY_PAGE,
                DiagnosticStage.WAIT, ErrorCode.TIMEOUT, isError = true)
            if (historyLoadingOlder.value) historyLoadingOlder.value = false // stop the spinner; keep the affordance + the outstanding request
        }
    }

    /** The last prompt sent that the daemon hasn't visibly started processing (no chunk/tool/done yet).
     *  If the daemon answers [SessionGone] (convo idle-reaped while the link was down), we auto-reopen the
     *  session and resend this once — the fix for "sent a message into a ghost session, nothing happened".
     *  Cleared on the first sign of processing; consumed (single retry, no loops) by the resend.
     *  [promptId] rides along so the resend reuses it — the daemon dedupes if the original landed (#66). */
    private class PromptRetry(
        val text: String, val images: List<ImageData>, val workdir: String, val promptId: String?,
        val refusedByUpdate: Boolean = false,
    )
    private var promptRetry: PromptRetry? = null
    private var promptResendArmed = false // set by SessionGone: the next matching SessionLive resends promptRetry
    private var promptPending = false // a User bubble is marked pending until the daemon shows signs of life
    /** The newest prompt whose receipt/start state may still change the global watchdogs. PromptAck can race
     *  behind the first AssistantChunk (the daemon's stdout pump is concurrent with the stdin write), and old
     *  receipts can arrive after a newer send. Only an exact id match may advance this state machine. */
    private var activePromptId: String? = null

    /** The in-flight prompt got neither a [dev.ccpocket.protocol.PromptAck] nor any stream evidence within
     *  [promptReceiptTimeoutMs] (issue #78). The link can CLAIM healthy while nothing comes back — outboxes
     *  buffer across reconnects by design, and an E2E-deaf link (the daemon dropped this device's session
     *  while the socket stayed up — routine when a fleet of machines keeps cycling links) never errors — so
     *  without a deadline the bubble reads "sending…" forever. Drives the honest "not delivered" cue on
     *  both UIs; cleared by the first daemon evidence, a session change, or teardown. */
    val sendStalled = mutableStateOf(false)
    private var promptWatchdog: Job? = null
    internal var promptReceiptTimeoutMs = 10_000L // > relay RTT + a lazy agent spawn; a test seam shrinks it

    /** Legacy-daemon second-stage deadline (issue #104): a [dev.ccpocket.protocol.PromptAck] only means the daemon WROTE
     *  the prompt to the agent's stdin — not that a turn started. A wedged or mid-relaunch agent can swallow
     *  that write and emit nothing, leaving [streaming] stuck true and the UI silently "thinking" forever
     *  (issue #78's receipt watchdog is already cancelled by the ack, so nothing catches this). Once delivered
     *  we hand off to [armTurnWatchdog]: no chunk/tool/turn-end within [promptTurnTimeoutMs] flips [turnStalled],
     *  which surfaces an inline "resend" cue instead of an endless spinner. This is deliberately NOT an
     *  auto-resend: the live daemon Conversation already recorded this promptId (the #66 dedup that makes a
     *  SessionGone same-id resend safe would here turn a same-id resend into a bare re-ack — no turn), and a
     *  fresh-id auto-resend would double-run a turn that was merely slow to start. The recovery is user-driven
     *  ([resendStalledPrompt], fresh id). [turnStalled] retracts on the first real turn frame or a session change.
     *  Only for prompts sent into an IDLE session — a mid-turn send is the queued case, [turnQueued]. Daemons
     *  advertising [dev.ccpocket.protocol.DaemonInfo.supportsPromptRecovery] own this recovery with their
     *  unconsumed ledger, so the silence-only resend timer is disabled for them. */
    val turnStalled = mutableStateOf(false)

    /** Legacy queued flavor of the same deadline: the prompt was sent INTO an already-running turn (the composer's
     *  "sending will queue" state), so the CLI parks it until the next tool boundary / turn end — silence past
     *  the deadline is expected there, not a swallow. The watchdog can only be pending while the prompt is
     *  provably still queued (consuming it takes a tool boundary or turn end, and either frame feeds
     *  [promptEvidence] first), so this surfaces a calm "queued" status instead of [turnStalled]'s resend cue.
     *  Deliberately NOT actionable: the original still sits in the CLI queue, and a fresh-id resend (the #66
     *  dedup doesn't apply) would run the instruction twice the moment the turn yields. */
    val turnQueued = mutableStateOf(false)
    private var turnWatchdog: Job? = null
    private var awaitingTurn = false // between a PromptAck (delivered) and the first turn frame
    private var promptQueued = false // the in-flight prompt was sent mid-turn — the CLI queues it (see [turnQueued])
    internal var promptTurnTimeoutMs = 45_000L // ack→first-frame budget: a cold model / big context still streams
        // *some* frame (thinking token, tool start) well inside this; a test seam shrinks it

    /** The daemon flagged this session degraded (recent turns were all API-failure placeholders — issue #65). */
    val sessionDegraded = mutableStateOf(false)
    // first send into a degraded session is blocked with an explanation; the next one goes through
    private var degradedSendArmed = false
    private var turnStartMark: kotlin.time.TimeSource.Monotonic.ValueTimeMark? = null // stamps TurnEnded's duration

    /** ms since THIS app sent the in-flight turn's prompt — null once the turn ends, or when the turn
     *  wasn't started here (attached to an already-running session). Anchors the desktop stop-refill
     *  window (#48): handing the prompt back for re-editing only makes sense near its own send. */
    fun turnElapsedMs(): Long? = turnStartMark?.elapsedNow()?.inWholeMilliseconds

    /** Desktop notifier seam: fires when the active conversation's turn completes (after the TurnEnded
     *  marker lands). The UI layer decides whether that deserves a system notification / dock badge.
     *  [sessionId] identifies the finished session (null before the daemon named it) so a clicked
     *  notification can jump back to it (issue #99). */
    var onTurnFinished: ((title: String, preview: String?, sessionId: String?) -> Unit)? = null

    /** §18.2 P2-4 (desktop): a NEW security approval arrived — the shell notifies (system banner + badge)
     *  when the window is unfocused. Fired for approval asks only (questions are conversation UI), once per
     *  request this link had not listed yet — a live frame or a row new in an account-wide list reply. The
     *  callback receives only the request's ids (so a clicked banner can find it again), NO command/path
     *  content, matching the push minimization contract. */
    var onApprovalArrived: ((ApprovalKey) -> Unit)? = null

    /** Real turn evidence (chunk / tool / turn-end / error) or a terminal frame (process exit, session gone):
     *  the agent is actually producing — or the whole turn is being torn down. Cancels BOTH the delivery
     *  receipt watchdog (issue #78) and the turn-start watchdog (issue #104), clears both stall cues, drops
     *  the retry copy, and flips the matching pending User bubble out of its local-only state (issue #41).
     *
     *  A frame from a turn that was ALREADY running when this prompt was sent is not receipt evidence for
     *  the queued prompt: the old turn can keep streaming before this SendPrompt even reaches the daemon.
     *  [exactPrompt] is reserved for evidence that names/resolves this prompt itself (currently a matching
     *  ConvoHistory USER row) and for terminal teardown where no delivery claim remains on screen. */
    private fun promptEvidence(exactPrompt: Boolean = false) {
        // Output from work admitted BEFORE the update cannot acknowledge a refused prompt.
        if (promptRetry?.refusedByUpdate == true && !exactPrompt) return
        clearTurnWatchdogState() // any real frame retires a silence-only turn inference
        if (promptPending && promptQueued && !exactPrompt) return

        val promptId = activePromptId
        promptRetry = null
        activePromptId = null
        promptWatchdog?.cancel(); promptWatchdog = null // the daemon is talking — the receipt deadline is moot
        sendStalled.value = false
        if (!promptPending) return
        promptPending = false
        val i = messages.indexOfLast {
            it is ChatItem.User && it.pending && (promptId == null || it.promptId == promptId)
        }
        (messages.getOrNull(i) as? ChatItem.User)?.takeIf { it.pending }?.let { messages[i] = it.copy(pending = false) }
    }

    /** TranscriptMerge may resolve (or replace) the active local pending bubble when a reconnect replay
     *  contains the matching USER row. That is stronger evidence than link liveness: retire the receipt
     *  deadline and retry state too, otherwise the invisible old [sendStalled] leaks into the next send. */
    private fun reconcilePromptReceiptFromHistory(before: List<ChatItem>, after: List<ChatItem>) {
        if (!promptPending) return
        val promptId = activePromptId ?: return
        val wasPending = before.any { it is ChatItem.User && it.promptId == promptId && it.pending }
        val remainsPending = after.any { it is ChatItem.User && it.promptId == promptId && it.pending }
        if (wasPending && !remainsPending) promptEvidence(exactPrompt = true)
    }

    /** Delivery receipt ONLY (PromptAck, issue #104): the daemon wrote the prompt to the agent's stdin, but an
     *  ack is not a started turn. Clear the delivery-stage machinery (the receipt deadline is met) and, if a turn
     *  is still expected, hand off to the turn-start watchdog. Deliberately keeps [promptRetry] — the resend cue
     *  (and a late SessionGone in this window) still needs the text/images. The PromptAck handler flips the
     *  specific bubble to delivered right after this; here we only clear the delivery FLAG. */
    private fun promptDelivered(promptId: String) {
        // The pump may emit real output before sendPrompt() returns and the daemon emits PromptAck. In that
        // ordering promptEvidence() already retired activePromptId; re-arming here creates the exact false
        // "no response — resend" cue on top of a live/completed answer. A receipt for an older queued send is
        // equally forbidden from controlling the newest prompt's watchdog.
        if (activePromptId != promptId || !promptPending) return
        promptWatchdog?.cancel(); promptWatchdog = null // receipt arrived — the delivery deadline is moot
        sendStalled.value = false
        promptPending = false
        // #122-capable daemons keep the prompt in an unconsumed ledger and re-deliver it after process
        // replacement. A quiet first-token window is therefore not a failure signal (large-context Codex and
        // Claude turns routinely exceed 45s); blind fresh-id resend can double-execute the request.
        if (promptQueued && streaming.value) {
            // Queue status is informational and non-actionable, so it remains useful with a ledger-capable
            // daemon; only the unsafe "swallowed → resend" inference is retired.
            awaitingTurn = true
            armTurnWatchdog(queued = true, promptId = promptId)
        } else if (daemonOwnsPromptRecovery) {
            clearTurnWatchdogState()
        } else if (streaming.value) {
            awaitingTurn = true
            armTurnWatchdog(queued = false, promptId = promptId)
        } // a TurnDone/error already in wouldn't re-arm
    }

    /** Retire only the ack→turn fallback. The prompt retry/receipt state is separate: a SessionLive reattach
     *  proves the conversation lifecycle again, but it does not by itself prove that this exact prompt was
     *  consumed. */
    private fun clearTurnWatchdogState() {
        turnWatchdog?.cancel(); turnWatchdog = null
        awaitingTurn = false
        turnStalled.value = false
        turnQueued.value = false
    }

    /** A prompt's retry/receipt/turn cues belong to one visible conversation. Every explicit conversation
     *  boundary calls this alongside clearing [messages], so an invisible timer cannot resurrect underneath
     *  a later session or its first fresh send. Transport reconnect is intentionally NOT such a boundary. */
    private fun clearPromptLifecycleState() {
        promptWatchdog?.cancel(); promptWatchdog = null
        promptRetry = null
        promptResendArmed = false
        promptPending = false
        activePromptId = null
        sendStalled.value = false
        clearTurnWatchdogState()
    }

    // mode/model/effort are claude launch flags, NOT stored in the transcript jsonl. Leaving an idle
    // session closes its process; reopening resumes a FRESH process that would otherwise default these.
    // Remember the last-known set per sessionId so a reopen restores the badge + relaunches under them.
    // Persisted (TSV in SecureStore, last 100) so an app restart doesn't reset every session to defaults.
    private data class SessionParams(
        val mode: PermissionMode,
        val model: String?,
        val effort: String?,
        val agent: AgentKind = AgentKind.CLAUDE,
        val permissionMode: String? = null,
        val serviceTier: String? = null,
        val thinking: Boolean? = null,
    )
    private val sessionParams = mutableMapOf<String, SessionParams>()

    init {
        SecureStore.getString(K_SESSION_PARAMS)?.lineSequence()?.forEach { line ->
            val t = line.split('\t')
            if (t.size >= 5) runCatching {
                sessionParams[t[0]] = SessionParams(
                    PermissionMode.valueOf(t[1]),
                    t[2].ifEmpty { null },
                    t[3].ifEmpty { null },
                    AgentKind.valueOf(t[4]),
                    t.getOrNull(5)?.ifEmpty { null },
                    t.getOrNull(6)?.ifEmpty { null },
                    // issue #345: appended column — "" (old rows) = null/default, else "0"/"1"
                    t.getOrNull(7)?.let { s -> when (s) { "0" -> false; "1" -> true; else -> null } },
                )
            }
        }
        loadWorkingSet() // #165: keyed on [paired], which only exists this far down the constructor
    }

    private fun persistSessionParams() {
        val lines = sessionParams.entries.toList().takeLast(100)
            .joinToString("\n") { (sid, p) ->
                listOf(
                    sid, p.mode.name, p.model ?: "", p.effort ?: "", p.agent.name,
                    p.permissionMode ?: "", p.serviceTier ?: "",
                    when (p.thinking) { true -> "1"; false -> "0"; null -> "" },
                ).joinToString("\t")
            }
        SecureStore.putString(K_SESSION_PARAMS, lines)
    }

    // ── voice input (dictation) ───────────────────────────────────────────
    val voice = mutableStateOf<VoiceState>(VoiceState.Idle)
    val voiceLevels = mutableStateListOf<Float>()            // rolling envelope window driving the waveform
    val liveDictation = mutableStateOf(false)                // native engine active → S2 shows the live transcript field
    val liveFinal = mutableStateOf("")                       // native dictation: committed text (primary color)
    val livePartial = mutableStateOf("")                     // native dictation: volatile tail (muted)
    val micPermissionSheet = mutableStateOf(false)           // S6
    val voiceNotice = mutableStateOf<StringResource?>(null)  // transient "didn't catch any speech"
    // A finished transcript waiting for the composer to pick up (issue #221): recognition can be wrong, so
    // the result lands in the input box for the user to review/edit and send EXPLICITLY — it never auto-sends.
    // The UI (App.kt) appends it after the current draft, drops the caret at the end and takes focus, then
    // clears this back to null.
    val pendingVoiceText = mutableStateOf<String?>(null)

    /** Voice input v2: the agents (wire names) whose transcript refiner the connected computer can launch right now,
     *  from its [DaemonInfo]. Empty = no refiner, or an older daemon; reset with the rest of the daemon's truth on
     *  [disconnect]. A local launchability check on the computer, never a promise that the account is signed in. */
    private val daemonTranscriptRefineAgentsState = mutableStateOf<List<String>>(emptyList())
    val daemonTranscriptRefineAgents: State<List<String>> get() = daemonTranscriptRefineAgentsState

    /** UI hook (voice input v2): the composer on screen reports its live text and IME state. A host that registers
     *  none — the desktop today — never has an eligible capture, so it keeps today's behaviour (review §10 A6). */
    var composerProbe: (() -> ComposerProbe)? = null

    /** The current capture's recording bar ([VoiceBarMode]); LEGACY between captures. Set at [startVoice] and
     *  frozen — it only ever falls from EDIT_SEND to EDIT_DONE, when the capture can no longer send. */
    private val voiceBarModeState = mutableStateOf(VoiceBarMode.LEGACY)
    val voiceBarMode: State<VoiceBarMode> get() = voiceBarModeState

    /** Why the last dictation landed in the composer instead of being sent (the reason line); null = none. Sticky:
     *  it stays until [clearVoiceComposerReason] — the UI calls it on the first edit, a send or leaving the chat;
     *  this repository also clears it on an accepted send and on leaving. The landing itself is not an edit. */
    private val voiceComposerReasonState = mutableStateOf<VoiceComposerReason?>(null)
    val voiceComposerReason: State<VoiceComposerReason?> get() = voiceComposerReasonState
    fun clearVoiceComposerReason() { voiceComposerReasonState.value = null }

    /** Voice input v2: the one owner of "send this dictation, or hand it to the composer". One long-lived instance,
     *  a Start per capture — its supersede and replayed-id guards span captures. This repository is its host: the
     *  recorder, the transcript wait, the timers and every frame stay here. */
    private val voiceFlow = VoiceSendFlow()
    /** Host-side bookkeeping of the capture [voiceFlow] is running; null between captures. */
    private var voiceCapture: VoiceCapture? = null
    private var voiceRefineDeadline: Job? = null // [REFINE_BUDGET_MS] from the refine request; cancelled by its answer
    private var voiceHoldJob: Job? = null        // [PREVIEW_HOLD_MS] highlight hold before the refined text is sent
    /** Monotonic milliseconds, for the ✓ → refined latency bucket. A test seam: tests read their virtual clock. */
    internal var voiceNowMs: () -> Long = { voiceClockOrigin.elapsedNow().inWholeMilliseconds }
    /** Test seams: stand in for the platform engines, so a test drives [startVoice] … [stopVoice] without a
     *  microphone — the native one's event stream, and the recorder's captured audio (its start becomes a no-op). */
    internal var nativeDictationForTest: (() -> Flow<DictationEvent>)? = null
    internal var recordForTest: (suspend () -> RecordedAudio)? = null
    /** Test seam: runs right before a refined dictation is submitted, so a test can make that submit refuse. */
    internal var beforeVoiceSubmitForTest: (() -> Unit)? = null

    private val recorder by lazy { VoiceRecorder() }
    private var usingNative = false
    private var preferRemote = false                         // sticky after a native-engine failure
    internal var keptAudio: RecordedAudio? = null            // retained for S5 retry (re-send, not re-record); internal: tests stage a capture
    internal var captureId: String? = null // internal: tests drive onTranscript's capture-match gate
    // Every send of [keptAudio] that may still answer: [captureId] plus the earlier sends a retry left in
    // flight. They carry the same recording, so whichever transcript lands first is used and the rest are
    // dropped; a failure only ends the wait once none is left. Replaced as a whole, never mutated in place
    // (a transient upload's fence reads it from the writer).
    private var voiceAttempts: Set<String> = emptySet()
    // The capture's audio is queued but the socket has not taken it yet (S3 shows "uploading", and the
    // transcript wait has not started). Only on a connection that reports writes; see [sendVoiceChunks].
    val voiceUploading = mutableStateOf(false)
    /** Test seam: stands in for the transient enqueue of a dictation chunk, so a test controls when it is written. */
    internal var voiceUploadForTest: ((Frame) -> dev.ccpocket.app.net.TransientTicket)? = null
    private var voiceTicker: Job? = null
    private var voiceTimeout: Job? = null
    private var levelsJob: Job? = null
    private var dictationJob: Job? = null
    private var noticeJob: Job? = null
    private var voiceStartJob: Job? = null                    // the async recorder.start() window (issue #266)
    private var interruptJob: Job? = null                     // system interruption (call / route steal) collector

    /** Pair from a scanned/pasted `ccpocket://pair?...` link, then connect end-to-end.
     *  [fromScan] only flavors telemetry (source=qr-link vs link) — see [handleIncomingLink]. */
    fun pair(link: String, fromScan: Boolean = false) {
        // ONE derivation for both outcomes: a reject and a success from the same tap must report the same
        // origin, or the parse failures would pile up under a source the successes never use (issue #342).
        val source = if (fromScan) "qr-link" else "link"
        val info = Pairing.parse(link.trim())
        if (info == null) {
            status.value = StatusMsg(Res.string.status_invalid_link)
            // a reject BEFORE any network is still a pairing failure — untracked, it looked like "never tried"
            setPairFailure(PairFailure.PARSE)
            Telemetry.track(
                TelEvent.PairFailed,
                mapOf(TelKey.Reason to PairFailure.PARSE.wireReason(null), TelKey.Source to source),
            )
            return
        }
        setPairFailure(null)
        pairVerifying.value = true
        status.value = StatusMsg(Res.string.status_pairing)
        scope.launch { doPair(source) { info } }
    }

    /** A scanned/opened `ccpocket://…` URL. Kept as the historical name for the pairing call sites, but it
     *  is now just [handleIncomingLink]: the scanner that used to see only pair links routes share
     *  invites to their trust screen instead of rejecting them (§7). */
    fun handlePairUrl(url: String, fromScan: Boolean = false) { handleIncomingLink(url, fromScan = fromScan) }

    /** Pair from the 6-digit code shown by `cc-pocket pair` on the computer.
     *  [fromScan] only flavors telemetry: a scanned QR carries the same `code=` payload, so without it every
     *  camera pairing reported source=code and the scanner's share of activations was invisible. */
    fun pairWithCode(code: String, fromScan: Boolean = false) {
        status.value = StatusMsg(Res.string.status_pairing)
        // cleared HERE as well as in doPair: the launch is one dispatch away, and a card from the previous
        // attempt surviving into the new one's first frames reads as "that failed again, instantly"
        setPairFailure(null)
        pairVerifying.value = true
        scope.launch { doPair(if (fromScan) "qr" else "code") { Pairing.resolveCode(code.trim(), it) } }
    }

    /**
     * pair_failed cause as a CLASS, never the exception text: a redeem failure's message carries the relay's
     * raw response body, which has no business leaving the device. Same shape as onTransportDown's conn_failed.
     *
     * Both halves now come from ONE place — [classifyPairFailure] decides the class, [wireReason] names it —
     * so the screen's actionable card and the funnel's category can never describe the same failure
     * differently. The strings are unchanged by construction; `PairFailureTest` pins that.
     */
    private fun reportPairDiagnostic(error: Throwable) {
        when (classifyPairFailure(error)) {
            PairFailure.PARSE, PairFailure.CODE, PairFailure.REDEEM ->
                Diagnostics.report(ErrorPath.PAIRING, DiagnosticStage.REQUEST, ErrorCode.REJECTED)
            PairFailure.NETWORK -> Diagnostics.report(ErrorPath.PAIRING, DiagnosticStage.CONNECT,
                ErrorCode.UNAVAILABLE, error, isError = false)
            PairFailure.OTHER -> Diagnostics.report(ErrorPath.PAIRING, DiagnosticStage.REQUEST,
                ErrorCode.UNEXPECTED, error)
        }
    }

    private fun pairFailReason(t: Throwable): String = classifyPairFailure(t).wireReason(t)

    /**
     * Why the last pairing attempt failed, as the class the SCREEN can act on (issue #278 batch 2).
     *
     * [status] alone could not carry this: one sentence cannot both name a stale code and offer the command
     * that mints a new one. Written at every point that reports `pair_failed` from THIS screen's routes, and
     * cleared the moment a new attempt starts — a card that outlives its attempt is a lie about the present.
     */
    val pairFailure = mutableStateOf<PairFailure?>(null)

    /**
     * Bumped on every write to [pairFailure], so a pairing surface can tell news from history.
     *
     * The state is repository-scoped but the card is screen-scoped: an unroutable `ccpocket://` link tapped
     * while the user was happily connected sets PARSE from the ROOT deep-link handler, and without this a
     * pairing screen opened days later would greet them with it. A surface records the value it entered on
     * and shows only failures recorded after that.
     */
    val pairFailureSeq = mutableStateOf(0)

    /** True while a pairing attempt is in flight, so the code field can lock and say why it is locked.
     *  Distinct from [status], which is a sentence and cannot gate an input. */
    val pairVerifying = mutableStateOf(false)

    /** Drop the failure card — the user is starting over (the "Try again" / "Retry" actions). */
    fun clearPairFailure() { setPairFailure(null) }

    /** Which attempt currently OWNS the screen state. The alternate routes (scan, paste, LAN) stay live
     *  while an attempt is in flight, so a slow attempt can still be running when a later one succeeds —
     *  and a loser that reports its timeout afterwards would arm a failure card over a completed pairing. */
    private var pairAttempt = 0

    /** Test seam: stands in for the relay round-trip of [Pairing.redeem] (the store upsert + active pin still run). */
    internal var redeemForTest: (suspend (dev.ccpocket.app.pairing.PairingInfo) -> PairedDaemon)? = null

    private fun setPairFailure(kind: PairFailure?) {
        pairFailure.value = kind
        pairFailureSeq.value++
    }

    private suspend fun doPair(source: String, getInfo: suspend (HttpClient) -> dev.ccpocket.app.pairing.PairingInfo) {
        // before any network: this is the "the user actually tried" mark the funnel was missing (issue #278).
        // Incremented FIRST so every event of this attempt — started, paired, failed — carries the same
        // ordinal: without it a user's fourth try and a user's first try are indistinguishable (issue #342).
        val attempt = ++pairAttempt
        val pairTrace = Diagnostics.begin(ErrorPath.PAIRING)
        pairTrace?.stage(DiagnosticStage.CONNECT)
        Telemetry.track(TelEvent.PairStarted, mapOf(TelKey.Source to source, TelKey.Attempt to attempt))
        setPairFailure(null)          // this attempt's outcome is not known yet; the last one's card must go
        pairVerifying.value = true
        // constructed INSIDE the try: an engine that fails to initialise would otherwise skip the finally
        // and strand the screen on a locked field with a spinner and no recovery
        var client: HttpClient? = null
        try {
            client = HttpClient()
            val info = getInfo(client)
            pairTrace?.stage(DiagnosticStage.REQUEST)
            val keys = Pairing.deviceKeys()
            // upserts the list + pins this as the active account
            val bound = redeemForTest?.let { fake -> fake(info).also { Pairing.upsert(it); Pairing.setActive(it.accountId) } }
                ?: Pairing.redeem(info, keys, client!!)
            projectPinRegistry.refreshAfterPairingChange { Pairing.loadAll() } // #362: a replaced credential retires old pin leases now
            // A pair link opened (system camera, tapped URL) while a link to ANOTHER computer is live — or while
            // the demo / a LAN-direct link holds the session. startRelay() below would no-op on that live link:
            // the title would say B while A's socket, chat and pending approvals stayed up, the fleet would then
            // dial A a second time as a satellite (same deviceId, two sockets kicking each other), and the next
            // reconnect would dial B and replay A's OpenSession/ListSessions at it. Leaving a computer has ONE
            // path — the user's own switch — so take it, carrying this pairing's first-connect ticket along.
            val leavesAnotherLink = sessionActive.value && (demoMode.value || paired.value?.accountId != bound.accountId)
            replace(pairedList, Pairing.loadAll())
            addingDevice.value = false
            if (leavesAnotherLink) {
                switchDaemon(bound, firstPairTicket = info.ticket)
                Telemetry.track(TelEvent.Paired, mapOf(TelKey.Source to source, TelKey.Attempt to attempt) + productDimensions())
                pairTrace?.finish(Outcome.SUCCESS, DiagnosticStage.COMMIT)
                return
            }
            paired.value = bound
            bindProjectPins() // #362: the new binding's own pins (and, once, where the legacy list belongs)
            firstTicket = info.ticket
            Telemetry.track(TelEvent.Paired, mapOf(TelKey.Source to source, TelKey.Attempt to attempt) + productDimensions())
            pairTrace?.finish(Outcome.SUCCESS, DiagnosticStage.COMMIT)
            startRelay()
        } catch (t: Throwable) {
            status.value = StatusMsg(Res.string.status_pair_failed, t.message ?: t::class.simpleName ?: "error")
            // …but only the NEWEST attempt owns the SCREEN state. Telemetry below is deliberately left
            // unconditional: a superseded attempt really did fail, and suppressing it here would change what
            // the funnel counts (a pre-existing race, out of this change's scope).
            if (attempt == pairAttempt) setPairFailure(classifyPairFailure(t))
            Telemetry.track(
                TelEvent.PairFailed,
                mapOf(TelKey.Reason to pairFailReason(t), TelKey.Source to source, TelKey.Attempt to attempt),
            )
            val code = when (classifyPairFailure(t)) {
                PairFailure.PARSE, PairFailure.CODE, PairFailure.REDEEM -> ErrorCode.REJECTED
                PairFailure.NETWORK -> ErrorCode.UNAVAILABLE
                PairFailure.OTHER -> ErrorCode.UNEXPECTED
            }
            pairTrace?.finish(if (t is CancellationException) Outcome.CANCELLED else Outcome.FAILURE, DiagnosticStage.REQUEST, code, t)
        } finally {
            if (attempt == pairAttempt) pairVerifying.value = false
            client?.close()
        }
    }

    /** Connect to the already-paired daemon over the encrypted relay channel. */
    fun startRelay() {
        if (paired.value == null) return
        if (sessionActive.value) return // already connected/connecting — the transport layer self-heals from here
        bindProjectPins() // #362: a link released by disconnect() rebinds its computer's pins before connecting
        useRelay = true
        sessionActive.value = true
        retryAttempts = 0
        launchTransport(reconnect = false)
    }

    /** Recompute the observable [phase] from the per-session flags. Call after every relevant event. */
    private fun recomputePhase() {
        val ready = attachedThisSession && directoriesLoaded.value && !daemonOffline
        val next = when {
            pairingInvalid                                   -> ConnPhase.PairingInvalid
            ready                                            -> ConnPhase.Ready
            attachedThisSession && daemonOffline && useRelay -> ConnPhase.ComputerOffline
            // brief grace on a drop from a healthy link: hold the Ready look so a quick re-attach doesn't flash
            // the Reconnecting banner (#28 — every background→foreground otherwise blipped it)
            hadReadyThisSession && !reconnectGracePassed     -> ConnPhase.Ready
            hadReadyThisSession                              -> ConnPhase.Reconnecting
            relayDeadlinePassed                              -> ConnPhase.RelayUnreachable
            else                                             -> ConnPhase.Connecting
        }
        if (next != phase.value) { // emit only real transitions — the honest connection-state trail in Firebase
            phase.value = next
            Telemetry.track(TelEvent.ConnPhase, mapOf(TelKey.Phase to next.name, TelKey.Transport to transportName()))
        }
        if (ready) {
            if (connectionDiagnosticEnded) connectionDiagnostic?.recovered()
            else connectionDiagnostic?.finish(Outcome.SUCCESS, DiagnosticStage.COMPLETE)
            connectionDiagnostic = null; connectionDiagnosticEnded = false
            connectionRecovery?.finish(ProductResult.SUCCESS)
            connectionRecovery = null
        }
        if (ready) { reconnectGraceJob?.cancel(); reconnectGraceJob = null; reconnectGracePassed = false; listWaitRetried = false } // truly back — reset for the next blip
        // RelayUnreachable is a UI grace ([FIRST_GRACE_MS]), not a verdict: while the attempt is still in flight
        // a slow dial usually attaches seconds later. The failure is recorded once the attempt has really died
        // (socket error / connect watchdog → onTransportDown → back here with connected=false).
        val verdictDue = next == ConnPhase.PairingInvalid || next == ConnPhase.ComputerOffline ||
            (next == ConnPhase.RelayUnreachable && !connected.value)
        if (!ready && verdictDue && !connectionDiagnosticEnded) {
            when (next) {
                ConnPhase.PairingInvalid -> connectionDiagnostic?.finish(Outcome.FAILURE, DiagnosticStage.CONNECT, ErrorCode.REJECTED)
                // the relay attached us; the user's computer is simply off/asleep — their environment, not a fault
                ConnPhase.ComputerOffline -> connectionDiagnostic?.finish(Outcome.FAILURE, DiagnosticStage.WAIT, ErrorCode.UNAVAILABLE, expected = true)
                else -> connectionDiagnostic?.finish(Outcome.FAILURE, DiagnosticStage.CONNECT, ErrorCode.UNAVAILABLE)
            }
            connectionDiagnosticEnded = connectionDiagnostic != null
        }
        consumePendingOpenIfReady() // a push-tap target waits here until the link is actually Ready
    }

    private fun transportName() = when {
        useRelay && directE2E.connected -> "direct-e2e"
        useRelay -> "relay"
        else -> "direct"
    }

    /**
     * A tapped task-complete push wants to resume a specific session. Stash it, bring the link up if the
     * app was disconnected, and open it now if we're already Ready — otherwise [recomputePhase] opens it
     * the moment the directory list lands (proving the computer is online). Idempotent for repeat taps.
     */
    fun requestOpenSession(workdir: String, sessionId: String, title: String? = null, agent: AgentKind? = null) {
        pendingOpen = dev.ccpocket.app.SessionRoute(workdir, sessionId, title, agent)
        if (demoMode.value) { pendingOpen = null; return }
        if (paired.value != null && !sessionActive.value) startRelay()
        consumePendingOpenIfReady()
    }

    private fun consumePendingOpenIfReady() {
        val t = pendingOpen ?: return
        if (phase.value != ConnPhase.Ready || !attachedThisSession) return // real ready, not the grace-held Ready (#28)
        pendingOpen = null
        if (convoId.value != null && currentSessionId == t.sessionId) return // already in this session — don't churn it
        sessionsDir.value = null // drop any half-open session list so the chat is what shows
        browseIntentDir = null // …and its #349 intent with it, or that half-open list's reply reinstates it
        clearSessionsOpening()
        openSession(t.workdir, t.sessionId, title = t.title, agent = t.agent)
    }

    /** Relay control-plane events (not E2E daemon traffic) drive the honest connection phase. */
    private fun handleControl(f: Frame) {
        when (f) {
            is Attached -> { diagnosticConnectionId = f.connectionId?.validated(); Diagnostics.connection(diagnosticConnectionId, f.peerConnectionId?.validated()); attachedThisSession = true; connected.value = true; connGen.value++; relayDeadlinePassed = false; armLinkStableReset(); ensurePushLink(); startListWait(); recomputePhase()
                // #404: settles a planned switch's outcome; on relay arms the backoff timer, on direct stops it
                repath.onAttached(direct = transportName() != "relay") }
            // Only re-handshake on a genuine offline->online transition. The relay re-broadcasts
            // PeerPresence(true) on every daemon (re)attach; a redundant true must NOT tear down a healthy
            // transport (that surfaced as a spurious Reconnecting banner when opening a session).
            is PeerPresence -> { Diagnostics.connection(diagnosticConnectionId, f.connectionId?.validated()); val wasOffline = daemonOffline; daemonOffline = !f.online; if (f.online && wasOffline) onComputerBackOnline(); recomputePhase()
                // #404: the edge only REQUESTS an evaluation (5 s, after the #145 probe window) — never a teardown here
                if (f.online && wasOffline) repath.request(RepathTrigger.PeerOnline) }
            // a refused credential (revoked / expired pairing) ends this binding's right to its transcripts too
            is AuthError -> { pairingInvalid = true; sessionCache.clear(); forgetPersistedCatalog(paired.value); retryJob?.cancel(); recomputePhase() }
            else -> {}
        }
    }

    /** The computer (re)attached. Tearing our HEALTHY socket down on this edge was the #145 cascade's
     *  first domino (teardown → brief two-socket overlap → relay supersede-kick → drop → retry storm):
     *  the daemon's own relay blip broadcasts PeerPresence(false→true) at every device, and the daemon
     *  now KEEPS device E2E sessions across its relay reconnects (#146) — so with a healthy link the
     *  right move is to re-sync the page over it (refresh the list, reattach the open chat), not to
     *  rebuild the socket. If the daemon actually RESTARTED (fresh process — our Noise session died with
     *  it), those frames land in the void: the probe sees no Directories reply within [presenceProbeMs]
     *  and escalates to ONE full re-handshake. An unhealthy link skips straight to the full reconnect. */
    private fun onComputerBackOnline() {
        if (!transportHealthy()) { launchTransport(reconnect = true); return }
        presenceProbeJob?.cancel()
        val seenRev = directoriesRev
        presenceProbeJob = scope.launch {
            resetHomeHistory(waitForDirectories = true)
            send(directoryRequest())
            restoreAfterReconnect()
            delay(presenceProbeMs)
            if (sessionActive.value && directoriesRev == seenRev) launchTransport(reconnect = true, force = true)
        }
    }

    /** An E2E transport reported it went DEAF mid-stream (issue #146): its inbound frames stopped
     *  decrypting while the socket keeps pinging, so [onTransportDown] never fires and none of the other
     *  self-heal nets reach it — [startListWait] is connection-period only (guards !directoriesLoaded), the
     *  #145 presence probe is a snapshot edge, the turn watchdog covers only a locally-issued prompt's ack
     *  gap. A passive observer of a long turn falls through all of them. Force a re-handshake — the same
     *  deliberate teardown of a live-but-deaf link the connection-period deaf-link retry uses — so the
     *  daemon re-keys its outbound onto this socket. The N-consecutive-failure threshold lives in the
     *  connection (never trips on a lone stray frame); reaching here already means the link is deaf. */
    private fun onDeafLink() {
        if (demoMode.value || pairingInvalid || !sessionActive.value) return
        launchTransport(reconnect = true, force = true)
    }

    /** Is the CURRENT transport demonstrably up? (attached, no observed failure, socket loop still alive) */
    private fun transportHealthy(): Boolean =
        linkHealthOverride?.invoke() ?: (connected.value && attachedThisSession && connectJob?.isActive == true)

    /** Transport frames decrypted on either leg since this repository was built — only ever grows, whichever leg
     *  carried them. Compared across a wait, it says whether ANYTHING came down the link meanwhile (3.2). */
    private fun downlinkFrames(): Long = downlinkFramesOverride?.invoke() ?: (relay.inboundFrames + directE2E.inboundFrames)

    // ── push registration ───────────────────────────────────────────────────────────────────────────

    /**
     * Wire this pairing into the shared push coordinator, once per attach.
     *
     * Everything that used to live here — "have we started the platform stack", "is this token the same
     * one we last sent", a one-shot dial retry timer — is now the coordinator's, because none of it could
     * see the only fact that matters: whether the RELAY stored the token. What remains is identity and a
     * nudge.
     *
     * Fleet satellites now register too. They were excluded on the theory that the primary link's token
     * already wakes this phone — true for the OWNER's fan-out, but it made a satellite's own deviceId
     * permanently unreachable by a targeted push, and it meant a phone whose primary link was broken had
     * no other registered path at all. The relay still refuses the identities that must not register
     * (headless bridges, via `mayRegisterPush`); the client no longer second-guesses that list.
     */
    private fun ensurePushLink() {
        if (!useRelay) return
        val p = paired.value ?: return
        PushTokens.ensureStarted() // sinks only — this no longer asks the OS for anything
        refreshPushDesire()
        pushConnected.value = true
        val key = PairingKey(p.relay, p.accountId, p.deviceId)
        if (attachedPushKey != key) {
            // a machine switch retargets this repository; the old identity keeps its persisted state
            // (it may well come back) but stops being driven by THIS link
            attachedPushKey?.let { registrar.detach(it, forget = false) }
            attachedPushKey = key
            registrar.attach(RepoPairingLink(key))
        }
        registrar.trigger(TriggerReason.CONNECTED)
    }

    /** Notifications wanted AND this link is a relay identity that can hold a token at all. */
    private fun refreshPushDesire() {
        // Record the phone preference separately from the effective per-link registration intent.
        // A local/demo link being disabled must not be mistaken for the person turning notifications off.
        Diagnostics.push(DiagnosticStage.CONFIGURE, if (notificationsOn.value) ErrorCode.ENABLED else ErrorCode.DISABLED,
            metrics = SafeMetrics(transport = if (useRelay) dev.ccpocket.observability.Transport.RELAY else dev.ccpocket.observability.Transport.DIRECT))
        pushDesired.value = notificationsOn.value && useRelay && !demoMode.value
    }

    /** This repository as one registerable identity. */
    private inner class RepoPairingLink(override val key: PairingKey) : PairingLink {
        override val desiredEnabled: StateFlow<Boolean> get() = pushDesired
        override val connected: StateFlow<Boolean> get() = pushConnected
        override suspend fun submit(frame: RegisterPush, ackTimeoutMs: Long): SubmitOutcome =
            submitPush(frame, ackTimeoutMs)
    }

    /**
     * Write one registration and report what actually happened to it.
     *
     * Two transports, one contract. The direct-LAN path has no relay control plane at all, so it dials
     * one ([RelayControlDial]) and lets the dial wait for the verdict inline. The relay path writes on
     * the live control plane and waits for the receipt on the control flow — subscribing BEFORE the write
     * (`UNDISPATCHED`), because the relay can answer faster than a later collector could attach, and a
     * missed receipt would be indistinguishable from a relay that never stored anything.
     *
     * Every return value is a fact, never an assumption: `written=false` means the bytes demonstrably did
     * not reach a socket, and only [SubmitOutcome.SentLegacy] — an ack-incapable relay — is allowed to
     * mean "sent, and no confirmation is coming".
     */
    private suspend fun submitPush(frame: RegisterPush, ackTimeoutMs: Long): SubmitOutcome {
        val p = paired.value ?: return SubmitOutcome.Failed(FailReason.NO_ROUTE)
        if (!pushConnected.value) return SubmitOutcome.Failed(FailReason.NO_ROUTE)
        if (directLinkUp()) {
            return try {
                when (val r = pushDial(p, frame, ackTimeoutMs)) {
                    is DepositOutcome.Acked -> SubmitOutcome.Acked(r.result)
                    DepositOutcome.Legacy -> SubmitOutcome.SentLegacy
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: RelayAuthException) {
                SubmitOutcome.Failed(FailReason.AUTH_REJECTED)
            } catch (e: DeadLinkException) {
                // the dial wedged — possibly AFTER the frame went out, so treat it as written
                SubmitOutcome.Failed(FailReason.ACK_TIMEOUT, written = true)
            } catch (e: Throwable) {
                SubmitOutcome.Failed(FailReason.SEND_FAILED)
            }
        }
        // no live route parks the round until a route exists
        if (!connected.value) return SubmitOutcome.Failed(FailReason.NO_ROUTE)
        val requestId = frame.requestId
        return coroutineScope {
            val receipt = requestId?.let {
                async(start = CoroutineStart.UNDISPATCHED) {
                    withTimeoutOrNull(ackTimeoutMs) {
                        relay.control.filterIsInstance<PushRegistrationResult>().first { r -> r.requestId == it }
                    }
                }
            }
            val written = runCatching { withTimeoutOrNull(ackTimeoutMs) { relay.sendControlAwaitWritten(p, frame) } }
                .getOrNull() ?: false
            if (!written) {
                receipt?.cancel()
                return@coroutineScope SubmitOutcome.Failed(FailReason.SEND_FAILED)
            }
            // an old relay never answers; waiting the full budget for it would only eat the caller's
            // retry allowance, so degrade to the honest "written, unconfirmed"
            if (receipt == null || (relay.attachedProtoV ?: 0) < PROTO_V_PUSH_ACK) {
                receipt?.cancel()
                return@coroutineScope SubmitOutcome.SentLegacy
            }
            when (val r = receipt.await()) {
                null -> SubmitOutcome.Failed(FailReason.ACK_TIMEOUT, written = true)
                else -> SubmitOutcome.Acked(r)
            }
        }
    }

    /** What the Settings notification row renders — aggregated across every attached pairing. */
    val pushStatus: StateFlow<PushUiStatus> get() = registrar.status

    /** Settings "retry": the one trigger that ignores an active cooldown and resets the budget. */
    fun retryPushRegistration() = registrar.trigger(TriggerReason.USER_RETRY)

    /** Settings "open settings": the only cure for a DENIED OS permission. */
    fun openNotificationSettings() = PushTokens.openNotificationSettings()

    /** Settings toggle: persist the choice, then register (on) or clear (off) the token on the relay. */
    fun setNotificationsEnabled(on: Boolean) {
        if (on == notificationsOn.value) return
        notificationsOn.value = on
        SecureStore.putString(K_NOTIFY, if (on) "1" else "0")
        PushTokens.ensureStarted()
        refreshPushDesire()
        // USER_ENABLED is the one trigger allowed to prompt (iOS) and to reset the retry budget: the
        // person is standing in Settings right now. Turning it OFF is an expectation change the
        // coordinator picks up from [pushDesired], and it converges on a blank-token registration.
        registrar.trigger(if (on) TriggerReason.USER_ENABLED else TriggerReason.START)
    }

    /** Settings: persist the default execution mode for new sessions. Takes effect on the next new session. */
    fun setDefaultMode(m: PermissionMode) {
        if (m == defaultMode.value && defaultPermissionMode.value == null) return
        defaultMode.value = m
        defaultPermissionMode.value = null
        SecureStore.putString(K_DEFAULT_MODE, m.name)
        SecureStore.putString(K_DEFAULT_PERMISSION_MODE, "")
    }

    /** Settings: persist Claude Code's classifier-driven `auto` permission mode. */
    fun setDefaultAutoMode() {
        defaultMode.value = PermissionMode.DEFAULT // safe fallback for an old daemon
        defaultPermissionMode.value = CLAUDE_PERMISSION_MODE_AUTO
        SecureStore.putString(K_DEFAULT_MODE, PermissionMode.DEFAULT.name)
        SecureStore.putString(K_DEFAULT_PERMISSION_MODE, CLAUDE_PERMISSION_MODE_AUTO)
    }

    /** Projects screen: persist the browse mode (true = tree, false = flat). */
    fun setTreeView(on: Boolean) {
        if (on == treeView.value) return
        treeView.value = on
        SecureStore.putString(K_VIEW_MODE, if (on) "tree" else "flat")
    }

    /** Legacy Claude entry point retained for source/storage compatibility. */
    fun setDefaultEffort(level: String?) {
        val v = level?.takeIf { it.isNotEmpty() }
        if (v == defaultEffort.value) return
        defaultEffort.value = v
        SecureStore.putString(K_DEFAULT_EFFORT, v ?: "")
    }

    /** Settings: persist an agent-scoped default effort. No backend may overwrite another one's choice. */
    fun setDefaultEffortFor(agent: AgentKind, level: String?) {
        if (agent == AgentKind.CLAUDE) {
            setDefaultEffort(level)
            return
        }
        val v = level?.takeIf { it.isNotEmpty() }
        val (state, key) = when (agent) {
            AgentKind.CLAUDE -> error("handled above")
            AgentKind.CODEX -> defaultCodexEffort to K_DEFAULT_CODEX_EFFORT
            AgentKind.OPENCODE -> defaultOpenCodeEffort to K_DEFAULT_OPENCODE_EFFORT
            AgentKind.KIMI -> defaultKimiEffort to K_DEFAULT_KIMI_EFFORT
            AgentKind.ZCODE -> defaultZCodeEffort to K_DEFAULT_ZCODE_EFFORT
            AgentKind.DSH -> defaultDshEffort to K_DEFAULT_DSH_EFFORT
            AgentKind.ANTIGRAVITY -> defaultAntigravityEffort to K_DEFAULT_ANTIGRAVITY_EFFORT
        }
        if (v == state.value) return
        state.value = v
        SecureStore.putString(key, v ?: "")
    }

    fun setDefaultServiceTier(tier: String?) {
        val v = tier?.trim()?.takeIf { it.isNotEmpty() }
        if (v == defaultServiceTier.value) return
        defaultServiceTier.value = v
        SecureStore.putString(K_DEFAULT_SERVICE_TIER, v ?: "")
    }

    /** Settings: persist a backend-scoped default model (null = that CLI's own default). */
    fun setDefaultModelFor(agent: AgentKind, id: String?) {
        val v = id?.trim()?.takeIf { it.isNotEmpty() }
        if (v != null && !isModelCompatibleWithAgent(agent, v)) return
        val state = when (agent) {
            AgentKind.CLAUDE -> defaultModel
            AgentKind.CODEX -> defaultCodexModel
            AgentKind.OPENCODE -> defaultOpenCodeModel
            AgentKind.KIMI -> defaultKimiModel
            AgentKind.ZCODE -> defaultZCodeModel
            AgentKind.DSH -> defaultDshModel
            AgentKind.ANTIGRAVITY -> defaultAntigravityModel
        }
        if (v == state.value) return
        state.value = v
        reconcileDefaultCapabilities(agent)
        SecureStore.putString(
            when (agent) {
                AgentKind.CLAUDE -> K_DEFAULT_MODEL
                AgentKind.CODEX -> K_DEFAULT_CODEX_MODEL
                AgentKind.OPENCODE -> K_DEFAULT_OPENCODE_MODEL
                AgentKind.KIMI -> K_DEFAULT_KIMI_MODEL
                AgentKind.ZCODE -> K_DEFAULT_ZCODE_MODEL
                AgentKind.DSH -> K_DEFAULT_DSH_MODEL
                AgentKind.ANTIGRAVITY -> K_DEFAULT_ANTIGRAVITY_MODEL
            },
            v ?: "",
        )
    }

    /** Settings: persist the context-window override (tokens; null or ≤0 = follow the derived window). Sits ahead
     *  of the daemon's value because the CLI can't report a custom model's real window. Re-applied to the open
     *  session right away so its % updates without waiting for the next SessionLive/relaunch (issue #60). */
    fun setContextWindowOverride(tokens: Long?) {
        val v = tokens?.takeIf { it > 0 }
        if (v == contextWindowOverride.value) return
        contextWindowOverride.value = v
        SecureStore.putString(K_CONTEXT_WINDOW_OVERRIDE, v?.toString() ?: "")
        reapplyContextWindow()
    }

    /** Settings: pin the denominator for ONE model (issue #169; tokens null or ≤0 = drop the entry and fall back to
     *  the catch-all / derived window). This is the write path that knows what it is measuring — a window belongs to
     *  a model, so two sessions on different models no longer share one number. No-op without a model to key on:
     *  silently writing to the catch-all instead would recreate the exact bleed this replaces. */
    fun setContextWindowOverrideFor(model: String?, tokens: Long?) {
        val key = modelKey(model) ?: return
        val v = tokens?.takeIf { it > 0 }
        if (v == contextWindowOverrides[key]) return
        if (v == null) contextWindowOverrides.remove(key) else contextWindowOverrides[key] = v
        SecureStore.putString(
            K_CONTEXT_WINDOW_OVERRIDES,
            // sorted so the stored blob is stable across writes (diffable, and no spurious keychain churn)
            contextWindowOverrides.entries.sortedBy { it.key }.joinToString("\n") { "${it.key}\t${it.value}" },
        )
        reapplyContextWindow()
    }

    /** Settings: persist the default agent backend that new sessions start under. */
    fun setDefaultAgent(a: AgentKind) {
        if (a == defaultAgent.value) return
        defaultAgent.value = a
        SecureStore.putString(K_DEFAULT_AGENT, a.name)
    }

    /** Settings: persist the project/session agent filter (the set of backends to show; #248). */
    fun setAgentFilter(selected: Set<AgentKind>) {
        val v = if (selected.isEmpty()) ALL_AGENTS else selected.toSet() // empty would hide everything with no way back
        if (v == agentFilter.value) return
        agentFilter.value = v
        SecureStore.putString(K_AGENT_FILTER, encodeAgentFilter(v))
    }

    /** Back to "show every agent" — the one call the removable chip and the Projects empty state share. */
    fun clearAgentFilter() = setAgentFilter(ALL_AGENTS)

    /** Settings: persist the chat text scale (clamped to the slider range). Applies live to every message. */
    fun setFontScale(scale: Float) {
        val v = scale.coerceIn(FONT_SCALE_MIN, FONT_SCALE_MAX)
        if (v == fontScale.value) return
        fontScale.value = v
        SecureStore.putString(K_FONT_SCALE, v.toString())
    }

    /** Silent window before declaring [ConnPhase.RelayUnreachable]. A first connect shows the skeleton for a
     *  beat; a reconnect already keeps the old list under a banner, so it tolerates a longer quiet window. */
    private fun startGrace(reconnect: Boolean) {
        graceJob?.cancel()
        graceJob = scope.launch {
            delay(if (reconnect) RECONNECT_GRACE_MS else FIRST_GRACE_MS)
            if (sessionActive.value && !attachedThisSession && !hadReadyThisSession && !pairingInvalid) {
                relayDeadlinePassed = true
                recomputePhase()
            }
        }
    }

    /** Briefly hold the Ready look on a drop from a healthy link so a fast re-attach doesn't flash the
     *  Reconnecting banner (#28). [restart] forces a fresh window (used on foreground return); otherwise it
     *  arms once per reconnect episode, so a genuinely stuck reconnect still surfaces the banner after the window. */
    private fun startReconnectGrace(restart: Boolean) {
        if (!restart && (reconnectGracePassed || reconnectGraceJob?.isActive == true)) return
        reconnectGracePassed = false
        reconnectGraceJob?.cancel()
        reconnectGraceJob = scope.launch {
            delay(RECONNECT_BANNER_GRACE_MS)
            reconnectGracePassed = true
            recomputePhase()
        }
    }

    /** After [Attached], wait briefly for the first Directories. The relay sends no daemon-presence snapshot
     *  on attach, so a silent computer (offline / zombie daemon) would otherwise hang on the skeleton — escalate
     *  to ComputerOffline. A real Directories reply (handle()) cancels this and proves the computer is online. */
    private fun startListWait() {
        listWaitJob?.cancel()
        listWaitJob = scope.launch {
            delay(LIST_WAIT_MS)
            if (sessionActive.value && attachedThisSession && !directoriesLoaded.value && !daemonOffline && !pairingInvalid) {
                daemonOffline = true
                recomputePhase()
                // A silent computer here is EITHER really offline or a DEAF E2E link: the daemon keeps one
                // session per device, so if another of this device's sockets (fleet satellite, reconnect
                // overlap) re-keyed it, both sides silently drop every frame while the relay socket still
                // pings fine. One forced re-handshake per episode tells the cases apart — a deaf link comes
                // back alive; a truly offline computer costs one extra handshake and stays on this screen.
                if (!listWaitRetried) {
                    listWaitRetried = true
                    launchTransport(reconnect = true, force = true) // deliberate teardown of a live-but-deaf link — never coalesced (#143)
                }
            }
        }
    }

    /** (Re)open the active transport's socket. Both transports re-handshake on every connect() call.
     *  [force] bypasses the #143 coalescing — for triggers that deliberately tear down a LIVE socket
     *  (the deaf-link retry, the presence probe's escalation, the user's manual "Try again"). */
    /** Test seam: replaces the relay/direct dial of one transport launch — gets the binding it would dial and the
     *  first-pair ticket it would present, and holds the "socket" for as long as it suspends. */
    internal var dialForTest: (suspend (PairedDaemon, String?) -> Unit)? = null
    /** Stands in for [DirectE2EConnection.connect] only (the relay leg still runs) — #403 cooldown tests. */
    internal var directConnectForTest: (suspend (String, PairedDaemon) -> Unit)? = null
    /** #403 pre-dial eligibility inputs: the interface list, and whether this client shares the daemon's machine
     *  (only the desktop build does — loopback addresses are dialable there and nowhere else). */
    internal var networkSnapshotProvider: () -> NetworkSnapshot? = ::localNetworkSnapshot
    internal var sameMachineClient: Boolean = appUpdateRoute() == AppUpdateRoute.DESKTOP_IN_APP

    /** #404 test seams: the bounded TCP probe, and a forced on/off in place of the platform default. */
    internal var tcpProbeForTest: (suspend (String, Int) -> Boolean)? = null
    internal var repathEnabledOverride: Boolean? = null

    /**
     * #404 idle relay→direct re-path (TRANSPORT-AUTO-REPATH-V1 4.5). On by default everywhere since 2026-10-06:
     * LAN direct was confirmed on a real phone (58–92 ms opens against seconds over the relay), and a phone that
     * leaves Wi‑Fi and comes back otherwise stays on the relay for as long as that link holds. Off the home
     * network nothing is dialed: the eligibility check skips cellular and foreign subnets, and the probe must
     * connect before any link is touched. SecureStore [K_REPATH_AUTO] = "off" is the kill switch. Reset on disconnect.
     */
    private val repath = RepathController(
        scope = scope,
        now = { epochMillis() },
        enabled = {
            repathEnabledOverride ?: when (SecureStore.getString(K_REPATH_AUTO)) {
                "on" -> true
                "off" -> false
                else -> true
            }
        },
        isOnRelay = {
            transportName() == "relay" && sessionActive.value && connected.value && attachedThisSession &&
                !demoMode.value && !pairingInvalid && paired.value != null
        },
        directUrl = { paired.value?.let { p -> p.directUrl?.takeIf { it != badDirectUrl[p.accountId] } } },
        coolingDown = { paired.value?.let { epochMillis() < (directCooldownUntil[it.accountId] ?: 0L) } == true },
        eligible = { directEligibility(it, networkSnapshotProvider(), sameMachineClient) == DirectEligibility.Dial },
        probe = { h, p -> tcpProbeForTest?.invoke(h, p) ?: tcpReachable(h, p, RepathController.PROBE_TIMEOUT_MS) },
        isIdle = { repathIdle() },
        // the planned switch is an ordinary reconnect (retire-before-dial #142, direct-first with the #403 budget,
        // same-attempt relay fallback + cooldown, #147 reattach) under a fresh Ready-hold so success shows no banner
        switchNow = { startReconnectGrace(restart = true); launchTransport(reconnect = true, force = true) },
        report = { t, r -> Telemetry.track(TelEvent.TransportRepath, mapOf(TelKey.Source to t.wire, TelKey.Result to r.wire)) },
    )

    /**
     * #404 / TRANSPORT-AUTO-REPATH-V1 4.3: a planned relay→direct switch only happens when nothing could be lost
     * or visibly interrupted by the reconnect. Reads existing state only; every clause is one line of the spec's
     * list, and the desktop side panes count exactly like the main chat.
     */
    internal fun repathIdle(): Boolean {
        val panes = sidePanes.panes
        // streaming output, main chat and every pane. (`thinking` is NOT consulted: it is the session's
        // extended-thinking SETTING (#345), not activity — a turn that is thinking is already `streaming`.)
        if (streaming.value || panes.any { it.streaming.value }) return false
        // prompts not yet on the wire / stalled, and queued turns
        if (turnQueued.value || sendStalled.value) return false
        if (messages.any { it is ChatItem.User && it.pending } ||
            panes.any { p -> p.messages.any { it is ChatItem.User && it.pending } }) return false
        // approvals and questions waiting on the user
        if (pendingAsk.value != null || pendingApprovals.isNotEmpty() || panes.any { it.pendingAsk.value != null }) return false
        // opening / switching a session, starting a new task
        if (opening.value || switching.value || switchingSession.value || sessionsOpening.value != null ||
            newTaskStarting.value || panes.any { it.opening.value }) return false
        // uploads, image compression, file transfers into the workspace inbox
        if (pendingImages.any { it.state == ImgState.Compressing } ||
            pendingFiles.any { it.state == FileUpState.Queued || it.state == FileUpState.Uploading }) return false
        // voice: recording, transcribing, or its upload
        if (voice.value !is VoiceState.Idle && voice.value !is VoiceState.Failed || voiceUploading.value) return false
        // history paging, full-image downloads, file view / export: replies belong to the current socket
        if (historyLoadingOlder.value || fullImagePending.isNotEmpty() || outstanding(NonSessionRequest.FILE) > 0) return false
        // project pin sync
        if (pinLink.syncInFlight) return false
        return true
    }

    private fun launchTransport(reconnect: Boolean, force: Boolean = false) {
        if (demoMode.value) return // demo mode never touches the network
        // #143: five triggers fire this independently (presence edge, foreground return, retry timer,
        // list-wait, manual retry) and don't know about each other — while an attempt is already in
        // flight, later triggers inside the window merge into it instead of stacking another socket +
        // reattach volley into the cross-reconnect outbox.
        if (shouldCoalesceReconnect(force, reconnect, connectJob?.isActive == true, epochMillis() - lastTransportLaunchAt)) return
        if (connectionDiagnostic == null) {
            // a backgrounded retry ladder (Android keeps the process; Doze starves its network) is not a
            // failure anyone is looking at — same rule as the prompt deadlines; the foreground return re-arms
            if (appIsForeground.value) {
                connectionDiagnostic = Diagnostics.begin(ErrorPath.CONNECTION)
                connectionDiagnosticEnded = false
            }
        } else connectionDiagnostic?.retry()
        connectionDiagnostic?.stage(DiagnosticStage.CONNECT)
        daemonDiagnostics = false
        lastTransportLaunchAt = epochMillis()
        transportLaunches++
        pinLink.onDisconnect() // #362: a new socket is a new pin sync generation — only its own DaemonInfo resumes it
        presenceProbeJob?.cancel(); presenceProbeJob = null // a full relaunch moots the #145 probe
        connected.value = true // internal "attempt active/attached" guard for retry/foreground — NOT the UI
        pushConnected.value = false // registration waits for this attempt's actual Attached
        attachedThisSession = false; daemonOffline = false; relayDeadlinePassed = false; listWaitJob?.cancel()
        diagnosticConnectionId = null
        if (!reconnect) { pairingInvalid = false; hadReadyThisSession = false; directoriesLoaded.value = false }
        recomputePhase() // Connecting, or Reconnecting if we were Ready before — recomputePhase is the sole writer of phase
        status.value = StatusMsg(if (reconnect) Res.string.status_reconnecting else Res.string.status_connecting)
        if (inboundJob == null) {
            inboundJob = scope.launch {
                // only the transport that's actually connected emits — merging idle flows is free
                collectInbound(merge(relay.inbound, directE2E.inbound), ::handle)
            }
        }
        if (controlJob == null) {
            controlJob = scope.launch {
                collectInbound(merge(relay.control, directE2E.control), ::handleControl)
            }
        }
        if (deafJob == null) {
            // #146: a live-but-deaf E2E socket (the daemon's reconnect-overlap flipped its seal onto a
            // session we can't open) can't self-heal from the passive-observer side — onTransportDown never
            // fires because the WS still pings. Force a re-handshake so the daemon re-keys onto this socket.
            deafJob = scope.launch {
                merge(relay.deaf, directE2E.deaf).collect { onDeafLink() }
            }
        }
        // Queue the initial burst only AFTER retiring the previous socket and choosing the new route.
        // During retirement directAttemptInFlight is still false: enqueueing here used to strand the
        // reattach frames in the relay outbox even when the new direct connection succeeded (#404).
        fun queueInitialFrames() {
            resetHomeHistory(waitForDirectories = true)
            scope.launch {
                send(clientCaps())
                send(directoryRequest())
                send(ListPendingApprovals)
                if (reconnect) restoreAfterReconnect()
            }
        }
        val prev = connectJob
        connectJob = scope.launch {
            // #142: retire the old socket BEFORE dialing. cancel() alone is cooperative — the old
            // client.webSocket{} body (whose writer drains the shared cross-reconnect outbox) can outlive
            // it, so the same deviceId briefly runs TWO relay sockets: the relay supersede-kicks the old
            // one (mutual-kick loop) while both writers split queued frames across the two links. The
            // join is bounded — a wedged close must not stall reconnecting — and the connection-side
            // generation guard (connSeq in both E2E connections) fences any straggler past the bound.
            retireJobBounded(prev, SOCKET_RETIRE_TIMEOUT_MS)
            val result = runCatching {
                if (useRelay) {
                    val p = paired.value ?: error("not paired")
                    dialForTest?.let { dial ->
                        queueInitialFrames()
                        dial(p, firstTicket.also { firstTicket = null })
                        return@runCatching
                    }
                    // direct-first: the daemon-advertised LAN/loopback address skips the relay AND the
                    // proxy leg entirely. Unreachable/refused/bad handshake → silent same-attempt relay
                    // fallback + cooldown. A drop AFTER it was live exits normally into the reconnect path.
                    val du = p.directUrl?.takeIf { it != badDirectUrl[p.accountId] }
                    // #403 pre-dial eligibility: a stored private/loopback address that can't be this computer on
                    // the current network (cellular, another subnet, a phone dialing 127.0.0.1) is skipped — no
                    // cooldown, no bad-URL mark; the next attempt re-checks on whatever network we're on by then
                    if (du != null && epochMillis() >= (directCooldownUntil[p.accountId] ?: 0L) &&
                        directEligibility(du, networkSnapshotProvider(), sameMachineClient) == DirectEligibility.Dial) {
                        directAttemptInFlight = true
                        queueInitialFrames()
                        try {
                            directConnectForTest?.invoke(du, p) ?: directE2E.connect(du, p, Pairing.deviceKeys())
                            return@runCatching
                        } catch (e: DirectUnreachableException) {
                            directCooldownUntil[p.accountId] = epochMillis() + DIRECT_RETRY_COOLDOWN_MS
                            if (e.keyMismatch) { // wrong daemon at that address — retries can never succeed
                                badDirectUrl[p.accountId] = du
                                rememberDirectUrl(p.accountId, null)
                            }
                        } finally {
                            directAttemptInFlight = false
                        }
                    } else queueInitialFrames()
                    // frames optimistically queued for the direct leg (incl. this attempt's ListDirectories)
                    // ride the relay instead — nothing silently evaporates in the fallback
                    directE2E.drainPending().forEach { relay.send(it) }
                    // Consumed per ATTEMPT, not per normal return (#298 security review, Medium 2): an
                    // abnormal socket death — DeadLinkException, or the forced relaunch #146/#298 fire —
                    // used to skip a trailing `.also` and re-feed the STALE ticket into every retry. The
                    // daemon burns its pskFor on first confirm (#161), so each retry then handshook with
                    // mismatched PSKs: silent zombie on pairing day, which the silence watchdog would
                    // re-trip forever without converging. The daemon's #161 twin exists to absorb exactly
                    // this asymmetry — consuming on attempt is the contract its comment already assumes.
                    val t = firstTicket
                    firstTicket = null
                    relay.connect(p, Pairing.deviceKeys(), t)
                } else {
                    // only startRelay starts a transport; without it there is nothing to dial
                    error("no transport started")
                }
            }
            val err = result.exceptionOrNull()
            if (err is CancellationException) return@launch // intentional disconnect/relaunch — not a failure
            onTransportDown(err)
        }
        startGrace(reconnect)
        startConnectWatchdog()
    }

    /**
     * A connect that never reaches [Attached] within [CONNECT_TIMEOUT_MS] is wedged — a known mobile failure
     * where the socket hangs pre-attach (QUIC/TCP black-hole or a stalled handshake) WITHOUT ever erroring,
     * so [onTransportDown] never fires and nothing retries until the user manually re-opens. Force a teardown +
     * backoff retry so it self-heals. Self-guards: a clean failure already flipped connected=false (no-op),
     * and an Attached flips attachedThisSession (no-op) — so this only bites the silent-hang case.
     */
    private fun startConnectWatchdog() {
        connectWatchdog?.cancel()
        connectWatchdog = scope.launch {
            delay(CONNECT_TIMEOUT_MS)
            if (sessionActive.value && connected.value && !attachedThisSession && !pairingInvalid) {
                // #403 defense: the direct budget should end an attempt long before this fires, but if the direct
                // dial is still what's hanging, cancel alone would leave no cooldown and the retry would dial the
                // same address first again — the "never connects" loop. Mark it before cancelling.
                if (directAttemptInFlight) paired.value?.accountId?.let {
                    directCooldownUntil[it] = epochMillis() + DIRECT_RETRY_COOLDOWN_MS
                }
                connectJob?.cancel()
                onTransportDown(ConnectWedgedException())
            }
        }
    }

    /** The socket died. Stay on the current screen; banner + backoff retries take it from here. */
    private fun onTransportDown(err: Throwable?) {
        connected.value = false
        pushConnected.value = false
        if (daemonUpdateBusy) daemonUpdateStatus.value = daemonUpdateStatus.value?.copy(state = "unknown")
        daemonUpdateMode.value = null
        daemonUpdateDeadline?.cancel()
        linkStableJob?.cancel(); linkStableJob = null // #144: this link died — it never (or no longer) counts as stable
        presenceProbeJob?.cancel(); presenceProbeJob = null // #145: the retry path owns recovery from here
        if (!sessionActive.value) { // an intentional teardown is not a connection failure — don't report it
            status.value = err?.let { StatusMsg(Res.string.status_failed, it.message ?: it::class.simpleName ?: "error") }
                ?: StatusMsg(Res.string.status_disconnected)
            return
        }
        onVoiceLinkLost() // voice input v2: a dictation waiting to be sent lands in the composer instead
        if (appIsForeground.value && connectionRecovery == null)
            connectionRecovery = ProductOutcome(TelEvent.ConnectionRecoveryResult, productDimensions())
        val reason = when (err) {
            null -> "closed"
            is RelayAuthException -> "auth"
            is ConnectWedgedException -> "wedged"
            else -> err::class.simpleName ?: "error"
        }
        if (!demoMode.value) Diagnostics.report(ErrorPath.CONNECTION, DiagnosticStage.CONNECT,
            when (err) {
                is ConnectWedgedException -> ErrorCode.TIMEOUT
                is RelayAuthException -> ErrorCode.REJECTED
                else -> ErrorCode.CONNECTION_CLOSED
            }, err, isError = err is ConnectWedgedException && appIsForeground.value)
        Telemetry.track(TelEvent.ConnFailed, mapOf(TelKey.Transport to transportName(), TelKey.Reason to reason, TelKey.Attempt to retryAttempts))
        if (err is RelayAuthException || pairingInvalid) { // expired/invalid pairing — re-pair, never auto-retry
            pairingInvalid = true; sessionCache.clear(); forgetPersistedCatalog(paired.value); recomputePhase(); return // same rule as a relay AuthError
        }
        if (hadReadyThisSession) startReconnectGrace(restart = false) // a blip holds Ready briefly before the banner (#28)
        status.value = StatusMsg(Res.string.status_conn_lost)
        recomputePhase() // hadReady -> Reconnecting (keep list); else stays Connecting until grace -> RelayUnreachable
        scheduleRetry()
    }

    private fun scheduleRetry() {
        if (pairingInvalid) return // an expired pairing won't fix itself by retrying
        retryJob?.cancel()
        val delayMs = (1000L shl retryAttempts.coerceAtMost(5)).coerceAtMost(30_000) // 1s 2s 4s 8s 16s 30s…
        retryAttempts++
        retryJob = scope.launch {
            delay(delayMs)
            if (sessionActive.value && !connected.value) launchTransport(reconnect = true)
        }
    }

    /** #144: the ladder above used to reset on any single healthy round-trip (and on every foreground
     *  return), so a flapping link reconnected at max frequency forever — every drop restarted at 1s and
     *  each reconnect fed the #142/#145 storm. Now the ladder only resets after the link PROVES stable by
     *  staying up [stableLinkResetMs]; a link that keeps dying young keeps climbing toward 30s. Armed on
     *  every attach edge (and, for the dev-direct transport, on its first Directories). */
    private fun armLinkStableReset() {
        linkStableJob?.cancel()
        linkStableJob = scope.launch {
            delay(stableLinkResetMs)
            if (sessionActive.value && connected.value && attachedThisSession) retryAttempts = 0
        }
    }

    /** App came to the foreground (iOS suspends sockets in background) — reconnect NOW; the backoff
     *  ladder deliberately survives the return (#144 — resetting it here let a flapping link hammer). */
    fun onAppBackground() {
        memoHost.onBackground()
        // (the memo repository is created on first use; with the switch off it never is)
        if (memoFeatureOn.value && pinnedTo == null) memo.accept(dev.ccpocket.app.memo.MemoAction.Background)
        promptOutcomes.background()
        connectionDiagnostic?.finish(Outcome.CANCELLED, DiagnosticStage.WAIT, ErrorCode.CANCELLED)
        connectionDiagnostic = null; connectionDiagnosticEnded = false
        fileViewObservation?.cancel(background = true)
        appIsForeground.value = false
        PushRegistrar.appForeground.value = false
        historyDiagnosticDeadline?.cancel(); historyDiagnosticDeadline = null
        openObservation?.background()
        sidePanes.panes.forEach { it.openObservation?.background() }
        connectionRecovery?.finish(ProductResult.WAITING, coverage = Coverage.PARTIAL)
        connectionRecovery = null
        // voice input v2: a dictation never sends while the app is away — whatever it has lands in the composer
        voiceDowngrade(VoiceDowngrade.Backgrounded)
    }

    fun onAppForeground() {
        appIsForeground.value = true
        memoHost.onForeground()
        if (memoFeatureOn.value && pinnedTo == null) memo.accept(dev.ccpocket.app.memo.MemoAction.Foreground)
        // a return to the foreground is when a stalled registration gets its cheapest chance to heal:
        // the OS is willing to call back again, and the token wait only counts foreground time anyway
        PushRegistrar.appForeground.value = true
        registrar.trigger(TriggerReason.FOREGROUND)
        if (demoMode.value || pairingInvalid) return
        if (sessionActive.value && !connected.value) {
            retryJob?.cancel()
            if (hadReadyThisSession) startReconnectGrace(restart = true) // fresh Ready-hold on return so a quick reconnect shows no banner (#28)
            launchTransport(reconnect = true)
        } else if (sessionActive.value && connected.value) {
            // `connected` may be a lie after a background suspension (the heartbeat was frozen; the TCP died
            // silently). Exercise a WRITE right now: healthy link → this merely refreshes the stale project
            // list; wedged link → the bounded send trips DeadLink in ≤10s instead of ~25s of fake Ready.
            // Keep the scroll position and the page cursor while reading older conversations.
            if (homeHistory?.rows?.size?.let { it <= dev.ccpocket.protocol.HOME_HISTORY_PAGE_SIZE } == true) resetHomeHistory(waitForDirectories = true)
            refreshDirectoriesSilently()
            pinLink.onForeground() // #362: re-fetch heals a missed pin push; a blocked outbox may try again
            if (transportName() == "relay") repath.request(RepathTrigger.Foreground) // #404
        }
    }

    /** Manual "Try again" from the RelayUnreachable / ComputerOffline screens. Human-paced, so the
     *  explicit backoff reset stays; force = the user's tap must win over the #143 coalescing. */
    fun retryConnection() {
        if (!sessionActive.value || pairingInvalid) return
        retryJob?.cancel()
        retryAttempts = 0
        relayDeadlinePassed = false
        launchTransport(reconnect = true, force = true)
    }

    internal suspend fun restoreAfterReconnectForTest() = restoreAfterReconnect()

    /**
     * The automatic re-open of the session on screen (reconnect restore, SessionGone recovery). When the
     * daemon no longer holds the conversation this becomes a COLD resume that launches with exactly what
     * the request names — a bare request relaunched on CLI defaults and the next SessionLive then wrote
     * those defaults back over the user's choice. The live values below are the session's daemon-confirmed
     * launch flags (SessionLive reconciles them; [sessionParams] persists the same set). Thinking is
     * restored by [send] for every OpenSession.
     */
    private fun resumeOpenSession(wd: String, sid: String) = OpenSession(
        wd,
        sid,
        model = model.value,
        mode = mode.value,
        effort = effort.value,
        agent = sessionAgent.value ?: AgentKind.CLAUDE,
        lastEventSeq = lastEventSeqFor(sid),
        permissionMode = permissionMode.value,
        serviceTier = serviceTier.value,
    )

    /** After the link is back: re-sync whatever page the user is parked on; reattach a live chat. */
    private suspend fun restoreAfterReconnect() {
        val sid = currentSessionId
        val wd = workdir.value
        val dir = sessionsDir.value
        val convo = convoId.value
        sidePanes.reopenAll() // #311: every split column re-attaches the same way the focused chat does
        when {
            // daemon finds the still-live conversation by sessionId → reattach + history replay, which the
            // ConvoHistory MERGE turns into a backfill of whatever streamed while the link was down (#107)
            convo != null && sid != null && wd != null -> {
                // an observe view re-opens the same way (the daemon mints a fresh ObserveSession — or a
                // controllable resume if the terminal quit meanwhile). Close the stale observer first: its
                // sink revives with this reconnected device, and an old daemon would keep BOTH observers
                // tailing — two SessionLive/ConvoHistory streams ping-ponging the phone between convoIds.
                if (observing.value) send(CloseSession(convo))
                // lastEventSeq (issue #147): we still hold this session's transcript — ask for the delta
                send(resumeOpenSession(wd, sid))
            }
            dir != null -> send(ListSessions(dir))
            else -> {} // directory list already refreshed by launchTransport
        }
    }

    /** Drop the live connection and return to the Connect screen (pairing is kept). */
    fun disconnect() {
        sidePanes.clear() // #311: nothing behind a pane survives the link
        sessionActive.value = false
        // Close the registrar gate BEFORE cancelling sockets: an unconfined cancellation callback may
        // submit again synchronously, and must not spin on NO_ROUTE while connected still reads true.
        pushConnected.value = false
        // An OpenSession worker belongs to the link/computer that accepted the click. It may still be
        // queued (or suspended on a full reconnect outbox), so invalidating only the claim is insufficient:
        // the worker could wake after drainPending() and enqueue the old machine's open into the next link.
        cancelOpenDiagnostic()
        openGen++
        openJob?.cancel(); openJob = null
        retryJob?.cancel(); connectJob?.cancel(); inboundJob?.cancel(); controlJob?.cancel(); deafJob?.cancel(); graceJob?.cancel(); listWaitJob?.cancel(); connectWatchdog?.cancel(); reconnectGraceJob?.cancel(); linkStableJob?.cancel(); presenceProbeJob?.cancel()
        retryJob = null; connectJob = null; inboundJob = null; controlJob = null; deafJob = null; graceJob = null; listWaitJob = null; connectWatchdog = null; reconnectGraceJob = null; linkStableJob = null; presenceProbeJob = null
        repath.reset() // #404: every way off a computer (exit, unpair, switch) voids pending evaluations and the timer
        clearPromptLifecycleState() // pending bubbles and every related deadline leave with messages below
        // frames queued for the binding we're leaving must not leak into the next link (both transports
        // are reused across machine switches, and their outboxes deliberately buffer across reconnects)
        directAttemptInFlight = false
        pinLink.onDisconnect() // #362: retire pin sync before the queues are drained (drainPending drops pin frames too)
        directE2E.drainPending(); relay.drainPending()
        connected.value = false
        phase.value = ConnPhase.Connecting
        pendingOpen = null // a queued push-tap target is moot once the user drops the connection
        // #235: so is the open claim — carrying it across a reconnect would make the same row's next click
        // a permanent no-op, and its retry target names a machine we may never come back to
        openInFlight = null; lastOpenAttempt = null; pendingNewOpenWd = null
        opening.value = false; switchingSession.value = false; openTimedOut.value = false
        sessionNavigationFenced = true
        attachedThisSession = false; daemonOffline = false; pairingInvalid = false
        diagnosticConnectionId = null
        hadReadyThisSession = false; relayDeadlinePassed = false; reconnectGracePassed = false; listWaitRetried = false; directoriesLoaded.value = false
        // The frozen features' cached LISTINGS of this daemon's truth (their logic is not touched here). Each is
        // re-pulled from the next daemon when its surface opens (bridges page → ListBridges); kept, they crossed
        // machines. Request results, one-shot artefacts and this device's own invites/links are not listings
        // and stay.
        bridgesDeadline?.cancel(); bridgesDeadline = null
        bridges.clear(); bridgesLoaded.value = false; bridgesUnavailable.value = false
        // the link is down: the coordinator must stop submitting into nothing (its round parks on
        // `connected` instead of burning attempts). The per-pairing CONFIRMATION deliberately survives —
        // a reconnect is not evidence that the relay forgot the token — while a machine SWITCH retargets
        // the identity in ensurePushLink().
        // per-daemon truth must not survive a machine switch: a stale non-null presetsState would keep
        // the token-bearing create/edit form UNLOCKED after switching to a daemon that predates presets
        // (it silently drops FetchPresets), breaking "never fire a plaintext token at a peer that can't
        // store it". authState clears for the same reason — the next daemon's account is a fresh fetch.
        authState.value = null
        presetsState.value = null; presetsStateRev.value = 0
        resetModelCatalogState() // model/effort capabilities + the catalog preview belong to the daemon we just left; UNKNOWN on the next one until it replies
        gatewayBaseUrl.value = null // per-daemon truth (issue #139): the next machine re-announces via DaemonInfo
        bridgeControl.value = null  // per-daemon truth too — the next daemon re-advertises via DaemonInfo (issue #91)
        daemonSupportedAgents.value = emptySet() // reverse agent capability: no stale ZCode across machines
        daemonAgentsKnown = false // #276: back to "not told yet" — the guard must not deny during reconnect
        daemonUsageAgentFilter.value = false // ditto (issue #258): the next machine re-advertises its own
        // #360: the managed list is per link + computer. Pending replies resolve as disconnected, accepted lists are
        // forgotten, and the capability waits for the next DaemonInfo. The group definitions go with the rows they
        // describe: kept, they rendered under the NEXT computer's first listing until its own Sessions replaced them.
        retireManaged()
        daemonManagedSessions.value = false; daemonManagedAgents.value = emptySet()
        // …and so does the read-only observation capability, plus the last bind/unbind outcome: both describe the
        // computer we just left (a pending request resolves as disconnected above and clears the busy flag itself)
        daemonSessionObservation.value = false; sessionObservationBusy.value = false; sessionObservationError.value = null
        legacySessions = emptyList(); managedList.value = null; managedMissing.value = emptySet()
        sessionGroups.clear()
        // per-daemon truth: the allowance belongs to the ACCOUNT on the machine we just left. Showing it
        // under the next machine's name would be a straight lie about a billing number.
        quotaDeadlines.values.forEach { it.cancel() }; quotaDeadlines.clear(); quotaOutstanding.clear(); quotaRequestIds.clear(); quotaForceRefreshPending.clear()
        quotaByAgent.clear(); quotaLoadingByAgent.clear(); quotaStatusByAgent.clear()
        quotaReset.reset()
        usageSheetAgent.value = null
        daemonQuotaAgents.value = emptyList() // #348 capability: the next machine re-advertises its own
        connectionDiagnostic?.finish(Outcome.CANCELLED, DiagnosticStage.COMPLETE, ErrorCode.CANCELLED)
        connectionDiagnostic = null; connectionDiagnosticEnded = false
        connectionRecovery?.finish(ProductResult.CANCELLED, ErrorCode.CANCELLED)
        connectionRecovery = null
        approvalOutcomes.reset()
        promptOutcomes.reset()
        daemonDiagnostics = false
        daemonOwnsPromptRecovery = false // ditto: an older next daemon still needs the legacy fallback
        daemonLeanHistory.value = false // ditto: an older next daemon's history pages are not byte-bounded
        daemonTranscriptRefineAgentsState.value = emptyList() // voice input v2: the next machine re-advertises its refiners
        versionStatus.value = VersionStatus(APP_VERSION) // ditto (issue #200): the next machine reports its own
        daemonUpdateMode.value = null
        daemonUpdateStartJob?.cancel(); daemonUpdateStartJob = null
        daemonUpdateDeadline?.cancel(); daemonUpdateDeadline = null
        daemonUpdateRequestId = null; daemonUpdateInitialVersion = null; daemonUpdateStatus.value = null
        daemonUpdateRemoteInProgress.value = false
        daemonUpdatePoll?.cancel(); daemonUpdatePoll = null
        // per-daemon truth too: the next machine's skills/plugins are a fresh fetch (issue #132)
        skillCatalogDeadline?.cancel()
        skillCatalog.value = null; skillCatalogLoading.value = false; skillCatalogUnavailable.value = false
        // per-daemon truth as well: the schedule list (cancel would send this machine's ids to the next one,
        // and a next daemon too old to answer would leave "loaded" pinned on these rows), the usage snapshot,
        // the archive rows (restore would target this machine's paths) and the filesystem roots (#176)
        scheduleDeadline?.cancel(); scheduleDeadline = null
        schedules.clear(); schedulesLoaded.value = false; schedulesUnavailable.value = false; scheduleError.value = null
        usage.value = null; usageAgent.value = null; usageLoading.value = false; usageRequestedAgent = null
        archivedSessions.clear(); archivedRefreshing.value = false
        browseRoots.value = emptyList()
        // the auto-continue / repair offers name a session on the machine we are leaving (#137)
        limitOffer.value = null; limitConfirmed.value = null
        repairOffer.value = null; repairProgress.value = null
        // daemon-side preferences are this computer's truth; null is the "not answered (yet)" state the settings
        // pages gate on — kept, a next daemon too old to answer showed the last one's switches, and they did nothing
        pushPrefs.value = null; approvalPrefs.value = null; approvalFullControlExpiryMs.value = null
        // the rewind sheet names a cut in this computer's conversation (confirming it would send that anchor to the
        // next computer's chat) and its refusal bar is this chat's too. sessionLineage / rewindAwaiting stay: both
        // match on a daemon-minted convoId, which no other computer reproduces
        rewindSheet.value = null; rewindError.value = null
        // the archive toast's action re-sends SetSessionArchived for this computer's (workdir, session), and its
        // target is what a later `archive_failed` resurrects (renameError is keyed by a session id: left as is)
        archiveToast.value = null; archiveTarget = null
        slashCommands.clear() // CommandList is per conversation; a backend that never sends one would inherit these
        clearSessionPanels()
        // only a frame of the conversation on screen clears this, and none will come: left true, the project list's
        // busy/finished poll (it skips while a turn streams) stayed off on the next computer
        streaming.value = false
        // the computer switcher's current row reads the title ungated — it named this computer's chat under the next
        // one. sessionKey / currentSessionId / observing stay: every reader is gated on a convoId, and SessionLive
        // re-sets all three together with it
        chatTitle.value = null
        convoId.value = null
        sessionsDir.value = null
        browseIntentDir = null // #349: a browse intent belongs to the link/machine that accepted the tap
        clearSessionsOpening()
        workdir.value = null // clear with the rest so a stale path can't leak into the next machine's ⌘N (issue #56)
        clearAskQueue()
        pendingApprovals.clear()
        // #165/#239: the work→idle detector is per-MACHINE state. Carrying this machine's ids into the
        // next one's first project list would mark every one of them "finished while you were away".
        lastWorkingSessions = emptySet(); lastWorkingDirectories = emptyMap(); unseenSessions.value = emptySet()
        resultsAccount = null; results = SessionResults()
        directories.clear(); sessions.clear(); transcript.clearMessages(); pendingImages.clear(); clearFileUploads(); clearBackgroundJobs()
        newTaskImages.clear(); newTaskFiles.clear()
        resetHistoryPaging() // #147: the transcript left with messages — so must its cursor
        // …and the recently left sessions with it: every way off this computer comes through here (exit, unpair,
        // a cold switch, add-device, leaving the demo). Keyed per computer anyway; cleared so no transcript of
        // a computer we left stays in memory
        sessionCache.clear()
        if (demoMode.value) Telemetry.track(TelEvent.DemoExited, mapOf(TelKey.Value to demoDepth)) // issue #342
        demoMode.value = false // leaving the demo returns to real pairing
        // #362: no pin frame from this link applies to whatever comes next, and a link retired here (a fleet
        // satellite) stops listening to its computer's shared pins; the next start or switch rebinds
        pinLink.release()
        demoConnecting.value = false
        abandonVoice(linkGone = true) // the outboxes were drained above: nothing more may be queued for this computer
        status.value = StatusMsg(Res.string.status_disconnected)
        Telemetry.track(TelEvent.Disconnected)
    }

    // ── multi-device: bind several computers, talk to one at a time ─────────────────────────────────

    /** Pair another computer without dropping the existing ones: tear down the live link, show PairingScreen. */
    fun beginAddDevice() { disconnect(); clearPairFailure(); addingDevice.value = true }

    /** Back out of "add a computer" — returns to the device picker (bindings are untouched). */
    fun cancelAddDevice() { clearPairFailure(); addingDevice.value = false }

    /**
     * Desktop "add a computer" while a session is live: pair the new binding and add it to the list, but
     * DON'T tear down or switch the current connection (unlike [beginAddDevice] + [pairWithCode], which
     * disconnect then connect to the new one). The new computer just shows up in the switcher; the user
     * switches to it when ready. [onDone] reports success so the modal can close itself.
     */
    fun addDeviceByCode(code: String, onDone: (Boolean) -> Unit = {}) {
        val keepActive = paired.value?.accountId // the computer we stay connected to
        status.value = StatusMsg(Res.string.status_pairing)
        scope.launch {
            val client = HttpClient()
            try {
                val info = Pairing.resolveCode(code.trim(), client)
                val newBinding = Pairing.redeem(info, Pairing.deviceKeys(), client) // upserts the list + pins the NEW account active…
                projectPinRegistry.refreshAfterPairingChange { Pairing.loadAll() } // #362: a replaced credential retires old pin leases now
                keepActive?.let { Pairing.setActive(it) }          // …undo that pin so the live session stays put
                replace(pairedList, Pairing.loadAll())
                // #362: a first owner computer may be where the legacy list belongs; re-adding the ACTIVE computer
                // leaves this binding stale, which the rebind reports instead of syncing with it
                bindProjectPins()
                Telemetry.track(TelEvent.Paired, mapOf(TelKey.Source to "code-add", TelKey.UsageMode to "own"))
                onDone(true)
            } catch (t: Throwable) {
                status.value = StatusMsg(Res.string.status_pair_failed, t.message ?: t::class.simpleName ?: "error")
                Telemetry.track(TelEvent.PairFailed, mapOf(TelKey.Reason to pairFailReason(t), TelKey.Source to "code-add"))
                onDone(false)
            } finally {
                client.close()
            }
        }
    }

    /** Runs synchronously at the top of [switchDaemon]. The FleetCoordinator registers itself here (its
     *  satellite for the target machine must die BEFORE we dial it — see its class doc); a repo without a
     *  coordinator (tests, satellites, headless) has nothing to retire. Keeps the repo core off the fleet global. */
    var onBeforeSwitch: ((accountId: String) -> Unit)? = null

    /** Switch the active computer: tear down the current link, pin [target], reconnect to it.
     *  This is the COLD path — [FleetCoordinator.switchTo] promotes a hot satellite instead when it can
     *  (issue #103) and only falls back here when no live link to [target] exists yet.
     *  [firstPairTicket] is set only by a pairing that lands while another computer's link is live
     *  ([doPair]): the freshly redeemed binding still needs its ticket as the PSK of its first connect. */
    fun switchDaemon(target: PairedDaemon, firstPairTicket: String? = null) {
        sidePanes.clear() // #311: panes name sessions on the machine we are leaving
        if (paired.value?.accountId == target.accountId && sessionActive.value) return
        onBeforeSwitch?.invoke(target.accountId)
        disconnect()
        paired.value = target
        loadWorkingSet(target.accountId) // #165: and so does the switcher's memory — see [workingSetMru]
        bindProjectPins() // #362: and so do its pins — the target computer's own scope, never the outgoing list
        Pairing.setActive(target.accountId)
        firstTicket = firstPairTicket // an already-paired daemon authenticates by static key — the PSK is only for first pair
        startRelay()
    }

    // ── fleet promote (issue #103): switching machines swaps two live repos instead of re-dialing ────

    /**
     * The RISING side of a fleet promote: a satellite about to become the primary adopts the shell-level
     * state whose in-memory mirrors were seeded at CONSTRUCTION time and kept fresh only on the outgoing
     * primary — the setters persist to SecureStore, but this instance never re-reads it. Covers the
     * Settings prefs, the per-session launch-params memory, and the pairing list (renames / direct URLs /
     * host names learned after this satellite was built). Without this, promoting flips Settings back in
     * time (a theme picked after app start would snap back on the first machine switch).
     */
    internal fun adoptShellState(from: PocketRepository) {
        notificationsOn.value = from.notificationsOn.value
        defaultMode.value = from.defaultMode.value
        defaultPermissionMode.value = from.defaultPermissionMode.value
        // one-way flag: either side having accepted it means it was accepted (a demoted-then-promoted
        // satellite may be the one that recorded it)
        fullAccessConfirmed.value = fullAccessConfirmed.value || from.fullAccessConfirmed.value
        defaultEffort.value = from.defaultEffort.value
        defaultCodexEffort.value = from.defaultCodexEffort.value
        defaultOpenCodeEffort.value = from.defaultOpenCodeEffort.value
        defaultKimiEffort.value = from.defaultKimiEffort.value
        defaultZCodeEffort.value = from.defaultZCodeEffort.value
        defaultDshEffort.value = from.defaultDshEffort.value
        defaultAntigravityEffort.value = from.defaultAntigravityEffort.value
        defaultServiceTier.value = from.defaultServiceTier.value
        defaultModel.value = from.defaultModel.value
        defaultCodexModel.value = from.defaultCodexModel.value
        defaultOpenCodeModel.value = from.defaultOpenCodeModel.value
        defaultKimiModel.value = from.defaultKimiModel.value
        defaultZCodeModel.value = from.defaultZCodeModel.value
        defaultDshModel.value = from.defaultDshModel.value
        defaultAntigravityModel.value = from.defaultAntigravityModel.value
        // This repository keeps the promoted MACHINE's capability catalog. Reconcile the shell defaults
        // copied from the outgoing machine against that truth now, so Settings and the next OpenSession
        // cannot disagree until another ModelsList happens to arrive.
        AgentKind.entries.forEach(::reconcileDefaultCapabilities)
        contextWindowOverride.value = from.contextWindowOverride.value
        contextWindowOverrides.clear(); contextWindowOverrides.putAll(from.contextWindowOverrides) // #169: per-model table travels with the rest of Settings
        defaultAgent.value = from.defaultAgent.value
        agentFilter.value = from.agentFilter.value
        treeView.value = from.treeView.value
        fontScale.value = from.fontScale.value
        themeMode.value = from.themeMode.value
        accentTheme.value = from.accentTheme.value
        voiceWhisper.value = from.voiceWhisper.value
        voiceAfterDictationState.value = from.voiceAfterDictationState.value
        voiceRefineAckedState.value = voiceRefineAckedState.value || from.voiceRefineAckedState.value // one-way, like fullAccessConfirmed
        // #362: pins are NOT copied from the outgoing primary — each computer has its own; rebound below
        // #165: NOT copied from the outgoing primary — the working set is per-computer, and this promote is
        // precisely the moment the machine changes. Load this satellite's own instead.
        loadWorkingSet()
        sessionParams.clear(); sessionParams.putAll(from.sessionParams)
        replace(pairedList, from.pairedList.toList())
        // freshen this binding's own copy too (pinned at construction — a rename/hostName/directUrl learned
        // since then lives only in the outgoing primary's list)
        paired.value = from.pairedList.firstOrNull { it.accountId == paired.value?.accountId } ?: paired.value
        bindProjectPins() // this computer's own scope (bound since construction) — refreshes the mirror, copies nothing
    }

    /**
     * The DEMOTED side of a fleet promote: the outgoing primary becomes its machine's satellite WITHOUT
     * dropping the live link. Clears exactly the session/chat-scoped state that [disconnect] and
     * [openSession] clear — leaving a machine closes its chat view either way — but keeps the transport,
     * the loaded directory list, and the per-machine data (usage/auth) that make the link worth keeping
     * hot. The reclaim rule matches [openSession]/[backToBrowse]: an idle (or observed) conversation is
     * closed on the daemon; a RUNNING turn stays alive in the background and reattaches on the next
     * resume. [pendingOpen] must die here — a queued cross-machine open firing on a headless satellite
     * link would open a ghost session nobody is watching.
     */
    internal fun demoteToSatellite() {
        sidePanes.clear() // #311: a column's conversation must not stay mounted on a headless satellite link
        // The UI open worker is not a transport job and therefore survives the fleet swap unless it is
        // explicitly retired. A headless satellite must never execute a click queued by the old primary.
        cancelOpenDiagnostic()
        openGen++
        openJob?.cancel(); openJob = null
        pendingNewOpenWd = null
        sessionNavigationFenced = true
        convoId.value?.let { c -> if (observing.value || !streaming.value) scope.launch { send(CloseSession(c)) } }
        pendingOpen = null
        clearPromptLifecycleState()
        convoId.value = null; currentSessionId = null; sessionKey.value = null
        workdir.value = null // same reason as disconnect(): a stale path must not leak into a later ⌘N (issue #56)
        sessionsDir.value = null; sessions.clear(); browseIntentDir = null // #349: same rule as disconnect()
        clearSessionsOpening()
        legacySessions = emptyList(); managedListLoading.value = false // #360: the daemon rows leave with the list
        chatTitle.value = null; observing.value = false; sessionObservation.value = null; streaming.value = false
        opening.value = false; openTimedOut.value = false; switching.value = false; switchingSession.value = false
        openInFlight = null; lastOpenAttempt = null // #235: the claim + its retry target belong to the machine we're leaving
        autoFocusComposer.value = false
        clearAskQueue()
        transcript.clearMessages(); pendingImages.clear()
        if (newTaskStarting.value && newTaskFiles.isNotEmpty()) clearFileUploads()
        newTaskImages.clear(); newTaskFiles.clear()
        resetHistoryPaging() // #147
        // a headless satellite never shows a chat, so its cached sessions would only hold memory — once per
        // satellite in the fleet. Promoting it back opens on a full window, exactly as before the cache
        sessionCache.clear()
        clearSessionPanels()
        allowRules.clear()
        slashCommands.clear()
        clearBackgroundJobs()
        sessionDegraded.value = false; degradedSendArmed = false
        model.value = null; effort.value = null; sessionAgent.value = null; thinking.value = null
        contextUsed.value = null; contextWindow.value = null
        refreshing.value = false; sessionsRefreshing.value = false
        abandonVoice()
    }

    /**
     * The open session's side panels — quick terminal, changed files + viewer, Git/worktrees, the @-completion
     * listing and the file tree — and every reply deadline they armed. Leaving a COMPUTER drops them all
     * ([disconnect], [demoteToSatellite]): `pathListing` and `changedFilesUnavailable` survive [openSession]
     * itself, so without this the next computer's first chat completed `@` from the last computer's files and
     * a fresh session's file panel opened on "unavailable".
     */
    private fun clearSessionPanels() {
        terminalEntries.clear(); terminalBusy.value = false
        changedFiles.clear(); changedFilesLoading.value = false; changedFilesUnavailable.value = false
        closeFileViewer()
        clearGitState() // the Git panel is per-session too (#280/#281)
        pathListing.value = null
        resetFileBrowser() // …and the 全部 视角 (cache + view + level) belongs to the workdir we're leaving
    }

    // ── unscoped PocketError attribution ────────────────────────────────────────────────────────────
    // A PocketError without a convoId used to be read as "about the chat on screen" (a row in its transcript)
    // and, with an open in flight, as that open's refusal. Many are neither: they answer a list / usage /
    // allowance / schedule / panel request. The wire carries no request id, so only two facts attribute one
    // without guessing: the daemon NAMED the frame it refuses (its guard and unhandled-frame messages do), or the
    // error is the generic `internal` (a handler threw) while exactly ONE such request is outstanding and nothing
    // session-side is. Everything else keeps the old route.

    /** The non-session requests the client waits on, by the frames that start them. [OTHER] has no wait state
     *  of its own: naming one of its frames only keeps the refusal out of the chat and off the open. */
    private enum class NonSessionRequest { USAGE, QUOTA, SCHEDULES, SKILLS, GIT_STATUS, GIT_DIFF, GIT_ACTION, WORKTREES, CHANGED_FILES, FILE, OTHER }

    /** How many requests of [r] are outstanding right now. */
    private fun outstanding(r: NonSessionRequest): Int = when (r) {
        NonSessionRequest.USAGE -> if (usageLoading.value) 1 else 0
        NonSessionRequest.QUOTA -> quotaOutstanding.values.sum()
        NonSessionRequest.SCHEDULES -> if (scheduleDeadline?.isActive == true) 1 else 0
        NonSessionRequest.SKILLS -> if (skillCatalogLoading.value) 1 else 0
        NonSessionRequest.GIT_STATUS -> if (gitStatusLoading.value) 1 else 0
        NonSessionRequest.GIT_DIFF -> if (gitDiffPath.value != null && gitDiff.value == null) 1 else 0
        NonSessionRequest.GIT_ACTION -> if (gitBusyOp.value != null) 1 else 0
        NonSessionRequest.WORKTREES -> if (worktreesLoading.value) 1 else 0
        NonSessionRequest.CHANGED_FILES -> if (changedFilesLoading.value) 1 else 0
        NonSessionRequest.FILE -> if (viewedFilePath.value != null && (viewedFile.value == null || exportWaiting.value)) 1 else 0
        NonSessionRequest.OTHER -> 0
    }

    /** End the ONE outstanding request of [r] the way its own reply deadline would, carrying [f]'s message where
     *  the surface shows one. More than one outstanding: which of them this answers is unknown — leave them to
     *  their deadlines. */
    private fun failNonSession(r: NonSessionRequest, f: PocketError) {
        if (outstanding(r) != 1) return
        when (r) {
            NonSessionRequest.USAGE -> usageLoading.value = false
            NonSessionRequest.QUOTA -> {
                val agent = quotaOutstanding.entries.first { it.value > 0 }.key
                quotaDeadlines.remove(agent)?.cancel()
                quotaOutstanding.remove(agent)
                quotaRequestIds.remove(agent)
                quotaForceRefreshPending.remove(agent)
                quotaLoadingByAgent[agent] = false
                if (quotaLoadingByAgent.none { it.value }) onClaudeQuotaReply?.invoke()
            }
            NonSessionRequest.SCHEDULES -> {
                scheduleDeadline?.cancel(); scheduleDeadline = null
                scheduleError.value = f.message
                if (!schedulesLoaded.value) schedulesUnavailable.value = true
            }
            NonSessionRequest.SKILLS -> {
                skillCatalogDeadline?.cancel()
                skillCatalogLoading.value = false; skillCatalogUnavailable.value = true
            }
            NonSessionRequest.GIT_STATUS -> {
                gitStatusDeadline?.cancel()
                gitStatusLoading.value = false; gitStatusUnavailable.value = true
            }
            NonSessionRequest.GIT_DIFF -> {
                gitDiffDeadline?.cancel()
                val path = gitDiffPath.value ?: return
                gitDiff.value = GitDiff(convoId.value ?: "", workdir.value ?: "", path, gitDiffStaged.value, ok = false, error = f.message)
            }
            NonSessionRequest.GIT_ACTION -> {
                gitActionDeadline?.cancel()
                val op = gitBusyOp.value ?: return
                gitBusyOp.value = null
                gitPendingAction = null; gitPendingRemove = null; pendingWorktreeAddBranch = null
                gitError.value = GitActionResult(convoId.value ?: "", op, ok = false, error = f.message)
            }
            NonSessionRequest.WORKTREES -> {
                worktreesDeadline?.cancel()
                worktreesLoading.value = false; worktreesUnavailable.value = true
            }
            NonSessionRequest.CHANGED_FILES -> {
                changedFilesDeadline?.cancel()
                changedFilesLoading.value = false; changedFilesUnavailable.value = true
            }
            NonSessionRequest.FILE -> {
                val path = viewedFilePath.value ?: return
                viewedFileDeadline?.cancel(); exportDeadline?.cancel(); exportWaiting.value = false
                dropChunkStream()
                viewedFile.value = FileContent(workdir.value ?: "", sessionKey.value ?: currentSessionId ?: "", path, ok = false, error = f.message)
            }
            NonSessionRequest.OTHER -> Unit
        }
    }

    /** True when [f] (no convoId) certainly answers a non-session request — whose failure path has then run. */
    private fun answeredNonSessionRequest(f: PocketError): Boolean {
        refusedFrameName(f.message)?.let { name ->
            // the daemon named it: a session-side frame (OpenSession, a verdict, a mode switch…) or one this build
            // does not classify keeps the old route
            val r = NON_SESSION_REQUEST_FRAMES[name] ?: return false
            failNonSession(r, f)
            return true
        }
        if (f.code != ERROR_INTERNAL) return false
        // anything session-side in flight could be what threw — and so could a list whose wait has no family here
        if (opening.value || openInFlight != null || promptPending || switching.value) return false
        if (sessionsOpening.value != null || refreshing.value || sessionsRefreshing.value || archivedRefreshing.value) return false
        val waiting = NonSessionRequest.entries.filter { outstanding(it) > 0 }
        if (waiting.size != 1 || outstanding(waiting.single()) != 1) return false
        failNonSession(waiting.single(), f)
        return true
    }

    /** Write-through for a binding's stored direct URL: persist, refresh the list, patch the active copy.
     *  Uses [Pairing.setDirectUrl]'s returned list — no second store read. */
    private fun rememberDirectUrl(accountId: String, url: String?) {
        replace(pairedList, Pairing.setDirectUrl(accountId, url))
        paired.value?.takeIf { it.accountId == accountId }?.let { paired.value = it.copy(directUrl = url) }
    }

    /** Write-through for a binding's daemon-reported computer name (issue #62): persist, refresh the list,
     *  patch the active copy — same seam as [rememberDirectUrl]. */
    private fun rememberHostName(accountId: String, name: String?) {
        replace(pairedList, Pairing.setHostName(accountId, name))
        paired.value?.takeIf { it.accountId == accountId }?.let { paired.value = it.copy(hostName = name) }
    }

    /** Give a binding a local nickname (blank clears it). */
    fun renameDaemon(target: PairedDaemon, label: String?) {
        val list = Pairing.rename(target.accountId, label)
        replace(pairedList, list)
        if (paired.value?.accountId == target.accountId) paired.value = list.firstOrNull { it.accountId == target.accountId }
    }

    /** Remove one binding. If it was active, fall back to another (or to PairingScreen when none remain). */
    fun unpair(target: PairedDaemon) {
        val wasActive = paired.value?.accountId == target.accountId
        // The push record is keyed by (account, device), and that identity is about to stop existing.
        // Leaving it behind would resurrect a stale confirmation (or cooldown) if the same deviceId ever
        // came back. No clearing frame: the credential is being discarded, and the relay-side token goes
        // with the revoked device.
        val key = PairingKey(target.relay, target.accountId, target.deviceId)
        registrar.detach(key, forget = true)
        if (attachedPushKey == key) attachedPushKey = null
        forgetPersistedCatalog(target) // the catalog cache is keyed by this identity, which stops existing here
        val remaining = Pairing.remove(target.accountId) // also re-points the active account if it was this one
        projectPinRegistry.refreshAfterPairingChange { Pairing.loadAll() } // #362: the removed binding holds no pin lease from here
        replace(pairedList, remaining)
        if (wasActive) { disconnect(); paired.value = remaining.lastOrNull(); bindProjectPins() }
    }

    /** Remove the currently active binding (the "re-pair" escape hatch when a pairing goes invalid). */
    fun unpairActive() { paired.value?.let { unpair(it) } }

    internal var onSendForTest: ((Frame) -> Unit)? = null // test seam: observe outbound frames (issue #104 resend)

    /** Test seam (#362): stands in for the captured connection's pin queue, after every repository and fence check. */
    internal var pinWriterForTest: ((dev.ccpocket.protocol.SyncProjectPins, dev.ccpocket.app.net.PinDispatchFence) -> dev.ccpocket.app.net.PinEnqueueResult)? = null

    /**
     * The pin queue of exactly the connection whose DaemonInfo is being handled (#362). Pins never go through [send]:
     * its target follows whatever this repository dials next. Every enqueue first re-checks that this repository
     * still speaks for the same binding on the same transport launch, then the generation's fence, then the captured
     * connection itself.
     */
    private fun capturePinOutbound(): dev.ccpocket.app.net.PinOutbound? {
        if (!useRelay || demoMode.value) return null
        val target = paired.value ?: return null
        val launch = transportLaunches
        val viaDirect = directE2E.connected && directE2E.account == target.accountId
        val connection = if (viaDirect) directE2E.liveConnection else relay.liveConnection
        val testWriter = pinWriterForTest
        if (connection == 0 && testWriter == null) return null
        return dev.ccpocket.app.net.PinOutbound { frame, fence ->
            val now = paired.value
            when {
                transportLaunches != launch || !useRelay || demoMode.value -> dev.ccpocket.app.net.PinEnqueueResult.RETIRED
                now == null || now.accountId != target.accountId || now.deviceId != target.deviceId -> dev.ccpocket.app.net.PinEnqueueResult.RETIRED
                !fence.isValid() -> dev.ccpocket.app.net.PinEnqueueResult.RETIRED
                testWriter != null -> testWriter(frame, fence)
                viaDirect -> directE2E.tryEnqueuePin(frame, fence, connection)
                else -> relay.tryEnqueuePin(frame, fence, connection)
            }
        }
    }

    /** The backend an outbound frame targets, for the reverse capability guard in [send]; null = not agent-scoped. */
    private fun agentCarried(frame: Frame): AgentKind? = when (frame) {
        is OpenSession -> frame.agent
        is ScheduleCreate -> frame.agent
        is FetchModels -> frame.agent
        is ListSessionFiles -> frame.agent
        is ReadFile -> frame.agent
        is ExportFile -> frame.agent
        is ReadFileDiff -> frame.agent
        is FetchUsage -> frame.agent
        else -> null
    }

    /** What this build declares to the daemon. One definition, because it is sent from two places. */
    private fun clientCaps() =
        ClientCaps(supportsAgents = listOf(AGENT_WIRE_OPENCODE, AGENT_WIRE_KIMI, AGENT_WIRE_ZCODE, AGENT_WIRE_DSH, AGENT_WIRE_ANTIGRAVITY), supportsApprovalV2 = true, supportsDiagnostics = true, supportsProjectPins = true, supportsManagedSessions = true, supportsToolOutcomes = true, maxFrameBytes = dev.ccpocket.app.net.RelayE2EConnection.MAX_FRAME_BYTES, supportsVoiceMemo = true, supportsSessionObservationV1 = true, supportsSessionProgress = true,
            // lean history (SLOW-LINK-RESILIENCE §6): both are promises about what the chat UI does, so they
            // follow the UI that is running — see [leanHistory]
            supportsImagePreviews = leanHistory, supportsShortHistoryWindow = leanHistory,
            // voice input v2: this build decodes pocket/transcript.refined. Declaring it asks for nothing — a refine
            // only runs when this phone sends a TranscriptRefine, which needs the user's SEND setting
            supportsTranscriptRefine = true)

    /**
     * Declare the capabilities again, on the session that just proved itself live.
     *
     * The declaration in [launchTransport] is queued before the new connection exists, and the PREVIOUS
     * connection's writer can still be running at that moment: it takes the frame and writes it under the old
     * session, where a daemon that restarted has nothing to open it with. The new session then starts with a
     * fresh, undeclared holder — and the daemon silently drops every capability-gated frame, which is what
     * left a voice memo "uploading" for ever (2026-09-29). A [DaemonInfo] is the daemon's first frame on a
     * handshaken session, so answering it cannot miss.
     */
    private fun redeclareCaps() {
        if (demoMode.value) return
        scope.launch { send(clientCaps()) }
    }

    /** All outbound frames funnel here; a throw means the link is dead — trigger the reconnect path. */
    private suspend fun send(request: Frame) {
        if (daemonControlsBlocked && !dev.ccpocket.protocol.DaemonUpdateAccess.allowed(request)) {
            val prompt = request as? SendPrompt
            handleDaemonUpdating(prompt?.convoId, prompt?.promptId)
            return
        }
        // Reconnect, SessionGone recovery and split panes also resume through this seam. Restore the
        // session's choice here so none of those OpenSession paths silently falls back to CLI default.
        var frame = if (request is OpenSession && request.thinking == null) {
            request.copy(thinking = thinkingForSession(request.resumeId, request.agent))
        } else request
        // Reverse capability guard (#275/#276): an old daemon coerces the unknown `zcode` enum to the Claude
        // default, so never fire an agent-carrying frame at a daemon that lacks
        // that backend — but ONLY once the daemon has actually told us, THIS connection, what it supports.
        // Pre-DaemonInfo the set is empty for the ordinary reason "not told yet", not "unsupported"; dropping
        // then silently killed ZCode reattach on every reconnect (no SessionLive, no retry). In that window
        // let it through — a genuinely absent backend is refused by the daemon with agent_unavailable, the
        // proper channel. The new-session picker is already gated upstream in openSession(), so this seam
        // backstops every lower-level session, schedule, model, file, handoff, and usage path.
        agentCarried(frame)?.let { if (daemonAgentsKnown && !supportsAgent(it)) return }
        if (frame is SendPrompt) {
            val prompt = frame
            val backend = sidePanes.panes.firstOrNull { it.convoId.value == prompt.convoId }?.agent ?: sessionAgent.value
            frame = promptOutcomes.request(prompt, daemonDiagnostics && paired.value?.role == BindingRole.OWNER && !demoMode.value,
                productDimensions() + mapOf(TelKey.Backend to (backend ?: AgentKind.CLAUDE).name.lowercase()))
        }
        if (frame is PermissionVerdict) frame = approvalOutcomes.request(frame,
            daemonDiagnostics && paired.value?.role == BindingRole.OWNER && !demoMode.value, productDimensions())
        onSendForTest?.invoke(frame)
        if (demoMode.value) { demoRespond(frame); return } // no network: synthesize the daemon's reply locally
        try {
            when {
                // direct leg live (or being dialed) FOR THIS BINDING: queue there — on fallback, drainPending
                // re-routes to the relay. The account guard matters on a machine switch: the old machine's
                // socket dies asynchronously, so `connected` alone can still read true while we're already
                // dialing the new machine — routing there would strand the frame in a dead outbox.
                useRelay && (directAttemptInFlight || (directE2E.connected && directE2E.account == paired.value?.accountId)) ->
                    directE2E.send(frame)
                useRelay -> relay.send(frame)
                // no transport started (demo is answered above, or nothing connected yet): there is no
                // link to queue for, so the frame is dropped
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            if (frame is SendPrompt) promptOutcomes.sendFailed(frame)
            Diagnostics.report(ErrorPath.OUTBOX, DiagnosticStage.WRITE, ErrorCode.SEND_FAILED, t)
            onTransportDown(t)
        }
    }

    // ── demo mode ─────────────────────────────────────────────────────────
    // A no-pairing, no-account, fully on-device walkthrough (App Store review + first-run preview).
    // It reuses the real path: outbound frames are answered by [demoRespond] with sample ToPhone frames
    // fed back through handle(), so the UI state machine behaves exactly as it does over a live link.
    private var demoSeq = 0L
    private var demoAsked = false        // the one-time tool + permission demo has fired this session
    private var demoPendingReply = false // a turn is paused on the demo permission prompt
    private var demoDepth = "none" // none | opened | prompted — reported once by demo_exited
    private var demoNewOpens = 0 // numbers each brand-new demo open's convoId (see OpenSession in demoRespond)

    /** Enter the demo: seed the project list + slash commands, then render like a connected session. */
    fun enterDemo() {
        // Fired on the TRANSITION only: the demo's own routes re-enter it, and a repeat would count one
        // walkthrough as several (issue #342). Everything the demo does afterwards is already split off real
        // activation by [demoTag] — Connected/SessionOpened/PromptSent all run through the shared call sites.
        if (!demoMode.value) { Telemetry.track(TelEvent.DemoEntered); demoDepth = "none" }
        demoMode.value = true
        sessionCache.clear() // the demo serves none (no identity, see historyCacheIdentity) and keeps none from before
        bindProjectPins() // #362: the demo's pins live in memory only
        // Demo has no handshake, so explicitly emulate a current daemon rather than inheriting the
        // disconnected socket's deny-by-default capability state.
        daemonSupportedAgents.value = DAEMON_SUPPORTED_AGENT_WIRES.toSet()
        daemonAgentsKnown = true // #276: demo asserts a current daemon's caps — the guard may act on them
        daemonUsageAgentFilter.value = true // a current daemon honors the usage filter (issue #258)
        daemonOwnsPromptRecovery = true // demo emulates the current daemon's prompt-lifecycle contract
        demoAsked = false
        sessionActive.value = true
        replace(slashCommands, DemoData.commands())
        // preview mode opens with a connecting → encrypted animation; normal demo goes straight to the list
        if (isPreviewMode()) demoConnecting.value = true
        else handle(Directories(DemoData.dirs())) // drives phase -> Ready via the normal handle() path
    }

    /** Preview opener finished — reveal the project list via the normal handle() path. */
    fun finishDemoConnect() {
        demoConnecting.value = false
        handle(Directories(DemoData.dirs()))
    }

    /** Synthesize the daemon's reply to an outbound [frame] from local sample data. */
    private suspend fun demoRespond(frame: Frame) {
        // how far this walkthrough got, for demo_exited (issue #342); it only ever deepens
        if (frame is SendPrompt) demoDepth = "prompted" else if (frame is OpenSession && demoDepth == "none") demoDepth = "opened"
        when (frame) {
            is ListDirectories -> handle(Directories(DemoData.dirs()))
            // @-file completion (issue #75): a small on-device tree so the demo composer's @ menu works
            is ListPathEntries -> handle(
                PathEntries(
                    workdir = frame.workdir,
                    subPath = frame.subPath,
                    entries = when (frame.subPath) {
                        "" -> listOf(PathEntry("src", true), PathEntry("README.md", false), PathEntry("build.gradle.kts", false))
                        "src" -> listOf(PathEntry("main", true), PathEntry("App.kt", false))
                        else -> listOf(PathEntry("Main.kt", false))
                    },
                    // #176: the "~" home-anchor reply reports the machine's fs roots so the demo shows the
                    // root switcher (the real daemon sends the actual roots; here a stand-in filesystem root)
                    roots = if (frame.workdir == BROWSE_HOME) listOf("/") else emptyList(),
                ),
            )
            is ListSessions -> handle(Sessions(frame.workdir, DemoData.sessions(frame.workdir)))
            // #119 groups: demo has no persistence — just re-echo the sample sessions so the UI settles
            is GroupCreate, is GroupRename, is GroupDelete, is GroupAssign -> {
                val wd = (frame as? GroupCreate)?.workdir ?: (frame as? GroupRename)?.workdir
                    ?: (frame as? GroupDelete)?.workdir ?: (frame as GroupAssign).workdir
                handle(Sessions(wd, DemoData.sessions(wd)))
            }
            // #158 rename: same no-persistence re-echo (the demo Sessions omits renameSupported, so the
            // entry stays hidden anyway — this just keeps every sendable frame answered)
            is RenameSession -> handle(Sessions(frame.workdir, DemoData.sessions(frame.workdir)))
            is OpenSession -> {
                // a brand-new open gets a convoId of its own, as the daemon mints one per open: the chat header's "+"
                // starts a new session FROM a new one, and startTaskWithPrompt only sends once the convoId differs
                // from the chat it left — a reused "demo-convo-new" kept that wait open until its 30s timeout
                val cid = "demo-convo-${frame.resumeId ?: "new-${++demoNewOpens}"}"
                handle(
                    SessionLive(
                        cid,
                        frame.workdir,
                        frame.resumeId ?: DemoData.LIVE_SESSION_ID,
                        mode = frame.mode,
                        executing = false,
                        permissionMode = frame.permissionMode,
                        serviceTier = frame.serviceTier,
                    ),
                )
                handle(CommandList(cid, DemoData.commands()))
                if (frame.resumeId != null) handle(ConvoHistory(cid, DemoData.history())) // resumed = preloaded transcript
            }
            is SendPrompt -> demoHandlePrompt(frame.convoId)
            is PermissionVerdict -> if (demoPendingReply) { demoPendingReply = false; demoStream(frame.convoId, DemoData.REPLY_CHUNKS, thinking = false) }
            is RevokeGrant -> frame.requestId?.let {
                handle(ApprovalGrantMutationResult(it, frame.convoId, success = true))
            }
            is ClearAllowRule -> frame.requestId?.let {
                handle(ApprovalGrantMutationResult(it, frame.convoId, success = true))
            }
            is SwitchMode -> handle(
                SessionLive(
                    frame.convoId,
                    workdir.value ?: DemoData.LIVE_DIR,
                    currentSessionId,
                    mode = frame.mode,
                    executing = false,
                    permissionMode = frame.permissionMode,
                    effort = effort.value,
                    serviceTier = serviceTier.value,
                ),
            )
            is SwitchServiceTier -> handle(
                SessionLive(
                    frame.convoId,
                    workdir.value ?: DemoData.LIVE_DIR,
                    currentSessionId,
                    mode = mode.value,
                    executing = false,
                    permissionMode = permissionMode.value,
                    effort = effort.value,
                    serviceTier = frame.serviceTier,
                ),
            )
            is CancelTurn -> handle(TurnDone(frame.convoId))
            is AudioChunk -> if (frame.last) handle(Transcript(frame.convoId, frame.captureId, text = "show me the open files", ok = true))
            // file upload (issue #90): pretend the file landed in the demo workspace's inbox
            is FileChunk -> if (frame.last) {
                handle(FileUploaded(frame.convoId, frame.captureId, path = ".ccpocket/inbox/${frame.captureId}/${frame.name}", name = frame.name, size = frame.totalBytes))
            }
            else -> {} // CloseSession / SwitchDirectory / AudioCancel / FileUploadCancel — nothing to echo
        }
    }

    private suspend fun demoHandlePrompt(convoId: String) {
        if (!demoAsked) {
            // first turn demonstrates a tool call + permission prompt; the verdict resumes the reply
            demoAsked = true
            // preview mode demos a destructive command (danger styling); normal demo shows a benign one
            val preview = isPreviewMode()
            val cmd = if (preview) DemoData.PREVIEW_ASK_PREVIEW else DemoData.ASK_PREVIEW
            val rule = if (preview) DemoData.PREVIEW_ASK_RULE else DemoData.ASK_RULE
            // #251: string lookups degrade to a literal here — a demo/App-Review script must never be
            // the thing that kills the process it is demonstrating.
            val title = if (preview) safeString("Run command") { getString(Res.string.preview_cmd_title) } else DemoData.ASK_TITLE
            val note = if (preview) safeString("delete files") { getString(Res.string.preview_cmd_note) } else null
            delay(500)
            handle(AssistantChunk(convoId, demoSeq++, StreamPiece.Thinking(DemoData.THINKING)))
            delay(700)
            handle(ToolEvent(convoId, demoSeq++, ToolPhase.START, DemoData.ASK_TOOL, cmd))
            delay(300)
            demoPendingReply = true
            handle(PermissionAsk(convoId, "demo-ask-${demoSeq++}", DemoData.ASK_TOOL, cmd, title = title, rule = rule, danger = preview, dangerNote = note))
            scope.launch { // safety: never leave the ■ button stuck if the prompt is ignored/dismissed
                delay(40_000)
                if (demoPendingReply) { demoPendingReply = false; demoStream(convoId, DemoData.REPLY_CHUNKS, thinking = false) }
            }
        } else {
            demoStream(convoId, DemoData.PLAIN_REPLY_CHUNKS, thinking = true)
        }
    }

    private suspend fun demoStream(convoId: String, chunks: List<String>, thinking: Boolean) {
        if (thinking) { delay(400); handle(AssistantChunk(convoId, demoSeq++, StreamPiece.Thinking(DemoData.THINKING))); delay(600) }
        chunks.forEach { part -> handle(AssistantChunk(convoId, demoSeq++, StreamPiece.Text(part))); delay(350) }
        handle(TurnDone(convoId))
    }

    // test seam (issue #104): feed an inbound frame exactly as a transport would, to exercise the
    // delivery→turn watchdog handoff (PromptAck vs. a following turn frame) without a live daemon.
    internal fun receiveForTest(f: Frame) = handle(f)

    /**
     * The persistent collectors over the transports' inbound/control flows. Each frame is applied in
     * isolation: one handler failure (a merge that throws, a UI hook, a frozen-area branch) is reported
     * and the NEXT frame is still applied. Unisolated, the first exception ended the collector while
     * [inboundJob] stayed non-null — launchTransport never rebuilt it, so a link that looked Ready
     * silently ignored every later frame until the user disconnected.
     */
    private suspend fun collectInbound(source: Flow<Frame>, apply: (Frame) -> Unit) {
        source.collect { f ->
            try {
                apply(f)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Diagnostics.report(ErrorPath.PROTOCOL, DiagnosticStage.APPLY, ErrorCode.UNEXPECTED, t)
            }
        }
    }

    // The persistent inbound collector as launchTransport runs it, over a scripted flow.
    internal suspend fun collectInboundForTest(source: Flow<Frame>) = collectInbound(source, ::handle)

    // Test the single outbound capability boundary with arbitrary protocol frames. Keeping this beside
    // receiveForTest makes additions to agentCarried() independently pin-able without UI setup.
    internal suspend fun sendForTest(f: Frame) = send(f)

    /**
     * Session-identity check for an incoming [SessionLive] (issue #219). The daemon deliberately keeps
     * this device attached to every conversation it left running in the background (that fan-out is what
     * feeds the machine-wide approval inbox), so announces from conversations OTHER than the open view
     * arrive here routinely — a background turn starting, a relaunch, a Full-Control expiry. Those must
     * never rebind the single active view. Accepted shapes:
     *  - the open conversation's own re-announce (mode/model/effort switch, relaunch, init backfill);
     *  - the SAME session coming back under a fresh convoId — a reconnect re-open, a SessionGone
     *    recovery, a handoff spectator migration (§3.3), a registry hot→cold rebuild — recognized by
     *    [sessionKey], which every open path pins to the target session before the daemon answers;
     *  - the answer to an in-flight brand-new open (no sessionId exists yet), matched on the workdir
     *    the open targeted ([pendingNewOpenWd]);
     *  - a fully unbound client (no view, no open in flight): nothing to protect, keep today's behavior
     *    (cold-start seams and a background announce while browsing both land here harmlessly).
     */
    private fun acceptsSessionLive(f: SessionLive): Boolean {
        // #311: a split pane's open is answered by the same frame shape. Decided before every rule below,
        // because the last one is a catch-all for "nothing is open here yet" — without this, opening a
        // pane while the main area is empty would land the pane's session in the main area instead.
        if (sidePanes.claimsSessionLive(f)) return false
        // #226: BACK is an authoritative navigation decision. The daemon may already have queued a
        // SessionLive for the chat we just left (turn-state reannounce, close race, reconnect replay).
        // sessionKey still names that chat for draft durability, so reject before consulting identity.
        // An explicit open owns openInFlight and is allowed through; openSession also lowers the fence.
        if (sessionNavigationFenced && openInFlight == null) return false
        // #235: openSession claims this target synchronously, while sessionKey/pendingNewOpenWd are still
        // assigned by the launched worker. During that narrow gap the previous chat can re-announce; the
        // old guard would accept it by convoId, clear the new claim/opening state, and leave the worker's
        // eventual open waiting behind an EmptyChat pane. No SessionLive can answer until THIS generation
        // has actually sent OpenSession; after that, only its target may answer. Resume opens keep #219's
        // session-id authority (the daemon may canonicalize the cwd beyond what the client can prove),
        // while new sessions retain the existing workdir match (demo mode assigns their id immediately).
        openInFlight?.let { target ->
            if (openDispatchedGen != openGen) return false
            return if (target.resumeId != null) {
                f.sessionId == target.resumeId
            } else {
                sameDirPath(f.workdir, target.wd)
            }
        }
        return f.convoId == convoId.value ||
            (f.sessionId != null && f.sessionId == sessionKey.value) ||
            (pendingNewOpenWd != null && f.workdir == pendingNewOpenWd) ||
            (!opening.value && convoId.value == null && sessionKey.value == null)
    }

    /**
     * Issue #349 — may this `Sessions([workdir])` reply WRITE the browse route? The phone's screen is derived
     * state (`sessionsDir != null` ⇒ SessionsScreen), so the handler's unconditional `sessionsDir = f.workdir`
     * made every late reply a navigation event: press BACK and any reply still in flight dragged the user
     * straight back into the list. That is exactly #226's defect class one route up — BACK is an
     * authoritative navigation decision, and what lands after it is background state.
     *
     * Late replies are plentiful and all legitimate: the project row's own fire-and-forget list (a double
     * tap sends two), [backToBrowse]'s re-list, the completion-edge refresh driven by the 12s silent
     * directory poll, [restoreAfterReconnect], pull-to-refresh, and every group/rename/archive mutation —
     * the daemon answers those by re-pushing `Sessions` rather than a dedicated frame. So the rule is not
     * "drop late frames" but "accept only what the user still wants":
     *  - [browseIntentDir] — the latest explicit "enter this project"; the reply it asked for;
     *  - the directory ALREADY on screen — an in-place refresh of the list being looked at, which is what
     *    keeps group ops, archive/rename, pull-to-refresh, the completion edge and reconnect restore working;
     *  - a fully unbound client that has not backed out of anything (no intent, no listed dir, [#226's
     *    fence][sessionNavigationFenced] down) — the cold-start/bootstrap seam, the same catch-all shape
     *    [acceptsSessionLive] keeps for the chat route.
     *
     * Anything else is dropped WHOLE: neither [sessionsDir] nor [sessions] is touched, so a reply for a
     * project the user has left (or never asked about) cannot repoint the route or swap the rows underneath.
     */
    private fun acceptsSessions(workdir: String): Boolean =
        workdir == browseIntentDir ||
            workdir == sessionsDir.value ||
            (!sessionNavigationFenced && browseIntentDir == null && sessionsDir.value == null)

    // control-plane counterpart: Attached/PeerPresence/AuthError flow through handleControl, not handle.
    // Lets a test drive a (re)attach edge without a live transport — e.g. that Attached bumps connGen so
    // the Account pane's fetch re-keys on reconnect.
    internal fun receiveControlForTest(f: Frame) = handleControl(f)

    // #146: drive a deaf-link signal exactly as a transport reader would after N consecutive decrypt
    // failures, to assert it forces a re-handshake (mid-turn self-heal) without a live daemon.
    internal fun receiveDeafForTest() = onDeafLink()

    private fun handle(f: Frame) {
        // A completed turn is the moment the subscription allowance actually moves, so it is one of the
        // quota refresh triggers. Counted HERE rather than inside the `is TurnDone` branch below, because
        // that branch is filtered to the currently-open conversation (chat-state bookkeeping) and would
        // miss a turn finishing in another session/window on the same machine.
        if (f is PromptAck) promptOutcomes.acknowledged(f.convoId, f.promptId)
        // voice memo → tasks: a memo prompt's receipt and a memo job's snapshot are matched by id, never by
        // whichever chat is on screen — tapped here, ahead of the conversation filters below
        if (f is PromptAck) memoHost.onReceipt(f)
        if (f is dev.ccpocket.protocol.VoiceMemoState) memoHost.onRemoteState(f)
        // a session list the memo target picker asked for stays with the picker — unless it is the project the
        // user is looking at, whose page wants the same rows
        if (f is Sessions && memoHost.onSessions(f) && f.workdir != browseIntentDir && f.workdir != sessionsDir.value) return
        if (f is TurnDone) turnCompletions.value++
        // #311: a split pane's conversation is not this repository's conversation, so every branch below
        // filters it out. Mirror it into its pane FIRST, then let the branches run exactly as they always
        // have — including the machine-wide bookkeeping (approvals inbox, quota) that is not per-chat.
        sidePanes.route(f)
        when (f) {
            is HomeHistoryPage -> {
                val history = resultPositions().history
                history.value = history.value?.receive(f)
            }
            is Directories -> {
                val history = resultPositions().history
                history.value = if (f.homeHistoryAvailable) history.value?.copy(awaitingDirectories = false) ?: HomeHistory() else null
                replace(directories, f.entries); refreshing.value = false
                noteWorkingSessions(f.updates) // #165: a session that stopped working while you were elsewhere earns a dot
                if (!demoMode.value) pinLink.onDirectories(f.entries.map { it.path }) // #362: proves legacy fallback paths
                directoriesRev++ // the #145 presence probe checks this to prove the computer answered
                directoriesLoaded.value = true; daemonOffline = false; listWaitJob?.cancel() // a reply proves the computer is online
                if (!useRelay) attachedThisSession = true // direct mode: socket + data == attached
                connected.value = true; relayDeadlinePassed = false
                // #144: deliberately NOT retryAttempts = 0 here — one healthy round-trip is not a stable
                // link, and resetting on it kept a flapping link reconnecting at 1s forever. The ladder
                // resets in armLinkStableReset once the link stays up; dev-direct (no Attached edge)
                // arms it from here.
                if (!useRelay && linkStableJob?.isActive != true) armLinkStableReset()
                if (!hadReadyThisSession) {
                    hadReadyThisSession = true
                    Telemetry.track(TelEvent.Connected, mapOf(TelKey.Transport to transportName()) + productDimensions())
                }
                recomputePhase()
            }
            is Sessions -> {
                if (acceptsSessions(f.workdir)) {
                    // distinctBy: one row per session id NO MATTER what the daemon sent. A codex resume-rollout
                    // (two files, one id) once reached the phone's LazyColumn as two rows with one key — that is
                    // an instant native crash, not a cosmetic glitch. The daemon dedupes too; this edge survives
                    // an older daemon. First occurrence wins = newest (the list arrives sorted by recency).
                    sessionsDir.value = f.workdir; legacySessions = f.items.distinctBy { it.sessionId }
                    // #360: identical to replacing with the daemon rows unless this link negotiated the managed list
                    recomputeManagedSessions()
                    if (managedCapable()) refreshManagedList(f.workdir)
                    replace(sessionGroups, f.groups ?: emptyList()) // #119: null (older daemon) → no groups, flat list
                    groupsSupported.value = f.groups != null // groups=[] (owner, none yet) still enables management
                    renameSupported.value = f.renameSupported // #158: false from an older daemon
                    archiveSupported.value = f.archiveSupported // #202: same contract as renameSupported
                }
                if (f.workdir == sessionsOpening.value?.dir) clearSessionsOpening()
                // Even a DROPPED reply ends the spinner that may have asked for it — a stranded
                // sessionsRefreshing would greet the user with a dead indicator on the next visit.
                sessionsRefreshing.value = false
            }
            is ManagedSessionsState -> onManagedState(f) // #360 stage 2
            is DiscoveredSessions -> onManagedDiscovered(f)
            is ArchivedSessions -> { // #202: the cross-project archive view's rows
                replace(archivedSessions, f.items)
                archivedRefreshing.value = false
            }
            // usageAgent advances WITH the reply, never with the selection (issue #323): the page keeps
            // rendering the previous reply while the next fetch is in flight, so a label read off the
            // chip would name an agent whose numbers are not on screen yet — a mislabeled ratio, which is
            // the exact failure the per-agent label exists to remove.
            is Usage -> { usage.value = f; usageAgent.value = usageRequestedAgent; usageLoading.value = false }
            is dev.ccpocket.protocol.QuotaResetResult -> quotaReset.onResult(f)
            // The Claude subscription allowance behind the CLI's `/usage` panel. Two different kinds of
            // non-OK reply, deliberately handled differently:
            //  · NO_TOKEN is AUTHORITATIVE — the machine signed out, or authenticates with an API key.
            //    There is no allowance any more, so the old snapshot must go; keeping it would leave a
            //    stale bar promising headroom on an account that is no longer in play.
            //  · NETWORK / HTTP are TRANSIENT — we simply failed to ask. Keep the last good snapshot and
            //    its original fetchedAt (which is what ages the "updated N min ago" line honestly) and
            //    wait for the next trigger. Blanking the bar every time a laptop's wifi blips would make
            //    a persistent indicator useless.
            is ClaudeQuota -> {
                // ECHO CHECK (issue #348) before anything else: attribute the reading only to the backend
                // the reply NAMES, and only when we have a request outstanding for it. An older daemon
                // answering a Codex request with `agent=claude` therefore lands in the Claude slot (which
                // is what it actually is) and leaves Codex with no data — the honest render — instead of
                // drawing Claude's percentages under a Codex label.
                val agent = f.agent
                val pending = quotaOutstanding[agent] ?: 0
                if (pending <= 0 || (f.requestId != null && f.requestId != quotaRequestIds[agent])) return
                quotaOutstanding.remove(agent)
                quotaRequestIds.remove(agent)
                val refreshAgain = quotaForceRefreshPending.remove(agent)
                quotaDeadlines.remove(agent)?.cancel()
                quotaStatusByAgent[agent] = f.status
                if (f.status == CLAUDE_QUOTA_OK || f.status == CLAUDE_QUOTA_NO_TOKEN) quotaByAgent[agent] = f
                quotaLoadingByAgent[agent] = false
                if (agent == AgentKind.CODEX && f.status == CLAUDE_QUOTA_OK && !refreshAgain) {
                    quotaReset.onQuotaRefreshed()
                }
                if (refreshAgain) fetchQuota(agent, forceRefresh = true)
                // one policy drives every agent: open its latch only once nothing is still in flight
                if (quotaLoadingByAgent.none { it.value }) onClaudeQuotaReply?.invoke()
            }
            is SkillCatalog -> {
                skillCatalogDeadline?.cancel()
                skillCatalog.value = f; skillCatalogLoading.value = false; skillCatalogUnavailable.value = false
            }
            // headless bridges (issue #91 follow-up) — the owner's control plane replies
            is BridgeListing -> {
                bridgesDeadline?.cancel(); bridgeBusyDeadline?.cancel()
                bridges.clear(); bridges.addAll(f.items)
                bridgesLoaded.value = true; bridgesUnavailable.value = false; bridgeBusy.value = false
            }
            is BridgeCreated -> {
                bridgeBusyDeadline?.cancel()
                bridgeBusy.value = false
                bridgeError.value = f.error
                // only an UNMANAGED mint hands back a ticket; a managed one already gave it to its process
                bridgeCredential.value = f.credential
                if (f.ok) fetchBridges() // the new row (and its runner state) comes from the listing
            }
            is BridgeRevoked -> {
                bridgeBusyDeadline?.cancel()
                bridgeBusy.value = false
                bridgeError.value = f.error
                if (f.ok) fetchBridges()
            }
            is BridgeRunnerStatus -> {
                bridgeBusyDeadline?.cancel()
                bridgeBusy.value = false
                bridgeError.value = f.error
                // merge-loss guard: an OLD daemon ignores mergeEnv and replaces wholesale — keys the edit
                // didn't retype silently die. envKeys in the reply is the proof either way.
                pendingMergeCheck?.let { (n, prior) ->
                    if (f.name == n) {
                        pendingMergeCheck = null
                        val lost = prior - (f.state?.envKeys?.toSet() ?: emptySet())
                        if (lost.isNotEmpty()) bridgeMergeLost.value = lost.sorted()
                    }
                }
                fetchBridges() // start/stop/detach all move the row's state
            }
            is AuthState -> authState.value = f
            // scheduled tasks (issue #137): the single reply to every pocket/schedule.* request
            is ScheduleState -> {
                scheduleDeadline?.cancel()
                replace(schedules, f.items)
                schedulesLoaded.value = true; schedulesUnavailable.value = false
                scheduleError.value = f.error
            }
            // rev bumps on EVERY reply, including one equal to the last (a no-change save): UI effects
            // key on the rev, not the value, so an identical state still settles spinners/pending forms
            is PresetsState -> { presetsState.value = f; presetsStateRev.value++ }
            // Codex catalog cache: its own acceptance path (request correlation, trust by source, preview vs
            // authoritative) — the generic last-good merge below would drop the provenance and carry an old
            // context's capabilities across a workdir or account change.
            is ModelsList -> if (f.agent == AgentKind.CODEX) onCodexModelsList(f) else {
                // keep the LAST-GOOD list under a failed refresh: one `opencode models` timeout must
                // not wipe a working picker back to the empty state — carry the fresh error alongside
                val prev = agentModels[f.agent]
                val merged =
                    if (f.error != null && f.models.isEmpty() && prev != null && prev.models.isNotEmpty()) prev.copy(error = f.error)
                    else f
                // Same rule one level down (#167 ②): the gateway probe fails INDEPENDENTLY of the alias
                // list, so a refresh can carry good `models` and an empty `gatewayModels`. Taking that
                // verbatim would flip the picker from the gateway's real ids back to the seed table
                // mid-session — the model the user was reaching for vanishing under their finger.
                val accepted =
                    if (merged.gatewayModels.isEmpty() && !prev?.gatewayModels.isNullOrEmpty()) {
                        merged.copy(
                            gatewayModels = prev!!.gatewayModels,
                            gatewayModelsSource = prev.gatewayModelsSource,
                        )
                    } else merged
                agentModels[f.agent] = accepted
                reconcileDefaultCapabilities(f.agent)
            }
            // rewind/fork dry run (issue #282): fills the open sheet's numbers, or replaces the sheet
            // with the refusal. Convo-scoped like every other per-conversation frame — a preview for a
            // conversation we have since left must not repaint a sheet the user opened somewhere else.
            is RewindPreview -> if (f.convoId == rewindSheet.value?.target?.convoId) {
                if (!f.ok) {
                    rewindSheet.value = null
                    rewindError.value = f.reason ?: RewindRefusal.LAUNCH_FAILED
                } else {
                    rewindSheet.value = rewindSheet.value?.copy(counts = RewindCounts(f.dropTurns, f.dropToolCalls))
                }
            }
            // rewind/fork executed. On success the daemon has ALREADY opened the branch and announced it
            // (SessionLive with the new convoId, which the #219 identity guard accepts because the branch
            // still resumes this session's id) — so there is nothing to open here, only the two things
            // only this side knows: where the branch came from, and what the person was trying to say.
            // Matched against the conversation the REQUEST named, never against the live one: the daemon
            // opens the branch and announces it (SessionLive, new convoId) before answering, so `convoId`
            // has often already moved on by now — and a success is precisely when it has.
            is RewindDone -> if (f.convoId == rewindAwaiting?.convoId) {
                val target = rewindAwaiting
                rewindAwaiting = null
                rewindSheet.value = null
                val branch = f.newConvoId
                if (!f.ok || branch == null) {
                    rewindError.value = f.reason ?: RewindRefusal.LAUNCH_FAILED
                } else {
                    sessionLineage.value = SessionLineage(
                        convoId = branch,
                        mode = target?.mode ?: RewindMode.REWIND,
                        fromSessionId = sessionKey.value,
                        fromTitle = chatTitle.value.orEmpty(),
                    )
                    // Prefill the anchor's own words for a REWIND ("say it differently"); a FORK explores
                    // from that point instead and starts empty. Routed through the draft + epoch bump
                    // rather than poked into a ComposerState: that is the one write both the mobile and
                    // the desktop composer re-read, and it survives the re-key the branch's first turn
                    // will do (#93/#108 — never touch a live IME field from underneath).
                    if (target != null && target.mode == RewindMode.REWIND) {
                        saveDraft(composerKey(), target.text)
                        composerEpoch.value++
                    }
                }
            }
            is dev.ccpocket.protocol.ProjectPinsState -> pinLink.onState(f) // #362: correlated inside the link
            is PushPrefs -> pushPrefs.value = f.enabled
            is ApprovalPrefs -> {
                approvalPrefs.value = f.noAutoDeny
                approvalFullControlExpiryMs.value = f.fullControlExpiryMs // #220 (0 = never expires)
            }
            // the daemon told us where it lives on the LAN — persist per binding; the next connect (this
            // repo OR a rebuilt fleet satellite reading the same store) dials it before the relay. An
            // address that already answered with the WRONG daemon key stays blacklisted — the daemon
            // re-advertises the same value on every handshake, which must not resurrect a dead probe.
            is dev.ccpocket.protocol.DaemonUpdateStatus -> {
                if (f.requestId != daemonUpdateRequestId) return
                daemonUpdateDeadline?.cancel()
                daemonUpdateRemoteInProgress.value = f.controlsBlocked
                daemonUpdateStatus.value = if (f.state == "idle") f.copy(state = "unknown") else f
                if (!f.controlsBlocked && f.state in setOf("busy", "up_to_date", "failed", "manual", "idle", "unknown")) {
                    daemonUpdateRequestId = null
                    daemonUpdatePoll?.cancel(); daemonUpdatePoll = null
                }
            }
            is DaemonInfo -> {
                redeclareCaps() // before anything below can queue a capability-gated frame
                paired.value?.let { p ->
                    if (p.directUrl != f.lanUrl && (f.lanUrl == null || f.lanUrl != badDirectUrl[p.accountId])) {
                        rememberDirectUrl(p.accountId, f.lanUrl)
                        if (f.lanUrl != null) repath.request(RepathTrigger.DirectUrlChanged) // #404
                    }
                    // adopt the daemon's real computer name as this binding's default display name (issue #62);
                    // a user-set nickname still wins in displayName(). Independent of the directUrl guard above.
                    if (!f.hostname.isNullOrBlank() && f.hostname != p.hostName) rememberHostName(p.accountId, f.hostname)
                }
                // gateway hint (issue #139): unconditional, incl. null — a daemon back on the official
                // endpoint (or an old daemon omitting the field) must clear a previous gateway's value
                gatewayBaseUrl.value = f.gatewayBaseUrl
                bridgeControl.value = f.bridgeControl // capability advertisement (issue #91): false = daemon too old
                daemonSupportedAgents.value = f.supportedAgents.toSet()
                daemonAgentsKnown = true // #276: the daemon has now told us — the guard may deny an unsupported agent
                daemonUsageAgentFilter.value = f.supportsUsageAgentFilter // issue #258: false = daemon ignores the filter
                val previouslyAdvertised = daemonQuotaAgents.value
                daemonQuotaAgents.value = f.quotaAgents // issue #348: empty (older daemon) = Claude only
                // The CONNECTED refresh can fire BEFORE this frame lands (the LAN link is ready as soon as
                // the socket is, DaemonInfo follows), in which case it asked for Claude alone and the next
                // periodic tick is minutes away. A backend this frame newly advertises is fetched right here.
                // Only when a refresh already ran on this link (a Claude reading or request exists) — a
                // frame that precedes the first refresh changes nothing, the refresh itself will fan out.
                val refreshRanAlready = quotaByAgent[AgentKind.CLAUDE] != null || (quotaOutstanding[AgentKind.CLAUDE] ?: 0) > 0
                if (refreshRanAlready) for (a in quotaAgentsToFetch(f.quotaAgents)) {
                    val wire = a.name.lowercase()
                    if (a != AgentKind.CLAUDE && wire !in previouslyAdvertised && quotaByAgent[a] == null && (quotaOutstanding[a] ?: 0) == 0) fetchQuota(a)
                }
                daemonDiagnostics = f.supportsDiagnostics
                daemonOwnsPromptRecovery = f.supportsPromptRecovery
                daemonLeanHistory.value = f.supportsLeanHistory
                // voice input v2: the agents whose transcript refiner this computer can launch. Unconditional, incl.
                // the empty list of an older daemon; a re-announcement of the same list changes nothing, a different
                // one ends a waiting capture's send — its eligibility was decided on the old list
                if (f.transcriptRefineAgents != daemonTranscriptRefineAgentsState.value) {
                    daemonTranscriptRefineAgentsState.value = f.transcriptRefineAgents
                    voiceDowngrade(VoiceDowngrade.EligibilityLost)
                }
                // #360: this link's managed-list capability. Losing it (or its agent set changing) retires every
                // pending managed reply and every accepted list, back to the legacy rows.
                val managedAgentsNow = if (f.supportsManagedSessions) managedAgentsOf(f.managedAgents) else emptySet()
                daemonSessionObservation.value = f.supportsManagedSessions && f.supportsSessionObservationV1
                if (managedAgentsNow != daemonManagedAgents.value || f.supportsManagedSessions != daemonManagedSessions.value) {
                    retireManaged()
                    daemonManagedSessions.value = f.supportsManagedSessions
                    daemonManagedAgents.value = managedAgentsNow
                    recomputeManagedSessions()
                    sessionsDir.value?.let { if (managedCapable()) refreshManagedList(it) }
                }
                // #362: this connection's advertisement is the only thing that starts pin sync with this computer
                pinLink.onDaemonInfo(f.supportsProjectPins, paired.value, pairedTransport = useRelay && !demoMode.value, outbound = capturePinOutbound())
                memoHost.onDaemonInfo(f) // voice memo: this connection's advertisement, and the connection itself
                if (daemonOwnsPromptRecovery && promptRetry?.refusedByUpdate != true) clearTurnWatchdogState()
                // version visibility (issue #200): unconditional, incl. nulls from a daemon that predates
                // the fields — "unknown" must not be shown as the previous machine's numbers
                versionStatus.value = VersionStatus(
                    appVersion = APP_VERSION,
                    daemonVersion = f.daemonVersion,
                    latestVersion = f.latestVersion,
                    updateCommand = f.updateCommand,
                )
                daemonUpdateMode.value = f.daemonUpdateMode
                daemonUpdateRemoteInProgress.value = f.daemonUpdateInProgress
                if (f.daemonUpdateInProgress) ensureDaemonUpdatePolling()
                val previousVersion = daemonUpdateInitialVersion
                val actualVersion = f.daemonVersion
                val targetVersion = daemonUpdateStatus.value?.targetVersion
                if (daemonUpdateRequestId != null && previousVersion != null && actualVersion != null &&
                    dev.ccpocket.protocol.update.ReleaseVersions.isNewer(actualVersion, previousVersion) &&
                    (targetVersion == null || !dev.ccpocket.protocol.update.ReleaseVersions.isNewer(targetVersion, actualVersion))) {
                    daemonUpdateDeadline?.cancel()
                    daemonUpdateStatus.value = daemonUpdateStatus.value?.copy(state = "updated", targetVersion = actualVersion)
                    daemonUpdateRequestId = null
                    daemonUpdateRemoteInProgress.value = false
                    daemonUpdatePoll?.cancel(); daemonUpdatePoll = null
                } else if (daemonUpdateRequestId != null) ensureDaemonUpdatePolling()
                // Codex catalog cache: prefetch once a daemon that ADVERTISES Codex has introduced itself, so the
                // first picker opens on this link's confirmed answer rather than on the restored preview. Only on
                // the advertisement (an older daemon without the list is asked when a surface opens), never for a
                // daemon that lacks the agent, and cheap on the daemon side (its own reuse window answers from memory).
                if ("codex" in f.supportedAgents && supportsAgent(AgentKind.CODEX)) fetchModels(AgentKind.CODEX)
            }
            // #219 identity guard: a SessionLive that fails [acceptsSessionLive] is a BACKGROUND
            // conversation's announce (turn start / relaunch / mode expiry, fanned out because this
            // device stays attached to conversations it left running). Letting it through re-pointed
            // `convoId.value` — the very baseline every stream guard below compares against — so that
            // conversation's AssistantChunk/ToolEvent frames then passed the guards and spliced another
            // session's live turn into the open transcript. Not our view's session → no state touched.
            is SessionLive -> if (acceptsSessionLive(f)) {
                // This is attachment acknowledgement only. Old peers do not send a history-complete
                // marker; never label its later history/render result complete from this acknowledgement.
                openObservation?.let { observation ->
                    if (f.diagnostic?.validated() == null || observation.matches(f.diagnostic)) observation.live(f.convoId, f.diagnostic)
                }
                // Reattach is an authoritative lifecycle snapshot. A local 45s deadline may have fired while
                // the phone was suspended and missed both output + TurnDone; never carry that stale inference
                // over the daemon's fresh executing/idle truth (the screenshot bug).
                if (f.executing != null && promptRetry?.refusedByUpdate != true) clearTurnWatchdogState()
                openJob?.cancel(); openJob = null // the answer owns the view; retire its dormant 8s deadline
                pendingNewOpenWd = null // the in-flight open (if any) is answered by this announce
                openInFlight = null // …and so is its #235 claim — the next click on this row is a real request again
                migrateDraft(f.sessionId) // before re-keying: composerKey() still reads the old chain
                // Audit M7: the same session re-announced under a NEW convoId (daemon restart → cold resume,
                // handoff migration, rewind branch) is a new agent process. The old convo's cards are dead —
                // no AskWithdrawn will ever come for them — and Allow would pair the new convoId with an askId
                // the daemon never issued; its "always allow" rules died with it too. A live ask of the new
                // process re-arrives under the new convoId. Same convoId (plain reattach) keeps everything.
                if (convoId.value != null && convoId.value != f.convoId) {
                    clearAskQueue()
                    allowRules.clear()
                }
                val workdirChanged = workdir.value != f.workdir
                convoId.value = f.convoId; workdir.value = f.workdir; observing.value = f.observing; currentSessionId = f.sessionId
                sessionObservation.value = f.observation?.takeIf { f.observing } // daemon truth; null = plain / older daemon
                // Codex catalog cache: the open session's directory is the catalog's target; a session announced in
                // another directory re-targets it (revoking any request for the previous one)
                if (f.agent == AgentKind.CODEX && (workdirChanged || codexCatalogTarget != f.workdir)) retargetCodexCatalog(f.workdir)
                f.sessionId?.let {
                    sessionKey.value = it
                    // #360: only the answer to a brand-new open is "created here" — resuming an existing session is not
                    if (managedOpeningNew && it != managedPriorSessionId) { managedSeenHere += it; managedOpeningNew = false }
                }
                // The opener's title is only an optimistic seed: push/deep-link routes know no title at
                // all, and a project row can be stale while Codex renames its thread. A new daemon sends
                // transcript/index truth here; null from an older daemon deliberately keeps the seed.
                f.title?.takeIf { it.isNotBlank() }?.let { chatTitle.value = it }
                f.mode?.let { mode.value = it } // daemon is the source of truth — corrects the optimistic badge
                permissionMode.value = f.permissionMode // unconditional: a normal mode clears a prior `auto`
                effort.value = f.effort // unconditional: `/effort default` must clear an optimistic explicit level
                thinking.value = f.thinking // #345: same unconditional reconcile — `/thinking default` clears the optimistic value
                serviceTier.value = f.serviceTier // unconditional: null restores account/default tier
                // #333: unconditional too — this is a read-back of what the backend says the session IS,
                // so a session that has none must clear a value left over from the previous one.
                sessionAgentPreset.value = f.agentPreset
                f.agent?.let {
                    val changed = it != sessionAgent.value
                    sessionAgent.value = it // daemon truth for the backend badge
                    // voice input v2: a waiting capture's refiner was chosen for the agent it started under
                    if (changed) voiceDowngrade(VoiceDowngrade.EligibilityLost)
                }
                val liveAgent = f.agent ?: sessionAgent.value ?: AgentKind.CLAUDE
                // daemon truth verbatim: filtering the REPORTED model through the compat guard nulled
                // legitimate ids (codex "o3", gateway "vendor/model") and wiped the header — the guard
                // is for what we SEND (openSession seeding), never for what the daemon says is running
                f.model?.let { model.value = it }
                // unconditional (not ?.let): switching from a bridge session to a normal one must CLEAR the chip
                sessionOrigin.value = f.origin // "via <bridge>" header chip (issue #91); null = interactive/old daemon
                // window fallback is Claude-only: contextWindowFor knows nothing about gpt-* ids, and a Codex
                // session with no daemon-sent window was rendering a % against a meaningless Claude 200k —
                // null instead, and the UI shows raw tokens without a denominator
                val claudeish = liveAgent == AgentKind.CLAUDE
                // the user's override wins over the daemon's value (for Claude, f.contextWindow is never null and
                // would otherwise pin a custom model at the CLI's 200k fallback — issue #60). Resolved against the
                // model THIS session is running (#169), so switching sessions switches denominators with it.
                contextWindow.value = contextWindowOverrideFor(f.model ?: model.value) ?: f.contextWindow ?: (if (claudeish) contextWindowFor(f.model ?: model.value) else null)
                // New daemons send a current snapshot, including unknown after compact. Older daemons
                // only send a resume seed, which must not overwrite a newer TurnDone.
                f.compactSummary?.let(transcript::appendCompactSummary)
                if (f.contextUsedAuthoritative) contextUsed.value = f.contextUsed
                else if (contextUsed.value == null) f.contextUsed?.let { contextUsed.value = it }
                upgradeWindowIfProven()
                // daemon truth beats the local guess: a turn that ended (or started) while the link was
                // down would otherwise leave the ■/mic button stuck; null = old daemon, keep local state
                f.executing?.let { exec ->
                    if (!exec) finishThinking() // a turn killed mid-thinking has no TurnDone to stamp the block
                    streaming.value = exec
                }
                switching.value = false
                opening.value = false; switchingSession.value = false // the open (or reattach) landed
                openTimedOut.value = false
                // remember this session's launch flags so a close+reopen cycle can restore (and relaunch under) them
                f.sessionId?.let {
                    // remove first: re-putting an existing key keeps its insertion slot, and persistence keeps the
                    // LAST 100 entries — a session used daily but first seen long ago was the first evicted
                    sessionParams.remove(it)
                    sessionParams[it] = SessionParams(
                        mode.value,
                        model.value,
                        effort.value,
                        sessionAgent.value ?: AgentKind.CLAUDE,
                        permissionMode.value,
                        serviceTier.value,
                        thinking.value,
                    )
                }
                persistSessionParams() // survive app restarts too — reopening tomorrow restores mode/effort/agent
                // #165: daemon-authoritative identity for the working set (a fork/lock-heal corrected the id
                // we opened with, so this — not the optimistic resumeId — is what the switcher remembers)
                rememberOpenedSession(f.workdir, f.sessionId, chatTitle.value, sessionAgent.value)
                f.sessionId?.let { sid ->
                    resultPositions().pendingSends.remove(f.convoId)?.let { sent ->
                        resultPositions().track(f.workdir, sessionAgent.value ?: AgentKind.CLAUDE, sid, chatTitle.value, sentAt = sent)
                        saveHome()
                    }
                }
                // Metadata survives replay independently of prompt receipts and model output.
                transcript.setSessionNotice(f.notice)
                // SessionGone recovery: the reopen landed — resend the prompt that hit the dead convo. Single
                // shot: a second SessionGone for the resent prompt takes the honest-error branch, never a loop.
                // Workdir-matched so a user who navigated elsewhere mid-recovery doesn't get it misdelivered.
                // degraded flag (issue #65): daemon truth on every announce; a healthy re-announce
                // (e.g. after /clear) also disarms the send gate
                sessionDegraded.value = f.degraded
                if (!f.degraded) degradedSendArmed = false
                val retry = promptRetry
                if (promptResendArmed && retry != null && !retry.refusedByUpdate && !f.observing && f.workdir == retry.workdir) {
                    promptRetry = null; promptResendArmed = false
                    activePromptId = retry.promptId
                    promptPending = true
                    promptQueued = false // fresh process, no running turn to queue behind — its ack arms the strict deadline
                    streaming.value = true
                    // same promptId as the original: if the first send actually landed, the daemon
                    // dedupes and just re-acks instead of running the turn twice (issue #66)
                    scope.launch { send(SendPrompt(f.convoId, retry.text, retry.images, promptId = retry.promptId)) }
                    armPromptWatchdog() // the resent copy gets its own receipt deadline
                }
            }
            // delivery receipt (issue #66): the daemon handed the turn to the agent — flip the bubble's
            // marker. Also first evidence: the retry copy is obsolete (the prompt cannot be lost anymore).
            is PromptAck -> if (f.convoId == convoId.value) {
                promptDelivered(f.promptId) // delivered ≠ turn started; only the matching active prompt may move the watchdog
                val i = messages.indexOfLast { it is ChatItem.User && it.promptId == f.promptId }
                (messages.getOrNull(i) as? ChatItem.User)?.let { messages[i] = it.copy(pending = false, delivered = true) }
            }
            // Stream/turn frames carry their source convoId; this single-active-view model has one `messages`
            // list, so a frame from a just-left conversation (its tail still in flight when we switched) must
            // be dropped — else it renders into whatever convo is now open. Reopening the source replays its
            // full transcript via ConvoHistory, so nothing is actually lost. (Matches the BackgroundJobs guard.)
            is AssistantChunk -> if (f.convoId == convoId.value) { promptEvidence(); appendChunk(f) }
            // (the thinking block's stamp is [ChatTranscript.onToolEvent]'s own first act now — it was a
            // hand-paired call here and one more in the split panes, i.e. a convention waiting to be forgotten)
            is ToolEvent -> if (f.convoId == convoId.value) { promptEvidence(); onToolEvent(f) }
            is PendingApprovals -> {
                val known = pendingApprovals.keys.toSet()
                pendingApprovals.clear()
                f.items.filterNot { it.ask.isQuestion }.forEach { pendingApprovals[ApprovalKey(it.ask.convoId, it.ask.askId)] = it }
                // audit H1: an ask in a conversation this link isn't attached to reaches us ONLY through this list,
                // so a row we had not seen is an arrival too — one signal per reply, not one banner per row
                pendingApprovals.keys.firstOrNull { it !in known }?.let { onApprovalArrived?.invoke(it) }
            }
            is PermissionAsk -> {
                // Every approval contributes to the machine-wide inbox, even when its conversation is not
                // the screen currently open. AskUserQuestion remains in its conversation-specific answer UI.
                if (!f.isQuestion) {
                    val key = ApprovalKey(f.convoId, f.askId)
                    val fresh = key !in pendingApprovals // a re-emitted frame (reattach resurface) is not a new arrival
                    pendingApprovals[key] = PendingApproval(
                        ask = f,
                        expiresAt = f.timeoutSec?.let { epochMillis() + it * 1000L },
                    )
                    if (fresh) onApprovalArrived?.invoke(key) // P2-4: desktop banner/badge hook (ids only, no content)
                }
                if (f.convoId == convoId.value) {
                    // a card sitting in its terminal timed-out display (issue #100) must not dam the queue:
                    // a NEW live ask retires it (the old single-value model overwrote it here too)
                    if (pendingAsk.value?.let { ApprovalKey(it.convoId, it.askId) } == timedOutAskId.value && pendingAsk.value != null) advanceAsk()
                    val current = pendingAsk.value
                    val queuedAt = askQueue.indexOfFirst { it.askId == f.askId }
                    when {
                        // duplicate frames (resurface on reattach) refresh in place — never double-queue
                        current?.askId == f.askId -> pendingAsk.value = f
                        queuedAt >= 0 -> askQueue[queuedAt] = f
                        current == null -> { // fresh burst — the queue is empty whenever no card is up
                            askBurstTotal = 1; askBurstDone = 0
                            updateAskProgress()
                            pendingAsk.value = f
                            Telemetry.track(TelEvent.ApprovalShown, mapOf(TelKey.Tool to f.tool))
                        }
                        else -> { // a card is already up: queue behind it instead of overwriting (design M1)
                            askQueue.add(f)
                            askBurstTotal++
                            updateAskProgress()
                        }
                    }
                }
            }
            // approval design M2 §9.6: an action auto-ran under a grant — drop the audit chip into the
            // stream. Idempotent by eventId (reminder re-emits / reattach replays must not duplicate).
            is AuthorizedActionRecorded -> if (f.convoId == convoId.value) {
                if (messages.none { it is ChatItem.AutoRun && it.eventId == f.eventId }) {
                    messages.add(ChatItem.AutoRun(f.eventId, f.actionSummary, f.basis, f.tool, f.matchedGrantId, f.decidedAt))
                }
            }
            // M3 advisory risk: update a STILL-PENDING card's badge in place — never reset the daemon
            // deadline, and drop updates for asks already terminal (SMART-APPROVAL §八)
            is PermissionRiskUpdated -> if (f.convoId == convoId.value) {
                if (pendingAsk.value?.askId == f.askId || askQueue.any { it.askId == f.askId }) {
                    askRisk[ApprovalKey(f.convoId, f.askId)] = f
                }
            }
            is ApprovalGrantMutationResult -> {
                val pending = pendingGrantMutations.remove(f.requestId)
                if (pending != null && pending.convoId == f.convoId) {
                    pending.eventId?.let { eventId ->
                        updateAutoRun(eventId) { it.copy(tightening = false, tightened = f.success) }
                    }
                    if (f.success && convoId.value == pending.convoId) {
                        when {
                            pending.clearAll -> allowRules.clear()
                            pending.rule != null -> allowRules.remove(pending.rule)
                        }
                    }
                }
            }
            // claude withdrew the ask (interrupt / moved on) — drop the card; a question card leaves a muted notice
            is AskWithdrawn -> {
                pendingApprovals.remove(ApprovalKey(f.convoId, f.askId))
                if (f.convoId == convoId.value && pendingAsk.value?.askId == f.askId) {
                    val ask = pendingAsk.value
                    if (f.reason == AskWithdrawnReason.TIMED_OUT && ask?.questions == null) {
                        // issue #100: keep the permission card up but flip it to its terminal "timed out" state,
                        // so a returning user sees what happened instead of a card that silently vanished (which
                        // read as success). A tap on it now only dismisses — no more silent no-op.
                        timedOutAskId.value = ApprovalKey(f.convoId, f.askId)
                    } else {
                        // agent moved on / session closed / a question timed out → dismiss (a question leaves a
                        // note) and surface the next queued ask, if any
                        if (ask?.questions != null) messages.add(ChatItem.QuestionsWithdrawn)
                        advanceAsk()
                    }
                } else if (f.convoId == convoId.value) {
                    // a QUEUED card the user never saw was retired (agent cancel / timeout) — drop it silently
                    // and shrink the burst so "n / m" stays honest
                    if (askQueue.removeAll { it.askId == f.askId }) {
                        askBurstTotal--
                        updateAskProgress()
                    }
                }
            }
            is TurnDone -> if (f.convoId == convoId.value) {
                val queuedReceiptStillPending = promptPending && promptQueued
                promptEvidence()
                // This boundary closes the turn that existed before the queued prompt was sent. If its Ack
                // was lost, keep the bubble pending, but the NEXT stream frame can now safely prove that
                // prompt started; it can no longer be mistaken for output from the preceding turn.
                if (queuedReceiptStillPending) promptQueued = false
                // the turn-boundary core (echo disarm → was-it-live → thinking stamp → leave streaming →
                // error row) is [ChatTranscript.endTurn]; a split column runs the very same one. What stays
                // here is what is genuinely the focused conversation's — the limit offer, the notification,
                // the sidebar dot and the usage statusline.
                val turnWasLive = transcript.endTurn(f.error) // gate the marker/notify on a turn we actually watched run
                noteModelUnavailable(sessionAgent.value, f.error) // Codex refused the model → re-check the catalog, keep the error + choice
                // usage-limit hit with a parsed reset moment (issue #137): light the one-tap
                // "auto-continue after reset" banner. Null (ordinary error / old daemon) = no offer.
                if (f.error != null) {
                    f.usageLimitResetAt?.let {
                        limitOffer.value = LimitOffer(f.convoId, sessionKey.value ?: currentSessionId, workdir.value ?: "", it)
                    }
                }
                // Resolve the streamed fallback before appending the boundary. A silent turn
                // must not borrow a previous reply for the home row or completion banner.
                val streamed = if (turnWasLive) (messages.lastOrNull {
                    it is ChatItem.Assistant || it is ChatItem.User || it is ChatItem.TurnEnded
                } as? ChatItem.Assistant)?.text else null
                val reply = f.finalText?.takeIf { it.isNotBlank() } ?: streamed
                if (turnWasLive) {
                    if (f.error == null) messages.add(ChatItem.TurnEnded(turnStartMark?.elapsedNow()?.inWholeSeconds?.toInt()))
                    turnStartMark = null
                    val preview = f.error ?: reply?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()?.take(140)
                    onTurnFinished?.invoke(
                        chatTitle.value ?: workdir.value?.substringAfterLast('/') ?: "Pairlet",
                        preview,
                        sessionKey.value, // click→jump target for the desktop banner (issue #99)
                    )
                }
                // the listed snapshot said `live` at listing time — correct it locally so sidebar/list
                // dots stop pulsing the moment the turn ends instead of waiting for a manual re-list
                sessionKey.value?.let { sid ->
                    val ended = f.endedAt ?: epochMillis().takeIf { turnWasLive }
                    if (ended != null && f.error == null) {
                        val text = reply.orEmpty().trim().take(120).trimEnd { it.isHighSurrogate() }
                        resultPositions().track(workdir.value.orEmpty(), sessionAgent.value ?: AgentKind.CLAUDE,
                            sid, chatTitle.value, SessionProgress(text, ended, completed = true))
                        saveHome()
                    }
                    // #239: this TurnDone was delivered while the session was on screen, so it is already
                    // seen. If the user backs out before the next directory poll, do not reinterpret the
                    // delayed executing→idle snapshot as a result completed while away. Real background
                    // work will re-enter the baseline on that poll and can still finish unseen later.
                    f.endedAt?.let {
                        resultPositions().seen(managedRowKeyOf(sessionAgent.value, sid), it)
                        saveResults()
                    }
                    if (backgroundJobs.none { it.status == JobStatus.RUNNING }) noteCurrentSettledSeen(sid)
                    val i = sessions.indexOfFirst { it.sessionId == sid }
                    if (i >= 0 && sessions[i].live) sessions[i] = sessions[i].copy(live = false)
                }
                // ~context occupancy: the prompt claude just saw + the reply it wrote (null = interrupted/
                // error turn without usage — keep showing the last known value, never snap to 0). A ZERO
                // footprint is equally never a real turn: daemons predating hasUsage send zero-filled
                // placeholders for interrupted turns, which snapped the statusline to 0% (07-04 report).
                f.usage?.takeIf { it.contextTokens > 0 }?.let { contextUsed.value = it.contextTokens }
                upgradeWindowIfProven()
            }
            is BackgroundJobs -> if (f.convoId == convoId.value) {
                f.jobs.forEach { backgroundOutcomes.observe(f.convoId, "agent_job", it.id, it.status.name, productDimensions()) }
                replace(backgroundJobs, f.jobs)
                if (!streaming.value && f.jobs.none { it.status == JobStatus.RUNNING }) {
                    noteCurrentSettledSeen(sessionKey.value ?: currentSessionId)
                }
            }
            // Workflow orchestration (issue #106): whole-run snapshots keyed by runId; a re-push of the
            // same run reconciles in place. finalResult arrives only on the explicit terminal patch —
            // never let a later plain snapshot blank an already-received final return.
            is WorkflowUpdate -> if (f.convoId == convoId.value) {
                backgroundOutcomes.observe(f.convoId, "workflow", f.run.runId, f.run.status.name, productDimensions())
                val prev = workflowRuns[f.run.runId]
                workflowRuns[f.run.runId] = if (f.run.finalResult == null && prev?.finalResult != null) {
                    f.run.copy(finalResult = prev.finalResult)
                } else f.run
            }
            is WorkflowAgentDetail -> if (f.convoId == convoId.value) {
                workflowAgentDetails["${f.runId}#${f.agentIndex}"] = f
            }
            is PocketError -> {
                if (f.code == "daemon_updating") {
                    handleDaemonUpdating(f.convoId, f.promptId)
                    return
                }
                // dsh incomplete-install one-tap repair (rides PocketError.repair): capture the offer for
                // THIS conversation regardless of which error sub-branch renders the text below. The error
                // row still shows; the offer just arms the repair banner (see startAgentRepair).
                f.repair?.let { r ->
                    if (f.convoId == null || f.convoId == convoId.value) {
                        repairOffer.value = RepairOffer(f.convoId ?: convoId.value ?: "", r.agent, r.reason, r.command)
                    }
                }
                if (f.code == "rename_failed") {
                // #158: a rename refusal answers to the SESSIONS surface (the sidebar/list row that
                // asked) — the common case (renaming a terminal-held session) has no chat open, and an
                // open chat is an UNRELATED session whose transcript must not absorb the error line.
                renameError.value = renameTarget?.let { RenameRefusal(it, f.message) }
            } else if (f.convoId == null && f.code in LIST_ACTION_ERROR_CODES) {
                // Same rule as rename_failed: this answers a sidebar/list action, never an OpenSession and
                // never the chat on screen. Splicing it into the transcript put it in an unrelated chat, and
                // falling through to the branch below took it as the refusal of an open in flight.
                // archive_failed answers the last archive/restore: the toast that confirmed it optimistically
                // now states the failure (phone), and the desktop sidebar row reads the same state inline.
                if (f.code == "archive_failed") archiveTarget?.let { archiveToast.value = it.copy(failed = true, at = epochMillis()) }
            } else if (f.convoId == null && answeredNonSessionRequest(f)) {
                // It answered a list / usage / allowance / schedule / panel request (see answeredNonSessionRequest),
                // whose own failure path has run: not the chat on screen's row, not the refusal of an open in flight.
            } else if (f.convoId != null && (openInFlight != null || f.convoId != convoId.value)) {
                // Conversation-scoped errors fan out from background sessions just like SessionLive and
                // stream frames. They must not splice a system row into this transcript or terminate a
                // different in-flight open. OpenSession failures have no conversation yet and therefore
                // arrive with convoId == null; the current view's own errors still pass below.
            } else {
                if (opening.value) {
                    openObservation?.fail(ProductResult.FAILURE, ErrorCode.REJECTED, DiagnosticStage.ATTACH)
                    openDiagnostic?.finish(Outcome.FAILURE, DiagnosticStage.ATTACH, ErrorCode.REJECTED)
                    openDiagnostic = null
                }
                // …and a failed switch must release the router, or the chat would hold an empty screen
                if (opening.value) memoHost.onOpenRefused(f.code) // a memo dispatch waiting on this open hears it now, not at the deadline
                openJob?.cancel(); openJob = null
                opening.value = false; switchingSession.value = false // a failed open re-enables the one-tap entries right away
                pendingNewOpenWd = null // #219: the failed open's marker must not admit a later background announce
                managedOpeningNew = false // #360: a dead open never marks a later announce as "created here"
                openInFlight = null // #235: release the claim on the same edge — a refused open must stay retryable
                messages.add(ChatItem.Sys(f.message)) // UI prepends the localized "error:" prefix
                // a dead claude process never sends TurnDone — clear the streaming state here
                if (f.code == "process_exited" && (f.convoId == null || f.convoId == convoId.value)) {
                    if (promptRetry?.refusedByUpdate != true) promptEvidence(exactPrompt = true)
                    finishThinking(); streaming.value = false
                    noteCurrentSettledSeen(sessionKey.value ?: currentSessionId)
                }
            }
            }
            // dsh one-tap repair progress (see startAgentRepair): npm's live output → a status line; the
            // terminal frame flips ok/error and, on success, re-drives the prompt the crash lost.
            is AgentRepairProgress -> if (f.convoId == null || f.convoId == convoId.value) {
                val cid = f.convoId ?: convoId.value ?: ""
                val cur = repairProgress.value
                if (f.done) {
                    repairProgress.value = (cur ?: RepairProgress(cid, f.agent, running = false))
                        .copy(running = false, done = true, ok = f.ok, error = f.error)
                    if (f.ok) {
                        messages.add(ChatItem.Sys("${f.agent.name.lowercase()} reinstalled — retrying your message…"))
                        resendAfterRepair()
                    } else {
                        messages.add(ChatItem.Sys("couldn't reinstall ${f.agent.name.lowercase()}: ${f.error ?: "unknown error"}. As a fallback, run `npm i -g @deepseek-ai/dsh@latest` in a terminal."))
                    }
                } else {
                    repairProgress.value = (cur ?: RepairProgress(cid, f.agent, running = true))
                        .copy(running = true, lastLine = f.line ?: cur?.lastLine)
                }
            }
            // The daemon no longer holds this conversation (idle-reaped during a link drop / daemon restart).
            // Recover instead of spinning: re-open (resume) the same session, and the SessionLive handler
            // resends the pending prompt exactly once. No session to resume → surface it honestly.
            is SessionGone -> if (f.convoId == convoId.value) {
                if (promptRetry?.refusedByUpdate == true) {
                    // An update refusal requires an explicit retry, including after the old process dies.
                    finishThinking(); streaming.value = false
                } else if (observing.value) {
                    // an observe view can't run turns — a stray send must not leave the caret spinning
                    // forever (the old blanket ignore did exactly that, issue #45 ②)
                    promptEvidence(exactPrompt = true); finishThinking(); streaming.value = false
                } else {
                    val sid = sessionKey.value ?: currentSessionId
                    val wd = workdir.value
                    if (promptRetry != null && !promptResendArmed && sid != null && wd != null) {
                        promptResendArmed = true
                        // lastEventSeq (issue #147): the transcript is still on screen — delta reattach
                        scope.launch { send(resumeOpenSession(wd, sid)) }
                    } else {
                        promptEvidence(exactPrompt = true); promptResendArmed = false
                        finishThinking(); streaming.value = false
                        messages.add(ChatItem.Sys("session expired on the computer — send again to restart it"))
                    }
                }
            }
            // also convo-scoped: a stale ConvoHistory would wipe the active convo and load the wrong transcript.
            // MERGED, not replaced (issue #107): the replay is the backfill channel for output streamed while
            // the link was down, but the app may hold rows the transcript doesn't (pending bubbles, dividers,
            // scrollback past the replay window, a bubble ahead of a lagging disk read) — TranscriptMerge
            // reconciles without flashing, duplicating, or reordering.
            is dev.ccpocket.protocol.ApprovalProgress -> approvalOutcomes.progress(f)
            is dev.ccpocket.protocol.PromptProgress -> promptOutcomes.progress(f)
            is HistoryComplete -> if (f.convoId == convoId.value) {
                val observation = openObservation
                if (observation?.completed(f) == true) {
                    historyLayoutToken.value = observation.context.traceId
                    scope.launch {
                        if (openObservation === observation && convoId.value == f.convoId)
                            send(HistoryApplied(f.convoId, observation.context))
                    }
                }
            }
            is ConvoHistory -> if (f.convoId == convoId.value) {
                // an EMPTY full replay is only ever the daemon's explicit /clear wipe (every other emit
                // site guards isNotEmpty) — the fresh session's window is empty, so the "Context NN%"
                // statusline resets and hides until the first new turn reports usage (issue #149).
                // Without this a composer-typed /clear pinned the badge at the wiped session's % forever:
                // TurnDone deliberately ignores zero-usage frames, and the menu path's optimistic reset
                // (clearConversation) never runs for a typed command.
                if (!f.delta && f.messages.isEmpty()) contextUsed.value = null
                // the merge itself (full or #147 delta) + the #107 echo arming is [ChatTranscript.mergeHistory],
                // shared with the split columns. Only the bookkeeping AROUND it is this conversation's:
                // the receipt reconciliation and the session-keyed cursor / paging anchors.
                var replayRows: List<ChatItem> = emptyList()
                val lastSeq = try { transcript.mergeHistory(f, onReplay = { replayRows = it }, onMerged = ::reconcilePromptReceiptFromHistory) }
                catch (error: Exception) {
                    // mergeHistory already reported the failure. Skip the cursor bookkeeping below so the
                    // next reattach asks again from the last APPLIED seq; rethrowing only took the inbound
                    // collector down with it.
                    openObservation?.takeIf { it.convoId == f.convoId }?.fail(ProductResult.FAILURE, ErrorCode.APPLY_FAILED, DiagnosticStage.APPLY)
                    return
                }
                openObservation?.takeIf { it.convoId == f.convoId }?.historyApplied(f.diagnostic)
                if (f.delta) {
                    lastSeq?.let { historySeq = it; historySeqSession = currentSessionId }
                    // a delta is exactly the rows past the cursor the snapshot ends at: it grows by them
                    historyRows = historyRows?.let { if (replayRows.isEmpty()) it else it + replayRows }
                } else {
                    // reattach cursor + paging anchors (issue #147); null fields = a pre-#147 daemon
                    historySeq = lastSeq
                    historySeqSession = if (lastSeq != null) currentSessionId else null
                    historyRows = replayRows.takeIf { lastSeq != null }
                    historyFirstSeq = f.firstSeq
                    historyHasMore.value = f.hasMore && f.firstSeq != null
                    historyWindowGen.value++
                    // a full replay re-anchors the window; a page still in flight against the OLD anchor
                    // would prepend misaligned rows, so retire that outstanding request.
                    historyPageAnchor = null; historyPageDeadline?.cancel(); historyPageDeadline = null
                    historyPageCooldown?.cancel(); historyPageCooldown = null
                    historyLoadingOlder.value = false
                }
            }
            // one page of OLDER history (issue #147) — prepended above the current window. Gated on an
            // OUTSTANDING request ([historyPageAnchor]), NOT the spinner: a page that lands after the slow-
            // link deadline collapsed the spinner is still a valid reply and must be accepted (the fixed
            // bug). Clearing the anchor here dedupes a duplicate late fan-out; a page for a client that
            // never asked (anchor null) is dropped.
            is ConvoHistoryPage -> if (f.convoId == convoId.value && answersOutstandingPage(f)) {
                historyPageAnchor = null
                historyPageDeadline?.cancel(); historyPageDeadline = null
                historyPageCooldown?.cancel(); historyPageCooldown = null
                historyLoadingOlder.value = false
                val older = f.messages.map(::historyItem)
                if (older.isNotEmpty()) {
                    lastHistoryPrependCount = transcript.prependHistory(older)
                    historyRows = historyRows?.let { older + it } // the snapshot's window widens the same way
                    historyPrependGen.value++
                }
                historyFirstSeq = f.firstSeq ?: historyFirstSeq
                historyHasMore.value = f.hasMore && f.firstSeq != null
            }
            is ImageContent -> if (f.convoId == convoId.value) onImageContent(f)
            is CommandList -> if (f.convoId == convoId.value) replace(slashCommands, f.commands)
            is Transcript -> onTranscript(f)
            // voice input v2 — matched on the capture and the conversation its refine request went to, inside
            is TranscriptRefined -> onTranscriptRefined(f)
            // file upload receipt (issue #90) — matched on captureId inside; convo guard like CommandList
            is FileUploaded -> if (f.convoId == convoId.value) onFileUploaded(f)
            is FileUploadProgress -> if (f.convoId == convoId.value) onFileUploadProgress(f)
            is ShellResult -> if (f.convoId == convoId.value) {
                terminalBusy.value = false
                val i = terminalEntries.indexOfLast { it.result == null } // fill the in-flight command's slot
                if (i >= 0) terminalEntries[i] = terminalEntries[i].copy(result = f)
            }
            // matched on the persistent identity (not convoId): a reply for a session we've left is dropped
            is SessionFiles -> if (f.workdir == workdir.value && f.sessionId == (sessionKey.value ?: currentSessionId)) {
                changedFilesDeadline?.cancel()
                replace(changedFiles, f.files); changedFilesLoading.value = false; changedFilesUnavailable.value = false
            }
            // full-identity match: a late reply for the SAME path from a session we've since left must not land
            // no deadline cancel here: the ONE viewer deadline serves both replies and no-ops per
            // side once its value landed — canceling on the first arrival would strand the other
            is FileContent -> if (f.path == viewedFilePath.value && f.workdir == workdir.value && f.sessionId == (sessionKey.value ?: currentSessionId)) {
                dropChunkStream() // a whole-frame reply (incl. a mid-stream failure) supersedes any partial stream
                viewedFile.value = f
                fileViewObservation?.received(f)
                // an ExportFile reply rides the same channel + identity — settle the waiting state either way
                if (exportWaiting.value) { exportWaiting.value = false; exportDeadline?.cancel() }
            }
            // chunked ReadFile reply (issue #134): same identity match as FileContent; each piece re-arms
            // the viewer deadline (it now bounds the inter-chunk gap), the last one lands the whole file
            is FileContentChunk -> if (f.path == viewedFilePath.value && f.workdir == workdir.value && f.sessionId == (sessionKey.value ?: currentSessionId)) {
                if (viewedFile.value == null) { // stop re-arming once something (even an error) landed
                    // the deadline is NOT cancelled on completion: it still owes the FileDiff side its
                    // honest fallback (same one-deadline-serves-both rule as the FileContent path)
                    armViewedFileDeadline(f.path, f.workdir, f.sessionId, wantDiff = !isImageFile(f.path))
                    fileChunks.add(f)?.let { whole -> viewedFile.value = whole; fileViewObservation?.received(whole) }
                    // one read after add: mid-stream it advances the loading card's determinate bar,
                    // the final piece resets the assembler → null clears the bar with it (0714 A1)
                    viewedFileProgress.value = fileChunks.progress
                }
            }
            is FileDiff -> if (f.path == viewedFilePath.value && f.workdir == workdir.value && f.sessionId == (sessionKey.value ?: currentSessionId)) {
                viewedFileDiff.value = f
            }
            // ── Git panel (#280) / worktrees (#281): identity-matched on (convoId, workdir) before any
            // state moves — a reply for a conversation or repository we've left is dropped, never merged.
            is GitStatus -> if (f.convoId == convoId.value && f.workdir == workdir.value) {
                gitStatusDeadline?.cancel()
                gitStatusLoading.value = false; gitStatusUnavailable.value = false
                gitStatus.value = f
            }
            // [staged] is part of the identity: a late reply for the OTHER side of the Working|Staged
            // control must not overwrite the side currently on screen.
            is GitDiff -> if (f.convoId == convoId.value && f.workdir == workdir.value &&
                f.path == gitDiffPath.value && f.staged == gitDiffStaged.value
            ) {
                gitDiffDeadline?.cancel()
                gitDiff.value = f
            }
            // workdir is a TRAILING optional: an older daemon omits it and we fall back to the convoId
            // match, but when it is present it must agree — a session can switch directory while a
            // preview is in flight, and a stale one would offer to discard files from the old tree.
            is GitActionPreview -> if (f.convoId == convoId.value && (f.workdir == null || f.workdir == workdir.value)) {
                gitActionDeadline?.cancel()
                gitBusyOp.value = null
                gitPendingConfirm.value = f
            }
            is GitActionResult -> if (f.convoId == convoId.value && (f.workdir == null || f.workdir == workdir.value)) {
                gitActionDeadline?.cancel()
                if (gitBusyOp.value == f.op) gitBusyOp.value = null
                gitPendingAction = null; gitPendingRemove = null
                gitError.value = if (f.ok) null else f
                // the receipt a fetch otherwise has no way to give: read off the snapshot it came with,
                // so "远端领先 1，可合并" is the SAME number the header is about to show (真机反馈 1)
                if (f.op == GIT_OP_FETCH) {
                    gitFetchNote.value = if (f.ok) gitFetchReport(f.statusAfter ?: gitStatus.value) else null
                }
                // the daemon hands back a fresh snapshot with a successful mutation — refresh IN PLACE
                // rather than asking again (no second round trip, and no polling anywhere in this surface)
                f.statusAfter?.takeIf { it.workdir == workdir.value }?.let {
                    gitStatus.value = it
                    gitStatusLoading.value = false; gitStatusUnavailable.value = false
                }
                // the worktree verbs change a list the status snapshot doesn't carry
                if (f.ok && (f.op == GIT_OP_WORKTREE_ADD || f.op == GIT_OP_WORKTREE_REMOVE)) fetchWorktrees()
                // the post-create receipt: the daemon names the checkout it just made (an older daemon
                // omits path — the sheet then shows the fact without the open-here verb)
                if (f.op == GIT_OP_WORKTREE_ADD) {
                    if (f.ok) worktreeCreated.value = WorktreeCreated(path = f.path, branch = pendingWorktreeAddBranch)
                    pendingWorktreeAddBranch = null
                }
                // reverting the file on screen makes the open diff a lie — re-read the side we're showing
                if (f.ok && f.op == GIT_OP_REVERT) gitDiffPath.value?.let { openGitDiff(it, gitDiffStaged.value) }
            }
            is WorktreeList -> if (f.convoId == convoId.value && f.workdir == workdir.value) {
                worktreesDeadline?.cancel()
                worktreesLoading.value = false; worktreesUnavailable.value = false
                worktrees.value = f
            }
            // @-file completion (issue #75): keyed on workdir, not a session id — it browses the cwd, not a
            // session's changed set. A reply for a workdir we've since left is dropped (the completer keys
            // the visible listing on its own requested subPath anyway).
            // The folder browser (issue #152) rides the same frame anchored at the literal "~" — a session's
            // workdir is always a real absolute path, so the two listings can't collide on the key. Browser
            // replies additionally pass the latest-request gate: replies can arrive out of order, and a
            // drilled-past level's late reply must not clobber the fresh one (#152 复核, [foldBrowseReply]).
            // #176: the browser can also anchor at a filesystem root ("/", "C:\") once the switcher picks
            // one — those replies route by matching [lastBrowseAnchor]. @-completion (workdir.value) is
            // checked FIRST so a real session's listing is never mistaken for a root browse. The "~" reply
            // uniquely carries the machine's fs roots (owner-only) — latch them so the switcher survives
            // switching away from home.
            is PathEntries -> when {
                f.workdir == BROWSE_HOME -> {
                    browseListing.value = foldBrowseReply(browseListing.value, f, lastBrowseSub)
                    if (f.roots.isNotEmpty()) browseRoots.value = f.roots
                }
                // 文件浏览「全部」视角与 @ 补全共用同一个 workdir，帧上分不开，所以两边都收下：
                // [pathListing] 保持原样（单槽、最新回复），树额外把自己请求过的那层折进 [fileTree]。
                // 树只读自己的缓存、永不读 pathListing，所以互不干扰；反向的干扰窗口只有「面开着时
                // 补全弹层也活着」这一种，而两端的文件面都是盖在输入框之上的模态，实际不会同时活跃。
                f.workdir == workdir.value -> {
                    pathListing.value = f
                    if (fileTreePending.remove(f.subPath)) fileTree[f.subPath] = f
                }
                f.workdir == lastBrowseAnchor -> browseListing.value = foldBrowseReply(browseListing.value, f, lastBrowseSub)
            }
            // everything else is dropped silently — including the frames of features this build retired
            // (ReviewRequest: ReviewListing, ReviewUpdated, …; Session Handoff: HandoffListing, HandoffUpdated,
            // …; Collaborator Links: CollaboratorListing, CollaboratorUpdated, …; Folder Share: ShareListing,
            // ShareEnded, …), which an older daemon may still push
            else -> {}
        }
    }

    /**
     * Fold a live tool event into the transcript (issue #77). Plain tools append a card, exactly as
     * before. Sub-agent extras — all keyed on the optional ids an old daemon never sends:
     *  - RESULT patches the matching Task/Agent card in place with the outcome + expandable report;
     *  - an event tagged with a parent folds into that parent's card as "N tool uses · latest" progress
     *    (falling back to today's inline card when the parent isn't on screen, e.g. attached mid-run).
     */
    private fun onToolEvent(f: ToolEvent) = transcript.onToolEvent(f)

    private fun <T> replace(list: MutableList<T>, items: List<T>) {
        list.clear(); list.addAll(items)
    }

    private fun clearBackgroundJobs() {
        backgroundOutcomes.reset()
        replace(backgroundJobs, emptyList())
        // workflow state is per-conversation, cleared at the same session boundaries (#106)
        workflowRuns.clear()
        workflowAgentDetails.clear()
        viewedWorkflowRunId.value = null
    }

    private fun appendChunk(c: AssistantChunk) = transcript.appendChunk(c)

    /** Stamp the duration onto a still-open Thinking block (design: "Thought for 5s"). */
    private fun finishThinking() = transcript.finishThinking()

    /** Pull-to-refresh the project list (re-scans the daemon's directories + live state). */
    fun refreshDirectories() {
        resetHomeHistory(waitForDirectories = true)
        refreshWithSpinner(refreshing, directoryRequest())
    }

    /** One-shot list refresh behind a pull-to-refresh spinner: the frame handler clears [flag] when the
     *  reply lands; a safety window clears it even if no reply ever does (send() swallows transport
     *  errors itself). One copy of that knowledge for both the project and session lists. */
    private fun refreshWithSpinner(flag: MutableState<Boolean>, frame: Frame) {
        flag.value = true
        scope.launch { send(frame); delay(REFRESH_SPINNER_SAFETY_MS); flag.value = false }
    }

    /** Keep the open-project list fresh without the pull-to-refresh spinner (the daemon list is pull-only). */
    fun refreshDirectoriesSilently() = scope.launch { runCatching { send(directoryRequest()) } }

    /** The daemon host's Claude CLI login (Settings ▸ Account) — the latest [AuthState] push wins;
     *  the client never builds its own login state machine. Null until first fetched (or the daemon
     *  predates pocket/auth.* and silently drops the request). */
    val authState = mutableStateOf<AuthState?>(null)

    fun fetchAuthStatus() = scope.launch { runCatching { send(FetchAuthStatus) } }

    /** Whether the daemon pushes "turn complete" alerts to phones — daemon truth via [PushPrefs].
     *  Null until first fetched (or the daemon predates pocket/push.prefs.* — hide the toggle then). */
    val pushPrefs = mutableStateOf<Boolean?>(null)

    fun fetchPushPrefs() = scope.launch { runCatching { send(SetPushPrefs()) } }

    fun setPushEnabled(enabled: Boolean) = scope.launch { runCatching { send(SetPushPrefs(enabled)) } }

    /** Issue #201: whether the owner's own approval asks wait for a manual decision instead of auto-denying.
     *  Daemon truth via [ApprovalPrefs] — null until first fetched, and PERMANENTLY null against a daemon that
     *  predates #201 (it drops the request), which is exactly the signal to hide the setting rather than offer
     *  a switch that would silently do nothing. */
    val approvalPrefs = mutableStateOf<Boolean?>(null)

    /** Issue #220: the owner's Full Control expiry duration in ms; 0 = never expires (the default). Daemon
     *  truth via [ApprovalPrefs] — null until first fetched, and PERMANENTLY null against a pre-#220 daemon
     *  (which decodes the frame but the field simply defaults 0 there); the UI reads [approvalPrefs] for its
     *  capability gate, so this rides alongside it. */
    val approvalFullControlExpiryMs = mutableStateOf<Long?>(null)

    fun fetchApprovalPrefs() = scope.launch { runCatching { send(SetApprovalPrefs()) } }

    fun setAskNoAutoDeny(enabled: Boolean) = scope.launch { runCatching { send(SetApprovalPrefs(noAutoDeny = enabled)) } }

    /** Issue #220: set how long a manually-entered Full Control lasts (ms; 0 = never expires). */
    fun setFullControlExpiryMs(ms: Long) = scope.launch { runCatching { send(SetApprovalPrefs(fullControlExpiryMs = ms.coerceAtLeast(0L))) } }

    /** Switch account: the daemon logs the CLI out (when needed) and starts `claude auth login` —
     *  the browser opens on the daemon host; [authState] turns loginPending with the OAuth URL.
     *  [force] = the user saw [AuthState.blockers] and chose "stop them & switch": the daemon closes
     *  mid-task sessions too (resumable from disk) instead of refusing again. */
    fun authLogin(force: Boolean = false) = scope.launch { runCatching { send(AuthLogin(force = force)) } }

    /** Stop ONE blocker session (hard close, busy or not), then re-attempt the switch — the daemon
     *  either proceeds (that was the last blocker) or replies with the remaining list. */
    fun authStopBlocker(convoId: String) = scope.launch {
        runCatching {
            send(CloseSession(convoId, force = true))
            send(AuthLogin())
        }
    }

    /** The authorization code the user copied from the browser — completion arrives as a fresh [AuthState]. */
    fun authSubmitCode(code: String) = scope.launch { runCatching { send(AuthLoginCode(code)) } }

    fun authCancelLogin() = scope.launch { runCatching { send(AuthLoginCancel) } }

    fun authLogout() = scope.launch { runCatching { send(AuthLogout) } }

    /** API presets (issue #113): the daemon's presets truth — the latest [PresetsState] reply wins.
     *  Null until first fetched (or the daemon predates pocket/presets.* and silently drops the
     *  request — the client then shows an "update the daemon" line and NEVER offers the token form,
     *  so a plaintext token can't be fired at a peer that won't store it). */
    val presetsState = mutableStateOf<PresetsState?>(null)

    /** Monotonic count of [PresetsState] replies — the settle signal for spinners/forms (see handle). */
    val presetsStateRev = mutableStateOf(0)

    /** The daemon's third-party `ANTHROPIC_BASE_URL` (issue #139), learned from [DaemonInfo] after each
     *  handshake — non-null means claude launches route through a gateway, so the model picker leads
     *  with the gateway model presets. Null on the official endpoint or from a daemon that predates it. */
    val gatewayBaseUrl = mutableStateOf<String?>(null)

    /** Whether the connected daemon understands the bridge control plane (issue #91), from [DaemonInfo]:
     *  null until the first one lands, false from a daemon too old to carry the field. The Bridges screen
     *  shows "update the daemon" up front on false, instead of waiting for a bridge fetch to time out. */
    val bridgeControl = mutableStateOf<Boolean?>(null)

    /** Agent wire names accepted by the connected daemon, learned from [DaemonInfo]. Empty is both the
     * safe pre-handshake state and the decoded value from an older daemon. Only post-advertisement agents
     * use it as a hard gate; see [agentAvailableFromDaemon]. */
    val daemonSupportedAgents = mutableStateOf<Set<String>>(emptySet())

    /** #276: has THIS connection's DaemonInfo (or the demo/current-daemon assertion) actually landed yet?
     *  [daemonSupportedAgents] being empty conflates "not told yet" (reconnect window) with "told, lacks the
     *  backend" (old daemon). The egress guard must only deny on the latter, or it drops legitimate reattach
     *  frames during every reconnect. False until a handshake sets the capability set. */
    private var daemonAgentsKnown = false

    /** Whether the connected daemon honors [FetchUsage.agent] (issue #258). Deliberately NOT inferred from
     * [daemonSupportedAgents]: that advertisement shipped a release EARLIER, so a v1.7.7 daemon advertises
     * every agent while silently ignoring the filter — the usage page would then label a full-machine total
     * as one agent's. False (the pre-handshake and old-daemon value) hides the filter row entirely. */
    val daemonUsageAgentFilter = mutableStateOf(false)

    /** DaemonInfo capability: this daemon keeps every acked prompt in its unconsumed ledger and owns
     * redelivery after process replacement (#122). Silence is not a safe client-side resend signal then.
     * Plain Boolean because it only selects repository mechanics; no UI observes it directly. */
    private var daemonOwnsPromptRecovery = false

    fun supportsAgent(agent: AgentKind): Boolean = agentAvailableFromDaemon(agent, daemonSupportedAgents.value)

    /** Persisted ZCode remains the user's preference across machine switches, but an older daemon gets a
     * temporary Claude fallback so its UI never displays or launches an agent it did not advertise. */
    val sessionDefaultAgent: AgentKind
        get() = defaultAgent.value.takeIf(::supportsAgent) ?: AgentKind.CLAUDE

    val availableAgents: List<AgentKind>
        get() = availableAgentsFromDaemon(daemonSupportedAgents.value)

    // ── "open a session carrying a first prompt" (issues #256 / #260) ────────────────────────────────
    // There is no protocol frame for it and this deliberately doesn't invent one: the queue is a wait for
    // the SAME convoId the chat surfaces wait for, followed by the ordinary [sendPrompt] path — so the
    // prompt passes every gate a typed prompt passes and a daemon of any vintage works unchanged.
    //
    // The WAIT lives here, in commonMain, because both shells need exactly it: the desktop empty pane
    // (#256) and the phone's new-task sheet (#260). Only the wait is shared — each shell keeps its own
    // orchestration, because "where does the text go when it fails" is a different answer per surface
    // (the desktop pane re-renders with it; the phone re-opens its sheet with it).

    /** How long a queued first prompt waits for its session to go live. Generous on purpose — a cold agent
     *  start on a big repo is seconds, and the alternative to waiting is throwing the prompt back at a user
     *  whose session is about to open anyway. Tests shrink it. */
    internal var firstPromptTimeoutMs: Long = 30_000L

    /**
     * Suspend until the session opened after [previousConvo] is live enough to take a prompt.
     *
     * @return true = a NEW convoId landed (SessionLive), false = the repo's own open watchdog gave up,
     *   null = [timeoutMs] elapsed with neither. Callers must treat all three as distinct: only `true`
     *   may send, and the two failures owe the user their text back.
     *
     * [previousConvo] must be captured BEFORE the open: [openSession] nulls convoId from a coroutine that
     * can suspend on the outgoing CloseSession first, so "convoId is non-null" alone could still be the
     * PREVIOUS session — and would send this prompt into it.
     */
    internal suspend fun awaitOpenedConvo(previousConvo: String?, timeoutMs: Long = firstPromptTimeoutMs): Boolean? =
        withTimeoutOrNull(timeoutMs) {
            snapshotFlow {
                val id = convoId.value
                when {
                    id != null && id != previousConvo -> true
                    openTimedOut.value -> false
                    else -> null
                }
            }.filterNotNull().first()
        }

    /** Why a queued first prompt didn't become a turn; the text is always still held by the caller. */
    enum class NewTaskError { OPEN_REFUSED, TIMEOUT, SEND_REFUSED }

    // The phone's new-task sheet state (#260). REPOSITORY-owned, not `remember`ed in the sheet, for two
    // reasons: a dismissed-and-reopened sheet must show the same draft and the same two chips, and a queue
    // that fails has to hand the text back to a sheet that no longer exists at the moment it fails. (This
    // deliberately stays OUT of the composer draft collector — see the #256 note on startSessionWithPrompt:
    // a queued prompt landing in a live composer races the target session's own draft restore.)
    val newTaskDraft = mutableStateOf("")
    // Fast Start has no destination until SessionLive. Never stage its picks in the chat underneath it.
    val newTaskImages = mutableStateListOf<PendingImage>()
    val newTaskFiles = mutableStateListOf<PendingFile>()

    fun attachNewTaskImages(raw: List<ByteArray>) {
        if (!newTaskStarting.value) stageImages(raw, newTaskImages)
    }

    fun removeNewTaskImage(id: Long) {
        if (newTaskStarting.value) return
        newTaskImages.removeAll { it.id == id }
        revalidatePending(newTaskImages)
    }

    fun attachNewTaskFiles(picked: List<PickedFile>) {
        if (!newTaskStarting.value) stageFiles(picked, newTaskFiles)
    }

    fun removeNewTaskFile(id: Long) {
        if (!newTaskStarting.value) newTaskFiles.removeAll { it.id == id }
    }

    fun canStartTask(prompt: String): Boolean =
        !newTaskStarting.value && (prompt.isNotBlank() || newTaskImages.isNotEmpty() || newTaskFiles.isNotEmpty()) &&
            newTaskImages.all { it.state == ImgState.Ready } && newTaskFiles.all { it.state == FileUpState.Queued }

    /** Chip pick: the project to start in. Null = "not chosen yet", so the sheet prefills from recents. */
    val newTaskDir = mutableStateOf<String?>(null)
    /** Chip pick: the backend. Null = "not chosen yet", so the sheet prefills from [sessionDefaultAgent]. */
    val newTaskAgent = mutableStateOf<AgentKind?>(null)
    val newTaskError = mutableStateOf<NewTaskError?>(null)
    /** A first turn is waiting for SessionLive or for the computer to acknowledge its files. */
    val newTaskStarting = mutableStateOf(false)

    /**
     * Open a session at [wd] on [agent] and send [prompt] as its first turn (issue #260).
     *
     * [onDelivered] runs only when the prompt actually became a turn — that is the phone's cue to route
     * into the chat. Every failure path instead leaves [newTaskDraft] / the two chip picks exactly as the
     * user left them and sets [newTaskError], so re-opening the sheet shows the draft and one inline line.
     *
     * @return false when the draft is empty, not ready, or a task is already starting.
     */
    fun startTaskWithPrompt(wd: String, prompt: String, agent: AgentKind, onDelivered: () -> Unit = {}): Boolean {
        if (!canStartTask(prompt)) return false
        newTaskError.value = null
        newTaskDraft.value = prompt // held until a send actually succeeds; only then is it cleared
        // A local command consumes no attachments. Keep the draft in the sheet and never upload its files.
        if ((newTaskImages.isNotEmpty() || newTaskFiles.isNotEmpty()) && handleLocalSystemCommand(agent, prompt)) return false
        val previousConvo = convoId.value
        // A backend this daemon never advertised must be refused BEFORE the sheet closes — openSession
        // would return false anyway, but saying so while the picks are still on screen is the honest order.
        if (!supportsAgent(agent) || !openSession(wd, agent = agent)) {
            newTaskError.value = NewTaskError.OPEN_REFUSED
            return false
        }
        val generation = openGen
        newTaskStarting.value = true
        scope.launch {
            val live = awaitOpenedConvo(previousConvo)
            when {
                live == null -> newTaskError.value = NewTaskError.TIMEOUT
                !live || generation != openGen -> newTaskError.value = NewTaskError.OPEN_REFUSED
                deliverNewTask(prompt, generation) -> {
                    newTaskImages.clear()
                    newTaskFiles.clear()
                    newTaskDraft.value = ""
                    newTaskError.value = null
                    onDelivered()
                }
                generation != openGen || convoId.value == null -> newTaskError.value = NewTaskError.OPEN_REFUSED
                // gated (degraded session / uploads in flight): the session IS open, but the text is still
                // held here rather than silently dropped into a turn that never happened
                else -> newTaskError.value = NewTaskError.SEND_REFUSED
            }
            // Published LAST: "starting is over" is the signal observers key on, so the outcome above must
            // already be readable when it flips — clearing it first opened a window where the sheet (and the
            // test) saw "finished, no error" for a queued prompt that actually failed (same lesson as #245:
            // the transient flag must not be the last word).
            newTaskStarting.value = false
        }
        return true
    }

    /** Borrow the live upload queue only after the chosen session opens. The sheet keeps the original
     *  bytes until the entire first turn succeeds, so a failed receipt never sends a partial prompt. */
    private suspend fun deliverNewTask(prompt: String, generation: Int): Boolean {
        val target = convoId.value ?: return false
        if (pendingImages.isNotEmpty() || pendingFiles.isNotEmpty()) return false
        val files = newTaskFiles.toList()
        if (files.isNotEmpty()) {
            pendingFiles.addAll(files)
            pumpFileUploads()
            snapshotFlow {
                convoId.value != target || pendingFiles.size != files.size ||
                    pendingFiles.any { it.state == FileUpState.Failed } || !uploadsBusy()
            }.first { it }
        }
        val complete = generation == openGen && convoId.value == target && pendingImages.isEmpty() &&
            pendingFiles.size == files.size && pendingFiles.withIndex().all { (i, file) ->
                file.id == files[i].id && file.state == FileUpState.Landed && file.path != null
            }
        if (complete && sendPrompt(prompt, includeAttachments = true, firstTurn = true)) {
            voiceComposerReasonState.value = null
            return true
        }
        // Remove queued siblings before cancelling the active transfer (removePendingFile pumps the queue).
        files.asReversed().forEach { removePendingFile(it.id) }
        return false
    }

    /** Stop the automatic send before removing the chosen file. Keep the other picks for editing. */
    fun cancelNewTaskFile(id: Long) {
        if (!newTaskStarting.value || newTaskFiles.none { it.id == id }) return
        newTaskFiles.asReversed().forEach { removePendingFile(it.id) }
        newTaskFiles.removeAll { it.id == id }
    }

    /** new_session_entry: the chat header's "+" opened the Fast Start sheet — the tap that could start one. Kept
     *  beside [followNewTaskFromChat] so the entry and its result share one vocabulary ([NEW_SESSION_FROM_HEADER]). */
    fun noteNewSessionEntry() =
        useFeature(ProductFeature.NEW_SESSION_ENTRY, mapOf(TelKey.Target to NEW_SESSION_FROM_HEADER))

    /**
     * A Fast Start sent from INSIDE a chat — the chat header's "+": [startTaskWithPrompt] accepted it and the sheet
     * is closing. Three things the Projects FAB never needed, because it is not a chat:
     *
     *  - Hold the chat on screen across the open, as [switchToSession] does (#165). The open nulls convoId while
     *    it waits and the router drops a chat with no conversation, so without the hold the user bounced onto a
     *    list for the length of the open — and a refused send after landing found no chat left to hand the draft
     *    back on. Only while the open is really in flight: every path that ends one ([opening]) releases it.
     *  - Once the new session has LANDED — delivered, or open with its prompt refused — point BACK at its project
     *    ([pointBackAtSessions]), so backing out of the new chat lands where it lives rather than in the project it
     *    was started from. Not before: a failed OPEN leaves the back stack exactly as it was, not on a list the user
     *    never visited.
     *  - Report new_session_result — `delivered`, or the [NewTaskError] that ended it.
     *
     * Settled on this repository's scope, not the caller's: the chat that sent the task may be gone by then (a
     * failed open releases the hold and the router removes it). [onDelivered] runs only for a delivered prompt.
     */
    fun followNewTaskFromChat(onDelivered: () -> Unit = {}) {
        if (opening.value) switchingSession.value = true
        scope.launch {
            // the flag startTaskWithPrompt publishes LAST, so the outcome is already readable when it drops
            snapshotFlow { newTaskStarting.value }.first { !it }
            val failure = newTaskError.value
            if (failure == null || failure == NewTaskError.SEND_REFUSED) workdir.value?.let(::pointBackAtSessions)
            useFeature(
                ProductFeature.NEW_SESSION_RESULT,
                mapOf(TelKey.Target to NEW_SESSION_FROM_HEADER, TelKey.Result to (failure?.name?.lowercase() ?: "delivered")),
            )
            if (failure == null) onDelivered()
        }
    }

    /** App / daemon / newest-release versions (issue #200), refreshed from every [DaemonInfo]. Starts as
     *  "only our own version known"; a daemon too old to report leaves the other fields null, which reads
     *  as "unknown" everywhere rather than as "up to date". */
    val versionStatus = mutableStateOf(VersionStatus(APP_VERSION))

    val daemonUpdateMode = mutableStateOf<String?>(null)
    val daemonUpdateStatus = mutableStateOf<dev.ccpocket.protocol.DaemonUpdateStatus?>(null)
    private var daemonUpdateRequestId: String? = null
    private var daemonUpdateInitialVersion: String? = null
    private var daemonUpdateStartJob: Job? = null
    private var daemonUpdateDeadline: Job? = null
    private var daemonUpdatePoll: Job? = null
    private val daemonUpdateRemoteInProgress = mutableStateOf(false)
    val daemonControlsBlocked: Boolean get() = daemonUpdateRemoteInProgress.value || daemonUpdateBusy
    val daemonUpdateBusy: Boolean get() = daemonUpdateStatus.value?.state in
        setOf("checking", "downloading", "waiting", "restarting")

    fun canUpdateDaemon(): Boolean = connected.value && !demoMode.value &&
        paired.value?.role == BindingRole.OWNER && daemonUpdateMode.value == "remote"

    fun startDaemonUpdate(): Boolean {
        if (!canUpdateDaemon() || daemonControlsBlocked) return false
        val targetIdentity = historyCacheIdentity() ?: return false
        val requestId = newPromptId()
        daemonUpdateRequestId = requestId
        daemonUpdateInitialVersion = versionStatus.value.daemonVersion
        daemonUpdateRemoteInProgress.value = true
        daemonUpdateStatus.value = dev.ccpocket.protocol.DaemonUpdateStatus(requestId, "checking", controlsBlocked = true)
        daemonUpdateDeadline?.cancel()
        daemonUpdateDeadline = scope.launch {
            delay(12_000)
            if (daemonUpdateRequestId == requestId) daemonUpdateStatus.value = daemonUpdateStatus.value?.copy(state = "unknown")
        }
        daemonUpdateStartJob = scope.launch {
            // The repository scope survives a machine switch. Never let a deferred owner action
            // cross onto another binding, even if the caller replaced it without disconnecting.
            if (canUpdateDaemon() && historyCacheIdentity() == targetIdentity && daemonUpdateRequestId == requestId) {
                send(dev.ccpocket.protocol.DaemonUpdateStart(requestId))
            }
        }
        ensureDaemonUpdatePolling()
        return true
    }

    private fun ensureDaemonUpdatePolling() {
        if (daemonUpdateRequestId == null) {
            daemonUpdateRequestId = newPromptId()
            daemonUpdateInitialVersion = versionStatus.value.daemonVersion
        }
        if (daemonUpdatePoll?.isActive == true) return
        daemonUpdatePoll = scope.launch {
            while (daemonUpdateRequestId != null) {
                delay(3_000)
                val id = daemonUpdateRequestId ?: break
                if (connected.value && daemonUpdateMode.value != null) send(dev.ccpocket.protocol.DaemonUpdateGet(id))
            }
        }
    }

    private fun handleDaemonUpdating(conversation: String?, promptId: String?) {
        daemonUpdateRemoteInProgress.value = true
        ensureDaemonUpdatePolling()
        if (conversation != null && promptId != null) sidePanes.promptRefused(conversation, promptId)
        if (promptId != null && promptId == activePromptId && conversation == convoId.value) {
            val olderTurnRunning = promptQueued
            promptWatchdog?.cancel(); promptWatchdog = null
            promptPending = false
            promptRetry = promptRetry?.let { PromptRetry(it.text, it.images, it.workdir, it.promptId, refusedByUpdate = true) }
            promptResendArmed = false
            sendStalled.value = true
            streaming.value = olderTurnRunning
            clearTurnWatchdogState()
            turnStalled.value = true // show the existing explicit resend affordance; never auto-replay
        }
        if (conversation == null && opening.value) {
            memoHost.onOpenRefused("daemon_updating")
            openJob?.cancel(); openJob = null
            opening.value = false; switchingSession.value = false
            pendingNewOpenWd = null; managedOpeningNew = false; openInFlight = null
        }
    }

    fun fetchPresets() = scope.launch { runCatching { send(FetchPresets) } }

    /** Per-agent model lists from the daemon ([FetchModels] → [ModelsList]) — what the picker offers
     *  beyond the static presets. Keyed by agent so a late reply can't cross-pollute another backend.
     *  This is the AUTHORITATIVE catalog: the one the connected daemon sent on THIS link. Capabilities,
     *  default-setting reconciliation and launch clamps read only this map, never [agentModelPreview]. */
    val agentModels = mutableStateMapOf<AgentKind, ModelsList>()

    /**
     * The on-device copy of the bound computer's catalog, restored by [fetchModels] before the daemon has
     * answered (Codex catalog cache). ROWS TO LOOK AT ONLY: it never feeds [modelCapabilities], never runs
     * [reconcileDefaultCapabilities], and is dropped the moment the daemon's own answer lands or the link to
     * this computer ends. Surfaces read [modelListFor] so they see whichever of the two exists.
     */
    val agentModelPreview = mutableStateMapOf<AgentKind, ModelsList>()

    /** True while a catalog request for the agent is outstanding and rows are already on screen — the
     *  "updating…" cue. Cleared by the daemon's final answer, by the in-flight timeout, and with the link. */
    val agentModelsRefreshing = mutableStateMapOf<AgentKind, Boolean>()

    private val modelCatalogPolicy = ModelCatalogRefreshPolicy { epochMillis() }
    private val modelCatalogStore = ModelCatalogStore(SecureStore::getString, SecureStore::putString, SecureStore::remove)

    /**
     * The ONE outstanding Codex catalog request (Codex catalog cache): its correlation token (sent as
     * [FetchModels.requestId], echoed on every frame it produces), and the context it was asked for — binding
     * identity, connection generation and TARGET working directory. A frame is accepted only when its token
     * matches and that context is still the current target; the timeout ends exactly this request and no later one.
     */
    private data class CodexCatalogRequest(val token: String, val identity: String?, val gen: Int, val workdir: String?)
    private var codexCatalogRequest: CodexCatalogRequest? = null
    private var codexCatalogTimeout: Job? = null

    /**
     * The working directory the Codex catalog is currently being asked FOR — the daemon scopes its answer per
     * workdir (Codex config/profiles differ per project). Usually the open session's directory; while a new-session
     * sheet is open it is that sheet's pending directory (project B while session A is still open). Switching the
     * target revokes the outstanding request and demotes the previous target's list to a preview. Null = unknown.
     */
    private var codexCatalogTarget: String? = null

    /** The context (identity|workdir) the AUTHORITATIVE `agentModels[CODEX]` was confirmed for, and the daemon's
     *  scope marker on that answer. A different context demotes it to a preview until the new context's own answer
     *  lands; a later weaker answer in another scope demotes it to unknown. */
    private var codexCatalogContext: String? = null
    private var codexCatalogScope: String? = null

    /** Does the authoritative Codex list describe [context]? A legacy daemon's list is not scoped at all (one global
     *  file on that daemon), so it covers every context — exactly the pre-cache behaviour. */
    private fun codexContextCovers(context: String) = codexCatalogContext == CODEX_ANY_CONTEXT || codexCatalogContext == context

    /** The list a model surface renders for [agent]: the daemon's answer, else the restored preview. */
    fun modelListFor(agent: AgentKind): ModelsList? = agentModels[agent] ?: agentModelPreview[agent]

    /** Whether [modelListFor] is currently the restored preview (no daemon answer on this link yet). */
    fun isModelListPreview(agent: AgentKind): Boolean = agentModels[agent] == null && agentModelPreview[agent] != null

    /** Which bound computer a persisted catalog belongs to — the history cache's identity formula (relay, account,
     *  daemon key, device id; never the credential). Null = no binding / the demo: nothing is stored or restored. */
    private fun catalogIdentity(of: PairedDaemon? = paired.value): String? =
        of?.takeIf { !demoMode.value }?.let { "${it.relay}|${it.accountId}|${it.daemonPub}|${it.deviceId}" }

    /** The context of the OPEN session — the only one whose catalog may answer capability questions about it. */
    private fun activeCodexContext(): String = "${catalogIdentity()}|${workdir.value}"

    /** Drop the persisted Codex catalog of [target] — on unpair and on a refused credential. */
    private fun forgetPersistedCatalog(target: PairedDaemon?) {
        val identity = target?.let { "${it.relay}|${it.accountId}|${it.daemonPub}|${it.deviceId}" } ?: return
        modelCatalogStore.clear(identity, AgentKind.CODEX)
    }

    private fun clearCodexCatalogRequest() {
        codexCatalogTimeout?.cancel(); codexCatalogTimeout = null
        codexCatalogRequest = null
        agentModelsRefreshing.remove(AgentKind.CODEX)
    }

    /** Leave the per-link catalog state behind with the link (disconnect / cold switch). */
    private fun resetModelCatalogState() {
        agentModels.clear() // model/effort capabilities belong to the daemon we just left; UNKNOWN on the next one until it replies
        agentModelPreview.clear()
        agentModelsRefreshing.clear()
        clearCodexCatalogRequest()
        codexCatalogContext = null; codexCatalogScope = null; codexCatalogTarget = null
        modelCatalogPolicy.reset()
    }

    /**
     * One Codex [ModelsList]. Order of the gates:
     *  1. CORRELATION — a frame with a token must match THE outstanding request, and that request's identity,
     *     generation and target directory must still be current; anything else is a late or foreign answer and
     *     is dropped. A frame WITHOUT a token is the legacy path: only an older daemon (no `catalog`) sends one,
     *     it cannot be correlated, and it is taken as the authoritative list exactly as before this cache existed
     *     — that boundary is the old protocol's, not something a new client can close.
     *  2. INTERIM (`catalog.refreshing`) — rows to show while the check runs; never the capability basis.
     *  3. FINAL — the request is closed; what the rows may be used for follows their SOURCE:
     *     - `dynamic` (confirmed account, no error, scoped): authoritative for its context, the only answer that
     *       may correct a SAVED preference ([reconcileCodexDefaults]) and the only one persisted;
     *     - `dynamic-unconfirmed` without error: the CLI's real answer for this install → capabilities for the
     *       session (temporary), but no saved preference is touched and nothing is persisted;
     *     - legacy (older daemon): authoritative + reconcile, the pre-cache behaviour, kept as it was;
     *     - everything else (`file`, `last-good`, `cli-builtin`, `builtin`, errored, unknown): rows to show only.
     *       With a confirmed list already present for this context, its rows stay and the failure is SHOWN on it
     *       (error + provenance replace the old meta); same scope keeps the confirmed capabilities, another or
     *       unknown scope demotes them to unknown. No preview ever reconciles a saved tier/effort.
     */
    private fun onCodexModelsList(f: ModelsList) {
        val req = codexCatalogRequest
        val legacy = f.requestId == null && f.catalog == null
        if (!legacy) {
            if (req == null || f.requestId != req.token) return // late / foreign / unsolicited: not ours
            if (req.identity != catalogIdentity() || req.gen != connGen.value || req.workdir != codexCatalogTarget) { clearCodexCatalogRequest(); return }
        } else if (req != null && req.gen != connGen.value) return
        val context = req?.let { "${it.identity}|${it.workdir}" } ?: activeCodexContext()
        if (f.catalog?.refreshing == true) {
            agentModelsRefreshing[AgentKind.CODEX] = true
            if (agentModels[AgentKind.CODEX] == null) agentModelPreview[AgentKind.CODEX] = f
            return
        }
        clearCodexCatalogRequest()
        if (f.error == null) modelCatalogPolicy.replied(AgentKind.CODEX, context)
        else modelCatalogPolicy.invalidate(AgentKind.CODEX)
        val meta = f.catalog
        val clean = f.error == null
        val confirmed = !legacy && clean && meta?.source == MODEL_CATALOG_SOURCE_DYNAMIC && !meta.scope.isNullOrBlank()
        val trusted = legacy || confirmed || (clean && meta?.source == MODEL_CATALOG_SOURCE_DYNAMIC_UNCONFIRMED)
        if (trusted) {
            agentModels[AgentKind.CODEX] = f
            codexCatalogContext = if (legacy) CODEX_ANY_CONTEXT else context; codexCatalogScope = meta?.scope
            agentModelPreview.remove(AgentKind.CODEX)
            // only a CONFIRMED account catalog (or the legacy daemon, as before) may correct a saved preference
            if (confirmed || legacy) reconcileCodexDefaults(f.modelCapabilities)
            if (confirmed) catalogIdentity()?.let { id -> modelCatalogStore.save(id, AgentKind.CODEX, f) }
            return
        }
        val existing = agentModels[AgentKind.CODEX]?.takeIf { codexContextCovers(context) }
        when {
            existing == null -> agentModelPreview[AgentKind.CODEX] = f // rows to look at, nothing more
            // the refresh failed or came back weaker: keep the confirmed rows, but SHOW this outcome on them
            meta?.scope != null && meta.scope == codexCatalogScope ->
                agentModels[AgentKind.CODEX] = existing.copy(error = f.error, catalog = meta)
            else -> { // another (or unknown) scope: the confirmed capabilities no longer describe this environment
                agentModels.remove(AgentKind.CODEX); codexCatalogContext = null; codexCatalogScope = null
                agentModelPreview[AgentKind.CODEX] = f
            }
        }
    }

    /** The Codex half of [reconcileDefaultCapabilities], against the capabilities of ONE confirmed answer rather
     *  than whatever list happens to be authoritative — a saved tier is cleared only when the confirmed catalog
     *  lists the saved default model and that model lacks the tier. */
    private fun reconcileCodexDefaults(caps: List<dev.ccpocket.protocol.ModelCapabilities>) {
        val modelId = defaultModelFor(AgentKind.CODEX) ?: return
        val row = caps.firstOrNull { it.model.equals(modelId, ignoreCase = true) } ?: return
        val tier = defaultServiceTier.value ?: return
        if (!row.acceptsServiceTier(tier)) setDefaultServiceTier(null)
    }

    /** Re-target the Codex catalog at [workdir] (an open session's directory changed, a new-session sheet opened
     *  on another project): the outstanding request is revoked and a request for the new target goes out. */
    private fun retargetCodexCatalog(workdir: String?) {
        if (codexCatalogTarget == workdir && codexCatalogRequest != null) return
        if (codexCatalogTarget != workdir || agentModels[AgentKind.CODEX] == null) fetchModels(AgentKind.CODEX, targetWorkdir = workdir)
    }

    /**
     * A Codex turn refused the model (not found / unsupported / retired): the catalog the choice was made from
     * is suspect, so re-check it now. The user's choice and the error row stay exactly as they are — nothing
     * here switches models or resends the prompt; the user re-picks from the refreshed list.
     */
    private fun noteModelUnavailable(agent: AgentKind?, error: String?) {
        if (agent != AgentKind.CODEX || error == null || !looksLikeModelUnavailable(error)) return
        modelCatalogPolicy.invalidate(AgentKind.CODEX)
        fetchModels(AgentKind.CODEX, force = true)
    }

    fun modelCapabilities(
        agent: AgentKind,
        modelId: String? = model.value,
        targetWorkdir: String? = workdir.value,
    ): dev.ccpocket.protocol.ModelCapabilities? {
        val listed = agentModels[agent] ?: return null
        // Codex catalog cache: a catalog confirmed for ANOTHER target (a new-session sheet on project B while
        // session A is open) says nothing about the open session — unknown, so saved values pass through
        if (agent == AgentKind.CODEX && !codexContextCovers("${catalogIdentity()}|$targetWorkdir")) return null
        // null is the CLI's real "Default" selection, not an alias for the first advertised model. The
        // daemon cannot know which concrete model that default will resolve to for this account/session, so
        // its capabilities are UNKNOWN and persisted launch options must pass through unchanged.
        val id = modelId ?: return null
        return listed.modelCapabilities.firstOrNull { it.model.equals(id, ignoreCase = true) }
    }

    /** The authoritative reasoning levels for one launch, when the daemon knows them. A matching
     * per-model row wins even when its list is empty; otherwise a non-empty backend-wide advertisement
     * (Claude CLI) applies. Null means an old daemon or an unknown/custom model, so callers preserve the
     * legacy pass-through behaviour instead of guessing that a persisted value is invalid. */
    private fun supportedReasoningEfforts(agent: AgentKind, modelId: String?, targetWorkdir: String? = workdir.value): List<String>? {
        val listed = agentModels[agent] ?: return null
        if (agent == AgentKind.CODEX && !codexContextCovers("${catalogIdentity()}|$targetWorkdir")) return null
        modelCapabilities(agent, modelId, targetWorkdir)?.let { return it.reasoningEfforts }
        return listed.supportedEfforts.takeIf { it.isNotEmpty() }
    }

    /** Reconcile Codex's persisted service tier against a fresh daemon catalog / model change.
     *
     * #274: the effort preference is deliberately NOT reconciled here. SecureStore is global, not
     * per-machine, so clearing it whenever THIS machine's CLI advertises a leaner set permanently erased a
     * preference other machines still support — and switching back never restored it. openSession AND
     * takeOver already clamp the effort to the machine's supported set at launch (knownEfforts /
     * supportedEfforts), so an unsupported preference is simply not sent where it doesn't fit and honoured
     * where it does — non-destructively, restored on return. */
    private fun reconcileDefaultCapabilities(agent: AgentKind) {
        if (agent == AgentKind.CODEX) {
            val listed = agentModels[agent] ?: return
            val meta = listed.catalog
            // Model changes also use this path: temporary/unconfirmed capabilities must never turn
            // a user's explicit model selection into deletion of a saved preference.
            if (meta != null && (listed.error != null || meta.refreshing ||
                    meta.source != MODEL_CATALOG_SOURCE_DYNAMIC || meta.scope.isNullOrBlank())) return
        }
        val modelId = defaultModelFor(agent)
        modelCapabilities(agent, modelId)?.let { caps ->
            if (agent == AgentKind.CODEX && !caps.acceptsServiceTier(defaultServiceTier.value)) {
                setDefaultServiceTier(null)
            }
        }
    }

    /** Reasoning choices for the active model. Codex is strictly model-specific; Claude's installed CLI
     *  advertises a backend-wide set. A present per-model row is authoritative even when empty. If both
     *  capability fields are absent, the daemon predates #183, so retain the picker it already supported. */
    fun effortOptions(agent: AgentKind = sessionAgent.value ?: AgentKind.CLAUDE, modelId: String? = model.value): List<String> {
        if (agentModels[agent] == null) return emptyList()
        return supportedReasoningEfforts(agent, modelId) ?: LEGACY_EFFORT_OPTIONS
    }

    fun serviceTierOptions(
        agent: AgentKind = sessionAgent.value ?: AgentKind.CLAUDE,
        modelId: String? = model.value,
    ): List<ModelServiceTier> {
        val listed = agentModels[agent] ?: return emptyList()
        // Use the project's resolved model only to show the picker. Never pin it on OpenSession.
        val tiers = modelCapabilities(agent, modelId ?: listed.configuredModel)?.serviceTiers.orEmpty()
        return if (listed.supportsStandardSpeed && advertisesFastTier(tiers) && tiers.none { it.id == STANDARD_SERVICE_TIER }) {
            tiers + ModelServiceTier(STANDARD_SERVICE_TIER)
        } else tiers
    }

    // Standard speed clears an override. Codex only lists *additional* tiers in model/list.
    private fun ModelCapabilities.acceptsServiceTier(tier: String?): Boolean =
        tier == null || tier == STANDARD_SERVICE_TIER || serviceTiers.any { it.id == tier }

    private fun launchServiceTier(agent: AgentKind, modelId: String?, wd: String?, resumeId: String?): String? {
        if (agent != AgentKind.CODEX) return null
        // A remembered null is a deliberate CLI default, even if new sessions now force Fast.
        val tier = if (resumeId == null) defaultServiceTier.value else sessionParams[resumeId]?.serviceTier
        // A resumed thread can use a different model than the project's current default.
        val effectiveModel = modelId ?: agentModels[agent]?.configuredModel?.takeIf { resumeId == null }
        return tier?.takeIf { modelCapabilities(agent, effectiveModel, wd)?.acceptsServiceTier(it) != false }
    }

    /** Whether [agent]'s daemon advertised the backend-native permission mode [id] (e.g. Claude `auto`).
     *  An older daemon that omits [ModelsList.permissionModes] reads false — the mode is never offered. */
    fun supportsPermissionMode(id: String, agent: AgentKind = AgentKind.CLAUDE): Boolean =
        id in agentModels[agent]?.permissionModes.orEmpty()

    /** The permission-mode presets [agent]'s daemon advertises — the picker's vocabulary when it is
     *  non-empty. Empty means "not advertised" (an older daemon, or no [ModelsList] for this agent yet),
     *  never "this backend has no modes": the caller falls back to the App's built-in table. */
    fun modePresetsFor(agent: AgentKind): List<dev.ccpocket.protocol.AgentModePreset> =
        agentModels[agent]?.modePresets.orEmpty()

    /** The AGENT presets [agent]'s daemon advertises (issue #333; dsh's `agentPreset.list`). Empty means
     *  "not advertised" — an older daemon, a backend that has none, or no [ModelsList] for this agent yet.
     *  The new-session sheet shows its preset row ONLY when this is non-empty, which is the whole
     *  degradation contract: against a daemon that never sends the field the user cannot pick a preset
     *  that would then be silently dropped on the wire. */
    fun agentPresetsFor(agent: AgentKind): List<dev.ccpocket.protocol.AgentPresetInfo> =
        agentModels[agent]?.agentPresets.orEmpty()

    /**
     * Ask the daemon for [agent]'s catalog. Codex rides the cache rules (design: `CODEX-MODEL-CATALOG-CACHE`):
     * the persisted preview is restored first so the surface has rows at once, a fresh-enough answer is reused
     * ([ModelCatalogRefreshPolicy.REUSE_MS]) and an outstanding request is not duplicated; [force] is the user's
     * refresh. The other backends keep their pre-existing one-request-per-call behaviour untouched.
     */
    fun fetchModels(
        agent: AgentKind = sessionAgent.value ?: AgentKind.CLAUDE,
        force: Boolean = false,
        /** The directory the catalog is FOR (Codex catalog cache): the open session's by default; a new-session
         *  sheet passes its pending project so the rows and capabilities are that project's, not session A's. */
        targetWorkdir: String? = workdir.value,
    ) {
        if (agent != AgentKind.CODEX) {
            scope.launch { runCatching { send(FetchModels(agent = agent, workdir = targetWorkdir, forceRefresh = force)) } }
            return
        }
        // the send() guard withholds the frame anyway once the daemon is known not to run Codex; checked here
        // too so no cue is raised for a request that will never leave
        if (daemonAgentsKnown && !supportsAgent(agent)) return
        val identity = catalogIdentity()
        val wd = targetWorkdir
        val context = "$identity|$wd"
        // switching the TARGET revokes the outstanding request — its answer describes another directory
        if (codexCatalogTarget != wd) { codexCatalogTarget = wd; clearCodexCatalogRequest() }
        // a catalog confirmed for ANOTHER context is only rows to look at here — the daemon scopes its answer per
        // working directory, so capabilities wait for this context's own answer
        if (agentModels[agent] != null && !codexContextCovers(context)) {
            agentModelPreview[agent] = agentModels.remove(agent)!!
            codexCatalogContext = null; codexCatalogScope = null
        }
        if (modelListFor(agent) == null) identity?.let { id -> modelCatalogStore.load(id, agent)?.let { agentModelPreview[agent] = it } }
        codexCatalogRequest?.let { req ->
            if (req.identity == identity && req.gen == connGen.value) return // outstanding for this very target: merge
            clearCodexCatalogRequest() // another binding/link: its answer would be dropped anyway
        }
        if (!force && modelListFor(agent) != null && modelCatalogPolicy.reusable(agent, context)) return
        val token = "cat-${connGen.value}-${epochMillis().toString(36)}-${kotlin.random.Random.nextInt(0x10000).toString(16)}"
        codexCatalogRequest = CodexCatalogRequest(token, identity, connGen.value, wd)
        if (modelListFor(agent) != null) agentModelsRefreshing[agent] = true
        // the cue must end even if no answer ever comes (dead link, a daemon that dropped the frame) — and must end
        // THIS request only: a later request's own timer governs it
        codexCatalogTimeout?.cancel()
        codexCatalogTimeout = scope.launch {
            delay(ModelCatalogRefreshPolicy.IN_FLIGHT_MS)
            failCodexCatalogRequest(token, "The model list did not arrive in time. Try refreshing it.")
        }
        scope.launch {
            if (codexCatalogRequest?.token != token) return@launch
            runCatching { send(FetchModels(agent = agent, workdir = wd, forceRefresh = force, requestId = token)) }
                .onFailure { error ->
                    if (error !is kotlinx.coroutines.CancellationException) {
                        failCodexCatalogRequest(token, "The model list could not be requested. Try refreshing it.")
                    }
                }
        }
    }

    private fun failCodexCatalogRequest(token: String, reason: String) {
        if (codexCatalogRequest?.token != token) return
        val rows = modelListFor(AgentKind.CODEX) ?: ModelsList(
            agent = AgentKind.CODEX,
            models = dev.ccpocket.protocol.CODEX_MODEL_IDS,
            catalog = dev.ccpocket.protocol.ModelCatalogMeta(source = MODEL_CATALOG_SOURCE_BUILTIN),
        )
        val meta = rows.catalog ?: dev.ccpocket.protocol.ModelCatalogMeta(source = MODEL_CATALOG_SOURCE_LAST_GOOD)
        onCodexModelsList(rows.copy(error = reason, requestId = token, catalog = meta.copy(refreshing = false)))
    }

    /** The user's explicit refresh of [agent]'s catalog, for [targetWorkdir] (see [fetchModels]). */
    fun refreshModels(agent: AgentKind, targetWorkdir: String? = workdir.value) = fetchModels(agent, force = true, targetWorkdir = targetWorkdir)

    /** Create (null [id]) / update one preset. [token] is write-only plaintext (E2E protects the
     *  transport; the daemon stores it and only ever echoes a mask); null token on update = keep. */
    fun savePreset(id: String?, name: String, baseUrl: String, tokenVar: String, token: String?, model: String?, smallFastModel: String?) =
        scope.launch {
            runCatching {
                send(
                    SavePreset(
                        id = id, name = name, baseUrl = baseUrl, tokenVar = tokenVar,
                        token = token?.takeIf { it.isNotBlank() }?.let(::Secret),
                        model = model?.takeIf { it.isNotBlank() },
                        smallFastModel = smallFastModel?.takeIf { it.isNotBlank() },
                    ),
                )
            }
        }

    fun deletePreset(id: String, force: Boolean = false) = scope.launch { runCatching { send(DeletePreset(id, force)) } }

    /** Switch the active preset (null = back to the computer's own env/login). Same semantics as an
     *  account switch: mid-task sessions refuse via [PresetsState.blockers]; idle ones close + resume. */
    fun activatePreset(id: String?, force: Boolean = false) = scope.launch { runCatching { send(ActivatePreset(id, force)) } }

    /** Stop ONE preset-switch blocker (hard close), then re-attempt activating [retryId] — the daemon
     *  either proceeds (that was the last blocker) or replies with the remaining list. */
    fun presetStopBlocker(convoId: String, retryId: String?) = scope.launch {
        runCatching {
            send(CloseSession(convoId, force = true))
            send(ActivatePreset(retryId))
        }
    }

    /** Same, for a blocked DELETE of the active preset: close one blocker, retry the delete. */
    fun presetStopBlockerForDelete(convoId: String, deleteId: String) = scope.launch {
        runCatching {
            send(CloseSession(convoId, force = true))
            send(DeletePreset(deleteId))
        }
    }

    /** Token-usage dashboard (issue #26): the latest daemon-aggregated snapshot + a fetch-in-flight flag. */
    val usage = mutableStateOf<Usage?>(null)
    val usageLoading = mutableStateOf(false)

    /** Which backend [usage] actually covers — null = the all-backends total (issue #323). Distinct from
     *  the page's chip selection: this one only moves when a reply lands, so whatever labels the snapshot
     *  describes the snapshot. The daemon does not echo the filter it applied, and asking it to would
     *  mislabel every filter-capable daemon released before the echo — so the client remembers instead. */
    val usageAgent = mutableStateOf<AgentKind?>(null)
    private var usageRequestedAgent: AgentKind? = null

    /** Ask the daemon to aggregate usage over the last [days] local days; the reply lands in [usage].
     *  [agent] non-null narrows it to one backend (issue #258); null is the all-backends total. */
    fun fetchUsage(days: Int = 7, agent: AgentKind? = null) {
        usageLoading.value = true
        usageRequestedAgent = agent
        scope.launch { send(FetchUsage(days, agent)) }
    }

    /** Monotonic count of turns that FINISHED on this machine, in any conversation (see [handle]). A
     *  change is the "some agent just spent tokens" edge the quota refresh policy debounces on; the
     *  absolute value is meaningless and it is never persisted. */
    val turnCompletions = mutableStateOf(0L)

    // ── subscription allowance, PER BACKEND (issue #348) ──
    //
    //  Claude's 5h/7d windows behind the CLI's own `/usage` panel, and — since #348 — Codex's plan
    //  windows read off `codex app-server`. One slot per agent, never one shared slot: the two are
    //  different accounts with different reset clocks, and a single slot would make the last reply to
    //  land silently overwrite the other backend's numbers under whatever label the UI drew last.
    /** System commands are handled locally, including while observing a terminal session. */
    val usageSheetAgent = mutableStateOf<AgentKind?>(null)
    private val quotaReset = QuotaResetController(
        scope = scope,
        canSend = { connected.value && !daemonControlsBlocked },
        availableCount = { quotaByAgent[AgentKind.CODEX]?.resetCredits?.availableCount ?: 0L },
        newRequestId = { newPromptId() + newPromptId() },
        restore = {
            quotaResetStorageKey()?.let(SecureStore::getString)?.let { saved ->
                runCatching { PocketJson.decodeFromString(dev.ccpocket.protocol.RedeemQuotaReset.serializer(), saved) }.getOrNull()
            }
        },
        persist = { request ->
            quotaResetStorageKey()?.let { key ->
                if (request == null) SecureStore.remove(key)
                else SecureStore.putString(key, PocketJson.encodeToString(dev.ccpocket.protocol.RedeemQuotaReset.serializer(), request))
            }
        },
        send = { send(it) },
        refreshQuota = { fetchQuota(AgentKind.CODEX, forceRefresh = true) },
    )
    val quotaResetBusy: State<Boolean> get() = quotaReset.busy
    val quotaResetNeedsRefresh: State<Boolean> get() = quotaReset.needsRefresh
    val quotaResetOutcome: State<String?> get() = quotaReset.outcome
    val quotaResetPending: Boolean get() = quotaReset.pending
    val canRedeemQuotaReset: Boolean get() = quotaReset.canRedeem
    val canRetryQuotaReset: Boolean get() = quotaReset.canRetry

    private fun quotaResetStorageKey(): String? = historyCacheIdentity()?.let { "quota-reset-attempt:$it" }

    fun redeemQuotaReset(creditId: String? = null): Boolean = quotaReset.redeem(creditId)
    fun retryQuotaReset(): Boolean = quotaReset.retry()

    /** The latest reading per backend. Absent = we have not been told: the fetch is still in flight, this
     *  daemon predates the frame and silently dropped the request, or (for a non-Claude agent) we never
     *  asked because [daemonQuotaAgents] did not advertise it. All indistinguishable on the wire, which is
     *  why every surface hides the block in ALL of those cases rather than showing an error. */
    val quotaByAgent = mutableStateMapOf<AgentKind, ClaudeQuota>()
    fun quotaLoading(agent: AgentKind): Boolean = quotaLoadingByAgent[agent] == true

    private val quotaLoadingByAgent = mutableStateMapOf<AgentKind, Boolean>()
    private val quotaStatusByAgent = mutableStateMapOf<AgentKind, String>()

    /**
     * The Claude slot under its historical name. Every pre-#348 caller (and every existing test, which
     * ASSIGNS through it) keeps working unchanged: this is a live view of `quotaByAgent[CLAUDE]`, not a
     * second copy, so the two can never disagree.
     */
    val claudeQuota: MutableState<ClaudeQuota?> = agentSlot(quotaByAgent, AgentKind.CLAUDE)

    /** The backends whose allowance THIS daemon says it can read ([DaemonInfo.quotaAgents], wire names).
     *  Empty = an older daemon that never advertised: Claude only, exactly the pre-#348 behaviour. */
    val daemonQuotaAgents = mutableStateOf<List<String>>(emptyList())

    /** Fired when the LAST outstanding quota reply lands, success or failure. The refresh policy clears
     *  its in-flight latch here; a callback rather than a state read so a dropped reply cannot look like a
     *  fresh one. Waiting for the last one (not the first) keeps one policy driving N agents: opening the
     *  latch on Claude's reply while Codex's is still in flight would let the next tick re-ask for both. */
    internal var onClaudeQuotaReply: (() -> Unit)? = null

    private val quotaDeadlines = mutableMapOf<AgentKind, Job>()

    /**
     * How many requests we have outstanding per agent — the ECHO CHECK's ledger.
     *
     * A [ClaudeQuota] reply carries no request id, so the only thing tying it to what we asked is its own
     * `agent`. An OLDER daemon drops the unknown `agent` key on the way in and answers with the CLAUDE
     * allowance tagged `claude`; if we attributed a reply to whatever we asked for last, that Claude
     * reading would be drawn under a "Codex" label — a wrong billing number, which is the exact failure
     * this feature exists to avoid. So a reply is accepted only against an OUTSTANDING request for the
     * agent it names, and a reply naming an agent we are not waiting on is dropped.
     */
    private val quotaOutstanding = mutableMapOf<AgentKind, Int>()
    private val quotaRequestIds = mutableMapOf<AgentKind, String>()
    private val quotaForceRefreshPending = mutableSetOf<AgentKind>()

    /** Ask the daemon for one backend's subscription allowance; the reply lands in [quotaByAgent].
     *
     * GATE: a non-Claude request goes out ONLY when [daemonQuotaAgents] advertises that backend. Sending
     * `agent=codex` to a daemon that predates #348 would have it drop the key and answer with the CLAUDE
     * numbers — the mis-attribution the echo check catches, prevented one step earlier. */
    fun fetchQuota(agent: AgentKind = AgentKind.CLAUDE, forceRefresh: Boolean = false) {
        if (agent != AgentKind.CLAUDE && agent.name.lowercase() !in daemonQuotaAgents.value) return
        if ((quotaOutstanding[agent] ?: 0) > 0) {
            if (forceRefresh) quotaForceRefreshPending.add(agent)
            return
        }
        val requestId = newPromptId()
        quotaRequestIds[agent] = requestId
        quotaLoadingByAgent[agent] = true
        quotaOutstanding[agent] = 1
        quotaDeadlines.remove(agent)?.cancel()
        quotaDeadlines[agent] = scope.launch {
            delay(12_000)
            quotaLoadingByAgent[agent] = false
            quotaOutstanding.remove(agent)
            quotaRequestIds.remove(agent)
            quotaForceRefreshPending.remove(agent)
            if (quotaLoadingByAgent.none { it.value }) onClaudeQuotaReply?.invoke()
        }
        scope.launch { send(ClaudeQuotaGet(forceRefresh, agent, requestId)) }
    }

    /** One refresh trigger, every backend this daemon can answer for. */
    fun fetchAllQuotas(forceRefresh: Boolean = false) {
        for (a in quotaAgentsToFetch(daemonQuotaAgents.value)) fetchQuota(a, forceRefresh)
    }

    // ── installed skills/plugins catalog (issue #132): the desktop browse page ──
    val skillCatalog = mutableStateOf<SkillCatalog?>(null)
    val skillCatalogLoading = mutableStateOf(false)
    /** No reply — the daemon predates pocket/skills.* (an old daemon silently drops the unknown frame,
     *  so silence is the only signal) — distinct from an EMPTY catalog. */
    val skillCatalogUnavailable = mutableStateOf(false)
    private var skillCatalogDeadline: Job? = null

    /** Ask the daemon for its installed skills + plugins; the reply lands in [skillCatalog]. The open
     *  chat's workdir (when any) rides along so project-level skills list too. Same stale-daemon
     *  deadline discipline as [fetchChangedFiles]: better an honest "update the daemon" than a spinner. */
    fun fetchSkillCatalog() {
        skillCatalogLoading.value = true
        skillCatalogUnavailable.value = false
        skillCatalogDeadline?.cancel()
        skillCatalogDeadline = scope.launch {
            delay(8_000)
            if (skillCatalogLoading.value) { skillCatalogLoading.value = false; skillCatalogUnavailable.value = true }
        }
        scope.launch { send(FetchSkillCatalog(workdir.value)) }
    }

    // ── headless bridges (issue #91 follow-up): the owner's IM-bot control plane ──
    /** The daemon's bridges — the latest [BridgeListing]. */
    val bridges = mutableStateListOf<BridgeInfo>()
    /** True once the first [BridgeListing] of this session lands — "no bridges yet" vs. "still loading". */
    val bridgesLoaded = mutableStateOf(false)
    /** No reply — the daemon predates pocket/bridge.* and silently drops the unknown frame, so silence is
     *  the only signal. Distinct from an EMPTY list: one says "update the daemon", the other "create one". */
    val bridgesUnavailable = mutableStateOf(false)
    /** The last create/revoke/runner error, for the page to surface verbatim. Cleared on the next request. */
    val bridgeError = mutableStateOf<String?>(null)
    /** A just-minted UNMANAGED credential the owner must copy out before its TTL lapses. Managed bridges
     *  never set this — the daemon injected the ticket itself and there is nothing to hand over. */
    val bridgeCredential = mutableStateOf<BridgeCredential?>(null)
    val bridgeBusy = mutableStateOf(false)
    /** Non-null = the last MERGE edit came back with env keys MISSING — the daemon is too old for partial
     *  edits and replaced wholesale (the exact way a user once lost their app secret). The UI must shout,
     *  not shrug: these keys now need re-entering. Cleared on the next bridge request. */
    val bridgeMergeLost = mutableStateOf<List<String>?>(null)
    private var pendingMergeCheck: Pair<String, Set<String>>? = null
    private var bridgesDeadline: Job? = null
    private var bridgeBusyDeadline: Job? = null

    /** Arm a request: clear the last error and make sure a lost reply can't spin the page forever. */
    private fun bridgeRequestStarted() {
        bridgeBusy.value = true
        bridgeError.value = null
        bridgeMergeLost.value = null
        bridgeBusyDeadline?.cancel()
        bridgeBusyDeadline = scope.launch {
            delay(10_000)
            if (bridgeBusy.value) {
                bridgeBusy.value = false
                bridgeError.value = "the daemon didn't answer — try again"
            }
        }
    }

    fun fetchBridges() {
        bridgesUnavailable.value = false
        bridgesDeadline?.cancel()
        bridgesDeadline = scope.launch {
            delay(8_000)
            if (!bridgesLoaded.value) bridgesUnavailable.value = true
        }
        scope.launch { send(ListBridges) }
    }

    /** Mint a bridge. [runner] non-null = the daemon manages the adapter process and the credential never
     *  comes back to us (see [CreateBridge.runner]). */
    fun createBridge(
        name: String,
        workdirs: List<String>,
        tier: AccessTier = AccessTier.REVIEW,
        maxSessions: Int? = null,
        runner: BridgeRunnerSpec? = null,
        allowedCommands: List<String> = emptyList(),
    ) {
        bridgeRequestStarted()
        bridgeCredential.value = null
        scope.launch { send(CreateBridge(name, workdirs, maxSessions, tier = tier, allowedCommands = allowedCommands, runner = runner)) }
    }

    fun revokeBridge(name: String) {
        bridgeRequestStarted()
        scope.launch { send(RevokeBridge(name)) }
    }

    fun controlBridgeRunner(name: String, action: String) {
        bridgeRequestStarted()
        scope.launch { send(ControlBridgeRunner(name, action)) }
    }

    /** [mergeEnv] = the edit path: only non-blank env values land, everything else is kept daemon-side. */
    fun configureBridgeRunner(name: String, spec: BridgeRunnerSpec, mergeEnv: Boolean = false, workdirs: List<String>? = null, allowedCommands: List<String>? = null) {
        bridgeRequestStarted()
        // arm the merge-loss guard: remember what WAS configured, so the reply can prove nothing vanished
        pendingMergeCheck = if (mergeEnv) {
            name to (bridges.firstOrNull { it.name == name }?.runner?.envKeys?.toSet() ?: emptySet())
        } else null
        scope.launch { send(ConfigureBridgeRunner(name, spec, mergeEnv, workdirs, allowedCommands)) }
    }

    /** Dismiss the one-shot credential card once the owner says they've copied it. */
    fun clearBridgeCredential() { bridgeCredential.value = null }

    // ── scheduled tasks (issue #137): one-shot & repeat prompt deliveries the daemon fires ──
    /** The daemon's schedule list — the latest [ScheduleState]. */
    val schedules = mutableStateListOf<ScheduleInfo>()
    /** True once the first [ScheduleState] of this session lands — "empty" vs. "still loading". */
    val schedulesLoaded = mutableStateOf(false)
    /** No reply — the daemon predates pocket/schedule.* (it silently drops the unknown frame, so
     *  silence is the only signal) — distinct from an EMPTY list. */
    val schedulesUnavailable = mutableStateOf(false)
    /** The last request's user-facing refusal ([ScheduleState.error]); null = the last op succeeded. */
    val scheduleError = mutableStateOf<String?>(null)
    private var scheduleDeadline: Job? = null

    /** One-tap "auto-continue when the limit resets" (issue #137): set when a turn failed on a usage
     *  limit AND the daemon parsed the reset moment out of the CLI's error text
     *  ([TurnDone.usageLimitResetAt]); the banner offers [scheduleAutoContinue]. Cleared on session
     *  switch and on the next manual send (the user moved on). */
    data class LimitOffer(
        val convoId: String,
        val sessionId: String?,
        val workdir: String,
        val resetAtMs: Long,
        // A1 (#137): the client-chosen id [scheduleAutoContinue] sent as ScheduleCreate.clientId — the
        // daemon adopts it as the schedule's id, so [undoAutoContinue] cancels by an id we already hold
        // (no dependency on the ScheduleState reply having landed, immune to the daemon's runAtMs clamp).
        val autoContinueId: String? = null,
    )
    val limitOffer = mutableStateOf<LimitOffer?>(null)

    /** The offer [scheduleAutoContinue] just consumed — drives the banner's in-place "confirmed" flip
     *  (design: scheduled-prompts.jsx C2) with its Undo. Cleared wherever [limitOffer] is. */
    val limitConfirmed = mutableStateOf<LimitOffer?>(null)

    /** One-tap agent-CLI auto-repair (dsh incomplete install): set when a turn died with a
     *  [PocketError.repair] offer — the daemon confirmed the crash is a broken install it can reinstall.
     *  The banner offers [startAgentRepair]; cleared on session switch and when a manual send moves on. */
    data class RepairOffer(
        val convoId: String,
        val agent: AgentKind,
        val reason: String,
        val command: String,
    )
    val repairOffer = mutableStateOf<RepairOffer?>(null)

    /** Live progress of an in-flight [startAgentRepair]: null when idle. [running] is true while npm is
     *  reinstalling; [lastLine] mirrors the newest npm output line; on finish [done] flips with [ok]/[error]. */
    data class RepairProgress(
        val convoId: String,
        val agent: AgentKind,
        val running: Boolean,
        val lastLine: String? = null,
        val done: Boolean = false,
        val ok: Boolean = false,
        val error: String? = null,
    )
    val repairProgress = mutableStateOf<RepairProgress?>(null)

    private fun armScheduleDeadline() {
        scheduleError.value = null
        scheduleDeadline?.cancel()
        scheduleDeadline = scope.launch {
            delay(8_000)
            if (!schedulesLoaded.value) schedulesUnavailable.value = true
        }
    }

    /** Pull the daemon's schedule list; the reply lands in [schedules]. Same stale-daemon deadline
     *  discipline as [fetchSkillCatalog] — better an honest "update the daemon" than a spinner. */
    fun fetchSchedules() {
        schedulesUnavailable.value = false
        armScheduleDeadline()
        scope.launch { send(ScheduleList) }
    }

    /**
     * Create one scheduled delivery: [prompt] fires into [resumeId] (default: the OPEN session) under
     * [workdir] (default: the open session's cwd) at [runAtMs]. Returns false when no target workdir is
     * known (nothing sent). The daemon answers with the updated [ScheduleState].
     */
    fun createSchedule(
        prompt: String,
        runAtMs: Long,
        repeat: ScheduleRepeat? = null,
        label: String? = null,
        workdir: String? = null,
        resumeId: String? = null,
        clientId: String? = null,
    ): Boolean {
        val wd = workdir ?: this.workdir.value ?: return false
        if (prompt.isBlank()) return false
        ProductFeatures.used(ProductFeature.BACKGROUND_TASK, productDimensions())
        val sid = resumeId ?: sessionKey.value ?: currentSessionId
        armScheduleDeadline()
        scope.launch {
            send(
                ScheduleCreate(
                    workdir = wd, prompt = prompt, runAtMs = runAtMs, repeat = repeat, resumeId = sid,
                    agent = sessionAgent.value ?: AgentKind.CLAUDE,
                    model = model.value, mode = mode.value, label = label, clientId = clientId,
                ),
            )
        }
        return true
    }

    /** Remove one schedule; the daemon replies with the updated list. */
    fun cancelSchedule(id: String) {
        armScheduleDeadline()
        scope.launch { send(ScheduleCancel(id)) }
    }

    /** The limit-reset one-tap (issue #137): schedule a "Continue" back into the limited session shortly
     *  after the window resets. Returns false when the offer is gone / has no usable target. */
    fun scheduleAutoContinue(): Boolean {
        val offer = limitOffer.value ?: return false
        // A stable client id the daemon adopts as the schedule's id (see LimitOffer.autoContinueId).
        // Unique per (session, reset moment); it's what Undo cancels by.
        val clientId = "autocont-${offer.convoId}-${offer.resetAtMs}"
        val ok = createSchedule(
            prompt = "Continue",
            runAtMs = offer.resetAtMs + LIMIT_RESUME_MARGIN_MS,
            workdir = offer.workdir.takeIf { it.isNotEmpty() },
            resumeId = offer.sessionId,
            label = "Auto-continue",
            clientId = clientId,
        )
        if (ok) {
            limitOffer.value = null
            // the banner flips in place to "Will continue at …" + Undo, holding the id Undo cancels by
            limitConfirmed.value = offer.copy(autoContinueId = clientId)
            // same raw-English Sys convention as the session-expired notice above
            messages.add(ChatItem.Sys("auto-continue scheduled — this session resumes shortly after the limit resets"))
        }
        return ok
    }

    /** The confirmed banner's Undo: cancel the one-tap schedule and restore the offer so the user can
     *  re-decide. Cancels by [LimitOffer.autoContinueId] — the client-chosen id a NEW daemon adopted as
     *  the schedule's id — so it works the instant the banner is confirmed (no wait for the ScheduleState
     *  reply) and survives the daemon's runAtMs clamp (which broke the old nextRunAtMs signature match).
     *  A pre-clientId ("old") daemon minted its own id and ignored ours, so we ALSO try the legacy
     *  signature reverse-lookup as a best-effort fallback (an unknown id is a daemon no-op — sending both
     *  is safe). Either way the offer is restored — better an honest re-offer than a banner stuck
     *  confirmed. */
    fun undoAutoContinue() {
        val offer = limitConfirmed.value ?: return
        val id = offer.autoContinueId
        if (id != null) cancelSchedule(id) // NEW daemon adopted this as the schedule's id
        // legacy fallback: a daemon that ignored clientId listed the entry under its own id — match it
        // back by label (best-effort; the reply must have landed and the clamp not have moved nextRunAtMs)
        schedules.firstOrNull {
            it.label == "Auto-continue" && it.id != id &&
                it.nextRunAtMs == offer.resetAtMs + LIMIT_RESUME_MARGIN_MS
        }?.let { cancelSchedule(it.id) }
        limitConfirmed.value = null
        limitOffer.value = offer
    }

    /**
     * One-tap dsh auto-repair: ask the daemon to reinstall the broken agent CLI ([AgentRepairStart]).
     * Progress streams back as [AgentRepairProgress] into [repairProgress]; on success the last prompt is
     * auto-resent (the reinstalled CLI respawns on the next send). Returns false when there is no offer.
     */
    fun startAgentRepair(): Boolean {
        val offer = repairOffer.value ?: return false
        repairOffer.value = null
        repairProgress.value = RepairProgress(offer.convoId, offer.agent, running = true)
        messages.add(ChatItem.Sys("reinstalling ${offer.agent.name.lowercase()} — this can take a minute…"))
        scope.launch { send(AgentRepairStart(offer.convoId, offer.agent)) }
        return true
    }

    /** Re-drive the last prompt after a successful repair (mirrors [resendStalledPrompt] without the
     *  turn-stalled guard): the crashed CLI is gone, so a fresh send lazily respawns the now-complete
     *  install. No new "You" bubble — the original send's bubble is still on screen. */
    private fun resendAfterRepair() {
        val c = convoId.value ?: return
        val retry = promptRetry ?: return
        val freshId = newPromptId()
        promptRetry = PromptRetry(retry.text, retry.images, retry.workdir, freshId)
        activePromptId = freshId
        promptResendArmed = false
        promptPending = true
        promptQueued = false
        streaming.value = true
        scope.launch { send(SendPrompt(c, retry.text, retry.images, promptId = freshId)) }
        armPromptWatchdog()
    }

    /**
     * THE deep-link front door (§7). iOS `onOpenURL`, the Android VIEW intent and the pairing scanner all
     * come through here, so the routing table lives in exactly one place.
     *
     * [allowBareBlob] marks an explicit paste; see [parseIncomingLink] (no bare blob is an invite any more).
     *
     * [fromScan] is telemetry-only origin: the camera and a tapped deep link hand over the SAME payload, so
     * only the entry point can tell them apart (issue #278). It changes no routing and no behaviour.
     */
    fun handleIncomingLink(raw: String, allowBareBlob: Boolean = false, fromScan: Boolean = false): IncomingLink {
        val link = parseIncomingLink(dev.ccpocket.app.pairing.canonicalLinkScheme(raw), allowBareBlob)
        when (link) {
            is IncomingLink.Code -> pairWithCode(link.code, fromScan = fromScan)
            is IncomingLink.Pair -> pair(link.url, fromScan = fromScan)
            is IncomingLink.Session -> requestOpenSession(link.workdir, link.sessionId)
            // a link for a feature this build no longer has: say so and do nothing else. It is a known
            // link, not a failed pairing — so no setPairFailure and no pair_failed, unlike Unknown below.
            is IncomingLink.Retired -> status.value = StatusMsg(Res.string.status_feature_retired)
            // an unroutable payload is the other silent pairing dead end (issue #278): the user scanned or
            // opened SOMETHING and got a red line, which the funnel used to see as no attempt at all.
            IncomingLink.Unknown -> {
                status.value = StatusMsg(Res.string.status_invalid_link)
                setPairFailure(PairFailure.PARSE)
                Telemetry.track(
                    TelEvent.PairFailed,
                    mapOf(
                        TelKey.Reason to PairFailure.PARSE.wireReason(null),
                        // the URI never parsed, so the entry point is the only origin that exists here
                        TelKey.Source to if (fromScan) "qr-link" else "link",
                    ),
                )
            }
        }
        return link
    }

    /** Enter a project's session list. THE entry point for every user-initiated browse — phone project rows,
     *  the desktop sidebar, FleetCoordinator, [switchToSession] — because it is where #349's browse intent is
     *  recorded, and [acceptsSessions] admits the reply only on that intent. */
    fun listSessions(wd: String): Job {
        // #349: recorded SYNCHRONOUSLY, like the #235 open claim — the tap is the navigation decision, and a
        // fence armed only inside the coroutine below would already have lost the race against the send.
        browseIntentDir = wd
        trackSessionsOpening(wd)
        return scope.launch { send(ListSessions(wd)) }
    }

    /** A project tap whose session list has not arrived yet. The tap itself navigates nothing — the route
     *  only moves when the daemon's `Sessions` reply lands — so without this the Projects screen gave no
     *  sign that anything was asked, and a reply that never came (slow scan, dropped link) read as a dead
     *  row. [timedOut] flips after [sessionsOpenTimeoutMs]; the request stays live and a late reply still
     *  opens the list. */
    data class SessionsOpening(val dir: String, val timedOut: Boolean = false)

    val sessionsOpening = mutableStateOf<SessionsOpening?>(null)
    private var sessionsOpeningJob: Job? = null
    internal var sessionsOpenTimeoutMs: Long = 12_000L

    private fun trackSessionsOpening(wd: String) {
        sessionsOpeningJob?.cancel()
        // re-listing the list already on screen (group edits, the desktop sidebar) is not a navigation
        if (sessionsDir.value == wd) { sessionsOpening.value = null; return }
        sessionsOpening.value = SessionsOpening(wd)
        sessionsOpeningJob = scope.launch {
            delay(sessionsOpenTimeoutMs)
            if (sessionsOpening.value?.dir == wd) sessionsOpening.value = SessionsOpening(wd, timedOut = true)
        }
    }

    private fun clearSessionsOpening() { sessionsOpeningJob?.cancel(); sessionsOpening.value = null }

    // ── #360 stage 2: managed session list ──────────────────────────────────────────────────────────────────

    /** Owner of a computer that advertised the managed list for at least one importable agent. */
    fun managedImportAvailable(): Boolean =
        managedCapable() && daemonManagedAgents.value.any { it in dev.ccpocket.app.ui.session.IMPORTABLE_AGENTS }

    /** The managed surface is owner-only: any other binding sends no managed frame and never waits for one. */
    private fun managedCapable(): Boolean =
        daemonManagedSessions.value && daemonManagedAgents.value.isNotEmpty() && paired.value?.role == BindingRole.OWNER

    /** Cache identity: the computer AND the project, so a revision is only ever compared within one computer. */
    private fun managedKey(workdir: String): String = "${paired.value?.accountId.orEmpty()}|${dev.ccpocket.app.ui.normalizedDirKey(workdir)}"

    /** Projects (by [managedKey]) that have NEVER read successfully on this link and whose last read failed: they show the
     *  daemon rows, without the first-read loading state, until a read succeeds. */
    private val managedFailed = HashSet<String>()
    /** Projects whose read must run once more when the running one lands (a re-list, push or mutation arrived meanwhile). */
    private val managedDirty = HashSet<String>()
    /** Projects whose first-read loading window ([managedLoadingMaxMs]) ran out: daemon rows show while the read goes on. */
    private val managedLoadingExpired = HashSet<String>()
    private val managedLoadingTimers = HashMap<String, Job>()
    /** The daemon rows last seen per project on this link — what a late read is merged with for a RECENT snapshot. */
    private val legacyByKey = HashMap<String, List<SessionSummary>>()
    private var managedAcceptedSeq = 0L
    /** Late accepted lists of projects that are not the listed one, by [managedKey] — dropped when that project is listed
     *  again (its own rows take over) and on retire. State, so a RECENT derive re-reads when one lands. */
    private val managedAcceptedByKey = androidx.compose.runtime.mutableStateMapOf<String, ManagedAccepted>()

    /** The late managed list of a non-listed project on this computer, if one landed after the project was left. */
    fun managedAcceptedFor(workdir: String): ManagedAccepted? =
        managedAcceptedByKey[managedKey(workdir)]?.takeIf { it.accountId == paired.value?.accountId }

    /** Take one member out of [workdir]'s managed list (the native transcript is untouched; it can be imported again).
     *  The daemon's durable reply re-reads the list; a lost reply is re-read the same way. */
    fun removeManagedMember(
        workdir: String,
        agent: AgentKind,
        sessionId: String,
        onResult: (dev.ccpocket.app.ui.session.RemoveResult) -> Unit = {},
    ) {
        val acct = paired.value?.accountId ?: return onResult(dev.ccpocket.app.ui.session.RemoveResult.Failure(dev.ccpocket.app.ui.session.ManagedSessionsError.DISCONNECTED))
        scope.launch {
            val result = RepoManagedSessionsGateway(this@PocketRepository)
                .remove(dev.ccpocket.app.ui.session.ManagedScope(acct, workdir), agent, sessionId)
            // removed on purpose: no longer "created here", so a stale list must not bring it back
            if (result == dev.ccpocket.app.ui.session.RemoveResult.Removed) managedSeenHere -= sessionId
            onResult(result)
        }
    }

    /** One fresh, complete read of [workdir]'s managed list: is ([agent], [sessionId]) a member? Null = could not read. */
    internal suspend fun readManagedMembership(computerId: String, workdir: String, agent: AgentKind, sessionId: String): Boolean? {
        if (!managedCapable() || paired.value?.accountId != computerId) return null
        val list = fetchManagedPages(computerId, workdir) ?: return null
        return list.items.any { it.agent == agent && it.sessionId == sessionId }
    }

    /** A managed member whose native record is gone: opening it would resume nothing. */
    fun isManagedMissing(s: SessionSummary): Boolean = s.managedRowKey() in managedMissing.value

    /** The listed project's daemon rows as they arrived — a RECENT snapshot taken while managed agents are held back. */
    internal fun listedDaemonRows(): List<SessionSummary> = legacySessions

    /** [sessions] = the listed project's daemon rows with READY agents swapped for its accepted managed list. Before the
     *  first read of this link + computer + project lands, managed agents wait ([managedListLoading]), for at most
     *  [managedLoadingMaxMs]. */
    private fun recomputeManagedSessions() {
        val dir = sessionsDir.value ?: run { managedListLoading.value = false; managedListStale.value = false; return }
        val capable = managedCapable()
        val key = managedKey(dir)
        legacyByKey[key] = legacySessions
        managedAcceptedByKey.remove(key) // listed again: its own live rows take over from a late read's snapshot
        val managed = if (capable) managedByDir[key] else null
        val awaiting = capable && managed == null && key !in managedFailed && key !in managedLoadingExpired
        if (awaiting) armManagedLoadingLimit(key)
        // The last accepted list is being kept because the latest read failed. A session created here after that read (its
        // registration may have failed, or simply can't be read back) or one running right now must not be hidden by a
        // list that can't know it — the daemon's own row for it stays.
        val stale = managed != null && key in managedStale
        val keep = if (!stale) emptySet() else legacySessions
            .filter { it.sessionId in managedSeenHere || it.sessionId == sessionKey.value || it.live || it.busy }
            .mapTo(HashSet()) { it.managedRowKey() }
        val merged = mergeManagedSessions(
            legacySessions, managed, if (capable) daemonManagedAgents.value else emptySet(), dir,
            awaitingFirstRead = awaiting, keepFromDaemon = keep,
        )
        for (row in merged.rows.take(100)) {
            if (row.observation?.readOnly != true) {
                noteProgress(row.sessionId, row.agent, row.progress)
                resultPositions().track(dir, row.agent ?: AgentKind.CLAUDE, row.sessionId, row.title,
                    row.progress, allowNew = false)
            }
        }
        saveHome()
        saveResults()
        replace(sessions, merged.rows)
        managedList.value = managed
        managedMissing.value = merged.missing
        managedAmbiguous.value = merged.ambiguous
        managedListLoading.value = merged.loading
        managedListStale.value = stale
    }

    /** Projects (by [managedKey]) showing their last accepted list because the latest read failed. */
    private val managedStale = HashSet<String>()

    /** One bounded loading window per project per link: when it ends the daemon rows show; the read itself continues. */
    private fun armManagedLoadingLimit(key: String) {
        if (managedLoadingTimers.containsKey(key)) return
        val gen = managedGen
        managedLoadingTimers[key] = scope.launch {
            kotlinx.coroutines.delay(managedLoadingMaxMs)
            if (gen != managedGen) return@launch
            managedLoadingExpired += key
            if (sessionsDir.value?.let { managedKey(it) } == key) recomputeManagedSessions()
        }
    }

    /** Every pending managed reply resolves as disconnected and later answers from before this point are dropped. */
    private fun retireManaged() {
        managedGen++
        val pending = managedPending.values.toList()
        managedPending.clear()
        pending.forEach { it.reply.complete(null) }
        managedFetches.values.forEach { it.cancel() }
        managedFetches.clear()
        managedLoadingTimers.values.forEach { it.cancel() }
        managedLoadingTimers.clear()
        managedByDir.clear()
        managedFailed.clear()
        managedDirty.clear()
        managedLoadingExpired.clear()
        legacyByKey.clear()
        managedAcceptedByKey.clear()
        // per link + computer too: what was created here, what was stale, which changes were awaited
        managedSeenHere.clear()
        managedOpeningNew = false
        managedStale.clear()
        managedTombstones.clear()
    }

    /**
     * Read [workdir]'s whole managed list, page by page, accepting it only when every page arrived for this very
     * connection + computer. A read already running for the project is never restarted — that would starve a daemon
     * slower than the re-list rate — it is marked dirty and runs exactly once more when it lands.
     */
    private fun refreshManagedList(workdir: String) {
        if (!managedCapable()) return
        val acct = paired.value?.accountId ?: return
        val key = managedKey(workdir)
        if (managedFetches[key]?.isActive == true) { managedDirty += key; return }
        val gen = managedGen
        managedFetches[key] = scope.launch {
            do {
                managedDirty -= key
                val collected = fetchManagedPages(acct, workdir)
                if (gen != managedGen || paired.value?.accountId != acct) return@launch
                acceptManagedRead(acct, key, workdir, collected)
            } while (key in managedDirty)
        }
    }

    /**
     * A finished read. Failed: a project that read successfully on this link keeps its accepted list (the contract's
     * "keep the previous display"); one that never did falls back to the daemon rows. Accepted for a project that is not
     * the listed one any more: published as [managedAccepted] so its RECENT snapshot can be rewritten.
     */
    private fun acceptManagedRead(acct: String, key: String, workdir: String, collected: ManagedProjectList?) {
        val held = managedByDir[key]
        if (collected == null) {
            if (held == null) managedFailed += key
            else managedStale += key // keep the last accepted list, and say it is the last result
        } else {
            managedFailed -= key
            managedStale -= key
            if (held == null || held.canonicalWorkdir != collected.canonicalWorkdir || (collected.revision ?: -1) >= (held.revision ?: -1)) {
                managedByDir[key] = collected
                val listed = sessionsDir.value
                val daemonRows = legacyByKey[key]
                if ((listed == null || managedKey(listed) != key) && daemonRows != null) {
                    val merged = mergeManagedSessions(daemonRows, collected, daemonManagedAgents.value, workdir)
                    val event = ManagedAccepted(acct, workdir, merged.rows, merged.missing, merged.ambiguous, ++managedAcceptedSeq)
                    managedAcceptedByKey[key] = event
                    managedAccepted.value = event
                }
            }
        }
        if (sessionsDir.value?.let { managedKey(it) == key } == true) recomputeManagedSessions()
    }

    /**
     * Every page of one all-agents list read, or null when any page failed. Only a page saying `complete = true` ends
     * the read (the flag defaults to false, so a reply that omits it is never "all read"); an incomplete page without a
     * cursor is a failed read. A cursor the daemon no longer honours (store revision moved on) restarts from page one,
     * dropping what the abandoned pass collected.
     */
    private suspend fun fetchManagedPages(acct: String, workdir: String): ManagedProjectList? {
        var cursor: String? = null
        var restarts = 0
        var pages = 0
        val items = ArrayList<dev.ccpocket.protocol.ManagedSessionEntry>()
        var head: dev.ccpocket.protocol.ManagedSessionsState? = null
        var statuses: List<dev.ccpocket.protocol.ManagedAgentStatus> = emptyList()
        while (pages++ < MANAGED_LIST_MAX_PAGES) {
            val o = managedCall(acct, workdir, agent = null, mutation = false, timeoutMs = managedListPageTimeoutMs) { rid -> managedListRequest(rid, workdir, cursor) }
            val f = (o as? ManagedCallOutcome.Reply)?.frame as? dev.ccpocket.protocol.ManagedSessionsState ?: return null
            if (f.error == dev.ccpocket.protocol.ManagedSessionErrors.CURSOR_INVALID && cursor != null && restarts++ < MANAGED_LIST_MAX_RESTARTS) {
                cursor = null; items.clear(); head = null; statuses = emptyList()
                continue
            }
            val agents = f.agents
            val page = f.items
            if (f.error != null || agents == null || page == null) return null
            val first = head
            if (first != null && first.canonicalWorkdir != f.canonicalWorkdir) return null
            if (first == null) head = f
            if (statuses.isEmpty()) statuses = agents
            items += page
            if (f.complete) {
                val h = head ?: f
                return ManagedProjectList(
                    workdir, h.canonicalWorkdir, h.revision,
                    statuses.filter(::managedStatusUsable), items.filter(::managedEntryUsable), h.readOnly,
                )
            }
            cursor = f.nextCursor ?: return null
        }
        return null // more pages than any bounded list can have: treat as a failed read
    }

    /** One page of the project-wide list: every managed agent in one order, continuing at [cursor]. */
    private fun managedListRequest(requestId: String, workdir: String, cursor: String?): Frame =
        ListManagedSessions(requestId = requestId, workdir = workdir, allAgents = true, cursor = cursor)

    /** Statuses and rows naming no agent (one this build cannot decode) are dropped — the client never guesses one. */
    private fun managedStatusUsable(s: dev.ccpocket.protocol.ManagedAgentStatus): Boolean = s.agent != null

    private fun managedEntryUsable(e: dev.ccpocket.protocol.ManagedSessionEntry): Boolean = e.agent != null

    /**
     * Send one managed.* request built around a fresh requestId and wait for its reply. Resolves [ManagedCallOutcome.Unsupported]
     * without sending when this link never advertised the capability (or [agent]), [ManagedCallOutcome.Disconnected] when
     * [computerId] is not the connected computer or the link drops/changes meanwhile, [ManagedCallOutcome.Timeout] when
     * nothing answers within [managedCallTimeoutMs].
     */
    internal suspend fun managedCall(
        computerId: String,
        workdir: String,
        agent: AgentKind?,
        mutation: Boolean = agent != null,
        timeoutMs: Long = managedCallTimeoutMs,
        build: (String) -> Frame,
    ): ManagedCallOutcome {
        if (!managedCapable() || (agent != null && agent !in daemonManagedAgents.value)) return ManagedCallOutcome.Unsupported
        if (paired.value?.accountId != computerId) return ManagedCallOutcome.Disconnected
        val requestId = "managed-${++managedSeq}-${epochMillis()}"
        val reply = kotlinx.coroutines.CompletableDeferred<Frame?>()
        managedPending[requestId] = ManagedPending(managedGen, workdir, mutation, reply)
        try {
            try {
                send(build(requestId))
            } catch (t: Throwable) {
                if (!reply.isCompleted) {
                    if (t is CancellationException && !kotlinx.coroutines.currentCoroutineContext()[Job]!!.isActive) throw t
                    return ManagedCallOutcome.Disconnected
                }
            }
            val frame = withTimeoutOrNull(timeoutMs) { reply.await() }
            if (frame != null) return ManagedCallOutcome.Reply(frame)
            if (reply.isCompleted) return ManagedCallOutcome.Disconnected
            // a change that got no answer may still have been committed daemon-side (the answer, or its push, got lost):
            // re-read the list so what the user sees converges on what the daemon actually holds
            if (mutation) {
                refreshManagedList(workdir)
                // a tombstone: if the answer does arrive later, it still counts as a change and triggers another read
                val now = epochMillis()
                managedTombstones.entries.removeAll { it.value.expiresAt < now }
                managedTombstones[requestId] = ManagedTombstone(managedGen, workdir, now + MANAGED_TOMBSTONE_MS)
            }
            return ManagedCallOutcome.Timeout
        } finally {
            // answered, timed out, failed or cancelled: this request never stays pending
            managedPending.remove(requestId)
        }
    }

    /** A change (enable / import / remove) whose answer did not arrive in time — kept briefly so a late answer still counts. */
    private class ManagedTombstone(val gen: Long, val workdir: String, val expiresAt: Long)
    private val managedTombstones = HashMap<String, ManagedTombstone>()

    private fun onManagedState(f: dev.ccpocket.protocol.ManagedSessionsState) {
        if (!managedCapable()) return
        val requestId = f.requestId
        if (requestId != null) {
            val p = managedPending.remove(requestId) ?: run {
                // a change that timed out on this link but did land after all: the list must catch up with it
                val late = managedTombstones.remove(requestId)
                if (late != null && late.gen == managedGen && late.expiresAt >= epochMillis() && f.error == null) refreshManagedList(late.workdir)
                return // otherwise: not ours, or an older link's
            }
            if (p.gen != managedGen) return
            p.reply.complete(f)
            // a durable change to the listed project: re-read its whole list (one project-wide order, all pages)
            if (p.mutation && f.error == null) resetHomeHistory()
            if (p.mutation && f.error == null && sessionsDir.value?.let { dev.ccpocket.app.ui.sameDirPath(it, p.workdir) } == true) {
                refreshManagedList(p.workdir)
            }
            return
        }
        // a push: only a signal. Re-read when it names the listed project with a newer revision than we hold.
        val dir = sessionsDir.value ?: return
        val named = f.canonicalWorkdir ?: f.workdir
        val held = managedByDir[managedKey(dir)]
        val ours = dev.ccpocket.app.ui.sameDirPath(named, dir) || (held?.canonicalWorkdir != null && held.canonicalWorkdir == f.canonicalWorkdir)
        if (!ours) return
        if (held != null && held.canonicalWorkdir == f.canonicalWorkdir && (f.revision ?: -1) <= (held.revision ?: -1)) return
        refreshManagedList(dir)
    }

    private fun onManagedDiscovered(f: dev.ccpocket.protocol.DiscoveredSessions) {
        val p = managedPending.remove(f.requestId) ?: return
        if (p.gen != managedGen) return
        p.reply.complete(f)
    }

    /** Fetch the cross-project archive (issue #202) — a multi-project scan on the daemon, so only ever on
     *  an explicit open/refresh, never on a timer. */
    fun listArchivedSessions() = scope.launch {
        archivedRefreshing.value = true
        runCatching { send(ListArchivedSessions) }.onFailure { archivedRefreshing.value = false }
    }

    /**
     * Archive or restore [sessionId] (issue #202). [fromArchiveView] MUST be set when the action originates
     * in the archive screen: without it the daemon answers with `Sessions(workdir)`, which would repoint the
     * client's listed directory to whatever project that row happened to belong to.
     */
    fun setSessionArchived(
        wd: String,
        sessionId: String,
        archived: Boolean,
        fromArchiveView: Boolean = false,
        title: String = "",
        running: Boolean = false,
    ) {
        scope.launch {
            runCatching { send(SetSessionArchived(wd, sessionId, archived, fromArchiveView)) }
            resetHomeHistory()
        }
        if (fromArchiveView) listArchivedSessions() // frames are ordered: the mutation lands before the list
        archiveToast.value = ArchiveToast(wd, sessionId, title, archived, running, epochMillis()).also { archiveTarget = it }
    }

    /** Pull-to-refresh spinner for the sessions list (mirrors [refreshing] for the project list). */
    val sessionsRefreshing = mutableStateOf(false)

    /** Re-scan a project's sessions with the pull-to-refresh spinner ([wd] defaults to the open list's dir). */
    fun refreshSessions(wd: String? = null) {
        val dir = wd ?: sessionsDir.value ?: return
        // #349: an EXPLICIT [wd] is the desktop sidebar refreshing a NON-current group, which deliberately
        // repoints the live listing to it (RepoDesktopModel.refresh snapshots the outgoing group first) —
        // a browse intent exactly like a project click. A null [wd] is the phone's pull-to-refresh on the
        // list already on screen, where recording it changes nothing the accept rule wasn't allowing.
        browseIntentDir = dir
        refreshWithSpinner(sessionsRefreshing, ListSessions(dir))
    }

    // Session groups (issue #119). Every mutation targets the currently-listed project ([sessionsDir]); the
    // daemon answers each by re-pushing that dir's Sessions frame, so [sessions]/[sessionGroups] refresh
    // themselves — no optimistic local edit.
    fun createGroup(name: String, wd: String? = null) {
        val dir = wd ?: sessionsDir.value ?: return
        if (name.isBlank()) return
        scope.launch { send(GroupCreate(dir, name.trim())) }
    }
    fun renameGroup(groupId: String, name: String, wd: String? = null) {
        val dir = wd ?: sessionsDir.value ?: return
        if (name.isBlank()) return
        scope.launch { send(GroupRename(dir, groupId, name.trim())) }
    }
    fun deleteGroup(groupId: String, wd: String? = null) {
        val dir = wd ?: sessionsDir.value ?: return
        scope.launch { send(GroupDelete(dir, groupId)) }
    }
    /** Move [sessionId] into [groupId], or out of any group when [groupId] is null. */
    fun assignGroup(sessionId: String, groupId: String?, wd: String? = null) {
        val dir = wd ?: sessionsDir.value ?: return
        scope.launch { send(GroupAssign(dir, sessionId, groupId)) }
    }

    /** Rename session [sessionId]'s title (issue #158) — the daemon lands claude's own `custom-title`
     *  record and answers with the re-pushed [Sessions] (same refresh contract as the group ops; no
     *  optimistic local edit), or a [PocketError] when the rename can't land (e.g. the session is live
     *  in another client). Gate the entry on [renameSupported]. */
    fun renameSession(sessionId: String, title: String, wd: String? = null) {
        val dir = wd ?: sessionsDir.value ?: return
        if (title.isBlank()) return
        renameTarget = sessionId // key a rename_failed answer back to the asking row
        renameError.value = null // a fresh attempt clears the previous refusal
        scope.launch { send(RenameSession(dir, sessionId, title.trim())) }
    }

    /** Dismiss the inline rename-refusal feedback (Esc on the sidebar's rename row). */
    fun dismissRenameError() { renameError.value = null }

    // ── session rewind / fork actions (issue #282) ─────────────────────────────────────────────────

    /** May [item] offer the rewind/fork entry at all? Three conditions, none of them a version number:
     *  the row carries transcript coordinates (only a #282-aware daemon replaying a Claude transcript
     *  sends those), the session is Claude, and nothing is in flight — cutting history under a running
     *  turn is exactly what the daemon refuses, so the entry is shown disabled rather than firing a
     *  frame that can only come back as `not_idle`. */
    fun canRewind(item: ChatItem.User): Boolean =
        item.seq != null && item.uuid != null && !item.pending &&
            (sessionAgent.value ?: AgentKind.CLAUDE) == AgentKind.CLAUDE

    /** True when the entry must be shown but greyed out, with the "stop the current turn first" note. */
    fun rewindBlockedByTurn(): Boolean = streaming.value

    /** Step 1 of the gesture: open the confirmation sheet and ask the daemon what the cut would cost.
     *  Never cuts anything — [confirmRewind] is the only path that does. */
    fun startRewind(item: ChatItem.User, mode: String) {
        val seq = item.seq ?: return
        val uuid = item.uuid ?: return
        val convo = convoId.value ?: return
        rewindError.value = null
        rewindSheet.value = RewindSheet(RewindTarget(convo, seq, uuid, item.text, mode))
        scope.launch { send(RewindSession(convo, seq, uuid, mode, dryRun = true)) }
    }

    /** Step 2: the person read the numbers and tapped through. */
    fun confirmRewind() {
        val sheet = rewindSheet.value ?: return
        if (sheet.submitting) return // a double tap must not send two cuts
        val convo = convoId.value ?: return
        rewindSheet.value = sheet.copy(submitting = true)
        val t = sheet.target
        useFeature(if (t.mode == RewindMode.FORK) ProductFeature.SESSION_FORK else ProductFeature.SESSION_REWIND)
        rewindAwaiting = t
        scope.launch { send(RewindSession(convo, t.seq, t.uuid, t.mode, dryRun = false)) }
    }

    /** Dismiss the sheet. A cut already on the wire is NOT cancelled — nothing can recall it — so the
     *  pending answer is left armed and still lands its lineage + prefill. */
    fun cancelRewind() { rewindSheet.value = null }
    /** Whether ([wd], [resumeId]) names the conversation the chat is ALREADY showing (issue #235). Demands a
     *  materialized identity on both sides: a brand-new open (resumeId == null) has none, so it must never
     *  fold into "already open" just because the workdir agrees — that would make ⌘N in the current project
     *  a permanent no-op. [convoId] (not [sessionKey] alone) is what proves a chat is open: sessionKey
     *  deliberately survives [backToBrowse] as the draft key. Workdir compared under the shared [sameDirPath]
     *  identity, so the daemon's absolute cwd and a raw `~/…` request (or a trailing separator) still name
     *  the same directory. */
    private fun alreadyOpen(wd: String, resumeId: String?): Boolean =
        resumeId != null && convoId.value != null && sessionKey.value == resumeId && sameDirPath(workdir.value, wd)

    /** Whether an open for the SAME target is already on the wire (issue #235). Keyed on the target's
     *  identity only — not the whole [OpenAttempt] — because a second click is a duplicate however the row
     *  spells the workdir or whatever title/flags the list happens to carry by then. */
    private fun openInFlightFor(wd: String, resumeId: String?): Boolean =
        openInFlight?.let { it.resumeId == resumeId && sameDirPath(it.wd, wd) } == true

    // startMode defaults to the persisted default mode (mirrors effort), so tapping a session straight from
    // the list applies it too — not just the new-session picker.
    /** @return whether this request was actually sent — false means it was refused as a duplicate (#235). */
    fun openSession(
        wd: String,
        resumeId: String? = null,
        startMode: PermissionMode = defaultMode.value,
        title: String? = null,
        // null means the caller has no backend provenance (old deep link / old daemon). An explicit
        // list-row agent must outrank a stale SessionParams value persisted by a previous App version.
        agent: AgentKind? = null,
        startPermissionMode: String? = defaultPermissionMode.value,
        // issue #199: a model picked in the new-session step, for THIS session only. Null = the usual
        // ladder (an existing session's remembered nullable value; a NEW session's per-agent Settings
        // default). Deliberately not persisted anywhere: the pick is part of creating one session, not a
        // new default.
        startModel: String? = null,
        // issue #333: the backend-native agent preset chosen in the new-session step (dsh). NEW SESSIONS
        // ONLY — it is dropped below when [resumeId] is set, because the backend locks a session's preset
        // the moment it produces output and sending it on a resume would be a request that can only be
        // refused. Like [startModel] it is deliberately not persisted: it belongs to creating ONE session.
        startAgentPreset: String? = null,
    ): Boolean {
        // #363: resolve NEW-session defaults at the accepted click, before runOpen can be queued.
        // Null is a resolved CLI-default model too; neither dispatch nor Retry may read newer Settings.
        // Resumes keep their existing saved-session/default ladder in runOpen.
        val newAgent = if (resumeId == null) agent ?: sessionDefaultAgent else null
        val newModel = if (newAgent != null) {
            compatibleModelForAgent(newAgent, startModel)
                ?: compatibleModelForAgent(newAgent, defaultModelFor(newAgent))
        } else startModel
        return beginOpen(OpenAttempt(wd, resumeId, startMode, title, newAgent ?: agent, startPermissionMode, newModel, startAgentPreset))
    }

    private fun beginOpen(attempt: OpenAttempt): Boolean {
        if (daemonControlsBlocked) return false
        val (wd, resumeId, _, _, agent) = attempt
        // Gate the EFFECTIVE agent (the same ladder openAgent resolves below: explicit row value, then the
        // remembered backend, then the default) rather than only the caller's seed. This is synchronous like
        // the idempotence refusals below: unsupported ZCode never clears the current chat, flips opening
        // state or reaches the wire.
        // sessionDefaultAgent (NOT the raw preference): an unsupported persisted default must degrade to
        // a Claude open like it always did, not silently refuse the tap (PR #296 re-review) — the hard
        // supportsAgent refusal below is for EXPLICIT asks the daemon can't serve, not for the fallback.
        val targetAgent = agent ?: resumeId?.let { sessionParams[it]?.agent } ?: sessionDefaultAgent
        if (!supportsAgent(targetAgent)) return false
        // #235: the two refusals, both decided SYNCHRONOUSLY — the defect they fix is two clicks landing in
        // the same frame, so any check that only ran inside the coroutine below was already too late.
        //  (a) the same target is in flight: a second OpenSession restarts the very session the first is
        //      about to land (observed: a resume re-Closed+re-Opened ~600ms after it landed, new convo).
        //  (b) it IS the open conversation: the CloseSession+OpenSession pair below would tear down and
        //      rebuild a session the user is looking at, blanking the transcript and the composer.
        // A DIFFERENT target still goes through — latest-wins switching is unchanged (#165), and the losing
        // open's late SessionLive is still refused by the #219 identity guard.
        if (openInFlightFor(wd, resumeId) || alreadyOpen(wd, resumeId)) return false
        if (newTaskStarting.value && newTaskFiles.isNotEmpty()) clearFileUploads()
        // #311: a session can never be in a split column AND the focused chat at once. Focusing one that
        // IS in a column therefore means promote it — whatever the gesture was (sidebar click, promotion,
        // push tap, deep link), because they all funnel through here. The column must let go BEFORE the
        // OpenSession goes out: otherwise SidePanes.claimsSessionLive still recognises the answer as that
        // column's, the focused area's open is never answered, and the click ends in "open failed" with a
        // Retry that fails the same way forever. Synchronous, and placed AFTER the two refusals above so
        // an idempotent no-op click never tears a column down.
        if (resumeId != null) sidePanes.releaseToFocus(resumeId)
        sessionNavigationFenced = false // an explicit tap/push is the only way out of #226's browse fence
        openInFlight = attempt
        lastOpenAttempt = attempt
        opening.value = true // held until the daemon answers (SessionLive/PocketError) — 8s net below
        openTimedOut.value = false
        cancelOpenDiagnostic()
        ProductFeatures.used(ProductFeature.SESSION_VIEW, productDimensions())
        openObservation = SessionOpenObservation(productDimensions())
        openDiagnostic = openObservation?.trace
        latestDiagnosticId.value = openObservation?.context?.traceId
        val gen = ++openGen // ties the 8s safety net below to THIS open — a quick second open isn't cleared by the first one's timer
        openJob?.cancel() // a different target supersedes even a worker suspended before dispatch
        val job = scope.launch(start = CoroutineStart.LAZY) { runOpen(attempt, gen) }
        openJob = job
        job.start()
        return true
    }

    /** Re-send the open that just failed (issue #235) — the desktop's open-failed pane's retry. Replays the
     *  SAME request, so a retry can never land under different flags than the click that failed. */
    fun retryOpen(): Boolean {
        val a = lastOpenAttempt ?: return false
        return beginOpen(a)
    }

    /** The state switch + send of one accepted [openSession]. Split out only so the claim above stays
     *  synchronous; everything here runs on [scope] exactly as it always did. */
    private suspend fun runOpen(attempt: OpenAttempt, gen: Int) {
        if (gen != openGen) return // disconnect/demote/back may win before this queued worker gets CPU
        val (wd, resumeId, startMode, title, agent, startPermissionMode, startModel, startAgentPreset) = attempt
        clearPromptLifecycleState() // every prompt marker/deadline belongs to the previous conversation
        sessionDegraded.value = false; degradedSendArmed = false // per-session — SessionLive re-announces the truth
        abandonVoice() // #266: a capture in flight belongs to the session we're leaving — never carry it into the next
        // Reclaim the current session ONLY if it's idle (or a read-only observe): a RUNNING turn stays
        // alive in the background — same rule as backToBrowse. Desktop switches sessions directly
        // (sidebar click → here, no backToBrowse in between), so an unconditional close was killing
        // the previous session's in-flight work on every switch. Switching back later resumes by
        // sessionId and reattaches the still-live conversation (registry live-match), no fork.
        convoId.value?.let { if (observing.value || !streaming.value) send(CloseSession(it)) }
        if (gen != openGen) return // the close send can suspend while a newer navigation decision wins
        // the conversation boundary the transcript itself defines (rows + echo arming + thinking clock +
        // streaming), instead of the hand-rolled subset that used to live here: that subset left the
        // half-open thinking block and the streaming flag of the session we are LEAVING armed, so the next
        // session's first tool call could stamp a duration onto a block from a different conversation.
        stashHistory() // the conversation we are leaving parks its replayed rows + cursor for a fast way back
        transcript.reset()
        convoId.value = null
        resetHistoryPaging() // #147: a fresh open replays in full — a stale cursor must not ask for a delta
        // …unless we left this very session recently: its cached rows paint now, and their cursor (picked up by
        // lastEventSeqFor below) asks the daemon only for what was appended since. The reply settles them —
        // a delta appends, a full window replaces (ChatTranscript.mergeHistory) — so a miss and a hit end on
        // the same rows. Taken, not copied: leaving this session again stores the fresher snapshot.
        resumeId?.let { sid -> historyCacheIdentity()?.let { sessionCache.take(SessionHistoryCache.Key(it, sid)) } }?.let { hit ->
            transcript.showCached(hit.rows)
            historyRows = hit.rows; historySeq = hit.lastSeq; historySeqSession = resumeId
            historyFirstSeq = hit.firstSeq; historyHasMore.value = hit.hasMore
        }
        managedPriorSessionId = sessionKey.value // #360: a late echo of the session we are leaving must not pose as the new one
        sessionKey.value = resumeId // durable draft key known immediately on resume; null for a brand-new session
        managedOpeningNew = resumeId == null // #360: only a brand-new session's announce counts as "created here"
        // #219: a brand-new session's SessionLive has no sessionId to recognize it by — arm the workdir
        // match instead. A resume open disarms any stale marker: its answer is pinned by sessionKey above.
        pendingNewOpenWd = if (resumeId == null) wd else null
        composerEpoch.value++ // a REAL context switch — composers re-init from the target's draft (#29/#88); identity flips don't
        terminalEntries.clear(); terminalBusy.value = false // the quick-terminal scrollback is per-session
        changedFiles.clear(); changedFilesLoading.value = false; closeFileViewer() // changed-files view is per-session too
        resetFileBrowser() // …as is the 全部 视角 (another workdir = another tree)
        clearGitState() // …and so is the Git panel (#280/#281)
        streaming.value = false // the previous session's in-flight turn must not leak the ■ button
        turnStartMark = null // …nor stamp its send time onto this session's TurnEnded duration / stop-refill window
        clearAskQueue()
        limitOffer.value = null; limitConfirmed.value = null // the auto-continue offer belongs to the session that hit the limit (#137)
        repairOffer.value = null; repairProgress.value = null // the dsh repair offer belongs to the crashed session
        chatTitle.value = title // resumed sessions carry their list title; new sessions fill in from the first prompt
        autoFocusComposer.value = resumeId == null // a just-created session opens on an empty composer — pop the keyboard right away
        // restore the session's last-known launch flags: shows the right badge immediately (no default flash)
        // AND relaunches under them if the daemon closed the process while we were away. A live session's
        // reattach SessionLive still wins as the source of truth right after.
        val saved = resumeId?.let { sessionParams[it] }
        // Mode intentionally ignores the session's remembered value: resuming applies the caller's mode
        // (default = the persisted Settings mode), so "continue here" honors what Settings says instead of
        // silently reviving a stale per-session mode (issue #50). Model/effort/agent still restore per-session.
        val openMode = startMode
        val openAgent = agent ?: saved?.agent ?: sessionDefaultAgent // same degrade-to-Claude ladder as the gate above
        val openPermissionMode =
            startPermissionMode?.takeIf { openAgent == AgentKind.CLAUDE && it == CLAUDE_PERMISSION_MODE_AUTO }
        // Each backend seeds from its own persisted default. The compatibility guard is the final defence against
        // an old/corrupt preference crossing agent families; null means that CLI chooses its configured default.
        // the saved model is restored verbatim: a bare alias ("opus") follows whatever the installed CLI
        // resolves it to today, a full id was the user's explicit pin and stays exactly that
        val savedModel = saved?.model
        // an explicit new-session pick (issue #199) leads: it was made for THIS open, so it outranks both
        // the session's remembered model and the Settings default. Same compatibility guard as the rest.
        val openModel = compatibleModelForAgent(openAgent, startModel)
            ?: compatibleModelForAgent(openAgent, savedModel)
            // #237 adds Codex defaults for NEW sessions only. Every other backend keeps the pre-#237
            // resume behavior: a missing/null local row falls through to its Settings default. In
            // particular, changing that fallback for Claude would be an unrelated behavioral regression.
            // New-session defaults (including null) were already resolved into the attempt at the click.
            ?: if (resumeId != null && openAgent != AgentKind.CODEX) {
                compatibleModelForAgent(openAgent, defaultModelFor(openAgent))
            } else {
                null
        }
        val knownEfforts = supportedReasoningEfforts(openAgent, openModel, targetWorkdir = wd)
        // Same boundary for effort. A Codex resume never inherits a newly-selected default, while Claude
        // and the other existing backends retain their historical null/missing-row fallback.
        val requestedEffort = saved?.effort ?: if (resumeId == null || openAgent != AgentKind.CODEX) {
            defaultEffortFor(openAgent)
        } else {
            null
        }
        val openEffort = requestedEffort.takeIf { candidate ->
            candidate == null || knownEfforts == null || candidate in knownEfforts
        }
        val openServiceTier = launchServiceTier(openAgent, openModel, wd, resumeId)
        // UNKNOWN is not UNSUPPORTED: a cold open can precede the first ModelsList reply. The optional
        // field is safe for old peers to ignore; the UI still requires an explicit advertisement and
        // SessionLive remains authoritative about what the daemon actually applied.
        val openThinking = thinkingForSession(resumeId, openAgent)
        mode.value = openMode; permissionMode.value = openPermissionMode; allowRules.clear()
        model.value = openModel; effort.value = openEffort; serviceTier.value = openServiceTier; contextUsed.value = null // reconciled by SessionLive
        thinking.value = openThinking
        sessionAgent.value = openAgent // optimistic; SessionLive corrects from daemon truth
        // Pre-fetch OpenCode model list so the picker has it ready when the user opens it,
        // rather than only fetching on picker-open (SessionSheets.kt ModelPicker LaunchedEffect).
        fetchModels(openAgent, targetWorkdir = wd) // for the directory being opened — the previous session's is history
        clearBackgroundJobs()
        Telemetry.track(TelEvent.SessionOpened, mapOf(TelKey.Resume to if (resumeId != null) 1 else 0,
            TelKey.Backend to openAgent.name.lowercase()) + demoTag()) // resume=0 + backend = which agent a NEW session picked
        // lastEventSeq = 0 (never null, via lastEventSeqFor after the reset above): full replay, but it
        // declares this client delta-capable so an observe view tails with deltas (issue #147). A cache hit
        // above is the one exception: it echoes the cached cursor and gets the delta.
        if (gen != openGen) return
        openDispatchedGen = gen // the matching SessionLive may own the view from here
        // Built ONCE and held: the auto-resend below replays these exact bytes. Re-deriving the request
        // down there could land it under different flags than the one that went unanswered — including a
        // different lastEventSeq, which is what decides full replay vs delta.
        val request = OpenSession(
            wd,
            resumeId,
            model = openModel,
            mode = openMode,
            effort = openEffort,
            agent = openAgent,
            lastEventSeq = lastEventSeqFor(resumeId),
            permissionMode = openPermissionMode,
            serviceTier = openServiceTier,
            thinking = openThinking,
            // #333, NEW sessions only: a resume's preset is already fixed on the backend, and asking to
            // change it is a request that can only be refused. Gating it HERE (rather than at the picker)
            // means every caller — deep link, push tap, retry replay — inherits the same rule.
            agentPreset = startAgentPreset?.takeIf { resumeId == null },
            diagnostic = openObservation?.takeIf { daemonDiagnostics && paired.value?.role == BindingRole.OWNER && !demoMode.value }
                ?.also { it.requested = true }?.context,
        )
        openDiagnostic?.stage(DiagnosticStage.QUEUE)
        // what had come down the link before this request went out: the deadline below compares against it
        // (SLOW-LINK-RESILIENCE 3.2). A local — it belongs to this open and dies with it.
        val downlinkAtSend = downlinkFrames()
        send(request)
        openObservation?.takeIf { it.requested }?.let { observation ->
            historyDiagnosticDeadline = scope.launch {
                delay(15_000)
                if (openObservation === observation && observation.negotiated) observation.fail(ProductResult.TIMEOUT, ErrorCode.TIMEOUT,
                    if (observation.awaitingLayout) DiagnosticStage.LAYOUT else DiagnosticStage.WAIT)
            }
        }
        openDiagnostic?.stage(DiagnosticStage.WAIT)
        delay(SESSION_OPEN_TIMEOUT_MS) // safety: clear if the daemon never answers (matches `switching`)
        // Answered, superseded or abandoned — the terminal path that did it already released everything.
        // (A landing SessionLive cancels openJob outright, so this is belt-and-braces.)
        if (gen != openGen || !opening.value) return
        // #340: the deadline stops being a blind verdict here. Saying "the computer didn't respond" in
        // BOTH of the worlds below is what made the field report unfixable from a screenshot.
        //
        // (1) The link is not Ready: nothing we sent could have arrived, and nothing we resend will
        //     either. Fail now and name the LINK — the phase machinery already owns retry/backoff.
        if (phase.value != ConnPhase.Ready) return failOpen(OpenFailure.LINK, retried = false)
        // (2) The link claims Ready, yet NOTHING has come down it since the request went out — not this
        //     open's answer, not the answer to any poll sent meanwhile. Frames arrive in order, so either a
        //     big frame is still crossing a lossy link with everything else queued behind it, or the link is
        //     a zombie that swallows whatever we send. A replay helps in neither world: it queues behind the
        //     same frame (and has the daemon read and send the same window again), or it is swallowed too,
        //     while the silence watchdog rebuilds a zombie on its own. So no replay: give the answer in
        //     flight the rest of a 20s budget, then name the LINK (SLOW-LINK-RESILIENCE 3.2).
        if (downlinkFrames() == downlinkAtSend) {
            delay(SESSION_OPEN_SILENT_LINK_TIMEOUT_MS)
            if (gen != openGen || !opening.value) return
            return failOpen(OpenFailure.LINK, retried = false)
        }
        // (3) The link claims Ready and HAS been carrying the daemon's answers, just not this one — so the
        //     open may merely have been slow: a big transcript on the far side, a loaded daemon, a relay
        //     hiccup that ate one frame. Replay the SAME request once, SILENTLY: `opening` stays raised and
        //     nothing on screen moves, so the user never learns a retry happened unless it too fails.
        //
        //     RESUMES ONLY. A brand-new open is NOT idempotent on the daemon: SessionRegistry live-matches
        //     an incoming open on its resumeId, so a second `resumeId == null` request skips that block
        //     entirely and falls through to the cold path, which mints a fresh UUID and a SECOND
        //     Conversation. The phone then binds whichever announce lands first and the identity guard
        //     silently drops the other — one session on screen, two agents on the computer. That is the
        //     historic "redundant session / fork" failure class (a variant of it was fixed in v1.2.0), and
        //     a silent auto-resend would rebuild it by hand. #340's own boundary is "opening an EXISTING
        //     session" anyway, so a new open fails straight through with retried=0.
        if (resumeId == null) return failOpen(OpenFailure.COMPUTER, retried = false)
        openDiagnostic?.retry()
        openDiagnostic?.stage(DiagnosticStage.QUEUE)
        send(request)
        delay(SESSION_OPEN_RETRY_TIMEOUT_MS)
        if (gen != openGen || !opening.value) return
        failOpen(OpenFailure.COMPUTER, retried = true)
    }

    /** One open's terminal failure: release every claim it held, raise the banner for [reason], and file
     *  the single telemetry event (issue #340). Callers re-check generation/`opening` first, so this only
     *  ever runs for an open that nothing answered. */
    private fun failOpen(reason: OpenFailure, retried: Boolean) {
        openObservation?.fail(ProductResult.TIMEOUT, ErrorCode.TIMEOUT,
            if (reason == OpenFailure.LINK) DiagnosticStage.CONNECT else DiagnosticStage.ATTACH)
        openDiagnostic?.finish(Outcome.TIMEOUT,
            if (reason == OpenFailure.LINK) DiagnosticStage.CONNECT else DiagnosticStage.ATTACH,
            ErrorCode.TIMEOUT, metrics = SafeMetrics(resultQuality = ResultQuality.UNKNOWN))
        openDiagnostic = null
        openJob = null
        opening.value = false
        // …and release the router too (issue #165): a switch that never landed must fall back to the
        // session list rather than strand the user on a chat that will never fill
        switchingSession.value = false
        openTimedOutReason.value = reason // written BEFORE the flag the UI reads it under
        openTimedOut.value = true // surfaced as a slim banner instead of the old silent spinner reset (issue #41)
        pendingNewOpenWd = null // #219: the open is dead — a later background announce must not claim it
        managedOpeningNew = false // #360: a dead open never marks a later announce as "created here"
        openInFlight = null // #235: …and the claim dies with it, so the same row can be clicked again
        // Fired exactly where the banner floats up — so the count is banners the user SAW, not deadlines
        // armed. Until now this whole path was unattributable: every failure looked the same in Firebase.
        Telemetry.track(
            TelEvent.SessionOpenTimeout,
            mapOf(
                TelKey.Link to if (reason == OpenFailure.LINK) "down" else "ready",
                TelKey.Retried to if (retried) 1 else 0,
            ) + demoTag(),
        )
    }

    fun hasReadyImages() = pendingImages.any { it.state == ImgState.Ready }

    /** Stage picked photos: show each as Compressing, downscale/compress off-thread, then budget them. */
    fun attachImages(raw: List<ByteArray>) {
        if (raw.isNotEmpty() && pendingImages.size < MAX_IMAGES) voiceDowngrade(VoiceDowngrade.ComposerChanged)
        stageImages(raw, pendingImages)
    }

    private fun stageImages(raw: List<ByteArray>, images: MutableList<PendingImage>) {
        val room = MAX_IMAGES - images.size
        if (room <= 0) return
        raw.take(room).forEach { original ->
            val id = pendingIdSeq++
            images.add(PendingImage(id, original, ImgState.Compressing))
            scope.launch {
                val compressed = withContext(Dispatchers.Default) { compressImage(original, IMG_MAX_DIM, IMG_MAX_BYTES) }
                val i = images.indexOfFirst { it.id == id }
                if (i >= 0) {
                    images[i] = PendingImage(id, compressed, ImgState.Ready)
                    revalidatePending(images)
                }
            }
        }
    }

    fun removePendingImage(id: Long) {
        pendingImages.removeAll { it.id == id }
        revalidatePending(pendingImages) // freeing budget may let a previously-rejected photo back in
    }

    // ── file uploads into the workspace inbox (issue #90) ────────────────────────────────────

    /** Any staged file still moving? The send button waits (design: spinner) until uploads settle. */
    fun uploadsBusy() = pendingFiles.any { it.state == FileUpState.Uploading || it.state == FileUpState.Queued }

    /** A staged photo is still being downscaled — [sendPrompt] holds the send (keeping text and photo) until it
     *  is Ready, so a composer must show Send as waiting, exactly as it does for [uploadsBusy]. */
    fun imagesCompressing() = pendingImages.any { it.state == ImgState.Compressing }

    fun hasLandedFiles() = pendingFiles.any { it.state == FileUpState.Landed && it.path != null }

    /** Stage picked files: over-cap picks fail immediately (nothing to stream); the rest queue and
     *  upload ONE at a time — chunks of a 200 MB file must not starve asks/heartbeats on the socket. */
    fun attachFiles(picked: List<PickedFile>) {
        if (picked.isNotEmpty() && pendingFiles.size < MAX_FILES) voiceDowngrade(VoiceDowngrade.ComposerChanged)
        stageFiles(picked, pendingFiles)
        pumpFileUploads()
    }

    private fun stageFiles(picked: List<PickedFile>, files: MutableList<PendingFile>) {
        val room = MAX_FILES - files.size
        picked.take(room.coerceAtLeast(0)).forEach { p ->
            val id = pendingIdSeq++
            val tooBig = p.size > MAX_UPLOAD_BYTES || p.bytes.size > MAX_UPLOAD_BYTES
            val unreadable = !tooBig && p.bytes.isEmpty() && p.size > 0 // picker couldn't load it
            files.add(
                when {
                    tooBig -> PendingFile(id, p.name, p.size, ByteArray(0), p.mediaType, FileUpState.Failed, error = "larger than 200 MB")
                    unreadable -> PendingFile(id, p.name, p.size, ByteArray(0), p.mediaType, FileUpState.Failed, error = "couldn't read the file")
                    else -> PendingFile(id, p.name, p.bytes.size.toLong(), p.bytes, p.mediaType, FileUpState.Queued, localUri = p.localUri)
                },
            )
        }
    }

    fun removePendingFile(id: Long) {
        val i = pendingFiles.indexOfFirst { it.id == id }
        if (i < 0) return
        val p = pendingFiles[i]
        if (p.state == FileUpState.Uploading) {
            fileUploadJob?.cancel()
            fileAckDeadline?.cancel()
            val c = convoId.value
            val cap = p.captureId
            if (c != null && cap != null) scope.launch { runCatching { send(FileUploadCancel(c, cap)) } }
        }
        pendingFiles.removeAt(i)
        pumpFileUploads()
    }

    fun retryPendingFile(id: Long) {
        val i = pendingFiles.indexOfFirst { it.id == id }
        if (i < 0) return
        val p = pendingFiles[i]
        if (p.state != FileUpState.Failed) return
        if (p.bytes.isEmpty() && p.size > 0) return // over-cap pick — nothing retained to re-stream
        pendingFiles[i] = p.copy(state = FileUpState.Queued, error = null, progress = 0f, captureId = null)
        pumpFileUploads()
    }

    /** Start the next queued upload if none is in flight. Chunks the RAW bytes and base64s each
     *  chunk independently — the daemon streams chunks to disk as they arrive, so every chunk must
     *  decode on its own (unlike audio, which re-joins the base64 string before decoding once). */
    @OptIn(ExperimentalEncodingApi::class)
    private fun pumpFileUploads() {
        if (pendingFiles.any { it.state == FileUpState.Uploading }) return
        // The first turn is atomic. A failed upload aborts the batch before streaming its siblings.
        if (newTaskStarting.value && pendingFiles.any { it.state == FileUpState.Failed }) return
        val i = pendingFiles.indexOfFirst { it.state == FileUpState.Queued }
        if (i < 0) return
        val f = pendingFiles[i]
        val c = convoId.value
        if (c == null) {
            pendingFiles[i] = f.copy(state = FileUpState.Failed, error = "no live session")
            return
        }
        val capId = randomCaptureId()
        pendingFiles[i] = f.copy(state = FileUpState.Uploading, captureId = capId, progress = 0f)
        uploadAcked.value = 0
        uploadProgressSeen = false
        uploadSendDone = false
        fileAckDeadline?.cancel()
        fileUploadJob = scope.launch {
            val total = f.bytes.size
            val parts = fileChunkParts(total)
            // A daemon that sends FileUploadProgress is paced: at most FILE_UPLOAD_WINDOW chunks may be ahead
            // of what the computer has written. send() only QUEUES a frame, so without pacing the loop "finishes"
            // while tens of MB of a video still wait in the outbox — that is what used to trip the receipt
            // deadline on every large upload. A daemon that never answers within FILE_UPLOAD_PROBE_MS predates
            // the receipts: stream unpaced and give the receipt a size-scaled deadline instead.
            var legacy = false
            try {
                for (idx in 0 until parts) {
                    if (!legacy && idx - uploadAcked.value >= FILE_UPLOAD_WINDOW) {
                        val budget = if (uploadProgressSeen) FILE_UPLOAD_STALL_MS else FILE_UPLOAD_PROBE_MS
                        val caughtUp = withTimeoutOrNull(budget) { uploadAcked.first { idx - it < FILE_UPLOAD_WINDOW } }
                        if (caughtUp == null) {
                            if (uploadProgressSeen) {
                                failFileUpload(capId, "upload stalled — check the connection and retry")
                                return@launch
                            }
                            legacy = true
                        }
                    }
                    val from = idx * FILE_CHUNK_RAW
                    val to = minOf(from + FILE_CHUNK_RAW, total)
                    val b64 = if (to > from) Base64.Default.encode(f.bytes.copyOfRange(from, to)) else ""
                    send(
                        FileChunk(
                            c, capId, idx, last = idx == parts - 1,
                            name = f.name, mediaType = f.mediaType, base64 = b64,
                            totalBytes = if (idx == 0) total.toLong() else 0,
                        ),
                    )
                    // with receipts the bar shows what the COMPUTER has (onFileUploadProgress); queued ≠ sent
                    if (!uploadProgressSeen) updateFile(capId) { it.copy(progress = (idx + 1).toFloat() / parts * if (legacy) 1f else 0.1f) }
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                failFileUpload(capId, "connection lost — retry")
                return@launch
            }
            uploadSendDone = true
            armFileAckDeadline(capId, if (uploadProgressSeen) FILE_UPLOAD_STALL_MS else fileAckFallbackMs(total.toLong()))
        }
    }

    /** The receipt guard. With progress receipts it is a NO-PROGRESS window, re-armed by every receipt; without
     *  them it spans the whole remaining transfer ([fileAckFallbackMs]). An old daemon that can't decode the
     *  chunk frames silently drops them (the wire's forward-compat contract) — this deadline is the ONLY thing
     *  distinguishing that from success, same idea as the changed-files guard. */
    private fun armFileAckDeadline(capId: String, timeoutMs: Long) {
        fileAckDeadline?.cancel()
        fileAckDeadline = scope.launch {
            delay(timeoutMs)
            failFileUpload(
                capId,
                if (uploadProgressSeen) "upload stalled — check the connection and retry"
                else "no reply from the computer — its cc-pocket may be too old for file upload",
            )
        }
    }

    private fun onFileUploadProgress(p: FileUploadProgress) {
        val f = pendingFiles.firstOrNull { it.captureId == p.captureId && it.state == FileUpState.Uploading } ?: return
        uploadProgressSeen = true
        if (p.receivedChunks > uploadAcked.value) uploadAcked.value = p.receivedChunks
        val total = f.bytes.size.toLong().coerceAtLeast(1)
        updateFile(p.captureId) { it.copy(progress = (p.receivedBytes.toFloat() / total).coerceIn(0f, 1f)) }
        if (uploadSendDone) armFileAckDeadline(p.captureId, FILE_UPLOAD_STALL_MS)
    }

    private fun updateFile(capId: String, f: (PendingFile) -> PendingFile) {
        val i = pendingFiles.indexOfFirst { it.captureId == capId }
        if (i >= 0) pendingFiles[i] = f(pendingFiles[i])
    }

    private fun failFileUpload(capId: String, error: String) {
        val i = pendingFiles.indexOfFirst { it.captureId == capId && it.state == FileUpState.Uploading }
        if (i < 0) return
        pendingFiles[i] = pendingFiles[i].copy(state = FileUpState.Failed, error = error)
        pumpFileUploads()
    }

    private fun onFileUploaded(f: FileUploaded) {
        val i = pendingFiles.indexOfFirst { it.captureId == f.captureId }
        if (i < 0) return // superseded / cancelled / already consumed by a send
        fileAckDeadline?.cancel()
        val p = pendingFiles[i]
        pendingFiles[i] = if (f.ok && f.path != null) {
            // bytes are on the computer's disk now — drop our copy (a 200 MB hold matters on a phone)
            p.copy(state = FileUpState.Landed, progress = 1f, path = f.path, landedName = f.name ?: p.name, bytes = ByteArray(0))
        } else {
            p.copy(state = FileUpState.Failed, error = f.error ?: "upload failed")
        }
        pumpFileUploads()
    }

    /** Session teardown/switch: kill the loop + receipts and drop staged files (their landed copies
     *  stay in the old session's inbox — harmless, swept by nothing on purpose: the user sent none). */
    private fun clearFileUploads() {
        fileUploadJob?.cancel(); fileUploadJob = null
        fileAckDeadline?.cancel(); fileAckDeadline = null
        pendingFiles.clear()
    }

    /** Mark photos Rejected once their cumulative base64 would exceed [IMAGE_BUDGET_B64] (one frame holds them all). */
    private fun revalidatePending(images: MutableList<PendingImage>) {
        var used = 0
        for (i in images.indices) {
            val img = images[i]
            if (img.state == ImgState.Compressing) continue
            val cost = base64Len(img.bytes.size)
            val ok = used + cost <= IMAGE_BUDGET_B64
            if (ok) used += cost
            val next = if (ok) ImgState.Ready else ImgState.Rejected
            if (img.state != next) images[i] = PendingImage(img.id, img.bytes, next)
        }
    }

    /** Send [text] as a user turn. Returns false when nothing was sent — blank input, no conversation,
     *  or the degraded-session gate (issue #65): the first send into a session whose recent turns were
     *  all API failures is intercepted with an explanation (each such send just bloats the transcript);
     *  sending again goes through. Callers keep the composer text on false. */
    fun sendPrompt(text: String): Boolean {
        // voice input v2: a message of the user's own while a dictation still waits — that capture can no longer
        // send; its text lands in the composer after this one (§11)
        voiceDowngrade(VoiceDowngrade.ComposerChanged)
        val sent = sendPrompt(text, includeAttachments = true)
        if (sent) voiceComposerReasonState.value = null // the reason line lives until the first send
        return sent
    }

    /** An explicit setup action sends its own request, leaving the composer's draft and attachments alone.
     * Bind the click to the displayed failure and conversation; a stale/double click cannot send elsewhere. */
    fun requestVoiceSetup(failure: VoiceState.Failed, expectedConvoId: String?, prompt: String): Boolean {
        if (expectedConvoId == null || convoId.value != expectedConvoId || voice.value !== failure ||
            failure.setupIssue == null || !connected.value || observing.value || prompt.isBlank()
        ) return false
        return sendPrompt(prompt, includeAttachments = false)
    }

    private fun handleLocalSystemCommand(agent: AgentKind?, text: String): Boolean {
        if (agent == null || text.trim() != "/usage" || agent !in setOf(AgentKind.CLAUDE, AgentKind.CODEX)) return false
        usageSheetAgent.value = agent
        fetchQuota(agent, forceRefresh = true)
        return true
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun sendPrompt(text: String, includeAttachments: Boolean, firstTurn: Boolean = false): Boolean {
        if (handleLocalSystemCommand(sessionAgent.value, text)) return true
        if (daemonControlsBlocked) return false
        if (!firstTurn && includeAttachments && newTaskStarting.value) return false
        memoHost.onManualSend() // a message of the user's own pauses whatever a memo batch had left to send
        // about to start work whose completion is exactly what a push would announce — a cheap, honest
        // moment to notice that this pairing is not actually registered. Non-blocking: it only enqueues
        // an evaluation, and an unregistered link never delays the prompt itself.
        registrar.trigger(TriggerReason.PROMPT_SENT)
        val c = convoId.value ?: return false
        openSessionId()?.let(PushDismissal::dismiss) // issue #389: typing here = looking here; clear its tray alerts
        if (includeAttachments && uploadsBusy()) return false // sends with attachments wait for uploads
        // …and for photos still compressing: only Ready photos ride the prompt and the staging list is
        // cleared below, so sending now would deliver the text and silently drop the picture
        if (includeAttachments && imagesCompressing()) return false
        val photos = if (firstTurn) newTaskImages else pendingImages
        val ready = if (includeAttachments) photos.filter { it.state == ImgState.Ready }.map { it.bytes } else emptyList()
        val landed = if (includeAttachments) pendingFiles.filter { it.state == FileUpState.Landed && it.path != null } else emptyList()
        if (text.isBlank() && ready.isEmpty() && landed.isEmpty()) return false
        // slash commands bypass the gate — /clear and /compact are exactly how a dead session heals
        if (sessionDegraded.value && !degradedSendArmed && !text.trimStart().startsWith("/")) {
            degradedSendArmed = true
            messages.add(
                ChatItem.Sys(
                    "this session looks stuck past its context limit — recent replies were API-failure placeholders. " +
                        "Send again to try anyway, or start a new session / send /clear.",
                ),
            )
            return false
        }
        degradedSendArmed = false // consumed — the next prompt into a still-degraded session gates again
        // sending dismisses the error chip, and the slow-transcript note with it (a late result must not
        // reappear in the composer after the user moved on and sent something else)
        if (voice.value is VoiceState.Failed || voice.value is VoiceState.StillWaiting) { dropVoiceCapture(); clearVoice() }
        val images = ready.map { ImageData("image/jpeg", Base64.Default.encode(it)) }
        // landed files ride as `@path` references appended to the prompt — the #75 mechanism, so the
        // agent Reads the inbox file by path; the daemon never re-parses anything upload-specific
        val refs = landed.joinToString("\n") { "@${it.path}" }
        val outText = when {
            landed.isEmpty() -> text
            text.isBlank() -> refs
            else -> text + "\n\n" + refs
        }
        val sentFiles = landed.map { SentFile(it.landedName ?: it.name, it.size, it.path!!, mediaType = it.mediaType, localUri = it.localUri) }
        val promptId = newPromptId()
        // Every send starts a new status epoch. A receipt/turn deadline from the previous prompt may have
        // fired while the app was suspended; carrying those booleans forward makes the fresh bubble say
        // "not delivered", "queued", or "no response" before its own deadline has even started.
        sendStalled.value = false
        clearTurnWatchdogState()
        messages.add(ChatItem.User(text, ready, pending = true, promptId = promptId, files = sentFiles))
        promptPending = true
        activePromptId = promptId
        turnStartMark = kotlin.time.TimeSource.Monotonic.markNow()
        if (chatTitle.value == null && text.isNotBlank()) {
            chatTitle.value = text.take(48) // new session: first prompt becomes the header title
            // …and the working-set row's label: a brand-new session had no title when SessionLive landed,
            // so without this it would sit in the switcher under its bare project name forever (#165)
            rememberOpenedSession(workdir.value, sessionKey.value, chatTitle.value, sessionAgent.value)
        }
        noteHomeSend(c)
        if (includeAttachments) {
            pendingImages.clear()
            pendingFiles.clear() // landed refs consumed; failed leftovers clear with the send
        }
        promptQueued = streaming.value // a send into a running turn gets QUEUED by the CLI — flavors the ack→turn watchdog
        streaming.value = true
        limitOffer.value = null; limitConfirmed.value = null // a manual send supersedes the auto-continue offer (#137)
        repairOffer.value = null // a manual send supersedes the repair offer (the user chose to move on)
        promptRetry = workdir.value?.let { PromptRetry(outText, images, it, promptId) }
        promptResendArmed = false
        Telemetry.track(TelEvent.PromptSent, demoTag())
        scope.launch { send(SendPrompt(c, outText, images, promptId = promptId)) }
        armPromptWatchdog()
        return true
    }

    /** Bound the wait for a delivery receipt (issue #78): outboxes deliberately buffer across reconnects,
     *  so a prompt sent into a link that stopped answering would otherwise stay "sending…" forever — the
     *  failure mode multi-computer fleets hit constantly, because machine switches and daemon socket cycles
     *  leave links that look connected but whose E2E session the daemon no longer holds. On the deadline:
     *  surface the stall under the bubble, and — only when the phase still CLAIMS Ready, i.e. no other
     *  recovery is running — force one re-handshake. The queued frames re-flush on the fresh session, and
     *  the daemon dedupes the promptId if the original actually landed, so this can't double-run the turn. */
    private fun armPromptWatchdog() {
        val promptId = activePromptId
        promptWatchdog?.cancel()
        promptWatchdog = scope.launch {
            delay(promptReceiptTimeoutMs)
            if (!promptPending || activePromptId != promptId) return@launch
            promptOutcomes.receiptExpired(convoId.value, promptId, appIsForeground.value)
            if (!demoMode.value && appIsForeground.value) Diagnostics.report(ErrorPath.PROMPT, DiagnosticStage.ACK, ErrorCode.TIMEOUT, isError = true)
            sendStalled.value = true
            // non-Ready phases already have the retry/backoff machinery (and the UI banner) on the case
            if (!demoMode.value && sessionActive.value && phase.value == ConnPhase.Ready) launchTransport(reconnect = true)
        }
    }

    /** Legacy second-stage watchdog (issue #104): a delivered prompt that produces no turn frame within the deadline
     *  was swallowed by a wedged / mid-relaunch agent. Surface an inline resend cue instead of spinning forever.
     *  Self-guarded at fire time — a turn frame ([awaitingTurn] cleared), a session change ([convoId] moved off
     *  the one captured here), or a turn that already ended ([streaming] false) all no-op it, so it never fires
     *  into a stale conversation and no teardown path has to reach in and cancel it.
     *  [queued] flips the fired state: a prompt sent mid-turn waits in the CLI's queue, where the same silence
     *  is expected — it gets the calm [turnQueued] status, never the resend cue (see [turnQueued] for why). */
    private fun armTurnWatchdog(queued: Boolean, promptId: String) {
        val c = convoId.value
        turnWatchdog?.cancel()
        turnWatchdog = scope.launch {
            delay(promptTurnTimeoutMs)
            if (!awaitingTurn || activePromptId != promptId || convoId.value != c || !streaming.value) return@launch
            promptOutcomes.responseExpired(c, promptId, appIsForeground.value, queued)
            if (queued) {
                turnQueued.value = true
                Telemetry.track(TelEvent.PromptTurnQueued, mapOf(TelKey.Phase to phase.value.name))
                return@launch
            }
            if (!demoMode.value && appIsForeground.value) Diagnostics.report(ErrorPath.PROMPT, DiagnosticStage.EXECUTE, ErrorCode.TIMEOUT, isError = true)
            turnStalled.value = true
            // this fires ONLY after a PromptAck, so it inherently means "daemon delivered, agent produced
            // nothing" (candidate 3) — distinct from the no-ack stall (issue #78). Phase tags the link state.
            Telemetry.track(TelEvent.PromptTurnStalled, mapOf(TelKey.Phase to phase.value.name))
        }
    }

    /** User tapped the "no response — resend" cue (issue #104). Re-drive the stalled turn under a FRESH
     *  promptId: the live daemon Conversation already recorded the original id, so a same-id resend would be
     *  deduped (#66) into a bare re-ack and never run. Single-shot — guarded on [turnStalled], which a real
     *  turn frame retracts first, so a resend can't land on top of a turn that actually started. No second
     *  User bubble is added (that duplicate "You" is the very symptom #104 is about); we just re-run the turn. */
    fun resendStalledPrompt() {
        if (daemonControlsBlocked || !turnStalled.value) return
        val c = convoId.value ?: run { turnStalled.value = false; return }
        val retry = promptRetry ?: run { turnStalled.value = false; return }
        if (activePromptId != retry.promptId) { clearTurnWatchdogState(); return }
        turnStalled.value = false
        clearTurnWatchdogState()
        val freshId = newPromptId()
        promptRetry = PromptRetry(retry.text, retry.images, retry.workdir, freshId)
        activePromptId = freshId
        promptResendArmed = false
        promptPending = true // pending until the re-driven turn shows life
        promptQueued = false // the stalled turn never started — the re-driven copy expects the strict deadline
        streaming.value = true
        Telemetry.track(TelEvent.PromptResent)
        scope.launch { send(SendPrompt(c, retry.text, retry.images, promptId = freshId)) }
        armPromptWatchdog() // the resent copy gets its own receipt deadline; its ack re-arms the turn watchdog
    }

    /** Client-minted id a [dev.ccpocket.protocol.PromptAck] echoes back (issue #66) — random hex is
     *  plenty: uniqueness only matters within one conversation's recent sends. */
    private fun newPromptId(): String =
        Random.nextBytes(8).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    /** Quick-terminal (issue #3): run one shell command in the session's cwd. The daemon gates approval and
     *  replies with a single [ShellResult]; one command is in flight at a time. */
    fun runShell(command: String) {
        val cmd = command.trim()
        val c = convoId.value ?: return
        val wd = workdir.value ?: return
        if (cmd.isEmpty() || terminalBusy.value) return
        terminalEntries.add(TerminalEntry(cmd))
        terminalBusy.value = true
        Telemetry.track(TelEvent.PromptSent, demoTag())
        scope.launch { send(RunShellCommand(c, cmd, wd)) }
    }

    /** Clear the quick-terminal scrollback for the active session. */
    fun clearTerminal() = terminalEntries.clear()

    // A daemon that predates issue #36 silently DROPS these frames (unknown type — by design), so both
    // requests carry a client-side deadline: better an honest "update the daemon" than an eternal spinner.
    private var changedFilesDeadline: Job? = null
    private var viewedFileDeadline: Job? = null
    private var fileViewObservation: FileViewObservation? = null
    val fileViewToken: String? get() = if (appIsForeground.value) fileViewObservation?.token else null
    fun onFileDisplayed(token: String, result: ProductResult, code: ErrorCode = ErrorCode.OK, partial: Boolean = false) {
        fileViewObservation?.takeIf { it.token == token }?.displayed(result, code, partial)
    }
    private var exportDeadline: Job? = null // separate: approval can take the daemon's whole 30s window
    private val fileChunks = FileChunkAssembler() // reassembles a chunked ReadFile reply (issue #134)

    /** Drop the in-flight chunk stream AND its published progress together — every abandon path
     *  (fresh read, whole-frame supersede, stall, closed viewer) must clear both, or the next
     *  loading card would open on a stale determinate bar. */
    private fun dropChunkStream() {
        fileChunks.reset()
        viewedFileProgress.value = null
    }

    /** Ask the daemon for the files this session touched (issue #36); the reply lands in [changedFiles].
     *  Needs the persistent sessionId — pre-first-turn sessions have nothing to list anyway. */
    fun fetchChangedFiles() {
        val wd = workdir.value ?: return
        val sid = sessionKey.value ?: currentSessionId ?: return
        changedFilesLoading.value = true
        changedFilesUnavailable.value = false
        changedFilesDeadline?.cancel()
        changedFilesDeadline = scope.launch {
            delay(8_000)
            if (changedFilesLoading.value) { changedFilesLoading.value = false; changedFilesUnavailable.value = true }
        }
        scope.launch { send(ListSessionFiles(wd, sid, sessionAgent.value ?: AgentKind.CLAUDE)) }
    }

    /** Open one project file in the viewer (changed-files list, @-completion, typed path — issue #133);
     *  the daemon replies with a capped [FileContent] (or a [FileContentChunk] stream for over-cap
     *  binaries, issue #134) and, when its transcript has line-level data, a [FileDiff] — both requested
     *  up front because the viewer's default tab is the diff and the flip to full content should be
     *  instant. Images get no [ReadFileDiff]: there is no text diff, and the request would cost the
     *  daemon a full transcript re-scan just to say so. [deferViewer] = the phone's tap-to-open for a
     *  previewable document: the same read, but the viewer only surfaces if the bytes can't go straight
     *  to the native previewer ([viewerDeferred]). */
    fun openChangedFile(path: String, deferViewer: Boolean = false) {
        val wd = workdir.value ?: return
        val sid = sessionKey.value ?: currentSessionId ?: return
        val wantDiff = !isImageFile(path)
        fileViewObservation?.cancel()
        val observation = FileViewObservation(productDimensions()).also { fileViewObservation = it }
        viewedFilePath.value = path
        viewerDeferred.value = deferViewer
        viewedFile.value = null // show the loading state, not the previous file
        viewedFileDiff.value = null
        dropChunkStream() // a fresh read owes nothing to a prior chunk stream
        exportWaiting.value = false; exportDeadline?.cancel() // a fresh file owes nothing to a prior export
        armViewedFileDeadline(path, wd, sid, wantDiff)
        val agent = sessionAgent.value ?: AgentKind.CLAUDE
        scope.launch {
            send(ReadFile(wd, sid, path, agent, allowChunks = true, diagnostic = observation.context.takeIf { daemonDiagnostics && paired.value?.role == BindingRole.OWNER && !demoMode.value })) // we can reassemble chunked binaries (issue #134)
            if (wantDiff) send(ReadFileDiff(wd, sid, path, agent))
        }
    }

    /** ONE deadline arms both viewer replies; each check no-ops once its reply landed, so a daemon that
     *  answers ReadFile but predates ReadFileDiff still gets the honest "needs a newer daemon" state.
     *  Re-armed on every [FileContentChunk] so a long transfer isn't misread as silence — [ms] then
     *  bounds the INTER-chunk gap, not the whole stream. */
    private fun armViewedFileDeadline(path: String, wd: String, sid: String, wantDiff: Boolean, ms: Long = 8_000) {
        viewedFileDeadline?.cancel()
        viewedFileDeadline = scope.launch {
            delay(ms)
            if (viewedFilePath.value != path) return@launch
            if (viewedFile.value == null) {
                fileViewObservation?.timeout()
                dropChunkStream() // a stalled chunk stream is dead — don't let a late stray revive it
                viewedFile.value = FileContent(wd, sid, path, ok = false, error = "no reply from the computer — the daemon may be too old for this")
            }
            if (wantDiff && viewedFileDiff.value == null) {
                viewedFileDiff.value = FileDiff(wd, sid, path, ok = false, error = DIFF_ERROR_STALE_DAEMON)
            }
        }
    }

    // ── Git panel (#280) / worktrees (#281) ─────────────────────────────────────────────────────
    // Same shape as the changed-files pair above: a NEW frame family an old daemon drops, so every
    // request arms a reply deadline and settles into the "update the computer" state instead of a
    // spinner that never ends. The two-step verbs keep their ORIGINAL request around rather than
    // rebuilding one from the preview — the confirm must execute exactly what was previewed.
    private var gitStatusDeadline: Job? = null
    private var gitDiffDeadline: Job? = null
    private var gitActionDeadline: Job? = null
    private var worktreesDeadline: Job? = null
    private var gitPendingAction: GitAction? = null
    private var gitPendingRemove: RemoveWorktree? = null
    private var pendingWorktreeAddBranch: String? = null      // names the branch on the post-create receipt

    /** Read the whole repository state for the Git tab. [withBranches] rides along when the branch
     *  sheet is about to open, so it costs one round trip instead of two. */
    fun fetchGitStatus(withBranches: Boolean = false) {
        val c = convoId.value ?: return
        val wd = workdir.value ?: return
        gitStatusLoading.value = true
        gitStatusUnavailable.value = false
        gitStatusDeadline?.cancel()
        gitStatusDeadline = scope.launch {
            delay(GIT_REPLY_DEADLINE_MS)
            if (gitStatusLoading.value) { gitStatusLoading.value = false; gitStatusUnavailable.value = true }
        }
        scope.launch { send(FetchGitStatus(c, wd, withBranches)) }
    }

    /** Open ONE path's diff on one side (Screen B). Flipping the Working|Staged control re-asks: the
     *  two sides are two different truths and the daemon owns both. */
    fun openGitDiff(path: String, staged: Boolean = false) {
        val c = convoId.value ?: return
        val wd = workdir.value ?: return
        gitDiffPath.value = path
        gitDiffStaged.value = staged
        gitDiff.value = null
        gitDiffDeadline?.cancel()
        gitDiffDeadline = scope.launch {
            delay(GIT_REPLY_DEADLINE_MS)
            if (gitDiffPath.value == path && gitDiff.value == null) {
                gitDiff.value = GitDiff(c, wd, path, staged, ok = false, error = DIFF_ERROR_STALE_DAEMON)
            }
        }
        scope.launch { send(ReadGitDiff(c, wd, path, staged)) }
    }

    fun closeGitDiff() {
        gitDiffDeadline?.cancel()
        gitDiffPath.value = null; gitDiff.value = null; gitDiffStaged.value = false
    }

    /**
     * Run one verb from the closed allow-list. A [GIT_TWO_STEP_OPS] verb sent WITHOUT a token comes
     * back as a [GitActionPreview] (→ [gitPendingConfirm], the confirm sheet); [confirmPendingGit]
     * re-sends this exact frame with the token. An op outside [GIT_OPS] never leaves the app — the
     * daemon rejects it by name too, this is only so a typo can't reach the wire.
     */
    fun gitAct(
        op: String,
        paths: List<String> = emptyList(),
        message: String? = null,
        branch: String? = null,
        confirmToken: String? = null,
    ) {
        val c = convoId.value ?: return
        val wd = workdir.value ?: return
        if (op !in GIT_OPS) return
        val frame = GitAction(c, wd, op, paths, message, branch, confirmToken)
        if (confirmToken == null && op in GIT_TWO_STEP_OPS) gitPendingAction = frame
        armGitAction(op)
        scope.launch { send(frame) }
    }

    /** List every checkout of the repository the open session sits in (#281 Screen A). */
    fun fetchWorktrees(withStatus: Boolean = true) {
        val c = convoId.value ?: return
        val wd = workdir.value ?: return
        worktreesLoading.value = true
        worktreesUnavailable.value = false
        worktreesDeadline?.cancel()
        worktreesDeadline = scope.launch {
            delay(GIT_REPLY_DEADLINE_MS)
            if (worktreesLoading.value) { worktreesLoading.value = false; worktreesUnavailable.value = true }
        }
        scope.launch { send(ListWorktrees(c, wd, withStatus)) }
    }

    /** `git worktree add` — L1, one tap: it writes a new directory and touches no existing data. The
     *  destination is the daemon's own `<repoRoot>-worktrees/<slug>` policy, so no path crosses here. */
    fun addWorktree(branch: String, createBranch: Boolean) {
        val c = convoId.value ?: return
        val wd = workdir.value ?: return
        val name = branch.trim()
        if (name.isEmpty()) return
        pendingWorktreeAddBranch = name
        armGitAction(GIT_OP_WORKTREE_ADD)
        scope.launch { send(AddWorktree(c, wd, name, createBranch)) }
    }

    /** `git worktree remove` — two-step on the SAME token machinery as revert/dirty-checkout. */
    fun removeWorktree(path: String, confirmToken: String? = null) {
        val c = convoId.value ?: return
        val wd = workdir.value ?: return
        val frame = RemoveWorktree(c, wd, path, confirmToken)
        if (confirmToken == null) gitPendingRemove = frame
        armGitAction(GIT_OP_WORKTREE_REMOVE)
        scope.launch { send(frame) }
    }

    /** Redeem the preview's token by re-sending the request it previewed, verbatim plus the token. A
     *  [GitActionPreview.blocked] preview is never redeemable (a live session in the worktree) — the
     *  sheet renders an inert button, and this refuses too so a stray call can't route around it. */
    fun confirmPendingGit() {
        val preview = gitPendingConfirm.value ?: return
        gitPendingConfirm.value = null
        if (preview.blocked) return
        when (preview.op) {
            GIT_OP_WORKTREE_REMOVE -> {
                val req = gitPendingRemove ?: return
                gitPendingRemove = null
                removeWorktree(req.path, preview.confirmToken)
            }
            else -> {
                val req = gitPendingAction ?: return
                gitPendingAction = null
                gitAct(req.op, req.paths, req.message, req.branch, preview.confirmToken)
            }
        }
    }

    /** Cancel a confirm sheet — the token simply expires unredeemed on the daemon. */
    fun dismissGitConfirm() {
        gitPendingConfirm.value = null
        gitPendingAction = null; gitPendingRemove = null
        gitBusyOp.value = null
    }

    /** Close the A5/A6 error strip (× ). Purely local: nothing about the repository changed. */
    fun dismissGitError() { gitError.value = null }

    /** Close the post-create receipt. Nothing is undone — the worktree stays. */
    fun dismissWorktreeCreated() { worktreeCreated.value = null }

    /** Close the fetch receipt (×). Same nothing-changed promise as [dismissGitError]. */
    fun dismissGitFetchNote() { gitFetchNote.value = null }

    /** One in-flight verb drives the spinner in the button that started it; the deadline turns a
     *  dropped frame into the same "update the computer" sentence the reads use, in the strip. */
    private fun armGitAction(op: String) {
        gitBusyOp.value = op
        gitError.value = null
        gitFetchNote.value = null // a receipt for the PREVIOUS verb must not survive into this one
        gitActionDeadline?.cancel()
        gitActionDeadline = scope.launch {
            delay(GIT_REPLY_DEADLINE_MS)
            if (gitBusyOp.value == op) {
                gitBusyOp.value = null
                gitPendingAction = null; gitPendingRemove = null
                gitError.value = GitActionResult(convoId.value ?: "", op, ok = false, error = GIT_ERROR_STALE_DAEMON)
                gitStatusUnavailable.value = gitStatus.value == null
            }
        }
    }

    /** Per-session, exactly like the changed-files view: leaving a chat must not carry another
     *  repository's status, diff or half-finished confirmation into the next one. */
    private fun clearGitState() {
        gitStatusDeadline?.cancel(); gitDiffDeadline?.cancel()
        gitActionDeadline?.cancel(); worktreesDeadline?.cancel()
        gitStatus.value = null; gitStatusLoading.value = false; gitStatusUnavailable.value = false
        gitBusyOp.value = null; gitError.value = null; gitFetchNote.value = null
        gitPendingConfirm.value = null; gitPendingAction = null; gitPendingRemove = null
        worktrees.value = null; worktreesLoading.value = false; worktreesUnavailable.value = false
        worktreeCreated.value = null; pendingWorktreeAddBranch = null
        closeGitDiff()
    }

    fun closeFileViewer() {
        fileViewObservation?.cancel(); fileViewObservation = null
        viewedFileDeadline?.cancel()
        exportDeadline?.cancel(); exportWaiting.value = false
        dropChunkStream()
        viewedFilePath.value = null; viewedFile.value = null; viewedFileDiff.value = null
        viewerDeferred.value = false
    }

    /** Ask the daemon to export the viewer's current path even though this session never changed it
     *  (issue #67 v2 / #79 — Bash/script-generated files the changed-set firewall refuses). The daemon
     *  serves changed files straight away and gates everything else behind the owner's approval card
     *  (the same PermissionAsk sheet as Bash); the reply is a [FileContent] for the same identity, so
     *  it lands in [viewedFile] like any read — served, or ok=false carrying the refusal/denial reason.
     *  The deadline outlasts the daemon's 30s approval window; an old daemon drops the unknown frame
     *  and this lands in the honest "update the daemon" state instead of spinning forever. */
    fun requestExport() {
        val path = viewedFilePath.value ?: return
        val wd = workdir.value ?: return
        val sid = sessionKey.value ?: currentSessionId ?: return
        val cid = convoId.value ?: return
        fileViewObservation?.cancel()
        val observation = FileViewObservation(productDimensions()).also { fileViewObservation = it }
        exportWaiting.value = true
        exportDeadline?.cancel()
        exportDeadline = scope.launch {
            delay(45_000)
            if (viewedFilePath.value == path && exportWaiting.value) {
                observation.timeout()
                exportWaiting.value = false
                viewedFile.value = FileContent(wd, sid, path, ok = false, error = "no reply from the computer — the daemon may be too old for this")
            }
        }
        scope.launch { send(ExportFile(cid, wd, sid, path, sessionAgent.value ?: AgentKind.CLAUDE, diagnostic = observation.context.takeIf { daemonDiagnostics && paired.value?.role == BindingRole.OWNER && !demoMode.value })) }
    }

    /** Ask the daemon for the children under the open session's cwd + [subPath] (relative, daemon-native
     *  separators) for the composer's @-file completion (issue #75). The reply lands in [pathListing];
     *  the completer only uses it once its subPath matches what it asked for. No-op with no open workdir. */
    fun browseFiles(subPath: String) {
        val wd = workdir.value ?: return
        scope.launch { send(ListPathEntries(wd, subPath)) }
    }

    // ── 文件浏览「全部」视角（文件浏览双视角）────────────────────────────────────────────────────
    // 与 @ 补全同一条 [ListPathEntries] 线，但按层缓存、'/'-keyed subPath（daemon 的 NIO resolve 在
    // Windows 上也吃 '/'——#152 的文件夹浏览器早就靠这一点跨平台），limit 顶到 daemon 的上限 2000，
    // 与设计稿「已显示前 2000 项，其余已折叠」对齐（超出由 [PathEntries.truncated] 报给那一层）。

    /** 请求 [subPath]（'/'-keyed，"" = workdir 本身）这一层的目录内容；已缓存或已在途则不重复发。
     *  没人应答（daemon 老到连 [ListPathEntries] 都没有）时，8 秒后把这一层落成一条失败清单——
     *  UI 于是显示「读不到这个文件夹」，而不是一个永远转下去的圈。 */
    fun browseFileTree(subPath: String) {
        val wd = workdir.value ?: return
        if (fileTree.containsKey(subPath) || !fileTreePending.add(subPath)) return
        scope.launch { send(ListPathEntries(wd, subPath, limit = FILE_TREE_LIMIT)) }
        scope.launch {
            delay(8_000)
            if (fileTreePending.remove(subPath)) {
                fileTree[subPath] = PathEntries(wd, subPath, ok = false, error = "no reply from the computer")
            }
        }
    }

    /** 丢弃逐层缓存——文件面关闭 / 换会话时调用，下次打开重新读到最新的磁盘状态。
     *  只清缓存，不动视角与所在层：同一个会话里再打开，落回你上次看的地方。 */
    fun clearFileTree() {
        fileTree.clear()
        fileTreePending.clear()
    }

    /** 换会话时把文件面整个复位：缓存、视角、所在层——另一个 workdir 就是另一棵树。 */
    fun resetFileBrowser() {
        clearFileTree()
        filesAllView.value = false
        fileTreeSubPath.value = ""
    }

    /** 「显示隐藏项」开关，按 workdir 持久化（同一台电脑上每个项目各自记忆）。面打开时 [loadFilesShowHidden]
     *  读回，[toggleFilesShowHidden] 翻转并落盘。daemon 侧的 gitignore 智能过滤是另一条线，这里的
     *  客户端 `.` 前缀过滤是兜底，两路合并后仍然保留。 */
    val filesShowHidden = mutableStateOf(false)

    fun loadFilesShowHidden() {
        filesShowHidden.value = SecureStore.getString(K_FILES_HIDDEN_PREFIX + (workdir.value ?: "")) == "1"
    }

    fun toggleFilesShowHidden() {
        val on = !filesShowHidden.value
        filesShowHidden.value = on
        workdir.value?.let { SecureStore.putString(K_FILES_HIDDEN_PREFIX + it, if (on) "1" else "") }
    }

    /** Ask the daemon for the children under [anchor] + [subPath] ('/'-joined, "" = the anchor itself) for
     *  the "open a project folder" browser (issue #152, #176). [anchor] is the literal "~" (the daemon
     *  home — only it knows the remote machine's home) or, once the #176 root switcher picks one, a
     *  filesystem root ("/", "C:\") the daemon reported; its NIO resolve accepts '/'-keyed subPaths on
     *  Windows too. The reply lands in [browseListing] only while it answers the LATEST request — a stale
     *  reply from a drilled-past level is dropped at fold time (#152 复核), and the picker additionally
     *  keys rendering on its own (anchor, subPath). */
    fun browseDirs(anchor: String, subPath: String) {
        lastBrowseAnchor = anchor
        lastBrowseSub = subPath
        scope.launch { send(ListPathEntries(anchor, subPath)) }
    }

    // ── voice memo → tasks: host seam ─────────────────────────────────────
    // The memo feature owns its own state machine (app/memo). What lives here is only what it cannot reach
    // from outside: the transports, the chat's message list, the recorder and the prompt path's guards.

    /** Settings → General → Experimental. Off by default, stored on this device only. */
    val memoFeatureOn = mutableStateOf(SecureStore.getString(K_MEMO_FEATURE) == "1")

    /** The memo surface is up. It shows whenever no chat is open, so entering a target chat to dispatch —
     *  and coming back from it — needs no route of its own. */
    val memoOpen = mutableStateOf(false)

    internal val memoHost = MemoHost(this, scope)

    /** Test seam: a store that never touches the machine's real memo library. */
    internal var memoStoreForTest: dev.ccpocket.app.memo.VoiceMemoStore? = null

    val memo: dev.ccpocket.app.memo.VoiceMemoRepository by lazy {
        dev.ccpocket.app.memo.DefaultVoiceMemoRepository(
            scope, memoStoreForTest ?: dev.ccpocket.app.memo.defaultVoiceMemoStore(), memoHost, memoHost.recorder, memoHost,
            memoHost.prefs, memoHost.clock, newPromptId = ::newPromptId,
        )
    }

    fun setMemoFeature(on: Boolean) {
        if (memoFeatureOn.value == on) return
        memoFeatureOn.value = on
        SecureStore.putString(K_MEMO_FEATURE, if (on) "1" else "0")
        if (!on) {
            memoHost.onFeatureOff()
            if (memoOpen.value) closeMemos()
        }
    }

    fun openMemos() {
        if (!memoFeatureOn.value || pinnedTo != null) return // a fleet satellite shares the library; it never opens it
        useFeature(ProductFeature.VOICE_MEMO)
        memoOpen.value = true
        memo.accept(dev.ccpocket.app.memo.MemoAction.Opened)
    }

    fun closeMemos() {
        memoOpen.value = false
        memo.accept(dev.ccpocket.app.memo.MemoAction.Closed)
    }

    /** Test seam: stands in for the captured connection's writer, after every repository and fence check. */
    internal var memoWriterForTest: ((Frame) -> dev.ccpocket.app.net.TransientDisposition)? = null

    /** The E2E connection a memo frame may be queued on right now, or null. Plain LAN, demo mode and a
     *  non-owner binding have none. */
    internal fun memoTransport(): MemoTransport? {
        if (!useRelay || demoMode.value || !connected.value) return null
        val target = paired.value?.takeIf { it.role == BindingRole.OWNER } ?: return null
        val viaDirect = directE2E.connected && directE2E.account == target.accountId
        val connection = when {
            memoWriterForTest != null -> TEST_MEMO_CONNECTION
            viaDirect -> directE2E.liveConnection
            else -> relay.liveConnection
        }
        if (connection == 0) return null
        return MemoTransport(target.accountId, target.deviceId, viaDirect, connection, transportLaunches)
    }

    /** Queue [frame] on exactly [transport]'s connection. Never buffered for, or re-routed to, another one. */
    internal fun memoEnqueue(
        transport: MemoTransport,
        frame: Frame,
        fence: dev.ccpocket.app.net.TransientDispatchFence,
    ): dev.ccpocket.app.net.TransientTicket {
        onSendForTest?.invoke(frame)
        val guarded = dev.ccpocket.app.net.TransientDispatchFence {
            val now = paired.value
            transportLaunches == transport.launch && useRelay && !demoMode.value &&
                now != null && now.accountId == transport.accountId && now.deviceId == transport.deviceId && fence.isValid()
        }
        memoWriterForTest?.let { writer ->
            val outcome = if (guarded.isValid()) writer(frame) else dev.ccpocket.app.net.TransientDisposition.NOT_WRITTEN
            return dev.ccpocket.app.net.TransientTicket.settled(outcome)
        }
        return if (transport.viaDirect) directE2E.tryEnqueueTransient(frame, guarded, transport.connection)
        else relay.tryEnqueueTransient(frame, guarded, transport.connection)
    }

    /** Whether [target]'s session is the chat on screen, live and writable. */
    internal fun memoTargetOpen(target: dev.ccpocket.app.memo.MemoTarget): Boolean =
        alreadyOpen(target.workdir, target.sessionId) && !observing.value && !opening.value &&
            (sessionAgent.value ?: AgentKind.CLAUDE) == target.agent

    /** Why the chat on screen cannot take a memo prompt, or null when it can. The same gates an ordinary
     *  send passes; a refusal here is "not submitted", never "unknown". */
    internal fun memoSendRefusal(convo: String): String? = when {
        convoId.value != convo -> "left_chat"
        !connected.value -> "offline"
        observing.value -> "observing"
        sessionDegraded.value -> "degraded"
        else -> null
    }

    /** The memo prompt's bubble. No retry copy, no receipt watchdog, no reconnect: nothing the ordinary
     *  send arms to re-deliver a prompt may ever touch this one. */
    internal fun memoAddBubble(convo: String, wireText: String, todo: String, promptId: String): Boolean {
        if (memoSendRefusal(convo) != null) return false
        messages.add(ChatItem.User(wireText, pending = true, promptId = promptId, memoTodo = todo))
        if (chatTitle.value == null && todo.isNotBlank()) {
            // a session the memo created: its first to-do names it, like a first prompt does
            chatTitle.value = todo.take(48)
            rememberOpenedSession(workdir.value, memoCurrentSessionId(), chatTitle.value, sessionAgent.value)
        }
        return true
    }

    /** The memo prompt was proven not sent: its bubble goes, so the chat never shows a message that does not exist. */
    internal fun memoRemoveBubble(promptId: String) {
        val i = messages.indexOfLast { it is ChatItem.User && it.promptId == promptId && it.memoTodo != null }
        if (i >= 0) messages.removeAt(i)
    }

    internal val memoRecorder: VoiceRecorder get() = recorder
    internal val memoForeground: Boolean get() = appIsForeground.value

    internal fun memoListSessions(workdir: String) { scope.launch { send(ListSessions(workdir)) } }

    /** The picker's rows changed after it was drawn: have the memo read them again. */
    internal fun memoTargetsChanged() {
        if (memoFeatureOn.value && pinnedTo == null) memo.accept(dev.ccpocket.app.memo.MemoAction.RefreshTargets)
    }

    /** The session id of the chat on screen, once the daemon has named it; null = no chat, or not named yet
     *  (a session that was just created). Not [sessionKey]: that one outlives the chat as the draft key. */
    internal fun memoCurrentSessionId(): String? = currentSessionId?.takeIf { convoId.value != null && it.isNotBlank() }

    /** Whether the chat on screen is [target]: its project and agent, writable, and — once both sides know
     *  one — its session id. A session created a moment ago has none yet. */
    internal fun memoChatIs(target: dev.ccpocket.app.memo.MemoTarget): Boolean {
        if (convoId.value == null || observing.value || opening.value) return false
        if (!sameDirPath(workdir.value, target.workdir)) return false
        if ((sessionAgent.value ?: AgentKind.CLAUDE) != target.agent) return false
        val here = memoCurrentSessionId()
        return target.sessionId.isBlank() || here == null || here == target.sessionId
    }

    /** Whether the chat on screen is [target]'s session or its project — i.e. something a memo dispatch opened. */
    internal fun memoChatIsAbout(target: dev.ccpocket.app.memo.MemoTarget): Boolean =
        sessionKey.value == target.sessionId || sameDirPath(workdir.value, target.workdir)

    /** End a capture whose page is gone, the way leaving the foreground does. */
    internal fun memoInterruptCapture() {
        if (!memoFeatureOn.value || pinnedTo != null) return
        memo.accept(dev.ccpocket.app.memo.MemoAction.Background)
        memo.accept(dev.ccpocket.app.memo.MemoAction.Foreground)
    }

    /** Leave the chat for the memo surface. The session is left running — see [backToBrowse]. */
    internal fun memoLeaveChat() {
        memoOpen.value = true
        if (convoId.value != null) backToBrowse()
    }

    // ── voice input actions ───────────────────────────────────────────────

    /**
     * Voice input v2 (docs/design/VOICE-INPUT-V2-REVIEW.md §11): could a dictation be sent from here right now?
     * Every condition must hold, and anything unknown reads as no: the user chose SEND and accepted the disclosure;
     * the link is up and Ready on a writable, non-degraded conversation; the computer has a refiner for THIS
     * session's agent; the composer is empty with no IME composition, nothing is on its way into it, and no
     * attachment is staged in any state. Asked when a capture starts (its bar), at ✓, when the refined text
     * arrives and before submitting.
     */
    fun voiceSendEligible(): Boolean {
        if (voiceAfterDictationState.value != VoiceAfterDictation.SEND || !voiceRefineAckedState.value) return false
        if (!connected.value || phase.value != ConnPhase.Ready || convoId.value == null) return false
        if (observing.value || observationReadOnly() || sessionDegraded.value) return false
        val agent = sessionAgent.value ?: return false
        if (memoAgentWire(agent) !in daemonTranscriptRefineAgentsState.value) return false
        if (pendingImages.isNotEmpty() || pendingFiles.isNotEmpty()) return false // picking, compressing, uploading, failed or landed
        if (pendingVoiceText.value != null) return false // text on its way into the composer is composer content
        val probe = composerProbe?.invoke() ?: return false
        return probe.text.isBlank() && !probe.composing
    }

    /** The bar a capture starting now gets: today's unless the user chose SEND (and accepted the disclosure). */
    private fun voiceBarModeNow(): VoiceBarMode = when {
        voiceAfterDictationState.value != VoiceAfterDictation.SEND || !voiceRefineAckedState.value -> VoiceBarMode.LEGACY
        voiceSendEligible() -> VoiceBarMode.EDIT_SEND
        else -> VoiceBarMode.EDIT_DONE
    }

    /** Mic tap (S1). Picks the engine: iOS native streaming dictation, else record→daemon-whisper. */
    fun startVoice() {
        if (convoId.value == null) return
        if (memoHost.holdsMicrophone) return // one recorder: a memo capture is using the microphone
        val v = voice.value
        if (v !is VoiceState.Idle && v !is VoiceState.Failed && v !is VoiceState.StillWaiting &&
            v !is VoiceState.Refining && v !is VoiceState.Preview) return
        val key = composerKey() ?: return // text that is not sent must have a composer to come back to
        // voice input v2: the bar is decided now and frozen. A previous capture whose text is about to land in the
        // composer (superseded while refining or previewing) leaves the composer non-empty: this one cannot send.
        val superseding = voiceFlow.phase == VoiceSendFlow.Phase.REFINING || voiceFlow.phase == VoiceSendFlow.Phase.HOLDING
        val mode = voiceBarModeNow().let { if (superseding && it == VoiceBarMode.EDIT_SEND) VoiceBarMode.EDIT_DONE else it }
        val id = randomCaptureId() // the capture's one id, both engines; a whisper recording's first send travels under it
        val origin = VoiceOrigin(voiceComputerId(), key)
        // one capture at a time: an unfinished one is superseded — it can never send, and text it had lands
        voiceEvent(VoiceSendFlow.Event.Start(id, origin, sendBar = mode == VoiceBarMode.EDIT_SEND))
        voiceCapture = VoiceCapture(id, origin, mode)
        voiceBarModeState.value = mode
        // a new recording abandons whatever the last one was still waiting for: a late transcript of the old
        // capture must never land beside (or instead of) the new one
        voiceTimeout?.cancel()
        voiceAttempts = emptySet()
        voiceUploading.value = false
        clearNotice()
        voiceLevels.clear()
        val native = NativeDictation.available || nativeDictationForTest != null
        if (native && !preferRemote && !voiceWhisper.value) startNativeVoice() else startRemoteVoice()
    }

    /** ✓ done (S2 → S3): the text lands in the composer — today's bar, and a send bar's ✓ when it cannot send. */
    fun stopVoice() {
        if (voice.value !is VoiceState.Recording) return
        if (voiceBarModeState.value == VoiceBarMode.EDIT_SEND) voiceBarModeState.value = VoiceBarMode.EDIT_DONE
        voiceEvent(VoiceSendFlow.Event.TapDone)
        finishRecording()
    }

    /**
     * Voice input v2: the send bar's ✓ "finish and send". Ends the recording exactly like [stopVoice]; the final
     * transcript is then refined on the computer and sent only when the daemon allows it and the capture is still
     * eligible — otherwise it lands in the composer, with a reason line where one applies. A capture that is not
     * eligible right now (or a bar that is not a send bar) is plain ✓ done.
     */
    fun finishAndSendVoice() {
        if (voice.value !is VoiceState.Recording) return
        val eligible = voiceBarModeState.value == VoiceBarMode.EDIT_SEND && voiceSendEligible()
        if (eligible) voiceCapture?.tapSendAtMs = voiceNowMs()
        else if (voiceBarModeState.value == VoiceBarMode.EDIT_SEND) voiceBarModeState.value = VoiceBarMode.EDIT_DONE
        voiceEvent(VoiceSendFlow.Event.TapSend(eligibleNow = eligible))
        finishRecording()
    }

    /**
     * Voice input v2: the send bar's leading control — "finish and edit" while recording, "edit instead" while
     * waiting. The text goes to the composer and is never sent: a recording ends as on ✓; while the refine is out
     * the original lands at once (the refined text, once it is being previewed) and the refine is cancelled; a
     * transcript still on its way lands when it arrives.
     */
    fun finishAndEditVoice() {
        if (voiceBarModeState.value == VoiceBarMode.EDIT_SEND) voiceBarModeState.value = VoiceBarMode.EDIT_DONE
        val recording = voice.value is VoiceState.Recording
        voiceEvent(VoiceSendFlow.Event.TapEdit)
        if (recording) finishRecording()
    }

    /** The recorder's half of every way a recording ends with its text kept (✓, edit, the cap): stop the engine and
     *  wait for the transcript — the native Final, or the whisper upload's answer. Where it goes is [voiceFlow]'s. */
    private fun finishRecording() {
        voiceTicker?.cancel()
        levelsJob?.cancel()
        voice.value = VoiceState.Transcribing
        if (usingNative) {
            scope.launch { NativeDictation.stop() } // Final lands via the dictation collector
            startVoiceTimeout(NATIVE_FINAL_TIMEOUT_MS)
        } else {
            scope.launch {
                // #266: a thrown stop() (mic stolen, route change, engine error) is a real FAILURE and must
                // be retryable — collapsing it into "no speech" told the user they stayed silent. Only an
                // empty successful capture is genuine silence.
                val result = runCatching { recordForTest?.invoke() ?: recorder.stop() }
                val audio = result.getOrNull()
                when {
                    result.isFailure -> voiceFailed(VoiceState.Failed(Res.string.voice_record_failed))
                    audio == null || audio.bytes.isEmpty() -> voiceFinal("") // "no speech", as before
                    else -> {
                        keptAudio = audio
                        uploadCapture(audio, firstSend = true)
                    }
                }
            }
        }
    }

    /** ✕ cancel (S2/S3) — discard everything, back to the idle composer. Also cancels a refine in flight. */
    fun cancelVoice() {
        voiceEvent(VoiceSendFlow.Event.TapCancel)
        stopCapture(notifyDaemon = true)
    }

    /** Tear down capture jobs + engine and reset to Idle; [notifyDaemon] also aborts an in-flight remote transcription. */
    private fun stopCapture(notifyDaemon: Boolean) {
        voiceTicker?.cancel(); levelsJob?.cancel(); voiceTimeout?.cancel(); dictationJob?.cancel()
        voiceStartJob?.cancel(); interruptJob?.cancel() // #266: cancel a start still in its async window, and the interruption watch
        when (voice.value) {
            is VoiceState.Recording -> if (usingNative) NativeDictation.cancel() else recorder.cancel()
            is VoiceState.Transcribing, is VoiceState.StillWaiting -> {
                if (usingNative) NativeDictation.cancel()
                if (notifyDaemon) {
                    val id = captureId
                    val c = convoId.value
                    if (id != null && c != null) scope.launch { runCatching { send(AudioCancel(c, id)) } }
                }
            }
            else -> {}
        }
        clearVoice()
    }

    /** S5 retry mic: re-send the kept audio without re-recording; else record again (remote engine after a native failure).
     *  From [VoiceState.StillWaiting] the earlier send stays acceptable: both carry the same recording. */
    fun retryVoice() {
        val kept = keptAudio
        if (kept != null) {
            voice.value = VoiceState.Transcribing
            uploadCapture(kept)
        } else {
            voice.value = VoiceState.Idle
            startVoice()
        }
    }

    fun dismissMicSheet() { micPermissionSheet.value = false }

    /** ✓ = capture confirmed: the transcript LANDS IN THE COMPOSER for the user to review/edit before
     *  sending (issue #221). Recognition results can be wrong, and auto-sending them wasted a model turn
     *  and could fire a bad instruction at the agent — so the result no longer sends itself; the user
     *  sends explicitly. Blank = "no speech". Any staged images stay staged and ride the eventual send. */
    private fun deliverTranscript(text: String) {
        val t = text.trim()
        if (t.isBlank()) {
            showNotice(Res.string.voice_no_speech)
            clearVoice()
            return
        }
        clearVoice()
        pendingVoiceText.value = t // App.kt appends it to the composer and takes focus; the user sends
    }

    private fun startNativeVoice() {
        usingNative = true
        liveDictation.value = true
        beginTicker()
        dictationJob = scope.launch {
            try {
                (nativeDictationForTest?.invoke() ?: NativeDictation.start()).collect { ev ->
                    when (ev) {
                        is DictationEvent.Partial -> {
                            liveFinal.value = ev.final; livePartial.value = ev.partial
                            voiceEvent(VoiceSendFlow.Event.Partial(ev.final + ev.partial)) // kept if the chat is left mid-capture
                        }
                        is DictationEvent.Level -> pushLevel(ev.level)
                        is DictationEvent.Final -> onNativeFinal(ev.text)
                        is DictationEvent.Error -> onNativeError(dictationRes(ev.kind), ev.message)
                    }
                }
            } catch (_: VoicePermissionDenied) {
                voiceTicker?.cancel()
                dropVoiceCapture()
                clearVoice()
                micPermissionSheet.value = true
            } catch (_: CancellationException) {
                // cancelVoice() already cleaned up
            } catch (t: Throwable) {
                onNativeError(Res.string.voice_dictation_failed, t.message)
            }
        }
    }

    private fun startRemoteVoice() {
        usingNative = false
        // Claim Recording synchronously (issue #266): recorder.start() suspends across the permission
        // dialog + prepare(), and until it returns voice.value would otherwise stay Idle — a window in
        // which a second Mic tap passes startVoice()'s guard (double-recording) and an abandonVoice() is a
        // silent no-op (the recorder then starts AFTER the user left and runs to the cap). Both are closed
        // by owning the state now and tracking the start job so teardown can cancel mid-start.
        voice.value = VoiceState.Recording(0)
        voiceStartJob = scope.launch {
            try {
                if (recordForTest == null) recorder.start()
            } catch (c: CancellationException) {
                runCatching { recorder.cancel() } // abandoned during the start window — tear the recorder down
                throw c
            } catch (_: VoicePermissionDenied) {
                dropVoiceCapture()
                voice.value = VoiceState.Idle
                micPermissionSheet.value = true
                return@launch
            } catch (t: Throwable) {
                voiceFailed(VoiceState.Failed(Res.string.voice_record_failed))
                return@launch
            }
            beginTicker()
            levelsJob = scope.launch { recorder.levels.collect { pushLevel(it) } }
            // A system interruption (incoming call, another app steals the mic) tears the recorder down
            // natively; without this the ticker keeps counting over audio that is no longer being captured
            // and ✓ later reports "no speech". Surface it as an explicit, retryable failure instead.
            interruptJob = scope.launch {
                recorder.interruptions.collect {
                    if (voice.value is VoiceState.Recording) {
                        voiceTicker?.cancel(); levelsJob?.cancel()
                        voiceFailed(VoiceState.Failed(Res.string.voice_interrupted))
                    }
                }
            }
        }
    }

    private fun beginTicker() {
        voice.value = VoiceState.Recording(0)
        voiceTicker?.cancel()
        voiceTicker = scope.launch {
            var elapsed = 0L
            while (true) {
                delay(200)
                elapsed += 200
                if (voice.value !is VoiceState.Recording) break
                voice.value = VoiceState.Recording(elapsed)
                if (elapsed >= VOICE_MAX_MS) { capVoice(); break }
            }
        }
    }

    /** The 90 s limit. The recording ends as on ✓ today, but the cap never authorises a send: on a send bar it is
     *  the leading "finish and edit" (§11) — the text lands in the composer. */
    private fun capVoice() {
        if (voice.value !is VoiceState.Recording) return
        if (voiceBarModeState.value == VoiceBarMode.EDIT_SEND) voiceBarModeState.value = VoiceBarMode.EDIT_DONE
        voiceEvent(VoiceSendFlow.Event.CapReached)
        finishRecording()
    }

    private fun onNativeFinal(text: String) {
        voiceTimeout?.cancel()
        voiceFinal(text)
    }

    private fun onNativeError(res: StringResource, detail: String?) {
        val v = voice.value
        // teardown noise after completion — or after the transcript is in and being refined
        if (v is VoiceState.Idle || v is VoiceState.Refining || v is VoiceState.Preview) return
        voiceTicker?.cancel(); voiceTimeout?.cancel()
        preferRemote = true // this device's native engine is flaky — retry path uses the daemon
        voiceFailed(VoiceState.Failed(res, detail))
        liveFinal.value = ""; livePartial.value = ""
    }

    private fun dictationRes(kind: DictationFail): StringResource = when (kind) {
        DictationFail.UNAVAILABLE -> Res.string.voice_speech_unavailable
        DictationFail.AUDIO_ENGINE -> Res.string.voice_audio_engine
        DictationFail.RECOGNITION -> Res.string.voice_dictation_failed
    }

    /** Base64 the whole capture once, slice the STRING into frame-sized chunks (daemon re-joins then decodes).
     *  The recording's [firstSend] travels under the capture's own id (minted at [startVoice]); a retry re-sends the
     *  same audio under a fresh id, as before — the daemon drops chunks of an id it has already assembled. */
    @OptIn(ExperimentalEncodingApi::class)
    private fun uploadCapture(audio: RecordedAudio, firstSend: Boolean = false) {
        val c = convoId.value ?: run { clearVoice(); return }
        val id = voiceCapture?.id?.takeIf { firstSend && it !in voiceAttempts } ?: randomCaptureId()
        captureId = id
        voiceAttempts = voiceAttempts + id // a retry keeps the earlier send of the same recording acceptable
        voiceTimeout?.cancel()
        scope.launch {
            val parts = Base64.Default.encode(audio.bytes).chunked(AUDIO_CHUNK_B64)
            val frames = parts.mapIndexed { i, p -> AudioChunk(c, id, i, last = i == parts.lastIndex, mediaType = audio.mediaType, base64 = p) }
            try {
                sendVoiceChunks(id, frames) { id in voiceAttempts && convoId.value == c }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                if (captureId == id) {
                    voiceUploading.value = false
                    voiceAttempts = emptySet()
                    voiceFailed(VoiceState.Failed(Res.string.voice_daemon_unreachable))
                }
                return@launch
            }
            // the capture may have been answered (demo loopback), cancelled or superseded by a retry meanwhile
            if (captureId != id || id !in voiceAttempts) return@launch
            voiceUploading.value = false
            if (voice.value is VoiceState.Transcribing) armTranscriptWait(id)
        }
    }

    /**
     * Queue one capture's chunks and return once they are out of the app's hands.
     *
     * Where the connection reports writes (the transient outbox the voice memo upload uses — an owner binding
     * on the relay or the direct leg), the chunks are queued on it and this returns only when the socket has
     * taken the last of them: the transcript wait starts from there, so time spent queued behind a stalled
     * upload no longer counts against the computer (2026-10-05). Meanwhile S3 reads "uploading". A transient
     * frame is bound to one connection and dropped, never re-sent, when that connection goes away; dictation
     * wants the opposite, so any chunk that was not proven written is handed to the ordinary outbox, which
     * carries it across the reconnect as before. Same captureId: the daemon drops a chunk of a capture it
     * already assembled as stale. A capture abandoned meanwhile ([live] false) is not re-sent — its fence
     * already kept the queued chunks off the wire.
     *
     * Elsewhere (plain LAN, demo, a non-owner binding) the chunks take the ordinary outbox and the wait starts
     * once they are queued, as it always has.
     */
    private suspend fun sendVoiceChunks(id: String, frames: List<AudioChunk>, live: () -> Boolean) {
        val seam = voiceUploadForTest
        val transport = if (seam == null) memoTransport() else null
        if (seam == null && transport == null) {
            frames.forEach { send(it) }
            return
        }
        voiceUploading.value = true
        armUploadGuard(id)
        val fence = dev.ccpocket.app.net.TransientDispatchFence { live() }
        val tickets = frames.map { f ->
            if (seam != null) { onSendForTest?.invoke(f); seam(f) } else memoEnqueue(transport!!, f, fence)
        }
        val outcomes = tickets.map { it.outcome.await() }
        if (!live()) return
        frames.filterIndexed { i, _ -> outcomes[i] != dev.ccpocket.app.net.TransientDisposition.WRITTEN }
            .forEach { send(it) }
    }

    /** While the chunks are still queued: a capture whose audio never leaves the phone gives up after the same
     *  final bound a sent one gets, instead of reading "uploading" for ever. */
    private fun armUploadGuard(id: String) {
        voiceTimeout?.cancel()
        voiceTimeout = scope.launch {
            delay(TRANSCRIBE_GIVE_UP_MS)
            if (captureId == id && voiceUploading.value && voice.value is VoiceState.Transcribing) giveUpTranscript()
        }
    }

    /**
     * The transcript wait of send [id], from the moment its audio left the phone. After [TRANSCRIBE_TIMEOUT_MS]
     * the wait turns neutral ([VoiceState.StillWaiting]: a late transcript is still used, retry is offered);
     * only [TRANSCRIBE_GIVE_UP_MS] gives up. A retry re-arms this for its own send.
     */
    private fun armTranscriptWait(id: String) {
        voiceTimeout?.cancel()
        voiceTimeout = scope.launch {
            delay(TRANSCRIBE_TIMEOUT_MS)
            if (captureId != id) return@launch
            if (voice.value is VoiceState.Transcribing) {
                voice.value = VoiceState.StillWaiting
                // voice input v2: the plain composer is back on screen (S3′) and offers a retry, so a send bar's ✓
                // no longer stands — whatever transcript arrives now lands in the composer, never sends
                voiceDowngrade(VoiceDowngrade.EligibilityLost)
            }
            delay(TRANSCRIBE_GIVE_UP_MS - TRANSCRIBE_TIMEOUT_MS)
            val v = voice.value
            if (captureId == id && (v is VoiceState.StillWaiting || v is VoiceState.Transcribing)) giveUpTranscript()
        }
    }

    /** Final: no send of this recording is waited for any longer. A retry starts a fresh one. */
    private fun giveUpTranscript() {
        voiceUploading.value = false
        voiceAttempts = emptySet()
        voiceFailed(VoiceState.Failed(Res.string.voice_no_response))
    }

    private fun onTranscript(f: Transcript) {
        // #266: bind to the conversation too, not just captureId. A capture dictated in session A whose
        // transcript arrives after the user jumped to session B must never land in B's composer — captureId
        // alone let it through because it isn't reset on session switch.
        if (f.convoId != convoId.value) return // a foreign capture
        // the current send, or an earlier send of the SAME recording a retry left in flight
        if (f.captureId != captureId && f.captureId !in voiceAttempts) return // a superseded/cancelled capture
        val v = voice.value
        if (v !is VoiceState.Transcribing && v !is VoiceState.StillWaiting) return
        if (f.ok) {
            voiceTimeout?.cancel()
            voiceFinal(f.text) // clears every send: a second transcript of this recording is dropped
            return
        }
        voiceAttempts = voiceAttempts - f.captureId
        if (voiceAttempts.isNotEmpty()) return // another send of this recording may still answer
        voiceTimeout?.cancel()
        voiceUploading.value = false
        voiceFailed(VoiceState.Failed(Res.string.voice_transcribe_failed, f.error))
    }

    /** Native engine only: stop() → Final guard. The remote engine waits with [armTranscriptWait]. */
    private fun startVoiceTimeout(ms: Long) {
        voiceTimeout?.cancel()
        voiceTimeout = scope.launch {
            delay(ms)
            if (voice.value is VoiceState.Transcribing) {
                voiceFailed(VoiceState.Failed(Res.string.voice_no_response))
            }
        }
    }

    // ── voice input v2: hosting VoiceSendFlow (docs/design/VOICE-INPUT-V2-REVIEW.md §11) ─────────────────

    /** A final transcript of the current capture, from either engine (the native Final, a whisper answer, or "" for
     *  a silent recording). Without a capture of the flow's — a state staged by hand — it lands as it always did. */
    private fun voiceFinal(text: String) {
        if (voiceCapture == null) { deliverTranscript(text); return }
        // a send bar asks once more before a refine goes out: a capture that could not send now must not spend a
        // refine on the computer (the link went down without a drop event, the session was degraded meanwhile…)
        if (voiceBarModeState.value == VoiceBarMode.EDIT_SEND && !voiceSendEligible()) voiceDowngrade(VoiceDowngrade.EligibilityLost)
        voiceEvent(VoiceSendFlow.Event.TranscriptFinal(text))
    }

    /** The capture failed (either engine): today's failure state and retry. From here it can never send — a retry's
     *  transcript lands in the composer. */
    private fun voiceFailed(failed: VoiceState.Failed) {
        voice.value = failed
        if (voiceBarModeState.value == VoiceBarMode.EDIT_SEND) voiceBarModeState.value = VoiceBarMode.EDIT_DONE
        voiceEvent(VoiceSendFlow.Event.TranscriptFailed)
    }

    /** The capture ended with nothing to keep (the microphone refused, a dismissed wait): close it in the flow. */
    private fun dropVoiceCapture() {
        if (voiceCapture != null) voiceEvent(VoiceSendFlow.Event.TapCancel)
    }

    /** Something a send-bar capture depended on changed: from here it can only land in the composer. Today's bar
     *  (LEGACY) is never touched — it behaves exactly as before. */
    private fun voiceDowngrade(cause: VoiceDowngrade) {
        val capture = voiceCapture ?: return
        if (capture.mode == VoiceBarMode.LEGACY) return
        if (voiceBarModeState.value == VoiceBarMode.EDIT_SEND) voiceBarModeState.value = VoiceBarMode.EDIT_DONE
        voiceEvent(VoiceSendFlow.Event.Downgrade(cause))
    }

    /** The link dropped mid-capture. Text that exists lands at once as "disconnected, kept, not sent"; a capture with
     *  no text yet carries on as today — its audio rides the outbox across the reconnect, a native recogniser does
     *  not need the link — but can no longer send. */
    private fun onVoiceLinkLost() {
        val phase = voiceFlow.phase
        val textExists = phase == VoiceSendFlow.Phase.REFINING || phase == VoiceSendFlow.Phase.HOLDING
        voiceDowngrade(if (textExists) VoiceDowngrade.Disconnected else VoiceDowngrade.EligibilityLost)
    }

    private fun voiceEvent(event: VoiceSendFlow.Event, leaving: Boolean = false, linkGone: Boolean = false) =
        applyVoiceEffects(voiceFlow.on(event), leaving, linkGone)

    /**
     * Carry out [voiceFlow]'s effects in order. [leaving]: the capture's conversation is being left, so no text may
     * land in the composer on screen. [linkGone]: the link to this computer is being dropped for good — a frame
     * queued now would flush into whichever computer is dialled next.
     */
    private fun applyVoiceEffects(effects: List<VoiceSendFlow.Effect>, leaving: Boolean = false, linkGone: Boolean = false) {
        for (e in effects) when (e) {
            is VoiceSendFlow.Effect.RequestRefine -> requestVoiceRefine(e.captureId, e.text)
            is VoiceSendFlow.Effect.CancelRefine -> if (!linkGone) {
                // best effort: frees the computer's refine slot sooner; a result already on its way is ignored
                val c = voiceCapture?.refineConvo ?: convoId.value
                if (c != null) scope.launch { runCatching { send(AudioCancel(c, e.captureId)) } }
            }
            is VoiceSendFlow.Effect.ShowRefining -> {
                // the transcript is in: nothing of the transcription is waited for any longer
                voiceTimeout?.cancel(); voiceAttempts = emptySet(); voiceUploading.value = false; keptAudio = null
                voice.value = VoiceState.Refining(e.original, sessionAgent.value?.let(::memoAgentWire).orEmpty())
            }
            is VoiceSendFlow.Effect.ShowPreview -> {
                voice.value = VoiceState.Preview(e.text, e.ranges)
                voiceCapture?.let { armVoiceHold(it.id) }
            }
            is VoiceSendFlow.Effect.SubmitSend -> submitVoice(e.captureId, e.text)
            is VoiceSendFlow.Effect.ToComposer -> {
                voiceCapture?.outcome = VoiceRefineTelemetry.toComposer(e.reason)
                clearVoice()
                landVoiceText(e.origin, e.text, e.reason, leaving)
            }
            // the caller (cancel, leaving, a refused microphone) tears down as it always has
            VoiceSendFlow.Effect.Discard -> voiceCapture?.outcome = VoiceRefineTelemetry.DISCARDED
            VoiceSendFlow.Effect.NoSpeech -> { showNotice(Res.string.voice_no_speech); clearVoice() }
            VoiceSendFlow.Effect.TranscribeFailed -> {} // the failure state and its retry are already up ([voiceFailed])
            is VoiceSendFlow.Effect.Finished -> endVoiceCapture(e.captureId)
        }
    }

    /** Ask the computer to refine the final transcript, and start the phone's own budget for the answer — from the
     *  transcript being ready, independent of the daemon's own timeout answer (§11). */
    private fun requestVoiceRefine(id: String, text: String) {
        val capture = voiceCapture?.takeIf { it.id == id }
        val c = convoId.value
        capture?.refineConvo = c
        capture?.refineRequested = true
        Telemetry.track(TelEvent.VoiceRefine, mapOf(TelKey.Outcome to VoiceRefineTelemetry.REQUESTED))
        if (c != null) {
            // agentHint is THIS session's agent: the daemon falls back to it only when it does not know the session's
            // own agent yet (a session with no running process) — never the phone's global default (§11)
            val agent = sessionAgent.value?.let(::memoAgentWire)
            scope.launch { send(TranscriptRefine(c, id, text, locale = voiceLocaleTag(), agentHint = agent)) }
        }
        voiceRefineDeadline?.cancel()
        voiceRefineDeadline = scope.launch {
            delay(REFINE_BUDGET_MS)
            voiceCapture?.takeIf { it.id == id }?.deadlineFired = true
            voiceEvent(VoiceSendFlow.Event.RefineDeadline(id))
        }
    }

    /** The highlight hold before a refined text with corrections is sent; eligibility is asked again at its end. */
    private fun armVoiceHold(id: String) {
        voiceHoldJob?.cancel()
        voiceHoldJob = scope.launch {
            delay(PREVIEW_HOLD_MS)
            voiceEvent(VoiceSendFlow.Event.HoldElapsed(id, eligibleNow = voiceSendEligible()))
        }
    }

    /** The refined dictation is cleared to go: the ordinary send path, without the composer's attachments. Its answer
     *  settles the capture — refused (a degraded session's gate…), the text lands in the composer instead. */
    private fun submitVoice(id: String, text: String) {
        beforeVoiceSubmitForTest?.invoke()
        val accepted = sendVoicePrompt(text)
        if (accepted) voiceCapture?.takeIf { it.id == id }?.outcome = VoiceRefineTelemetry.AUTO_SENT
        voiceEvent(VoiceSendFlow.Event.SendResult(id, accepted))
    }

    /** The refined-dictation entry into the send path: attachment-free, so nothing staged in the composer can ride
     *  along. Accepted = submitted; from there the prompt's own delivery recovery owns it (same promptId). */
    internal fun sendVoicePrompt(text: String): Boolean = sendPrompt(text, includeAttachments = false)

    /**
     * Text that is not sent goes back to the user. Into the composer on screen when it is still the capture's own —
     * today's [pendingVoiceText] path (App.kt appends it, places the caret at the end, raises the keyboard) — with
     * [reason] as the sticky reason line. Otherwise (the conversation was left, the computer changed) appended, once
     * and without a reason, to the draft of the conversation the capture STARTED in, never to whatever is open now.
     */
    private fun landVoiceText(origin: VoiceOrigin, text: String, reason: VoiceComposerReason?, leaving: Boolean) {
        val key = voiceCapture?.takeIf { it.origin == origin }?.draftKey ?: origin.composerKey
        val here = !leaving && convoId.value != null && origin.computerId == voiceComputerId() && key == composerKey()
        if (here) {
            pendingVoiceText.value = text
            voiceComposerReasonState.value = reason
        } else {
            saveDraft(key, appendVoiceTranscript(draftFor(key), text))
        }
    }

    /** The flow is done with capture [id]: drop its bookkeeping and timers, and leave a waiting or preview state. */
    private fun endVoiceCapture(id: String) {
        val capture = voiceCapture
        if (capture != null && capture.id != id) return
        if (capture?.refineRequested == true) trackVoiceRefineOutcome(capture)
        resetVoiceHost()
        val v = voice.value
        if (v is VoiceState.Refining || v is VoiceState.Preview) clearVoice()
    }

    /** The one terminal `voice_refine` of a dictation that asked for a refine: what became of it, how many corrections
     *  the answer carried, how long ✓ waited for it — buckets only ([VoiceRefineTelemetry]). */
    private fun trackVoiceRefineOutcome(capture: VoiceCapture) {
        val params = mutableMapOf<TelKey, Any>(TelKey.Outcome to (capture.outcome ?: VoiceRefineTelemetry.toComposer(null)))
        capture.refinedEdits?.let { params[TelKey.Edits] = VoiceRefineTelemetry.editsBucket(it) }
        val latency = if (capture.deadlineFired) VoiceRefineTelemetry.LATENCY_TIMEOUT
        else capture.refinedAfterMs?.let(VoiceRefineTelemetry::latencyBucket)
        latency?.let { params[TelKey.LatencyMs] = it }
        Telemetry.track(TelEvent.VoiceRefine, params)
    }

    private fun resetVoiceHost() {
        voiceCapture = null
        voiceRefineDeadline?.cancel(); voiceRefineDeadline = null
        voiceHoldJob?.cancel(); voiceHoldJob = null
        voiceBarModeState.value = VoiceBarMode.LEGACY
    }

    /** The answer to this phone's refine request. Only the current capture's, from the conversation the request went
     *  to, while it is out; a late one (after the deadline, an edit, a downgrade) or another capture's is dropped. */
    private fun onTranscriptRefined(f: TranscriptRefined) {
        val capture = voiceCapture ?: return
        if (f.captureId != capture.id || f.convoId != capture.refineConvo || voiceFlow.phase != VoiceSendFlow.Phase.REFINING) return
        // answered: the 10 s budget may no longer end this capture — the highlight hold would otherwise run into it
        // and land the original as "timed out" (review §11, constraints for the UI)
        voiceRefineDeadline?.cancel()
        capture.refinedAfterMs = capture.tapSendAtMs?.let { voiceNowMs() - it }
        if (f.ok) capture.refinedEdits = f.edits.size
        voiceEvent(VoiceSendFlow.Event.Refined(f.captureId, f.ok, f.text, f.edits, f.error, f.autoSend, eligibleNow = voiceSendEligible()))
    }

    /** The computer a capture belongs to: its binding's account id — the per-computer key the working set and the pins
     *  use. Without a binding (the demo, tests) there is only one computer to speak of. */
    private fun voiceComputerId(): String = paired.value?.accountId ?: VOICE_NO_BINDING

    /** The tag the refiner's instructions follow: the one the app's own strings are resolved by (Compose's current
     *  locale). The app has no shared dictation tag — iOS dictation reads the preferred languages itself, whisper
     *  takes none. */
    private fun voiceLocaleTag(): String? =
        runCatching { androidx.compose.ui.text.intl.Locale.current.toLanguageTag() }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Host-side bookkeeping of one voice input v2 capture — what [VoiceSendFlow] itself does not track. */
    private class VoiceCapture(val id: String, val origin: VoiceOrigin, val mode: VoiceBarMode) {
        /** Where text goes when the capture's conversation is gone: [origin]'s draft key, following the in-place
         *  re-key of a brand-new session to its real id ([migrateDraft]) like the composer itself does. */
        var draftKey: String = origin.composerKey
        var refineConvo: String? = null   // the conversation the refine request went to
        var tapSendAtMs: Long? = null     // ✓ on the send bar, for the latency bucket
        var refineRequested = false
        var refinedAfterMs: Long? = null  // ✓ → the daemon's answer
        var refinedEdits: Int? = null
        var deadlineFired = false
        var outcome: String? = null       // [VoiceRefineTelemetry]'s name for how it ended
    }

    private fun pushLevel(l: Float) {
        voiceLevels.add(l.coerceIn(0f, 1f))
        while (voiceLevels.size > LEVEL_WINDOW) voiceLevels.removeAt(0)
    }

    private fun showNotice(msg: StringResource, holdMs: Long = 2500) {
        voiceNotice.value = msg
        noticeJob?.cancel()
        noticeJob = scope.launch { delay(holdMs); voiceNotice.value = null }
    }

    private fun clearNotice() { noticeJob?.cancel(); voiceNotice.value = null }

    /**
     * The chat header's "+" was tapped while the computer can't be reached. Answered in the composer's own
     * transient line — the slot "didn't catch any speech" already uses — rather than with a dialog or a second
     * banner over a chat that is otherwise fine. Held longer than the voice notice: it explains a control the
     * user just found greyed out, and has to outlast the glance from the header down to the composer.
     */
    fun noteNewSessionUnavailable() = showNotice(Res.string.memo_new_session_offline, holdMs = NEW_SESSION_NOTICE_MS)

    /** The chat header's "+" was tapped with photos or files staged in this chat's composer. The new session's first
     *  prompt is sent through the same composer state, so they would ride into it: the sheet does not open, and this
     *  line — same slot, same hold — says what to do first. The send path itself is unchanged. */
    fun noteNewSessionAttachmentsStaged() =
        showNotice(Res.string.new_session_attachments_staged, holdMs = NEW_SESSION_NOTICE_MS)

    /** Reset all composer voice state (keeps [preferRemote] — it describes the device, not the session). */
    private fun clearVoice() {
        voiceStartJob?.cancel(); interruptJob?.cancel() // #266: no reset path may leave the start/interruption watchers live
        voice.value = VoiceState.Idle
        liveDictation.value = false
        liveFinal.value = ""
        livePartial.value = ""
        keptAudio = null
        captureId = null
        voiceAttempts = emptySet() // also fences off any chunk still queued for one of them
        voiceUploading.value = false
        usingNative = false
        voiceBarModeState.value = VoiceBarMode.LEGACY // no capture, no bar
    }

    private fun randomCaptureId(): String =
        Random.nextBytes(8).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    /** Pop the next queued ask into [pendingAsk] (or clear it) after the current card reached a terminal
     *  state. Ends the burst — resetting the "n / m" chip — once the queue drains. */
    private fun advanceAsk() {
        askBurstDone++
        pendingAsk.value?.let { askRisk.remove(ApprovalKey(it.convoId, it.askId)) } // the badge dies with its card
        val next = askQueue.removeFirstOrNull()
        pendingAsk.value = next
        if (next == null) {
            askBurstTotal = 0; askBurstDone = 0
            askQueueProgress.value = null
        } else {
            updateAskProgress()
            Telemetry.track(TelEvent.ApprovalShown, mapOf(TelKey.Tool to next.tool))
        }
    }

    private fun updateAskProgress() {
        askQueueProgress.value = if (askBurstTotal > 1) (askBurstDone + 1) to askBurstTotal else null
    }

    /** Drop the whole ask queue with the current card — session switch / machine switch / reset paths. */
    private fun clearAskQueue() {
        pendingAsk.value = null
        askQueue.clear()
        askBurstTotal = 0; askBurstDone = 0
        askQueueProgress.value = null
        askRisk.clear()
    }

    /** Is [ask] still the card at the head of the focused queue? Matched on (convoId, askId), so a re-emitted
     *  frame refreshing the card in place still counts as the same request. */
    private fun isCurrentAsk(ask: PermissionAsk?): Boolean =
        ask == null || pendingAsk.value?.let { it.convoId == ask.convoId && it.askId == ask.askId } == true

    /**
     * Decide the focused card. [ask] is the request the clicked card was COMPOSED with (audit 2026-10-04 H1):
     * when it is no longer the pending head — the click was a second tap on a card that already advanced —
     * nothing happens, so a double tap can never approve the next queued command the user has not read.
     * Null keeps the legacy "whatever is pending" behavior for callers that hold no ask.
     */
    fun resolve(
        decision: Decision, remember: Boolean = false, message: String? = null,
        // approval design M2 (only sent for asks whose grantOptions offered them):
        grantScope: String? = null,          // "task" | "session" — 允许本任务 / Session 记忆
        retrySafer: Boolean = false,         // 换种安全方式 (rides a DENY)
        constraints: List<String>? = null,
        ask: PermissionAsk? = null,
    ) {
        if (!isCurrentAsk(ask)) return
        val a = pendingAsk.value ?: return
        convoId.value ?: return
        val c = a.convoId // the verdict names the ask's own conversation, never a re-keyed one (audit M7)
        openSessionId()?.let(PushDismissal::dismiss) // issue #389: answered in the open chat — its tray alerts are stale
        advanceAsk()
        pendingApprovals.remove(ApprovalKey(a.convoId, a.askId))
        if (decision == Decision.ALLOW && (remember || grantScope == "session")) a.rule?.let { r ->
            if (r !in allowRules) allowRules.add(r)
            messages.add(ChatItem.RuleChip(r)) // drop the "always allowing X" chip into the stream
        }
        val decisionLabel = when {
            retrySafer -> "retry-safer"
            grantScope != null -> "allow-$grantScope"
            remember -> "always"
            else -> decision.name.lowercase()
        }
        Telemetry.track(TelEvent.ApprovalDecided, mapOf(TelKey.Decision to decisionLabel))
        scope.launch {
            send(
                PermissionVerdict(
                    c, a.askId, decision, message = message, remember = remember,
                    grantScope = grantScope, retrySafer = retrySafer, constraints = constraints,
                ),
            )
        }
    }

    /** M2 AttentionLease: the visible approval card's read-time heartbeat (30s cadence from the UI).
     *  Only for asks a grant-aware daemon opted in via [PermissionAsk.grantOptions] — an old daemon never
     *  sees the frame. Pauses ONLY the reading budget; the daemon's absolute deadline still rules. */
    fun sendAskHeartbeat(visible: Boolean) {
        if (visible) exposeFeature(ProductFeature.APPROVAL)
        val a = pendingAsk.value ?: return
        val c = convoId.value ?: return
        if (a.grantOptions == null) return
        scope.launch { send(ApprovalAttentionHeartbeat(c, a.askId, visible)) }
    }

    /** "收紧后续授权" on an autorun chip: revoke the task grant (or clear the session rule) so the NEXT
     *  matching action asks again. Never claims to roll back what already ran. */
    fun tightenAutoRun(item: ChatItem.AutoRun) {
        val c = convoId.value ?: return
        if (item.tightening || item.tightened) return
        val requestId = "gm-${randomCaptureId()}"
        val pending = PendingGrantMutation(
            convoId = c,
            eventId = item.eventId,
            rule = item.summary.takeIf { item.grantId == null },
        )
        pendingGrantMutations[requestId] = pending
        updateAutoRun(item.eventId) { it.copy(tightening = true) }
        val frame: Frame = if (item.grantId != null) RevokeGrant(c, item.grantId, requestId)
        else ClearAllowRule(c, item.summary, requestId) // session-rule hits carry no grant id
        sendGrantMutation(requestId, pending, frame)
    }

    private fun updateAutoRun(eventId: String, transform: (ChatItem.AutoRun) -> ChatItem.AutoRun) {
        val index = messages.indexOfFirst { it is ChatItem.AutoRun && it.eventId == eventId }
        val item = messages.getOrNull(index) as? ChatItem.AutoRun ?: return
        messages[index] = transform(item)
    }

    private fun sendGrantMutation(requestId: String, pending: PendingGrantMutation, frame: Frame) {
        scope.launch {
            send(frame)
            delay(GRANT_MUTATION_ACK_MS)
            if (pendingGrantMutations.remove(requestId) == pending) {
                pending.eventId?.let { eventId -> updateAutoRun(eventId) { it.copy(tightening = false) } }
            }
        }
    }

    /** Resolve any account-wide inbox ROW directly, without opening or attaching its conversation. The
     *  row is the subject here: no row, nothing to decide — which is why this may early-return, and why
     *  a surface holding the ask itself must use [resolveAskDirect] instead. */
    fun resolvePendingApproval(convoId: String?, askId: String, allow: Boolean) {
        // P1-3: exact composite removal; a caller that (legacy) only knows the askId falls back to the
        // first row carrying it — single-session behavior, unchanged
        val key = if (convoId != null) ApprovalKey(convoId, askId)
        else pendingApprovals.keys.firstOrNull { it.askId == askId } ?: return
        val row = pendingApprovals[key] ?: return
        resolveAskDirect(row.ask, allow)
    }

    /**
     * Decide an approval named by the ASK ITSELF rather than by an inbox row (issue #311).
     *
     * The distinction is not pedantic. [resolvePendingApproval] answers a bell-popover row, so it gives
     * up when that row is missing — correct there, fatal for a card that is on screen. A split column
     * holds its own [PermissionAsk], and the inbox can legitimately not have it: a `PendingApprovals`
     * reply clears and refills the map wholesale, so an ask arriving in that window is wiped, and an ask
     * decided elsewhere while we were offline is gone from the refill. The old path then destroyed the
     * card with NO verdict on the wire and the CLI sat there until it auto-denied — a click that looked
     * like it worked and did nothing. So the verdict is UNCONDITIONAL here, exactly as it is on the
     * focused path ([resolve]); the inbox bookkeeping is best-effort on top of it.
     *
     * Deliberately absent: the focused path's [allowRules] + `RuleChip` bookkeeping. Those describe the
     * OPEN conversation's UI — the chip lands in its transcript, the rule list gates its own cards — and
     * this ask belongs to a different one. The rule the user asked for rides `remember`/`grantScope` on
     * the verdict, which is where it actually takes effect (daemon-side), so nothing is lost.
     */
    fun resolveAskDirect(
        ask: PermissionAsk,
        allow: Boolean,
        remember: Boolean = false,
        grantScope: String? = null,          // "task" | "session" — 允许本任务 / Session 记忆
        retrySafer: Boolean = false,         // 换种安全方式 (rides a DENY)
        constraints: List<String>? = null,
        message: String? = null,             // the note that rides a question SKIP (#57)
    ) {
        val key = ApprovalKey(ask.convoId, ask.askId)
        if (pendingApprovals.remove(key) != null) {
            if (pendingAsk.value?.let { ApprovalKey(it.convoId, it.askId) } == key) {
                advanceAsk()
            } else if (askQueue.removeAll { it.convoId == key.convoId && it.askId == key.askId }) { // resolved elsewhere while queued
                askBurstTotal--
                updateAskProgress()
            }
        }
        sidePanes.noteApprovalResolved(ask.convoId, ask.askId) // #311: same decision, every surface showing it
        val decisionLabel = when { // same vocabulary as [resolve] — one funnel, whichever surface decided
            retrySafer -> "retry-safer"
            grantScope != null -> "allow-$grantScope"
            remember -> "always"
            allow -> "allow"
            else -> "deny"
        }
        Telemetry.track(TelEvent.ApprovalDecided, mapOf(TelKey.Decision to decisionLabel))
        scope.launch {
            send(
                PermissionVerdict(
                    ask.convoId, ask.askId, if (allow) Decision.ALLOW else Decision.DENY,
                    message = message, remember = remember, grantScope = grantScope,
                    retrySafer = retrySafer, constraints = constraints,
                ),
            )
        }
    }

    /** Pull the source-of-truth queue. Safe against an old daemon: it drops the additive unknown frame. */
    fun refreshPendingApprovals() {
        if (!demoMode.value && sessionActive.value && phase.value == ConnPhase.Ready) {
            scope.launch { send(ListPendingApprovals) }
        }
    }

    /** Answer an AskUserQuestion prompt: the picks (question text → label/comma-joined labels/"Other…" text)
     *  and/or a freeform [response] ride the ALLOW verdict; the daemon merges them into claude's updatedInput. */
    fun answerQuestions(answers: Map<String, String>?, response: String? = null, ask: PermissionAsk? = null) {
        if (!isCurrentAsk(ask)) return // a stale answer must not land on the next queued ask (see [resolve])
        val a = pendingAsk.value ?: return
        convoId.value ?: return
        val c = a.convoId // see [resolve]
        openSessionId()?.let(PushDismissal::dismiss) // issue #389: answered in the open chat — its tray alerts are stale
        advanceAsk()
        messages.add(ChatItem.QuestionsAnswered(answeredItems(a, answers, response)))
        Telemetry.track(TelEvent.ApprovalDecided, mapOf(TelKey.Decision to "answered"))
        scope.launch { send(PermissionVerdict(c, a.askId, Decision.ALLOW, answers = answers, response = response)) }
    }

    /**
     * Answer an AskUserQuestion named by the ASK ITSELF rather than by the focused card (issue #311).
     *
     * Same reason [resolveAskDirect] exists: a split column holds its own ask, and answering it must not
     * consult — let alone consume — whatever the focused conversation happens to be blocked on. The wire
     * is byte-identical to [answerQuestions]: an ALLOW carrying the `answers` map keyed by the EXACT
     * question text, which is what the daemon merges into claude's `updatedInput.answers`. Any other shape
     * reads to the CLI as "the user did not answer" (#57), so this must stay one construction with the
     * focused path, never a parallel one.
     */
    fun answerQuestionsDirect(ask: PermissionAsk, answers: Map<String, String>?, response: String? = null) {
        // the note lands in the column that showed the card, and that column's queue advances — both live
        // in SidePanes so there is exactly one place a pane's card is retired
        sidePanes.noteQuestionsAnswered(ask.convoId, ask.askId, answeredItems(ask, answers, response))
        Telemetry.track(TelEvent.ApprovalDecided, mapOf(TelKey.Decision to "answered"))
        scope.launch {
            send(PermissionVerdict(ask.convoId, ask.askId, Decision.ALLOW, answers = answers, response = response))
        }
    }

    /** Skip a question named by the ask itself (issue #311): a DENY carrying the note, so claude learns the
     *  user opted out instead of waiting out the timeout — the focused path's skip, one column over. */
    fun skipQuestionsDirect(ask: PermissionAsk, message: String) =
        resolveAskDirect(ask, allow = false, message = message)

    /** The stream note for an answered question: a freeform reply stands alone (no question owns it),
     *  otherwise one row per question the user actually picked something for. */
    private fun answeredItems(
        ask: PermissionAsk,
        answers: Map<String, String>?,
        response: String?,
    ): List<Pair<String, String>> =
        response?.takeIf { it.isNotBlank() }?.let { listOf("" to it.trim()) }
            ?: ask.questions.orEmpty().mapNotNull { q -> answers?.get(q.question)?.takeIf { it.isNotBlank() }?.let { q.question to it } }

    /** Timeout: the daemon already auto-denied; clear the prompt without re-sending, show the next queued ask. */
    fun dismissAsk(ask: PermissionAsk? = null) { if (pendingAsk.value != null && isCurrentAsk(ask)) advanceAsk() }

    /** Switch the execution/permission mode — applied on the next turn (issue #84), never interrupting a
     *  running turn (the daemon relaunches Claude before the next send; Codex carries it in-turn). */
    fun switchMode(m: PermissionMode, nativeMode: String? = null) {
        val c = convoId.value ?: return
        val normalizedNative =
            nativeMode?.takeIf {
                (sessionAgent.value ?: AgentKind.CLAUDE) == AgentKind.CLAUDE &&
                    it == CLAUDE_PERMISSION_MODE_AUTO
            }
        if (m == mode.value && normalizedNative == permissionMode.value) return
        mode.value = m
        permissionMode.value = normalizedNative
        switching.value = true
        scope.launch {
            send(SwitchMode(c, m, permissionMode = normalizedNative))
            delay(8000); switching.value = false // safety: clear if the daemon never re-announces
        }
    }

    /** Switch the model — routed through the daemon's `/model` interception; applied on the next
     *  turn (issue #84), never interrupting a running one. For OpenCode sessions, rejects models
     *  that lack a provider prefix (e.g. "deepseek-chat", "sonnet") — those are Claude/gateway ids
     *  and would cause silent launch hangs in the opencode backend. */
    fun switchModel(name: String) {
        val target = name.trim()
        if (convoId.value == null || target.isEmpty() || target == model.value) return
        // Keep model ids scoped to the active agent. OpenCode requires provider/model, Codex uses
        // Codex-shaped ids, and Claude remains permissive for gateway custom ids.
        if (!isModelCompatibleWithAgent(sessionAgent.value ?: AgentKind.CLAUDE, target)) return
        model.value = target // optimistic; the daemon's next SessionLive corrects it to the resolved id
        switchViaCommand("/model $target")
        // Reasoning and Fast are model capabilities, not global Codex switches. Clear a choice the
        // target model explicitly does not advertise before the next real turn can be rejected.
        val activeAgent = sessionAgent.value ?: AgentKind.CLAUDE
        val caps = modelCapabilities(activeAgent, target)
        val supportedEfforts = supportedReasoningEfforts(activeAgent, target)
        if (supportedEfforts != null && effort.value != null && effort.value !in supportedEfforts) switchEffort(null)
        if (caps?.acceptsServiceTier(serviceTier.value) == false) switchServiceTier(null)
    }

    /** Switch reasoning effort — routed through the daemon's `/effort` interception; applied on the next
     *  turn (issue #84), never interrupting a running one. */
    fun switchEffort(level: String?) {
        val target = level?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (convoId.value == null || target == effort.value) return
        effort.value = target // optimistic; the daemon's next SessionLive corrects it
        switchViaCommand("/effort ${target ?: "default"}")
    }

    /** Switch extended thinking (issue #345) — routed through the daemon's `/thinking` interception with
     *  the same next-turn semantics as effort. The UI gates on [supportsThinkingToggle] so this only ever
     *  fires at a daemon that advertised the command. */
    fun switchThinking(enabled: Boolean?) {
        if (convoId.value == null || enabled == thinking.value) return
        thinking.value = enabled // optimistic; the daemon's next SessionLive corrects it
        switchViaCommand("/thinking ${when (enabled) { true -> "on"; false -> "off"; null -> "default" }}")
    }

    /** Whether the daemon's model list for [agent] advertised a thinking toggle (issue #345). The switch
     *  hides itself when false — an old daemon would silently drop the OpenSession field and show a lie. */
    fun supportsThinkingToggle(agent: AgentKind = sessionAgent.value ?: AgentKind.CLAUDE): Boolean =
        agentModels[agent]?.supportsThinkingToggle == true

    private fun thinkingForSession(sessionId: String?, agent: AgentKind): Boolean? =
        sessionParams[sessionId]?.takeIf { it.agent == agent }?.thinking?.takeIf {
            thinkingChoiceCarries(agent, agentModels[agent])
        }

    fun switchServiceTier(tier: String?) {
        val c = convoId.value ?: return
        val target = tier?.trim()?.takeIf { it.isNotEmpty() }
        if (target == serviceTier.value) return
        serviceTier.value = target
        switching.value = true
        scope.launch {
            send(SwitchServiceTier(c, target))
            delay(8000); switching.value = false
        }
    }

    /** Send a daemon-intercepted relaunch command and hold the "switching" affordance until the next SessionLive. */
    private fun switchViaCommand(command: String) {
        val c = convoId.value ?: return
        if (daemonControlsBlocked) return
        memoHost.onManualSend() // a command of the user's own, like a message, pauses a memo batch
        switching.value = true
        scope.launch {
            send(SendPrompt(c, command))
            delay(8000); switching.value = false // safety: clear if the daemon never re-announces
        }
    }

    /** Clear the conversation — the daemon starts a fresh session (keeps model/effort/mode) and wipes history. */
    fun clearConversation() {
        val c = convoId.value ?: return
        if (daemonControlsBlocked) return
        memoHost.onManualSend() // nothing more of a memo batch may go into a conversation that is being wiped
        clearPromptLifecycleState()
        transcript.clearMessages(); chatTitle.value = null; contextUsed.value = null
        resetHistoryPaging() // #147: the wiped transcript's cursor dies with it
        clearBackgroundJobs()
        scope.launch { send(SendPrompt(c, "/clear")) }
    }

    /** True when `/simplify` is an available command in this workdir (gates the quick-action row). */
    fun hasSimplify(): Boolean = slashCommands.any { it.name == "simplify" }

    fun clearRule(rule: String) {
        val c = convoId.value ?: return
        val requestId = "gm-${randomCaptureId()}"
        val pending = PendingGrantMutation(convoId = c, rule = rule)
        pendingGrantMutations[requestId] = pending
        sendGrantMutation(requestId, pending, ClearAllowRule(c, rule, requestId))
    }

    fun clearAllRules() {
        val c = convoId.value ?: return
        val requestId = "gm-${randomCaptureId()}"
        val pending = PendingGrantMutation(convoId = c, clearAll = true)
        pendingGrantMutations[requestId] = pending
        sendGrantMutation(requestId, pending, ClearAllowRule(c, null, requestId))
    }

    /** Interrupt the current turn (composer ■): the session stays alive, generation stops. */
    fun cancelTurn() {
        val c = convoId.value ?: return
        scope.launch { send(CancelTurn(c)) }
    }

    /** Stop one background job from the task panel (issue #80): the daemon interrupts the agent's work for
     *  this session and settles the job's row killed. UI-guarded by a confirm — a real build is costly to lose. */
    fun stopBackgroundJob(jobId: String) {
        val c = convoId.value ?: return
        scope.launch { send(StopBackgroundJob(c, jobId)) }
    }

    fun backToBrowse() {
        fenceSessionNavigation()
        memoHost.onLeftChat() // leaving the target chat pauses what a memo batch had left to send
        val c = convoId.value
        val dir = sessionsDir.value // non-null = we land on the session list: re-pull it so the rows reflect this session's run
        // #349: landing on that list IS a browse intent, so its re-list answer is wanted. (dir == sessionsDir
        // would admit it anyway; keeping the two in lockstep is what makes a follow-up backToDirectories —
        // which clears both — drop the reply instead of bouncing the user back into the list.)
        browseIntentDir = dir
        // observing or idle -> reclaim; still executing -> leave it running in the background.
        // One coroutine for both sends: the re-list must see the close, not race it.
        // a memo batch just delivered into this chat: its first output may not have arrived yet, so "not
        // streaming" does not mean idle — reclaiming now would close the session under the task
        val closeConvo = c?.takeIf { (observing.value || !streaming.value) && !memoHost.fedRecently(it) }
        scope.launch {
            closeConvo?.let { send(CloseSession(it)) }
            dir?.let { send(ListSessions(it)) }
        }
        clearPromptLifecycleState()
        convoId.value = null
        chatTitle.value = null
        // a turn left running in the background is no longer this screen's: nothing would clear the flag (its
        // TurnDone no longer matches convoId), and the list's busy/finished poll skips while it reads true
        streaming.value = false
        transcript.clearMessages()
        stashHistory() // back to the list is the commonest way out of a session — and back into it
        resetHistoryPaging() // #147
        pendingImages.clear()
        clearFileUploads()
        clearBackgroundJobs()
        observing.value = false; sessionObservation.value = null
        abandonVoice()
    }

    /**
     * Jump from this chat straight into another project's session (issue #165) — the switcher's whole point
     * is that this costs one tap instead of a walk back out to the project list and in again.
     *
     * [openSession] already reclaims-or-leaves the outgoing conversation on exactly the rule [backToBrowse]
     * uses (a still-running turn keeps running in the background), so the only extra work here is pointing
     * the BACK stack at the session we're landing on: without it, backing out of a switched-into session
     * would drop the user at the project they came FROM, which reads as the switch having been undone.
     * The caller saves the outgoing draft first — it owns the composer text, same as the back button.
     */
    fun switchToSession(item: SessionSwitcherItem) {
        if (item.current) return // the row is on screen already; a tap that reopens it would just flash
        // hold the chat on screen across the round trip — see [switchingSession]. Only when we're actually
        // IN a chat: switching from the project list should keep showing the list, as it always has.
        // Preserve an existing hold on a duplicate tap: after the first open worker runs, convoId is null,
        // but the original in-flight transition still owns the chat route until it lands/fails/times out.
        switchingSession.value = switchingSession.value || convoId.value != null
        pointBackAtSessions(item.dirKey)
        // Optimistic touch so the sheet re-orders under the tap. The daemon's SessionLive re-touches with
        // the authoritative id right after (a fork or lock-heal can hand back a different one), so a
        // wrong guess self-corrects instead of sticking in the MRU.
        rememberOpenedSession(item.dirKey, item.sessionId, item.title, item.agent, markSeen = false)
        openSession(item.dirKey, item.sessionId, title = item.title, agent = item.agent)
    }

    /** Point the chat's BACK at [dirKey]'s session list — the list a session reached without passing through
     *  it returns to. Shared by [switchToSession] and [followNewTaskFromChat]: one meaning of "this chat now
     *  lives in that project". */
    private fun pointBackAtSessions(dirKey: String) {
        sessionsDir.value = dirKey
        legacySessions = emptyList() // #360: the previous project's daemon rows must not be merged under this one
        listSessions(dirKey) // freshen that project's list so the back trip doesn't show the old one's
    }

    /** Leaving the chat or losing the connection invalidates any in-flight capture. [linkGone]: the link to this
     *  computer is dropped for good ([disconnect]), so not even a refine cancel may be queued. */
    private fun abandonVoice(linkGone: Boolean = false) {
        voiceCapture?.let { capture ->
            // today's bar drops an unfinished capture, exactly as before; a send-bar capture cancels its refine and
            // keeps the text it already has in the draft of the conversation it started in (§11)
            val event = if (capture.mode == VoiceBarMode.LEGACY) VoiceSendFlow.Event.TapCancel
            else VoiceSendFlow.Event.Downgrade(VoiceDowngrade.LeftConversation)
            voiceEvent(event, leaving = true, linkGone = linkGone)
        }
        stopCapture(notifyDaemon = false) // the session is going away — an AudioCancel would be moot
        resetVoiceHost()
        micPermissionSheet.value = false
        clearNotice()
        voiceComposerReasonState.value = null // the reason line belongs to the composer being left
    }

    /** The open chat is a read-only observe view by POLICY (a bound member or an observe-only open): no take-over. */
    fun observationReadOnly(): Boolean = observing.value && sessionObservation.value?.readOnly == true

    /**
     * Set (non-null) or clear (null) the read-only Dot binding of a managed member from the session-info sheet
     * (docs/design/DOTS-SESSION-OBSERVABILITY.md §4.2). One owner request; the daemon refuses while this computer
     * drives the session, and the managed list is re-read either way so the row shows the committed state.
     */
    fun setSessionObservation(workdir: String, agent: AgentKind, sessionId: String, binding: dev.ccpocket.protocol.ObservationBinding?) {
        if (!daemonSessionObservation.value || sessionObservationBusy.value) return
        val computer = paired.value?.accountId ?: return
        sessionObservationBusy.value = true
        sessionObservationError.value = null
        scope.launch {
            try {
                val outcome = managedCall(computer, workdir, agent, mutation = true) {
                    dev.ccpocket.protocol.SetSessionObservation(requestId = it, workdir = workdir, agent = agent, sessionId = sessionId, binding = binding)
                }
                val error = when (outcome) {
                    is ManagedCallOutcome.Reply -> (outcome.frame as? dev.ccpocket.protocol.ManagedSessionsState)?.error?.let(::managedErrorOf)
                        ?: if (outcome.frame is dev.ccpocket.protocol.ManagedSessionsState) null else dev.ccpocket.app.ui.session.ManagedSessionsError.INTERNAL
                    ManagedCallOutcome.Disconnected -> dev.ccpocket.app.ui.session.ManagedSessionsError.DISCONNECTED
                    ManagedCallOutcome.Timeout -> dev.ccpocket.app.ui.session.ManagedSessionsError.UNCONFIRMED
                    ManagedCallOutcome.Unsupported -> dev.ccpocket.app.ui.session.ManagedSessionsError.UNSUPPORTED
                }
                sessionObservationError.value = error?.let { ObservationBindFailure(sessionId, it) }
                if (error == null) {
                    // the list is re-read now; an open observe view re-reads the binding itself (within ~8 s) and
                    // re-announces, so its bar flips to read-only / back without reopening. A bound session can
                    // never be an open CONTROLLABLE chat here: the daemon refused the bind while it was live.
                    refreshManagedList(workdir)
                }
            } finally {
                sessionObservationBusy.value = false
            }
        }
    }

    /** Take over an observed (terminal-running) session: stop the read-only tail, resume a controllable process. */
    fun takeOver() {
        if (daemonControlsBlocked) return
        val obs = convoId.value
        val sid = currentSessionId ?: return
        val wd = workdir.value ?: return
        scope.launch {
            obs?.let { send(CloseSession(it)) }
            clearPromptLifecycleState()
            transcript.clearMessages(); convoId.value = null; observing.value = false; sessionObservation.value = null
            resetHistoryPaging() // #147: the take-over open replays in full
            // "Continue here" resumes under the Settings default mode — omitting it fell back to the
            // wire default (ask each step), ignoring the user's chosen mode (issue #50). Model/effort
            // still restore per-session, same as openSession.
            val saved = sessionParams[sid]
            val agent = saved?.agent ?: sessionAgent.value ?: AgentKind.CLAUDE
            // Restored verbatim, exactly as openSession does: an alias follows the CLI's current resolution,
            // a full id is the user's explicit pin.
            val savedModel = saved?.model
            val takeoverModel = compatibleModelForAgent(agent, savedModel)
            val requestedEffort = saved?.effort ?: if (agent == AgentKind.CODEX) null else defaultEffortFor(agent)
            val supportedEfforts = supportedReasoningEfforts(agent, takeoverModel, targetWorkdir = wd)
            val takeoverEffort = requestedEffort.takeIf { candidate ->
                candidate == null || supportedEfforts == null || candidate in supportedEfforts
            }
            mode.value = defaultMode.value
            permissionMode.value = defaultPermissionMode.value.takeIf { agent == AgentKind.CLAUDE }
            serviceTier.value = launchServiceTier(agent, takeoverModel, wd, sid)
            // #345: same per-session restore as openSession — a takeover must not silently re-enable thinking
            val takeoverThinking = thinkingForSession(sid, agent)
            thinking.value = takeoverThinking
            send(
                OpenSession(
                    wd,
                    sid,
                    model = takeoverModel,
                    mode = defaultMode.value,
                    // A Codex takeover is an existing session and must not inherit #237's new-session
                    // default. Other backends keep their established fallback to the Settings effort.
                    effort = takeoverEffort,
                    takeOver = true,
                    agent = agent,
                    lastEventSeq = lastEventSeqFor(sid),
                    permissionMode = permissionMode.value,
                    serviceTier = serviceTier.value,
                    thinking = takeoverThinking,
                ),
            )
        }
    }

    /** Explicitly end the session now (force-reclaim the claude process), even if it is still running. */
    fun stopSession() {
        fenceSessionNavigation()
        convoId.value?.let { c -> scope.launch { send(CloseSession(c)) } }
        streaming.value = false
        clearPromptLifecycleState()
        convoId.value = null
        chatTitle.value = null
        transcript.clearMessages()
        stashHistory() // stopping ends the process, not the transcript: the cursor stays good for a cold resume
        resetHistoryPaging() // #147
        pendingImages.clear()
        clearFileUploads()
        clearBackgroundJobs()
        abandonVoice()
    }

    fun backToDirectories() {
        // "All projects" is reachable from inside a live chat (the switcher sheet, App.kt onAllProjects).
        // Leaving a chat here must tear it down exactly like BACK does — and, load-bearing, null convoId:
        // the #226 fence this raises makes acceptsSessionLive reject every reattach/reemit while fenced, so
        // a chat left bound (convoId != null) freezes its live state and dies on the next reconnect until
        // the user backs all the way out and reopens. Delegate the chat teardown, then drop to directories.
        if (convoId.value != null) backToBrowse()
        fenceSessionNavigation()
        browseIntentDir = null // #349: BACK retires the browse intent, so a reply still in flight can't re-enter the list
        clearSessionsOpening()
        sessionsDir.value = null
        sessions.clear()
        // #360: the daemon rows went with the list — a managed read landing now must not resurrect them
        legacySessions = emptyList(); managedListLoading.value = false
    }

    /** Raise the #226 browse fence and abandon an open transition the user explicitly backed out of. */
    private fun fenceSessionNavigation() {
        sessionNavigationFenced = true
        if (openInFlight != null || opening.value || switchingSession.value) {
            cancelOpenDiagnostic()
            openGen++ // invalidates the abandoned request's 8s safety-net coroutine
            openJob?.cancel(); openJob = null
            openInFlight = null
            lastOpenAttempt = null
            pendingNewOpenWd = null
            opening.value = false
            switchingSession.value = false
            openTimedOut.value = false
        }
    }

    internal companion object {
        /**
         * Convo-less PocketError codes that answer a session-list action (archive/restore, #202) — never an
         * OpenSession and never the open chat. Deliberately narrow: `internal`/`unsupported` and the
         * share/bridge/collaborator codes can be the refusal of an OpenSession too, and the wire does not say
         * which request an unscoped error answers, so those keep the existing routing.
         */
        private val LIST_ACTION_ERROR_CODES = setOf("archive_failed")

        /** The daemon's code for "the handler of your request threw" — carries no hint of which request. */
        private const val ERROR_INTERNAL = "internal"

        /** The daemon's refusals that name the refused frame by its class name: the unhandled-frame fall-through,
         *  the control plane not being wired yet, and the restricted-credential ingress guards. */
        private val REFUSED_FRAME_PATTERNS = listOf(
            Regex("""^frame not handled by daemon: ([A-Z][A-Za-z0-9]*)$"""),
            Regex("""^the daemon isn't ready for ([A-Z][A-Za-z0-9]*)$"""),
            Regex("""^not permitted for a [^:]+: ([A-Z][A-Za-z0-9]*)$"""),
        )

        private fun refusedFrameName(message: String): String? =
            REFUSED_FRAME_PATTERNS.firstNotNullOfOrNull { it.find(message)?.groupValues?.get(1) }

        /** Which non-session request a refused frame starts. Names come from the classes, so a rename follows. */
        private val NON_SESSION_REQUEST_FRAMES: Map<String, NonSessionRequest> = buildMap {
            fun put(r: NonSessionRequest, vararg k: kotlin.reflect.KClass<*>) = k.forEach { c -> c.simpleName?.let { put(it, r) } }
            put(NonSessionRequest.USAGE, FetchUsage::class)
            put(NonSessionRequest.QUOTA, ClaudeQuotaGet::class)
            put(NonSessionRequest.SCHEDULES, ScheduleList::class, ScheduleCreate::class, ScheduleCancel::class)
            put(NonSessionRequest.SKILLS, FetchSkillCatalog::class)
            put(NonSessionRequest.GIT_STATUS, FetchGitStatus::class)
            put(NonSessionRequest.GIT_DIFF, ReadGitDiff::class)
            put(NonSessionRequest.GIT_ACTION, GitAction::class, AddWorktree::class, RemoveWorktree::class)
            put(NonSessionRequest.WORKTREES, ListWorktrees::class)
            put(NonSessionRequest.CHANGED_FILES, ListSessionFiles::class)
            put(NonSessionRequest.FILE, ReadFile::class, ReadFileDiff::class, ExportFile::class)
            put(
                NonSessionRequest.OTHER, ListDirectories::class, ListHomeHistory::class, ListSessions::class, ListManagedSessions::class,
                ListArchivedSessions::class, ListPathEntries::class, FetchModels::class, FetchAuthStatus::class,
                FetchPresets::class, SetPushPrefs::class, SetApprovalPrefs::class,
            )
        }

        /** The folder browser's workdir anchor (issue #152): the literal "~" the daemon expands to ITS
         *  home. Also the [PathEntries] routing key that separates browser replies from @-completion
         *  ones — a real session's workdir is never the bare "~" (SessionLive carries the resolved path). */
        const val BROWSE_HOME = "~"

        /** #152 复核 (pure, for tests): fold a home-browse [PathEntries] reply into the held browseListing.
         *  Replies can arrive out of order over the relay (drill fast → a drilled-past level's slow reply
         *  lands AFTER the current level's), so only the reply answering the LATEST request ([lastSub]) is
         *  accepted; a stale one is dropped. Letting it clobber the fresh listing would strand the picker
         *  on the loading skeleton forever — browseRows keys on subPath and no request is pending to
         *  repair it. */
        fun foldBrowseReply(held: PathEntries?, reply: PathEntries, lastSub: String?): PathEntries? =
            if (reply.subPath == lastSub) reply else held
        const val FIRST_GRACE_MS = 2_000L     // first connect: show the skeleton this long before "can't reach server"
        const val RECONNECT_GRACE_MS = 6_000L // a reconnect already keeps the old list under a banner
        const val RECONNECT_BANNER_GRACE_MS = 2_500L // hold the Ready look this long on a blip before the Reconnecting banner (#28)
        const val LIST_WAIT_MS = 6_000L       // after Attached, wait this long for the list before "computer offline"
        const val CONNECT_TIMEOUT_MS = 12_000L // no Attached within this → treat the connect as wedged, force a retry
        const val SOCKET_RETIRE_TIMEOUT_MS = 3_000L // #142: bounded wait for the old socket to really close before dialing anew
        const val TRANSPORT_COALESCE_MS = 3_000L    // #143: reconnect triggers within this of an in-flight attempt merge into it
        const val STABLE_LINK_RESET_MS = 60_000L    // #144: the retry ladder resets only after the link stays up this long
        const val GRANT_MUTATION_ACK_MS = 12_000L   // no daemon ack = keep local authorization state unchanged

        /** #143 (pure, for tests): should this reconnect trigger merge into the attempt already in flight?
         *  Only non-forced RECONNECT triggers coalesce, and only while an attempt is actually running and
         *  recent — a long-lived healthy connectJob (isActive for the socket's whole life) must not absorb
         *  a deliberate later teardown, which is what the time window is for. */
        fun shouldCoalesceReconnect(force: Boolean, reconnect: Boolean, attemptInFlight: Boolean, sinceLastLaunchMs: Long): Boolean =
            !force && reconnect && attemptInFlight && sinceLastLaunchMs < TRANSPORT_COALESCE_MS
        const val DIRECT_RETRY_COOLDOWN_MS = 60_000L // after a failed direct probe, stay on the relay this long before re-probing
        const val MAX_IMAGES = 4
        const val IMG_MAX_DIM = 1024 // longest side, true 1× pixels
        const val IMG_MAX_BYTES = 90_000 // per-image compression target (~120 KB base64)
        // Four photos ride one SendPrompt. Allow 2× the JPEG target and leave the rest of the
        // 4 MiB wire frame for the prompt, JSON and encryption overhead.
        const val IMAGE_BUDGET_B64 = 960_000
        fun base64Len(rawBytes: Int) = 4 * ((rawBytes + 2) / 3)

        const val LEVEL_WINDOW = 48                  // rolling waveform samples (~4 s at 12 Hz)
        // Remote dictation, counted from the moment the audio left the phone (or was queued, on a connection
        // that does not report writes). Past TIMEOUT the wait turns neutral and a late transcript still lands;
        // GIVE_UP is final. 90 s covers the daemon's own worst case — audio conversion (15 s) plus whisper
        // (WHISPER_TIMEOUT_S = 60 s), after which it answers "transcription timed out" itself — with margin
        // for the trip back.
        const val TRANSCRIBE_TIMEOUT_MS = 15_000L
        const val TRANSCRIBE_GIVE_UP_MS = 90_000L
        const val NATIVE_FINAL_TIMEOUT_MS = 8_000L   // native engine: stop() → Final guard
        // voice input v2 (review §11): the phone's own budget for a refine, from the final transcript — it never waits
        // on the daemon's 12 s timeout answer — and how long corrected words stay highlighted before the text is sent
        const val REFINE_BUDGET_MS = 10_000L
        const val PREVIEW_HOLD_MS = 700L
        /** [VoiceOrigin.computerId] when there is no binding (the demo, tests): one computer, nothing to tell apart. */
        internal const val VOICE_NO_BINDING = "local"
        /** Lean history: how many fetched full pictures are kept at once — what one viewer session pages through. */
        /** How long after an older-history request the same page is not asked for again. Just under the chat
         *  list's own retry interval (`HISTORY_PAGE_RETRY_MS`, 30 s), so that retry goes through. */
        const val HISTORY_PAGE_RESEND_MS = 25_000L
        const val FULL_IMAGES_KEPT = 8
        /** How long a full-picture request may go unanswered before the viewer stops waiting. A 150 KB picture
         *  took 6–16 s over the lossy link this was measured on, so the bound is generous on purpose. */
        const val FULL_IMAGE_TIMEOUT_MS = 45_000L

        // file uploads (issue #90)
        const val MAX_FILES = 6                      // staged at once — matches the chip strip's comfortable width
        // Raw bytes per FileChunk. 768 000 raw → exactly 1 024 000 base64 chars (multiple of 3: no
        // mid-stream padding), ~1.0 MiB per wire frame after the JSON envelope + Noise AEAD tag —
        // a 4× margin under the relay's 4 MiB frame cap, big enough that a 200 MB file is ~274
        // frames, small enough that asks/heartbeats interleave between chunks on the shared socket.
        const val FILE_CHUNK_RAW = 768_000
        const val UPLOAD_ACK_TIMEOUT_MS = 20_000L    // last chunk → FileUploaded receipt guard ("update the daemon" state)
        // Pacing on FileUploadProgress receipts: chunks allowed ahead of the computer's on-disk prefix
        // (8 × 768 KB ≈ 6 MB in flight — above the bandwidth-delay product of any phone uplink, small enough
        // that asks/heartbeats never queue behind a whole video).
        const val FILE_UPLOAD_WINDOW = 8
        const val FILE_UPLOAD_STALL_MS = 60_000L     // no receipt for this long while chunks are owed → failed
        const val FILE_UPLOAD_PROBE_MS = 30_000L     // window full and still no first receipt → daemon predates them
        // Floor uplink assumed for a daemon without receipts: the deadline covers the whole queued transfer.
        const val FILE_UPLOAD_MIN_BYTES_PER_S = 64L * 1024

        /** Receipt deadline after the last chunk was QUEUED for a daemon that sends no progress: queued bytes
         *  may still be crossing the uplink, so scale with size (a 200 MB video ≈ 53 min worst case). */
        fun fileAckFallbackMs(totalBytes: Long): Long = UPLOAD_ACK_TIMEOUT_MS + totalBytes * 1000 / FILE_UPLOAD_MIN_BYTES_PER_S

        /** Chunks a raw file of [total] bytes into ceil(total / [FILE_CHUNK_RAW]) frames, floored at 1 (an
         *  empty file still sends one terminal chunk carrying `last=true`). Extracted so the large-file
         *  boundary — a 200 MB video is 274 frames, and an exact multiple must NOT emit a trailing empty
         *  chunk — stays unit-testable (issues #90/#98). */
        fun fileChunkParts(total: Int): Int = ((total + FILE_CHUNK_RAW - 1) / FILE_CHUNK_RAW).coerceAtLeast(1)

        /** [codexCatalogContext] of a legacy (unscoped, older-daemon) Codex list: it describes every directory. */
        private const val CODEX_ANY_CONTEXT = "*"

        const val K_NOTIFY = "notify_on_complete"    // SecureStore flag: "0" = task-complete push off (default on)
        const val K_PRIVACY_CONSENT = "privacy_disclosure_accepted" // SecureStore flag: "1" = the 5.1.2(i) data disclosure was accepted
        // the platform tag ("apns"/"apns_sandbox"/"fcm") of the last token registered — kept so a later
        // "notifications off" can still send the clearing register on a launch that never got a token
        const val K_PUSH_PLATFORM = "push_platform_last"
        const val K_DEFAULT_MODE = "default_session_mode" // SecureStore: PermissionMode.name seeding new sessions (default DEFAULT)
        const val K_DEFAULT_PERMISSION_MODE = "default_session_permission_mode" // backend-native mode (`auto`), "" = legacy mode
        const val K_FULL_ACCESS_CONFIRMED = "full_access_start_confirmed" // SecureStore flag: "1" = the new-session Full-access confirmation was accepted once
        const val K_DEFAULT_EFFORT = "default_session_effort" // SecureStore: effort level for new sessions ("" = model default)
        const val K_DEFAULT_CODEX_EFFORT = "default_session_effort_codex" // SecureStore: Codex-only effort; never overwrites Claude
        const val K_DEFAULT_OPENCODE_EFFORT = "default_session_effort_opencode" // SecureStore: OpenCode-only effort
        const val K_DEFAULT_KIMI_EFFORT = "default_session_effort_kimi" // SecureStore: Kimi-only effort
        const val K_DEFAULT_ZCODE_EFFORT = "default_session_effort_zcode" // SecureStore: ZCode-only thought level
        const val K_DEFAULT_DSH_EFFORT = "default_session_effort_dsh" // SecureStore: DSH-only effort (issue #255)
        const val K_DEFAULT_ANTIGRAVITY_EFFORT = "default_session_effort_antigravity"
        const val K_DEFAULT_SERVICE_TIER = "default_session_service_tier" // Codex `priority` = Fast; "" = account default
        const val K_DEFAULT_MODEL = "default_session_model"   // SecureStore: Claude model id for new sessions ("" = CLI default)
        const val K_DEFAULT_CODEX_MODEL = "default_session_model_codex" // SecureStore: Codex model id for new sessions
        const val K_DEFAULT_OPENCODE_MODEL = "default_session_model_opencode" // SecureStore: OpenCode provider/model id for new sessions
        const val K_DEFAULT_KIMI_MODEL = "default_session_model_kimi" // SecureStore: Kimi model alias for new sessions (issue #206)
        const val K_DEFAULT_ZCODE_MODEL = "default_session_model_zcode" // SecureStore: ZCode model id for new sessions (issue #228)
        const val K_DEFAULT_DSH_MODEL = "default_session_model_dsh" // SecureStore: DSH model id — reserved; v1 has no model switching (issue #255)
        const val K_DEFAULT_ANTIGRAVITY_MODEL = "default_session_model_antigravity"
        private val LEGACY_EFFORT_OPTIONS = listOf("low", "medium", "high", "xhigh", "max")
        const val K_CONTEXT_WINDOW_OVERRIDE = "context_window_override" // SecureStore: LEGACY global statusline denominator in tokens ("" = follow derived window); now the fallback tier under K_CONTEXT_WINDOW_OVERRIDES
        const val K_CONTEXT_WINDOW_OVERRIDES = "context_window_overrides" // SecureStore: TSV modelId\ttokens per line — per-model denominators (issue #169)
        const val K_DEFAULT_AGENT = "default_session_agent"   // SecureStore: AgentKind.name new sessions start under (default CLAUDE)
        const val K_AGENT_FILTER = "sessions_agent_filter"    // SecureStore: "both" | one agent key | comma-joined keys — project/session filter (#31/#188/#248, see AgentFilter.kt)
        const val K_VIEW_MODE = "projects_view_mode"          // SecureStore: "tree" | "flat" for the Projects screen
        const val K_PINNED = "pinned_projects"                 // SecureStore, pre-#362 and now read-only: '\n'-joined device-global pins, kept as the migration backup
        private const val TEST_MEMO_CONNECTION = -1
        const val K_MEMO_FEATURE = "memo_feature_on"           // SecureStore: "1" = Settings ▸ Experimental ▸ voice memo → tasks is on (default off)
        const val K_MEMO_CONSENT_PREFIX = "memo_consent:"      // SecureStore: "memo_consent:<accountId>:<deviceId>" → accepted disclosure version
        const val K_WORKING_SET_PREFIX = "working_set_mru:"    // SecureStore: "working_set_mru:<accountId>" → TSV dirKey\tsessionId\ttitle\tproject\tat\tagent — that computer's switcher MRU (issue #165)
        const val K_DRAFT_PREFIX = "draft:"                    // SecureStore: "draft:<sessionId|convoId|workdir>" → unsent composer text for that conversation
        const val K_SESSION_PARAMS = "session_params"          // SecureStore: TSV sid\tmode\tmodel\teffort\tagent per line (last 100 sessions)
        const val K_FONT_SCALE = "chat_font_scale"            // SecureStore: chat text scale factor (Float string, default 1.0)
        const val K_THEME_MODE = "appearance_theme_mode"      // SecureStore: ThemeMode name (SYSTEM/LIGHT/DARK; issue #63)
        const val K_ACCENT_THEME = "appearance_accent_theme"  // SecureStore: AccentTheme name (POCKET/CODEX; issue #204)
        const val K_REPATH_AUTO = "repath_auto" // SecureStore: "off" disables the #404 idle re-path (on by default on every platform)
        const val K_VOICE_ENGINE = "voice_engine"             // SecureStore: "whisper" = transcribe on the computer; "" = native dictation when available
        const val K_VOICE_AFTER_DICTATION = "voice_after_dictation" // SecureStore: "send" = ✓ refines then sends (voice input v2); anything else = into the composer
        const val K_VOICE_REFINE_ACK = "voice_refine_ack"     // SecureStore flag: "1" = the voice-refine disclosure was accepted on this device
        const val K_FILES_HIDDEN_PREFIX = "files_show_hidden:" // SecureStore: "files_show_hidden:<workdir>" → "1" = 文件浏览显示 . 开头的隐藏项
        const val FILE_TREE_LIMIT = 2_000                      // 文件浏览每层的条目上限（= daemon listPathEntries 的硬上限）
        const val FONT_SCALE_MIN = 0.85f                       // smallest chat text scale (Settings slider lower bound)
        const val FONT_SCALE_MAX = 1.4f                        // largest chat text scale (eye-comfort upper bound)
        // auto-continue fires this long AFTER the parsed limit reset (issue #137) — absorbs clock skew
        // between the CLI's reported epoch and the account's actual window flip
        const val LIMIT_RESUME_MARGIN_MS = 90_000L
    }
}

private const val REFRESH_SPINNER_SAFETY_MS = 4_000L // spinner never outlives a lost reply by more than this

/** Origin of [PocketRepository.voiceNowMs]: a monotonic clock, so a latency bucket never jumps with the wall clock. */
private val voiceClockOrigin = kotlin.time.TimeSource.Monotonic.markNow()

/** #142: cancel the previous connection's job and WAIT (bounded) until it has actually finished — its
 *  socket closed and its writers off the shared outboxes — before the next connection dials. cancel()
 *  alone is cooperative, which is exactly how the two-socket overlap (relay supersede mutual-kick) was
 *  born. Bounded so a wedged close can't stall reconnecting; the connection-generation guard inside the
 *  E2E connections fences any straggler that outlives the bound. */
internal suspend fun retireJobBounded(prev: Job?, timeoutMs: Long) {
    prev ?: return
    prev.cancel()
    withTimeoutOrNull(timeoutMs) { prev.join() }
}

// ── per-agent state slots (issue #348) ────────────────────────────────────────────────────────────
//
//  A live VIEW of one key of a snapshot state map, wearing the `MutableState` face the pre-#348
//  single-backend call sites (and their tests, which assign through it) already speak. A view rather
//  than a mirrored copy on purpose: two holders of the same reading are two chances for the strip and
//  the sheet to disagree about a billing number.

/** The nullable slot: writing null REMOVES the key, so "no reading" stays absent from the map that the
 *  multi-agent surfaces iterate — a lingering null entry would draw an empty section per agent. */
private fun <V : Any> agentSlot(
    map: androidx.compose.runtime.snapshots.SnapshotStateMap<AgentKind, V>,
    agent: AgentKind,
): MutableState<V?> = object : MutableState<V?> {
    override var value: V?
        get() = map[agent]
        set(v) { if (v == null) map.remove(agent) else map[agent] = v }
    override fun component1(): V? = value
    override fun component2(): (V?) -> Unit = { value = it }
}
