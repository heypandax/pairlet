package dev.ccpocket.daemon.agent

import dev.ccpocket.protocol.TokenUsage
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Provider-neutral domain events. Each [AgentBackend] (Claude stream-json, Codex app-server JSON-RPC)
 * translates its own wire schema INTO these — everything downstream (Conversation, the phone protocol)
 * is agent-agnostic. A permission ask is a [ControlRequest] regardless of backend: Claude's
 * `can_use_tool` and Codex's `item/.../requestApproval` both land here with an opaque `requestId`.
 */
sealed interface AgentEvent {
    /** The authoritative session_id carrier (Claude system/init; Codex thread/started → thread.id). */
    data class SessionInit(
        val sessionId: String?, val cwd: String?, val model: String?,
        /** Informational session metadata; must never become assistant output or turn evidence. */
        val notice: String? = null,
    ) : AgentEvent

    /**
     * Session metadata a backend MEASURED on its own wire after the init frame — issue #320.
     *
     * [SessionInit] is the wrong carrier for it: it arrives once, before the facts exist (dsh only names
     * its model on the first `request/context` / `assistant/message`), and the Conversation hangs fork
     * convergence, group inheritance and rewind journalling off it — re-emitting one to carry a late model
     * would replay all of that. This event carries nothing BUT the metadata.
     *
     * Every field is independently optional: null = "this frame didn't say", never "no value". A non-null
     * field is always a runtime FACT off the wire — never inferred from a model name, which is exactly the
     * guesswork issue #320 forbids (a context window sniffed from an id is how "default" got invented in
     * the first place).
     */
    data class RuntimeMeta(
        val model: String? = null,
        val effort: String? = null,
        val contextWindow: Long? = null,
        /** issue #333: the backend-native AGENT preset the session is really running under (DeepSeek
         *  Harness `session.create` / `agentPreset.select` / the session index), as opposed to the one the
         *  client asked for. Only the read-back travels here — a request the backend refused
         *  (`agent-preset-locked` on a session that already produced output) must never be announced as
         *  though it had taken effect. */
        val agentPreset: String? = null,
    ) : AgentEvent

    /** [parentId] on the assistant/tool events = the enclosing sub-agent's Task/Agent tool_use id
     *  (Claude stream-json `parent_tool_use_id`); null for main-chain events and for Codex. */
    data class AssistantText(val text: String, val parentId: String? = null) : AgentEvent
    data class AssistantThinking(val text: String, val parentId: String? = null) : AgentEvent
    data class AssistantToolUse(val id: String?, val name: String, val input: JsonObject?, val parentId: String? = null) : AgentEvent

    /** An assistant record whose model is the `<synthetic>` placeholder: the CLI wrote it AFTER every
     *  API call of the turn failed ("No response requested." etc). It is not a real reply — the
     *  Conversation surfaces it as a turn error instead of a normal chunk (issue #65). */
    data class SyntheticReply(val text: String) : AgentEvent

    /** The context-bearing usage of ONE assistant API call (`message.usage`). The turn's `result` event
     *  SUMS these across every call in the turn — a 2-tool-batch turn reported ~2× the real window
     *  footprint and the phone statusline read 88% on a 44% session — so occupancy must come from the
     *  LAST call, never the result total (the same last-vs-total rule the Codex backend applies). */
    data class AssistantUsage(
        val inputTokens: Long,
        val cacheCreationInputTokens: Long?,
        val cacheReadInputTokens: Long?,
        /** Last-call output when the backend proves it; null preserves legacy turn-output fallback. */
        val outputTokens: Long? = null,
    ) : AgentEvent

    /** Successful main-chain compaction. Missing postTokens invalidates the old occupancy. */
    data class CompactBoundary(val postTokens: Long?) : AgentEvent
    data class CompactSummary(val text: String) : AgentEvent

