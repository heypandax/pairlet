package dev.ccpocket.daemon.codex

import dev.ccpocket.protocol.TokenUsage
import dev.ccpocket.daemon.agent.AgentBackend
import dev.ccpocket.daemon.agent.AgentEvent
import dev.ccpocket.daemon.agent.AgentIo
import dev.ccpocket.daemon.agent.AgentProcessMode
import dev.ccpocket.daemon.agent.AgentSpec
import dev.ccpocket.daemon.util.logger
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.HistoryMessage
import dev.ccpocket.protocol.ImageData
import dev.ccpocket.protocol.PermissionMode
import dev.ccpocket.protocol.SessionSummary
import dev.ccpocket.protocol.STANDARD_SERVICE_TIER
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Drives OpenAI Codex via `codex app-server` — newline-delimited JSON-RPC over stdio (NO `jsonrpc` field
 * on the wire). A stateful, per-conversation handshake machine: on [attach] it sends `initialize`; on the
 * response it sends `initialized` + `thread/start` (or `thread/resume`); the first user prompt is buffered
 * until the thread id lands. Approvals are server→client requests answered by request `id`; mode/model/effort
 * are per-turn params (so a switch needs no relaunch). Provider schema verified against openai/codex app-server.
 */
class CodexBackend(
    private val codexBin: String?,
    /** The daemon-wide catalog (Main hands in the SAME instance the router answers `FetchModels` from, so a
     *  session's effort/tier normalisation sees the rows the picker confirmed for its workdir). */
    private val modelService: CodexModelService = CodexModelService(),
    // id → Codex thread title, as persisted in session_index.jsonl. Injected so the take-over naming path
    // (issue #347) is testable without a real $CODEX_HOME on disk.
    private val threadTitles: () -> Map<String, String> = { CodexTranscriptScanner.threadNames() },
    /** How long a successfully acknowledged /compact may go without its turn/started before the backend
     *  treats the ack itself as the terminal boundary (app-server builds whose compaction emits no turn). */
    private val compactStartGraceMs: Long = COMPACT_START_GRACE_MS,
) : AgentBackend {
    private val log = logger("CodexBackend")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val idSeq = AtomicLong(1)
    private val bootstrap = Mutex() // guards thread/process state so prompts and the stable-turn exit cannot cross

    @Volatile private var io: AgentIo? = null
    @Volatile private var resolvedExe: Path? = null // codex binary, resolved lazily on first launch
    @Volatile private var workdir: String = ""
    @Volatile private var resumeId: String? = null
    @Volatile private var developerInstructions: String? = null
    @Volatile private var forkSession: Boolean = false
    @Volatile private var takeOver: Boolean = false
    @Volatile private var mode: PermissionMode = PermissionMode.DEFAULT
    @Volatile private var model: String? = null
    @Volatile private var effort: String? = null
    @Volatile private var serviceTier: String? = null

    @Volatile private var threadId: String? = null
    @Volatile private var currentTurnId: String? = null
    private var pendingPrompt: Prompt? = null // buffered first turn (guarded by [bootstrap])
    private var phase = ProcessPhase.OPENING // guarded by [bootstrap]
    private var startingTurn = false // turn/start selected but turn/started has not landed (guarded by [bootstrap])
    private var promptWriteInFlight = 0 // closes sendPrompt selection -> JSON-RPC registration race (guarded by [bootstrap])
    private var pendingCompact = false // /compact may arrive while thread resume/fork is still handshaking
    private var compactInFlight = false // accepted locally until its terminal event, NOT just the RPC ack (bootstrap)
    private var compactTurnSeen = false // the in-flight compaction emitted its turn/started (guarded by [bootstrap])
    private var compactGeneration = 0L // identifies one accepted compaction for its watchdog (guarded by [bootstrap])
    private val watchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineName("codex-compact-watchdog"))
    private var pendingReview: String? = null // empty marker = uncommitted-changes review

    // JSON-RPC id correlation: which of our outstanding requests this id belongs to
    @Volatile private var initializeId: Long = -1
    @Volatile private var threadOpenId: Long = -1
    @Volatile private var threadOpenOperation: String = "start"
    // Outstanding writes whose ERROR response must not be swallowed (PR #296 review): a steer that raced
    // turn completion retries as turn/start, a rejected turn/start settles the turn it never started, and
    // a control-plane op reports its failure instead of no-oping. Cleared on the success response.
    private val pendingSteers = ConcurrentHashMap<Long, SteerAttempt>() // turn/steer id → what rode it
    private val pendingStarts = ConcurrentHashMap<Long, Prompt>() // turn/start id → prompt (for rejection receipt)
    private val pendingControls = ConcurrentHashMap<Long, String>() // compact/review id → op label
    // thread/name/set is BEST EFFORT and deliberately kept out of [pendingControls] (issue #347): a name is
    // cosmetic, so its response must never gate the writer hand-back that map drives, and its failure must
    // never reach the chat as an error card. Tracked only so the outcome can be logged and the map drained.
    private val pendingNames = ConcurrentHashMap<Long, String>()
    private val TAKEOVER_REVEAL_GRACE_MS = 1500L // thread/name/set id → name we asked for
    // Threads this PROCESS GENERATION has already named — [attach] clears it, so one fork is named once even
    // if thread/started arrives after the thread/fork response and re-enters onThreadReady.
    private val namedThreads = ConcurrentHashMap.newKeySet<String>()
    // Prompts that arrived mid-turn but can't ride turn/steer (it has no image transport — Tier C):
    // parked until the turn boundary instead of silently dropping their images (PR #296 re-review).
    private val queuedStarts = ArrayDeque<Prompt>() // guarded by [bootstrap]

    private data class SteerAttempt(val prompt: Prompt, val expectedTurnId: String)

    // a turn's running state, reset on turn/completed
    @Volatile private var lastAgentText: String? = null
    @Volatile private var lastErrorText: String? = null
    @Volatile private var lastUsage = Usage()
    @Volatile private var usageSeen = false // no tokenUsage event yet → TurnResult must say "no usage", not zeros
    private val deltaSeen = ConcurrentHashMap.newKeySet<String>() // agentMessage itemIds that streamed deltas → don't re-emit final
    private val fileChangePaths = ConcurrentHashMap<String, String>() // fileChange itemId → first changed path (for the approval preview)
    private val fileChangeDiffs = ConcurrentHashMap<String, String>() // fileChange itemId → unified diff (for the approval diff view)
    private data class PendingApproval(val id: JsonElement, val mcpTool: Boolean = false)
    private val pendingApprovals = ConcurrentHashMap<String, PendingApproval>() // askId → original JSON-RPC id (preserve type for the response)

    private data class Prompt(val text: String, val images: List<ImageData>)
    private data class Usage(val input: Long = 0, val output: Long = 0, val cached: Long = 0)
    private enum class ProcessPhase { OPENING, READY, EXITING }
    private sealed interface PromptAction {
        data class Start(val prompt: Prompt) : PromptAction
        data class Steer(val prompt: Prompt, val turnId: String) : PromptAction
    }

    override val kind: AgentKind = AgentKind.CODEX
    // A live app-server owns the rollout across applications even while idle on newer Codex builds.
    // End it after each stable turn; Conversation treats that clean exit as normal and lazily resumes.
    override val processMode: AgentProcessMode get() = AgentProcessMode.ONE_SHOT_TURN

    // app-server exposes compaction and review as control-plane RPCs (thread/compact/start, review/start)
    override val supportsNativeCompact: Boolean get() = true
    override val supportsNativeReview: Boolean get() = true

    override fun processBuilder(spec: AgentSpec): ProcessBuilder = CodexLauncher.processBuilder(exe(), spec)

    /** Resolve the codex binary lazily — only a launch needs it, so listing/replay work even without codex installed. */
    private fun exe(): Path = resolvedExe ?: CodexLauncher.resolveExecutable(codexBin).also { resolvedExe = it }

    override suspend fun attach(io: AgentIo, spec: AgentSpec) {
        this.io = io
        this.workdir = spec.workdir.toString()
        this.resumeId = spec.resumeId
        this.developerInstructions = spec.appendSystemPrompt
        this.forkSession = spec.forkSession
        this.takeOver = spec.takeOver
        this.mode = spec.mode
        this.model = spec.model
        this.effort = normalizeEffort(spec.model, spec.effort)
        this.serviceTier = normalizeServiceTier(spec.model, spec.serviceTier)
        // reset per-process protocol state (this runs on every (re)launch)
        threadId = null; currentTurnId = null
        bootstrap.withLock {
            pendingPrompt = null; pendingCompact = false; compactInFlight = false; compactTurnSeen = false; pendingReview = null
            phase = ProcessPhase.OPENING
            startingTurn = false
            promptWriteInFlight = 0
        }
        lastAgentText = null; lastErrorText = null; lastUsage = Usage(); usageSeen = false
        deltaSeen.clear(); fileChangePaths.clear(); fileChangeDiffs.clear(); pendingApprovals.clear()
        pendingSteers.clear(); pendingStarts.clear(); pendingControls.clear()
        pendingNames.clear(); namedThreads.clear()
        bootstrap.withLock { queuedStarts.clear() }
        // kick off the handshake — initialized + thread open happen when the response lands (see handleResponse)
        initializeId = rpcRequest("initialize", buildJsonObject {
            putJsonObject("clientInfo") { put("name", "cc-pocket"); put("version", CLIENT_VERSION) }
            putJsonObject("capabilities") { put("experimentalApi", false) }
        })
    }

    override suspend fun parse(line: String): List<AgentEvent> {
        val t = line.trim()
        if (t.isEmpty()) return emptyList()
        val root = runCatching { json.parseToJsonElement(t) }.getOrNull() as? JsonObject
            ?: return listOf(AgentEvent.Unparseable(t))
        val method = root.str("method")
        val idEl = root["id"]?.takeIf { it !is JsonNull }
        return runCatching {
            when {
                method != null && idEl != null -> handleServerRequest(method, idEl, root.obj("params"))
                method != null -> handleNotification(method, root.obj("params"))
                root.containsKey("result") -> handleResponse(idEl, root["result"])
                root.containsKey("error") -> handleErrorResponse(idEl, root.obj("error"))
                else -> emptyList()
            }
        }.getOrElse { log.warn("codex parse failed: ${it.message}"); emptyList() }
    }

    // ---- inbound: responses to our requests ----

    private suspend fun handleResponse(idEl: JsonElement?, result: JsonElement?): List<AgentEvent> {
        val id = (idEl as? JsonPrimitive)?.longOrNull
        val completedSteer = if (id != null) pendingSteers.remove(id) else null
        val completedStart = if (id != null) pendingStarts.remove(id) else null
        val completedControl = if (id != null) pendingControls.remove(id) else null
        // Drained, logged, and deliberately NOT fed to maybeRequestProcessExit: a cosmetic rename never
        // held the writer, so its success cannot be what releases it either (issue #347).
        if (id != null) pendingNames.remove(id)?.let { log.info("codex thread named \"$it\"") }
        val events = when (id) {
            initializeId -> {
                rpcNotify("initialized", null)
                openThread()
                emptyList()
            }
            threadOpenId -> onThreadReady(result as? JsonObject)
            else -> emptyList()
        }
        // A steer may be accepted just as its turn completes. turn/completed deliberately waits while the
        // steer response is outstanding; once success lands there is no next turn to start, so release now.
        // Compact's {} response only acknowledges scheduling. compactInFlight holds the writer until
        // turn/completed, including the gap before turn/started. If completion preceded the RPC ack,
        // draining pendingControls here can finally release the process.
        if (completedSteer != null || completedStart != null || completedControl == "compact") {
            maybeRequestProcessExit()
        }
        if (completedControl == "compact") armCompactWatchdog()
        return events
    }

    /** Some app-server builds acknowledge thread/compact/start with `{}` and never emit a compaction turn.
     * Without a fallback [compactInFlight] would park every later prompt forever. If no turn/started lands
     * within [compactStartGraceMs] of a successful ack, a synthetic line goes through the SAME stdout pump
     * (so ordering against real notifications is preserved) and settles the compaction there. */
    private suspend fun armCompactWatchdog() {
        val generation = bootstrap.withLock {
            if (!compactInFlight || compactTurnSeen) return
            compactGeneration
        }
        val inject = io?.inject ?: return
        watchdogScope.launch {
            delay(compactStartGraceMs)
            inject(buildJsonObject {
                put("method", COMPACT_WATCHDOG_METHOD)
                putJsonObject("params") { put("generation", generation) }
            }.toString())
        }
    }

    private suspend fun onCompactWatchdog(params: JsonObject): List<AgentEvent> {
        val generation = params["generation"]?.let { (it as? JsonPrimitive)?.longOrNull }
        val expired = bootstrap.withLock {
            compactInFlight && !compactTurnSeen && currentTurnId == null && generation == compactGeneration
        }
        if (!expired) return emptyList()
        log.warn("codex compaction acked without turn/started for ${compactStartGraceMs}ms — settling on the ack")
        finishTurnAndDrain()
        // Same pair a completed compaction turn emits: the chat card, then the terminal result.
        return listOf(
            AgentEvent.CompactSummary(CODEX_COMPACTION_NOTICE),
            AgentEvent.TurnResult(CODEX_COMPACTION_NOTICE, usage = null, isError = false),
        )
    }

    /**
     * A JSON-RPC error response used to be logged and dropped — which turned three failure classes into
     * silence (PR #296 review): a turn/steer whose expectedTurnId went stale lost the user's ALREADY-ACKED
     * prompt (the issue #84/#104 "swallowed prompt" class), a thread open rejected by an older app-server
     * (one predating thread/fork — present since at least 0.145.0 per probe-codex-wire.py) hung the
     * session forever with the first prompt parked in [pendingPrompt], and a rejected compact/review
     * no-oped with no feedback.
     */
    private suspend fun handleErrorResponse(idEl: JsonElement?, error: JsonObject?): List<AgentEvent> {
        val id = (idEl as? JsonPrimitive)?.longOrNull
        val msg = error?.str("message") ?: error?.toString() ?: "unknown error"
        if (id == null) {
            // JSON-RPC's mandated reply to an unparseable/invalid request is `"id":null` — nothing of ours
            // to correlate, and the maps below reject null keys (ConcurrentHashMap NPEs on them).
            log.warn("codex error (no id): $error")
            return emptyList()
        }
        pendingNames.remove(id)?.let { name ->
            // A rejected rename (old app-server without thread/name/set, a thread it won't rename) is a
            // cosmetic loss, not a session failure: the branch keeps the inherited name and everything else
            // — first prompt, writer hand-back, session open — proceeds untouched (issue #347). Logged, not
            // surfaced: an error card here would make a naming nicety look like a broken take-over.
            log.info("codex thread/name/set (\"$name\") rejected: ${msg.take(160)}")
            return emptyList()
        }
        pendingSteers.remove(id)?.let { attempt ->
            if (bootstrap.withLock { currentTurnId == attempt.expectedTurnId }) {
                // Rejected while — by this pipe's own ordering — the steered turn is STILL running (its
                // turn/completed would have been processed before this response). Not staleness: a blind
                // turn/start retry would hit the active-writer conflict and its rejection would falsely
                // settle a live turn. Surface it instead.
                return listOf(AgentEvent.AssistantText("⚠️ Codex rejected the mid-turn message: $msg"))
            }
            // The steer raced the turn's completion: [currentTurnId] was read before turn/completed landed,
            // so the server saw a stale expectedTurnId. That turn is over, which makes a plain turn/start
            // the correct delivery now. One bounded hop — the retry registers in [pendingStarts], so a
            // second rejection surfaces below instead of looping.
            log.info("codex steer rejected (${msg.take(120)}) — re-delivering as turn/start")
            deliverPrompt(attempt.prompt)
            return emptyList()
        }
        pendingStarts.remove(id)?.let { rejected ->
            // Conversation marked the turn executing when it acked this prompt; only a TurnResult clears
            // that. The correlated prompt is also a consumption receipt: without it, the deliberate clean
            // process exit would classify this visible rejection as a lost write and auto-reinject it.
            bootstrap.withLock { startingTurn = false }
            maybeRequestProcessExit()
            return listOf(
                AgentEvent.UserReplay(rejected.text),
                AgentEvent.TurnResult("⚠️ Codex rejected the prompt: $msg", usage = null, isError = true),
            )
        }
        pendingControls.remove(id)?.let { op ->
            // A rejected control cannot produce a later terminal notification. Release the idle writer now;
            // the visible error below remains the operation's final result.
            if (op == "compact") {
                finishTurnAndDrain()
                return listOf(AgentEvent.TurnResult("⚠️ Codex /compact failed: $msg", usage = null, isError = true))
            }
            maybeRequestProcessExit()
            return listOf(AgentEvent.AssistantText("⚠️ Codex /$op failed: $msg"))
        }
        if (id == threadOpenId) {
            // Deliberately NO silent thread/resume fallback for a failed fork: fork exists so a take-over
            // never becomes a second writer on a rollout another codex may still own. Surface it instead —
            // a buffered first prompt would otherwise wait forever behind a thread that will never open.
            val op = threadOpenOperation
            val rejected = bootstrap.withLock {
                phase = ProcessPhase.EXITING
                startingTurn = false
                pendingPrompt.also { pendingPrompt = null }
                    .also { queuedStarts.clear() }
            }
            io?.requestProcessExit?.invoke()
            return listOfNotNull(
                rejected?.let { AgentEvent.UserReplay(it.text) },
                AgentEvent.TurnResult("⚠️ Codex could not $op this session: $msg", usage = null, isError = true),
            )
        }
        if (id == initializeId) {
            val rejected = bootstrap.withLock {
                phase = ProcessPhase.EXITING
                pendingPrompt.also { pendingPrompt = null }
            }
            io?.requestProcessExit?.invoke()
            return listOfNotNull(
                rejected?.let { AgentEvent.UserReplay(it.text) },
                AgentEvent.TurnResult("⚠️ Codex failed to initialize: $msg", usage = null, isError = true),
            )
        }
        log.warn("codex error: $error")
        return emptyList()
    }

    // Codex distinguishes an omitted property (inherit) from an explicit null (clear priority).
    // Keep that distinction on thread/start, resume, fork and every subsequent turn/start.
    private fun JsonObjectBuilder.putServiceTier() {
        val tier = serviceTier ?: return
        put("serviceTier", if (tier == STANDARD_SERVICE_TIER) JsonNull else JsonPrimitive(tier))
    }

    private suspend fun openThread() {
        val rid = resumeId
        val operation = if (rid == null) "start" else if (forkSession) "fork" else "resume"
        threadOpenOperation = operation
        rpcRequest("thread/$operation", register = { threadOpenId = it }, params = buildJsonObject {
            if (rid != null) put("threadId", rid) else put("cwd", workdir)
            // Restore the bridge's context and sandbox on a cold resume as well as on first open.
            developerInstructions?.let { put("developerInstructions", it) }
            if (rid == null || developerInstructions != null) {
                put("approvalPolicy", approvalPolicy())
                put("sandbox", sandbox().flat)
            }
            codexModel()?.let { put("model", it) }
            putServiceTier()
        })
    }

    private suspend fun onThreadReady(result: JsonObject?): List<AgentEvent> {
        val thread = result?.obj("thread") ?: return emptyList()
        val tid = thread.str("id") ?: return emptyList()
        result.str("model")?.let { model = it }
        nameTakeoverBranch(tid, thread)
        val flush = bootstrap.withLock {
            threadId = tid
            phase = ProcessPhase.READY
            val prompt = pendingPrompt.also { pendingPrompt = null }?.let {
                if (compactInFlight) { queuedStarts.addFirst(it); null } else it
            }
            startingTurn = prompt != null
            val compact = pendingCompact.also { pendingCompact = false }
            val review = pendingReview.also { pendingReview = null }
            Triple(prompt, compact, review)
        }
        flush.first?.let { writeTurnStart(it.text, it.images) }
        if (flush.second) requestCompact(tid)
        flush.third?.let { requestReview(tid, it) }
        return listOf(AgentEvent.SessionInit(sessionId = tid, cwd = workdir, model = result.str("model")))
    }

    /**
     * Give the branch a take-over minted its own native name (issue #347).
     *
     * A protective `thread/fork` COPIES the parent's name, so ChatGPT's sidebar ends up with two rows the
     * user cannot tell apart — the one their desktop still holds and the one their phone now writes to.
     * `thread/name/set` (params `{threadId, name}`, empty result; verified against this codex build's own
     * `app-server generate-json-schema`) is Codex's native rename and updates `session_index.jsonl`, so the
     * existing title path ([CodexTranscriptScanner.threadNames]) picks the new name up with no extra wiring.
     *
     * Fires ONLY for a real take-over branch: the user asked to continue here ([takeOver]), the registry
     * decided a protective fork ([forkSession] / `thread/fork`), and the server actually minted a DIFFERENT
     * id. An in-place resume, a re-open, a later relaunch of the branch and a user's own rename all keep
     * their names — the first three never reach this condition, the last is never overwritten because a
     * given fork is named exactly once, at the moment it is created.
     *
     * BEST EFFORT BY CONSTRUCTION: one fire-and-forget write, no response awaited anywhere (least of all
     * inside the parse callback that must handle that response), nothing registered in the maps that gate
     * [maybeRequestProcessExit]. A rejection or a response that never comes costs the name and nothing
     * else — the first prompt still flushes below, the writer hand-back still happens on its own schedule,
     * and the session still opens.
     */
    private suspend fun nameTakeoverBranch(tid: String, thread: JsonObject) {
        val parentId = resumeId ?: return
        if (!takeOver || !forkSession || threadOpenOperation != "fork") return
        if (tid == parentId) return // fork resolved in place — same row, nothing to disambiguate
        if (!namedThreads.add(tid)) return // already named in this process generation
        val titles = runCatching { threadTitles() }.getOrDefault(emptyMap())
        val name = CodexTakeoverLineage.nameFor(
            parentId = parentId,
            parentName = thread.str("name"), // fork response carries the inherited parent name
            indexTitle = titles[parentId],
            taken = titles.values,
        )
        CodexTakeoverLineage.note(parentId, tid, name)
        runCatching { rpcRequest("thread/name/set", register = { pendingNames[it] = name }, params = buildJsonObject {
            put("threadId", tid)
            put("name", name)
        }) }.onFailure { log.warn("codex thread/name/set write failed: ${it.message}") }
        revealTakeoverBranchOnDesktop(tid)
    }

    /** Issue #347: the desktop app only hydrates its list at launch and from ITS OWN app-server's
     * notifications — our fork lands in the shared state db but its sidebar never hears about it. Its
     * deep link makes it hydrate exactly this thread, so the user finds the branch without restarting.
     * Best effort, off the pump thread, after a short grace so `thread/name/set` above has landed in the
     * state db before the app reads the row; any failure costs only the reveal. */
    private fun revealTakeoverBranchOnDesktop(tid: String) {
        val cmd = CodexTakeoverLineage.desktopOpenCommand(tid) ?: return
        Thread({
            try {
                Thread.sleep(TAKEOVER_REVEAL_GRACE_MS)
                val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
                val code = if (p.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) p.exitValue() else { p.destroyForcibly(); -1 }
                log.info("codex desktop reveal ${tid.take(8)} → exit $code")
            } catch (e: Exception) {
                log.info("codex desktop reveal ${tid.take(8)} skipped: ${e.javaClass.simpleName}")
            }
        }, "codex-desktop-reveal").apply { isDaemon = true }.start()
    }

    /** Newer app-server builds retain the rollout's exclusive writer after thread/unsubscribe. A clean
     * process exit is the only version-stable handoff boundary. Flip [phase] before asking Conversation to
     * close the pipe: a prompt racing this edge stays in its delivery ledger and is re-injected by the
     * clean one-shot exit path instead of being written into a dying process. */
    private suspend fun maybeRequestProcessExit() {
        val shouldExit = bootstrap.withLock {
            if (
                phase == ProcessPhase.READY &&
                currentTurnId == null &&
                !startingTurn &&
                !compactInFlight &&
                promptWriteInFlight == 0 &&
                pendingPrompt == null &&
                queuedStarts.isEmpty() &&
                pendingSteers.isEmpty() &&
                pendingStarts.isEmpty() &&
                pendingControls.isEmpty()
            ) {
                phase = ProcessPhase.EXITING
                true
            } else {
                false
            }
        }
        if (shouldExit) io?.requestProcessExit?.invoke()
    }

    // ---- inbound: server notifications ----

    private suspend fun handleNotification(method: String, params: JsonObject?): List<AgentEvent> {
        params ?: return emptyList()
        if (isForeignThread(params)) {
            // Codex multiplexes spawned sub-agent threads onto the app-server connection that owns the
            // parent. Their turn/started and turn/completed notifications are NOT boundaries of the
            // thread cc-pocket explicitly opened: treating them as such overwrites currentTurnId, makes
            // interrupt target the child, and closes this one-shot process before the parent consumes the
            // child's final response (#331). Keep only the file preview needed if that child asks the user
            // to approve a patch; the JSON-RPC approval itself is still handled by request id below.
            if (method == "item/started") {
                params.obj("item")?.takeIf { it.str("type") == "fileChange" }?.let(::captureFileChange)
            }
            log.debug(
                "ignoring $method for foreign Codex thread ${params.str("threadId")?.take(8)}… " +
                    "(attached=${threadId?.take(8)}…)",
            )
            return emptyList()
        }
        return when (method) {
            "thread/started" -> { // backup path: usually the thread/start RESULT lands first
                if (threadId == null) onThreadReady(buildJsonObject { params.obj("thread")?.let { put("thread", it) } }) else emptyList()
            }
            "turn/started" -> {
                bootstrap.withLock {
                    currentTurnId = params.obj("turn")?.str("id")
                    startingTurn = false
                    if (compactInFlight) compactTurnSeen = true
                }
                lastErrorText = null // a stale between-turns error must not be billed to this new turn
                emptyList()
            }
            "item/agentMessage/delta" -> params.str("delta")?.let { d ->
                params.str("itemId")?.let { deltaSeen.add(it) }
                listOf(AgentEvent.AssistantText(d))
            } ?: emptyList()
            "item/reasoning/textDelta", "item/reasoning/summaryTextDelta" ->
                params.str("delta")?.let { listOf(AgentEvent.AssistantThinking(it)) } ?: emptyList()
            "item/started" -> onItemStarted(params.obj("item"))
            "item/completed" -> onItemCompleted(params.obj("item"))
            "thread/tokenUsage/updated" -> {
                val tu = params.obj("tokenUsage")
                // `last` is the finished call's usage ≈ what's occupying the context window; `total` is the
                // SESSION-CUMULATIVE sum, which only grows and reads as absurd occupancy after a few turns.
                // Prefer last, fall back to total only for server builds that don't send it (app-server is
                // experimental and drifts — see the probe regression notes).
                captureUsage(tu?.obj("last") ?: tu?.obj("total"))
                emptyList()
            }
            COMPACT_WATCHDOG_METHOD -> onCompactWatchdog(params)
            "turn/completed" -> {
                val events = onTurnCompleted(params.obj("turn"), bootstrap.withLock { compactInFlight })
                finishTurnAndDrain()
                events
            }
            "error" -> {
                val msg = params.obj("error")?.str("message") ?: "codex error"
                // Mid-turn: the v2 protocol guarantees turn.error on a failed completion, so stash rather
                // than emit — emitting immediately duplicated the error and left Conversation to synthesize
                // the unhelpful literal "turn failed" afterwards. BETWEEN turns there is no turn/completed
                // coming to carry the stash (PR #296 review): surface it now or the user never sees it.
                if (currentTurnId == null) listOf(AgentEvent.AssistantText("⚠️ $msg"))
                else { lastErrorText = msg; emptyList() }
            }
            else -> emptyList() // unknown notification type — tolerate (codex adds these over time)
        }
    }

    /** app-server v2 requires threadId on every turn/item/error/usage notification. Missing ids are kept
     * for compatibility with older builds and synthetic tests; an explicit different id is always a
     * spawned/foreign thread and must never mutate this backend's parent lifecycle. */
    private fun isForeignThread(params: JsonObject): Boolean {
        val eventThreadId = params.str("threadId") ?: return false
        val attachedThreadId = threadId ?: return false
        return eventThreadId != attachedThreadId
    }

    private fun onItemStarted(item: JsonObject?): List<AgentEvent> {
        item ?: return emptyList()
        val id = item.str("id")
        return when (item.str("type")) {
            "userMessage" -> {
                // This is app-server's consumption receipt. Conversation's unconsumed-prompt ledger needs
                // the exact text before a deliberate post-turn process exit, or it would re-inject an
                // already-completed prompt into the next app-server and duplicate the turn.
                val text = item.arr("content")
                    ?.mapNotNull { (it as? JsonObject)?.takeIf { part -> part.str("type") == "text" }?.str("text") }
                    ?.joinToString("")
                    ?: ""
                listOf(AgentEvent.UserReplay(text))
            }
            "commandExecution" -> listOf(
                AgentEvent.AssistantToolUse(id, "Bash", buildJsonObject {
                    item.str("command")?.let { put("command", it) }
                    item.str("cwd")?.let { put("cwd", it) }
                }),
            )
            "fileChange" -> {
                val path = captureFileChange(item)
                listOf(AgentEvent.AssistantToolUse(id, "Edit", buildJsonObject { path?.let { put("file_path", it) } }))
            }
            "mcpToolCall", "dynamicToolCall" -> listOf(
                AgentEvent.AssistantToolUse(id, item.str("tool") ?: item.str("toolName") ?: "tool", item.obj("arguments")),
            )
            "webSearch" -> listOf(AgentEvent.AssistantToolUse(id, "WebSearch", null))
            else -> emptyList() // agentMessage/reasoning flow through deltas; other item kinds are not surfaced
        }
    }

    /** Cache the preview before item/.../requestApproval references it by itemId. This also runs for a
     * foreign child thread: its raw edit stays out of the parent chat, but its human approval card still
     * carries the real target and typed diff instead of becoming an unscoped, context-free request. */
    private fun captureFileChange(item: JsonObject): String? {
        val id = item.str("id")
        val changes = item.arr("changes")
        val path = changes?.firstNotNullOfOrNull { (it as? JsonObject)?.str("path") }
        val diff = changes?.mapNotNull { (it as? JsonObject)?.str("diff") }?.joinToString("\n")?.takeIf { it.isNotBlank() }
        if (id != null) {
            path?.let { fileChangePaths[id] = it }
            diff?.let { fileChangeDiffs[id] = it.take(MAX_DIFF_CHARS) } // cap so the approval frame stays under the relay limit
        }
        return path
    }

    private fun onItemCompleted(item: JsonObject?): List<AgentEvent> {
        item ?: return emptyList()
        val id = item.str("id")
        return when (item.str("type")) {
            "agentMessage" -> {
                val text = item.str("text")
                if (text != null) lastAgentText = text
                // deltas already streamed this message → don't double-emit; only emit if no delta arrived
                if (text != null && (id == null || id !in deltaSeen)) listOf(AgentEvent.AssistantText(text)) else emptyList()
            }
            "commandExecution", "fileChange", "mcpToolCall", "dynamicToolCall", "webSearch" -> {
                val ok = codexCompletedToolOutcome(item) ?: return emptyList()
                val output = when (item.str("type")) {
                    "commandExecution" -> item.str("aggregatedOutput")
                    "fileChange" -> "patch ${item.str("status")}"
                    "mcpToolCall" -> item.obj("error")?.str("message") ?: codexToolOutputText(item.obj("result")?.get("content"))
                    "dynamicToolCall" -> codexToolOutputText(item["contentItems"])
                    else -> null
                }
                listOf(AgentEvent.ToolResult(id, output, isError = !ok))
            }
            else -> emptyList()
        }
    }

    private suspend fun finishTurnAndDrain() {
        // A queued prompt must start AFTER compaction, never steer the compaction task itself.
        val next = bootstrap.withLock {
            currentTurnId = null
            startingTurn = false
            compactInFlight = false
            compactTurnSeen = false
            queuedStarts.removeFirstOrNull()?.also { startingTurn = true }
        }
        if (next != null) writeTurnStart(next.text, next.images) else maybeRequestProcessExit()
    }

    private fun onTurnCompleted(turn: JsonObject?, compact: Boolean = false): List<AgentEvent> {
        val status = turn?.str("status")
        // The stashed notification text is only evidence about THIS turn when the turn actually failed:
        // unconditioned, a leftover error became the "final answer" of a later tool-only turn that
        // completed fine (isError=false, finalText=<old error>) — PR #296 review.
        val failure = turn?.obj("error")?.str("message") ?: lastErrorText?.takeIf { status == "failed" }
        val u = lastUsage
        val ev = AgentEvent.TurnResult(
            // A FAILED turn reports its reason even when partial text streamed first: the deltas already
            // reached the phone, but `partial ?: failure` hid WHY the turn died (PR #296 re-review).
            finalText = when {
                status == "failed" -> failure ?: lastAgentText
                compact && status == "completed" -> CODEX_COMPACTION_NOTICE
                compact && status == "interrupted" -> "Context compaction interrupted."
                else -> lastAgentText
            },
            // a turn that never saw a tokenUsage event reports "unknown" (null), not an empty window
            usage = if (usageSeen) TokenUsage(u.input, u.output, null, u.cached) else null,
            isError = status == "failed",
        )
        lastAgentText = null
        lastErrorText = null
        deltaSeen.clear()
        fileChangePaths.clear(); fileChangeDiffs.clear() // approvals for this turn are resolved by now — don't accumulate
        // TurnDone.finalText is a completion/push preview, not a chat row. Send the existing compact
        // card too, only after a successful terminal event (never on the scheduling acknowledgement).
        return if (compact && status == "completed") listOf(AgentEvent.CompactSummary(CODEX_COMPACTION_NOTICE), ev)
        else listOf(ev)
    }

    private fun captureUsage(usage: JsonObject?) {
        usage ?: return
        lastUsage = Usage(
            input = usage.long("inputTokens") ?: lastUsage.input,
            output = usage.long("outputTokens") ?: lastUsage.output,
            cached = usage.long("cachedInputTokens") ?: lastUsage.cached,
        )
        usageSeen = true
    }

    // ---- inbound: server→client requests (approvals) ----

    private suspend fun handleServerRequest(method: String, idEl: JsonElement, params: JsonObject?): List<AgentEvent> {
        val askId = (idEl as? JsonPrimitive)?.contentOrNull ?: idEl.toString()
        return when (method) {
            "item/commandExecution/requestApproval" -> {
                pendingApprovals[askId] = PendingApproval(idEl)
                val input = buildJsonObject {
                    params?.str("command")?.let { put("command", it) }
                    params?.str("cwd")?.let { put("cwd", it) }
                }
                listOf(AgentEvent.ControlRequest(askId, "Bash", input)) // "Bash" → ToolMetadata danger regex + "Run command" title
            }
            "item/fileChange/requestApproval" -> {
                pendingApprovals[askId] = PendingApproval(idEl)
                val itemId = params?.str("itemId")
                val path = itemId?.let { fileChangePaths[it] }
                val diff = itemId?.let { fileChangeDiffs[it] }
                val input = buildJsonObject {
                    // file_path carries a PATH and nothing else: the daemon's scope guards (guest share roots,
                    // a bridge's workdir) resolve this key against the allowed roots, and codex's prose `reason`
                    // resolved as a relative path canonicalizes INSIDE the workdir — i.e. a cache miss would
                    // manufacture an in-scope target and wave a real out-of-scope edit through. When the path is
                    // unknown the guards must see "no target" and the ask must reach a human; the reason still
                    // rides along for the card, under a key no guard reads as a path.
                    path?.let { put("file_path", it) }
                    if (path == null) params?.str("reason")?.let { put("description", it) }
                }
                listOf(AgentEvent.ControlRequest(askId, "Edit", input, diff = diff)) // diff is typed, not smuggled in input

            }
            "mcpServer/elicitation/request" -> {
                val meta = params?.obj("_meta")
                val schema = params?.obj("requestedSchema")
                val server = params?.str("serverName")
                val tool = meta?.str("tool_name")
                // Only Codex's empty, turn-bound tool approval has a yes/no answer.
                // URL consent, data-entry forms and independent requests need a different UI.
                val toolApproval = params?.str("mode") == "form" &&
                    meta?.str("codex_approval_kind") == "mcp_tool_call" &&
                    listOf("codex_requires_user_input", "codex_sensitive_action", "codex_strict_auto_review").none {
                        meta[it] != null && meta[it] != JsonPrimitive(false)
                    } &&
                    schema?.str("type") == "object" && schema.obj("properties")?.isEmpty() == true &&
                    (schema["required"] == null || schema["required"] == JsonArray(emptyList())) &&
                    !server.isNullOrBlank() && !tool.isNullOrBlank() &&
                    threadId != null && params.str("threadId") == threadId &&
                    currentTurnId != null && params.str("turnId") == currentTurnId
                if (toolApproval) {
                    pendingApprovals[askId] = PendingApproval(idEl, mcpTool = true)
                    val input = buildJsonObject {
                        params.str("message")?.let { put("description", it) }
                        meta["tool_params"]?.let { put("arguments", it) }
                    }
                    listOf(AgentEvent.ControlRequest(askId, "mcp__${server}__${tool}", input))
                } else {
                    rpcRespondResult(idEl, buildJsonObject { put("action", "cancel") })
                    emptyList()
                }
            }
            else -> {
                // permissions/tool-input/elicitation + deprecated v1 approvals: not supported under our config.
                // Reply with an error so codex doesn't block waiting on us.
                log.warn("codex unsupported server request: $method")
                rpcRespondError(idEl, -32601, "not supported by cc-pocket")
                emptyList()
            }
        }
    }

    // ---- outbound (called by Conversation) ----

    override suspend fun sendPrompt(text: String, images: List<ImageData>) {
        // Expansion happens at Conversation's prompt boundary (expandSlashPrompt).
        deliverPrompt(Prompt(text, images))
    }

    /** Select under the same mutex that finishes a turn and requests process exit. This is the key #316
     * invariant: a prompt either reserves this live process first, or stays solely in Conversation's
     * delivery ledger for the clean-exit relaunch — it is never written into a dying app-server. */
    private suspend fun deliverPrompt(prompt: Prompt) {
        val action = bootstrap.withLock {
            when (phase) {
                ProcessPhase.OPENING -> {
                    bufferPrompt(prompt)
                    null
                }
                ProcessPhase.EXITING -> null // Conversation's ledger re-injects it after the clean exit
                ProcessPhase.READY -> {
                    val activeTurn = currentTurnId
                    when {
                        compactInFlight -> {
                            queuedStarts.addLast(prompt)
                            null
                        }
                        activeTurn != null && prompt.images.isNotEmpty() -> {
                            // turn/steer has no image transport (Tier C): preserve the whole prompt and
                            // start it at the boundary instead of silently dropping its images.
                            queuedStarts.addLast(prompt)
                            null
                        }
                        activeTurn != null -> {
                            // Reserve the pipe before releasing the mutex. turn/completed can otherwise
                            // select process exit in the tiny gap before writeTurnSteer registers its id.
                            promptWriteInFlight += 1
                            PromptAction.Steer(prompt, activeTurn)
                        }
                        startingTurn -> {
                            // turn/start is accepted asynchronously; until turn/started supplies its id,
                            // a second turn/start would collide with that writer. Preserve this as next turn.
                            queuedStarts.addLast(prompt)
                            null
                        }
                        else -> {
                            startingTurn = true
                            PromptAction.Start(prompt)
                        }
                    }
                }
            }
        }
        when (action) {
            is PromptAction.Start -> writeTurnStart(action.prompt.text, action.prompt.images)
            is PromptAction.Steer -> {
                try {
                    writeTurnSteer(action.prompt.text, action.prompt.images, action.turnId)
                } finally {
                    bootstrap.withLock { promptWriteInFlight -= 1 }
                    maybeRequestProcessExit()
                }
            }
            null -> Unit
        }
    }

    /** [pendingPrompt] is the first turn after an open/resume; later inputs retain order in queuedStarts. */
    private fun bufferPrompt(prompt: Prompt) {
        if (pendingPrompt == null) pendingPrompt = prompt else queuedStarts.addLast(prompt)
    }

    /** `/simplify` is a Claude built-in skill, not an app-server method. Keep CC Pocket's action useful
     * for Codex by expanding it into an explicit, stable task instead of sending an unknown slash token.
     * Applied by Conversation at the prompt boundary (issue #301) — one rewrite, ledgered as sent. */
    override fun expandSlashPrompt(text: String): String {
        val trimmed = text.trim()
        if (trimmed.substringBefore(' ').substringBefore('\n') != "/simplify") return text
        val extra = trimmed.removePrefix("/simplify").trim()
        return buildString {
            append("Review the current uncommitted changes and simplify the implementation without changing behavior. ")
            append("Prioritize reuse, clarity, and removing unnecessary complexity; run relevant validation after editing.")
            if (extra.isNotEmpty()) append(" Additional instructions: ").append(extra)
        }
    }

    private suspend fun writeTurnStart(text: String, images: List<ImageData>) {
        val tid = threadId ?: return
        val prompt = Prompt(text, images)
        rpcRequest("turn/start", register = { pendingStarts[it] = prompt }, params = buildJsonObject {
            put("threadId", tid)
            putJsonArray("input") {
                addJsonObject { put("type", "text"); put("text", text) }
                // app-server's ImageUserInput takes a URL. A data URL keeps the phone's already-downscaled
                // image in-memory end to end, with no temporary file lifecycle or daemon-local path exposure.
                images.forEach { image ->
                    addJsonObject {
                        put("type", "image")
                        put("url", "data:${image.mediaType};base64,${image.base64}")
                    }
                }
            }
            put("cwd", workdir)
            put("approvalPolicy", approvalPolicy())
            putJsonObject("sandboxPolicy") { put("type", sandbox().tag) } // turn/start takes the object form
            codexModel()?.let { put("model", it) }
            effort?.let { put("effort", it) }
            putServiceTier()
        })
    }

    /** Append input to the turn Codex is already running. Starting a second turn on the same thread is
     * rejected by app-server as an active-writer conflict; turn/steer is its native in-flight input API. */
    private suspend fun writeTurnSteer(text: String, images: List<ImageData>, turnId: String) {
        val tid = threadId ?: return
        // registered BEFORE the write: a stale-expectedTurnId rejection re-delivers this as turn/start
        rpcRequest("turn/steer", register = { pendingSteers[it] = SteerAttempt(Prompt(text, images), turnId) }, params = buildJsonObject {
            put("threadId", tid)
            putJsonArray("input") {
                addJsonObject { put("type", "text"); put("text", text) }
                // images: Codex takes image{url}/localImage{path}, not base64 inline — deferred (Tier C);
                // sendPrompt routes image-carrying prompts around this path entirely (queuedStarts)
            }
            put("expectedTurnId", turnId)
        })
    }

    override suspend fun interrupt() {
        val tid = threadId ?: return
        val turn = currentTurnId ?: return
        rpcRequest("turn/interrupt", buildJsonObject { put("threadId", tid); put("turnId", turn) })
    }

    override suspend fun compact(): Boolean {
        var accepted = true
        val tid = bootstrap.withLock {
            if (compactInFlight) return@withLock null // repeated tap shares the outstanding operation
            // A /review already written in READY sets none of the turn fields until its turn/started lands,
            // so its outstanding review/start must refuse compaction too — otherwise a rejected compact would
            // finishTurnAndDrain() over the live review turn.
            if (
                currentTurnId != null || startingTurn || pendingPrompt != null || pendingReview != null ||
                pendingControls.containsValue("review")
            ) {
                accepted = false
                return@withLock null
            }
            when (phase) {
                ProcessPhase.READY -> threadId.also { beginCompactLocked() }
                ProcessPhase.OPENING -> {
                    pendingCompact = true
                    beginCompactLocked()
                    null
                }
                ProcessPhase.EXITING -> {
                    accepted = false
                    null
                }
            }
        }
        if (tid != null) requestCompact(tid)
        return accepted
    }

    private fun beginCompactLocked() {
        compactInFlight = true
        compactTurnSeen = false
        compactGeneration += 1
    }

    private suspend fun requestCompact(tid: String) {
        rpcRequest("thread/compact/start", register = { pendingControls[it] = "compact" }, params = buildJsonObject { put("threadId", tid) })
    }

    override suspend fun review(instructions: String?): Boolean {
        val review = instructions?.trim().orEmpty()
        var accepted = true
        val tid = bootstrap.withLock {
            if (compactInFlight) {
                accepted = false
                return@withLock null
            }
            when (phase) {
                ProcessPhase.READY -> threadId
                ProcessPhase.OPENING -> {
                    pendingReview = review
                    null
                }
                ProcessPhase.EXITING -> {
                    accepted = false
                    null
                }
            }
        }
        if (tid != null) requestReview(tid, review)
        return accepted
    }

    private suspend fun requestReview(tid: String, instructions: String) {
        rpcRequest("review/start", register = { pendingControls[it] = "review" }, params = buildJsonObject {
            put("threadId", tid)
            put("delivery", "inline")
            putJsonObject("target") {
                if (instructions.isBlank()) put("type", "uncommittedChanges")
                else {
                    put("type", "custom")
                    put("instructions", instructions)
                }
            }
        })
    }

    override suspend fun respondPermission(
        askId: String,
        allow: Boolean,
        remember: Boolean,
        originalInput: JsonObject?,
        updatedInput: String?,
        denyMessage: String?,
    ) {
        val approval = pendingApprovals.remove(askId) ?: return
        if (approval.mcpTool) {
            rpcRespondResult(approval.id, buildJsonObject { put("action", if (allow) "accept" else "decline") })
            return
        }
        val decision = if (allow) (if (remember) "acceptForSession" else "accept") else "decline"
        rpcRespondResult(approval.id, buildJsonObject { put("decision", decision) })
    }

    // codex applies mode/model/effort per turn → no relaunch; just stash for the next turn/start
    override fun applySettings(mode: PermissionMode?, model: String?, effort: String?): Boolean {
        mode?.let { this.mode = it }
        model?.let { this.model = it }
        effort?.let { this.effort = it }
        return false
    }

    override fun applyEffort(effort: String?): Boolean {
        this.effort = effort
        return false
    }

    override fun applyServiceTier(serviceTier: String?): Boolean {
        this.serviceTier = serviceTier
        return false
    }

    /** The catalog row for [model] as read FOR THIS SESSION'S WORKDIR (null = unknown, which keeps the user's
     *  setting). Before [attach] no workdir is known, so every normalisation passes the value through and the
     *  attach-time call — the one that shapes the launch — settles it against the right project context. */
    private fun capabilities(model: String?) = modelService.capabilitiesFor(model, workdir.takeIf { it.isNotEmpty() })

    override fun supportedEfforts(model: String?): Set<String>? = capabilities(model)?.reasoningEfforts?.toSet()

    override fun normalizeEffort(model: String?, effort: String?): String? {
        val supported = supportedEfforts(model) ?: return effort
        return effort?.takeIf { it in supported }
    }

    override fun normalizeServiceTier(model: String?, serviceTier: String?): String? {
        if (serviceTier == STANDARD_SERVICE_TIER) return serviceTier // base speed is not an additional tier
        val caps = capabilities(model) ?: return serviceTier
        return serviceTier?.takeIf { wanted -> caps.serviceTiers.any { it.id == wanted } }
    }

    override suspend fun onProcessEnded(sessionId: String?) {} // codex rollouts are self-managed; nothing to unhide

    // ---- disk: ~/.codex/sessions rollout scanning + replay (filtered by recorded cwd) ----

    override fun transcriptPath(workdir: String, sessionId: String): Path? {
        // findSession is a suffix match against real filenames, but keep the wire-input guard uniform
        if (sessionId.contains('/') || sessionId.contains('\\') || sessionId.contains("..")) return null
        return CodexPaths.findSession(sessionId)
    }

    override fun externalWriterProbe(workdir: String, transcript: Path) =
        dev.ccpocket.daemon.disk.LiveProcesses.externalCodexAt(workdir, transcript)

    override val holdsTranscriptWhileIdle: Boolean get() = true
    override fun listSessions(workdir: String): List<SessionSummary> = CodexTranscriptScanner.scan(workdir)

    // issue #360: completeness-aware scan for managed-list decisions; the display list above is unchanged
    override fun scanSessions(workdir: String, agent: AgentKind): dev.ccpocket.daemon.session.SessionScan =
        try {
            CodexTranscriptScanner.scanDetailed(workdir)
        } catch (e: Exception) {
            dev.ccpocket.daemon.session.SessionScan.failed(agent, workdir, e)
        }
    override fun replayHistory(workdir: String, sessionId: String): List<HistoryMessage> =
        CodexPaths.findSession(sessionId)?.let { CodexTranscriptReplay.read(it) } ?: emptyList()

    // incremental reattach + older-history paging (issue #147) — seq = the rollout's source line
    override fun replaySlice(workdir: String, sessionId: String, sinceSeq: Long?): dev.ccpocket.daemon.disk.ReplaySlice =
        CodexPaths.findSession(sessionId)?.let { CodexTranscriptReplay.slice(it, sinceSeq) }
            ?: dev.ccpocket.daemon.disk.ReplaySlice.EMPTY

    override fun replayPage(workdir: String, sessionId: String, beforeSeq: Long, limit: Int): dev.ccpocket.daemon.disk.ReplaySlice =
        CodexPaths.findSession(sessionId)?.let { CodexTranscriptReplay.page(it, beforeSeq, limit) }
            ?: dev.ccpocket.daemon.disk.ReplaySlice.EMPTY

    override fun resumeContextTokens(workdir: String, sessionId: String): Long? =
        CodexPaths.findSession(sessionId)?.let { CodexTranscriptScanner.runtimeState(it).contextUsed }

    override fun resumeModel(workdir: String, sessionId: String): String? =
        CodexPaths.findSession(sessionId)?.let { CodexTranscriptScanner.runtimeState(it).model }

    override fun resumeTitle(workdir: String, sessionId: String): String? =
        CodexTranscriptScanner.threadNames()[sessionId]?.takeIf { it.isNotBlank() }
            ?: CodexPaths.findSession(sessionId)?.let { CodexTranscriptScanner.summarize(it, workdir)?.title }

    // issue #96: read the configured default (top-level `model` in $CODEX_HOME/config.toml) so a brand-new
    // Codex session's header shows the real model before the first turn instead of a blank segment.
    override fun defaultModel(workdir: String): String? = CodexDefaultModel.resolve()

    // ---- mode mapping (Claude's single mode → Codex's approvalPolicy × sandbox axes) ----

    // The 4 PermissionMode values are the phone's Codex presets (Cautious/Balanced/Autonomous/Full auto).
    private fun approvalPolicy(): String = approvalPolicyFor(mode)

    private fun sandbox(): Sandbox = sandboxFor(mode)

    /** Drop Claude model aliases (opus/sonnet/haiku) — they're meaningless to codex and would error. */
    private fun codexModel(): String? = model?.takeIf { it.lowercase() !in CLAUDE_ALIASES }

    // ---- JSON-RPC plumbing ----

    /** [register] runs between id allocation and the WRITE: an instant rejection is parsed on the pump
     *  coroutine, so registering after the write races it — the error would find no pending entry and
     *  fall to the log-and-drop path, resurrecting the swallowed-prompt class (PR #296 re-review). */
    private suspend fun rpcRequest(method: String, params: JsonObject?, register: ((Long) -> Unit)? = null): Long {
        val id = idSeq.getAndIncrement()
        register?.invoke(id)
        write(buildJsonObject {
            put("id", id)
            put("method", method)
            params?.let { put("params", it) }
        })
        return id
    }

    private suspend fun rpcNotify(method: String, params: JsonObject?) =
        write(buildJsonObject { put("method", method); params?.let { put("params", it) } })

    private suspend fun rpcRespondResult(id: JsonElement, result: JsonObject) =
        write(buildJsonObject { put("id", id); put("result", result) })

    private suspend fun rpcRespondError(id: JsonElement, code: Int, message: String) =
        write(buildJsonObject { put("id", id); putJsonObject("error") { put("code", code); put("message", message) } })

    private suspend fun write(obj: JsonObject) {
        io?.writeLine(obj.toString())
    }

    companion object {
        // the daemon's real build version (single runtime source — no per-release manual bump here)
        private val CLIENT_VERSION: String get() = dev.ccpocket.daemon.util.DaemonVersion.CURRENT
        private const val COMPACT_START_GRACE_MS = 15_000L
        // daemon-internal synthetic notification; never sent by app-server
        private const val COMPACT_WATCHDOG_METHOD = "ccpocket/compactWatchdog"
        private const val MAX_DIFF_CHARS = 6000 // approval diff cap — keeps the PermissionAsk frame well under the relay's 256 KiB limit
        private val CLAUDE_ALIASES = setOf("opus", "sonnet", "haiku")

        /** The sandbox for a mode in both spellings codex needs: flat SandboxMode string (thread/start)
         *  + the SandboxPolicy object tag (turn/start). One source so the two can't desync. */
        internal data class Sandbox(val flat: String, val tag: String)

        // internal (not private) so CodexModelServiceTest can assert the advertised MODE_PRESETS rows
        // stay paired with THIS translation — the copy the daemon broadcasts must describe what a session
        // under that mode actually runs as (PR #296 review: drift here is a daemon-authority lie).
        internal fun approvalPolicyFor(mode: PermissionMode): String = when (mode) {
            PermissionMode.PLAN -> "untrusted"             // Cautious: ask every step (paired with read-only)
            PermissionMode.DEFAULT -> "on-request"         // Balanced: ask when needed (the recommended default)
            PermissionMode.ACCEPT_EDITS -> "never"         // Autonomous: never ask, writes in the workspace
            PermissionMode.BYPASS_PERMISSIONS -> "never"   // Full auto: never ask + full access
        }

        internal fun sandboxFor(mode: PermissionMode): Sandbox = when (mode) {
            PermissionMode.PLAN -> Sandbox("read-only", "readOnly")
            PermissionMode.BYPASS_PERMISSIONS -> Sandbox("danger-full-access", "dangerFullAccess")
            else -> Sandbox("workspace-write", "workspaceWrite")
        }
    }
}