    /** a tool/command result — carries the originating tool_use id + (text) content.
     *  [parentId] set = this result belongs to a tool INSIDE a sub-agent, not the main chain.
     *
     *  [images] are the picture blocks the result returned alongside (or instead of) its text — a
     *  Playwright `browser_take_screenshot`, a `Read` of a PNG (issue #332). RAW, exactly as the
     *  backend wrote them: the Conversation downscales them to wire-safe thumbnails at the moment it
     *  decides to emit, so nothing pays a JPEG encode for a result nobody renders. Backends that
     *  cannot return pictures simply never set it. */
    data class ToolResult(
        val toolUseId: String?,
        val content: String?,
        val isError: Boolean,
        val parentId: String? = null,
        val images: List<dev.ccpocket.protocol.ImageData> = emptyList(),
        /** The result is only an ASYNC launch ack (root `tool_use_result {isAsync:true}` /
         *  `status:"async_launched"`): current CLIs (probed 2.1.347) background a sub-agent by default,
         *  with no `run_in_background` in its input. Its completion arrives later via `task_notification`. */
        val asyncLaunch: Boolean = false,
    ) : AgentEvent

    /** a background task (e.g. a backgrounded shell) began; links task_id to its tool_use. */
    data class BackgroundTaskStarted(val taskId: String, val toolUseId: String?, val description: String?, val taskType: String?, val workflowName: String? = null) : AgentEvent

    /** a background task changed state (status: completed/failed/…). `task_notification` also carries
     *  [toolUseId] + [summary] — for a backgrounded sub-agent that pair is the authoritative completion
     *  (its tool_result was only the launch ack), so the Task card's outcome comes from here. */
    data class BackgroundTaskUpdated(val taskId: String, val status: String?, val toolUseId: String? = null, val summary: String? = null) : AgentEvent

    /** A Workflow tool's async-launch ack (issue #106): the user-side tool_result rides a root-level
     *  `tool_use_result {taskType:"local_workflow", runId, taskId, workflowName}` on the Claude wire
     *  (probed 2.1.206) — the only place the run id reaches the live stream. Ties the chat card's
     *  tool_use to the run the later `task_progress` events describe. */
    data class WorkflowLaunched(val toolUseId: String?, val runId: String, val taskId: String?, val workflowName: String?) : AgentEvent

    /** A Workflow run's progress snapshot (`system/task_progress` with a `workflow_progress` array —
     *  issue #106). [items] is the CLI's CUMULATIVE array of workflow_phase/workflow_agent objects
     *  (full snapshot, not a delta; kept raw — the conversation's WorkflowTracker owns the schema).
     *  task_progress events WITHOUT the array (pure activity ticks) never land here. */
    data class WorkflowProgress(val taskId: String, val toolUseId: String?, val items: JsonArray) : AgentEvent

    /** Replayed user turn (Claude --replay-user-messages) — the CLI echoes a user message on stdout
     *  only once it has actually CONSUMED it, so this is the daemon's "prompt delivered" receipt
     *  (issue #122: the unconsumed-prompt ledger settles against it). [text] is the message's text
     *  content (raw string or joined text blocks) for matching; [parentId] set = a sub-agent's inner
     *  user line, never a top-level prompt receipt. */
    data class UserReplay(val text: String? = null, val parentId: String? = null) : AgentEvent

    /** Turn finished. [usage] carries the backend result's own numbers — null when the result had NO
     *  usage (interrupted turn, some error exits): absence is a null, never placeholder zeros a consumer
     *  could mistake for an empty window. NOTE: Claude's result SUMS input/cache across the turn's API
     *  calls — Conversation prefers the last [AssistantUsage] for occupancy (last-vs-total). */
    data class TurnResult(
        val finalText: String?,
        val usage: TokenUsage?,
        val isError: Boolean,
    ) : AgentEvent

    /** A permission ask the daemon must resolve. `requestId` is the opaque token the backend's
     *  [AgentBackend.respondPermission] writes the decision back against (Claude request_id / Codex JSON-RPC id).
     *  `diff` is a unified-diff to show for a file-change approval (Codex patches), when the backend has one. */
    data class ControlRequest(val requestId: String, val toolName: String, val input: JsonObject?, val diff: String? = null) : AgentEvent
    data class ControlCancel(val requestId: String) : AgentEvent

    /** a known-but-uninteresting line (hook_*, rate_limit_event, serverRequest/resolved, ...). */
    data class Ignored(val type: String?) : AgentEvent

    /** a line we couldn't parse — never throw out of the parser. */
    data class Unparseable(val raw: String) : AgentEvent
}
