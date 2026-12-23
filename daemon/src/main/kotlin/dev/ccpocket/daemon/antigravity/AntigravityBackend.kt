package dev.ccpocket.daemon.antigravity

import dev.ccpocket.daemon.acp.*
import dev.ccpocket.daemon.agent.AgentBackend
import dev.ccpocket.daemon.agent.AgentEvent
import dev.ccpocket.daemon.agent.AgentIo
import dev.ccpocket.daemon.agent.AgentSpec
import dev.ccpocket.daemon.disk.LiveProcesses
import dev.ccpocket.daemon.disk.ReplaySlice
import dev.ccpocket.daemon.util.logger
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.ImageData
import dev.ccpocket.protocol.PermissionMode
import kotlinx.serialization.json.*
import java.nio.file.Path

/** One agy acp process per conversation. App transcripts are admitted only to ObserveSession. */
internal class AntigravityBackend(private val store: AntigravityStore = AntigravityStore()) : AgentBackend {
    override val kind = AgentKind.ANTIGRAVITY
    private val log = logger("AntigravityBackend")
    private lateinit var launch: AgentSpec
    private var options: JsonArray? = null
    private val tools = mutableMapOf<String, Tool>()

    private val client: AcpClient = AcpClient(
        AcpClient.Config(
            tag = "agy", productName = "Antigravity CLI", resume = AcpClient.Resume.RESUME,
            sessionScopedOnceOnly = true,
            stageHandshake = "agy acp", stageNew = "Antigravity session", stageResume = "Antigravity resume",
            handshakeTimeoutMs = 30_000, handshakeHint = { "Check agy acp --help and update Antigravity CLI." },
            describeError = { error ->
                when (error?.long("code")) {
                    -32000L -> "Sign in with agy login on the computer and retry."
                    -32002L -> "Antigravity CLI session unavailable. Desktop sessions open in Remote Control."
                    else -> error?.str("message")?.take(500) ?: "Antigravity CLI error"
                }
            },
        ),
        log,
        object : AcpClient.Host {
            override suspend fun onSessionOpened(sessionId: String, result: JsonObject?) = opened(sessionId, result)
            override fun onUpdate(update: JsonObject) = updateEvents(update)
            override fun permissionCard(params: JsonObject?): Pair<String, JsonObject> {
                val call = params?.obj("toolCall") ?: JsonObject(emptyMap())
                val tool = tool(call, tools[call.str("toolCallId")])
                return tool.name to tool.input
            }
            override suspend fun onResponse(id: Long, result: JsonObject?) = config.onResponse(id, result)
            override suspend fun onErrorResponse(id: Long?, why: String) = config.onErrorResponse(id, why)
            override suspend fun onSyntheticFrame(type: String?, root: JsonObject) = config.onSyntheticFrame(type, root)
        },
    )
    private val config: AcpConfigChain = AcpConfigChain(
        client, log, "agy", "Antigravity", "Antigravity settings", 15_000,
        object : AcpConfigChain.Host {
            override fun describe(configId: String) = configId
            override suspend fun onApplied(write: AcpConfigChain.Write, result: JsonObject?): List<AgentEvent> {
                options = result?.arr("configOptions") ?: options
                return emptyList()
            }
            override suspend fun onChainSettled(timedOut: Boolean) = if (timedOut) emptyList() else announce()
        },
    )

    override fun processBuilder(spec: AgentSpec): ProcessBuilder {
        require(!spec.forkSession && !spec.cleanRoom) { "This Antigravity session cannot be taken over." }
        spec.resumeId?.let { id ->
            require(AntigravityStore.validId(id)) { "Only CLI sessions can be resumed with agy." }
            val path = requireNotNull(store.transcript(spec.workdir.toString(), id)) { "Antigravity session not found in this project." }
            require(externalWriterProbe(spec.workdir.toString(), path) == LiveProcesses.ExternalClaude.ABSENT) {
                "Close the other Antigravity CLI session in this project before continuing."
            }
        }
        return ProcessBuilder(AntigravityModels.executable().toString(), "acp").directory(spec.workdir.toFile())
    }

    override suspend fun attach(io: AgentIo, spec: AgentSpec) {
        launch = spec
        options = null
        tools.clear()
        config.reset()
        client.attach(io, spec.workdir.toString(), spec.resumeId)
    }

    private fun current(id: String) = AcpConfigChain.currentValue(options, id)

    private suspend fun opened(id: String, result: JsonObject?): List<AgentEvent> {
        if (!AntigravityStore.validId(id) || (launch.resumeId != null && id != launch.resumeId)) {
            return client.failHostStartup("Antigravity", "Unexpected session ID")
        }
        client.bindSession(id)
        options = result?.arr("configOptions")
        val writes = buildList {
            fun set(key: String, value: String?, force: Boolean = false) {
                if (!value.isNullOrBlank() && (force || value != current(key))) add(AcpConfigChain.Write(key, value, announce = false))
            }
            set("model", launch.model)
            // Selecting a different model can reset its effort even when the old level matched.
            set("thought_level", launch.effort, force = launch.model != null && launch.model != current("model"))
            set("mode", requestedMode())
        }
        if (config.start(writes)) return emptyList()
        return announce() + client.openPromptGate()
    }

    private fun requestedMode() = when (launch.mode) {
        PermissionMode.PLAN -> "plan"
        PermissionMode.ACCEPT_EDITS -> "accept-edits"
        // Pairlet owns the explicit full-access decision. Do not change the user's persistent CLI rules.
        PermissionMode.DEFAULT, PermissionMode.BYPASS_PERMISSIONS -> "default"
    }

    private suspend fun announce(): List<AgentEvent> {
        if (current("mode") != requestedMode() ||
            (launch.model != null && launch.model != current("model")) ||
            (launch.effort != null && launch.effort != current("thought_level"))
        ) {
            return client.failHostStartup("Antigravity", "The requested model, effort or permission mode was not applied.")
        }
        return listOf(
            AgentEvent.SessionInit(client.sessionId, client.workdir, current("model")),
            AgentEvent.RuntimeMeta(model = current("model"), effort = current("thought_level")),
        )
    }

    private data class Tool(val name: String, val input: JsonObject)
    private fun tool(call: JsonObject, previous: Tool?): Tool {
        val raw = call.obj("rawInput") ?: call.obj("args") ?: previous?.input ?: JsonObject(emptyMap())
        val name = when (val original = call.str("name")) {
            "run_command" -> "Bash"
            "write_file", "write_to_file" -> "Write"
            "edit_file", "replace_file_content", "multi_replace_file_content" -> "Edit"
            "read_file", "view_file" -> "Read"
            else -> original ?: previous?.name ?: call.str("title") ?: "Antigravity"
        }
        val input = buildJsonObject {
            raw.forEach { (key, value) -> put(key, value) }
            (raw.str("CommandLine") ?: raw.str("Command"))?.let { put("command", it) }
            (raw.str("Path") ?: raw.str("TargetFile") ?: raw.str("AbsolutePath"))?.let { put("file_path", it) }
            call.str("title")?.let { put("description", it) }
        }
        return Tool(name, input)
    }

    private fun updateEvents(update: JsonObject): List<AgentEvent> = buildList {
        when (update.str("sessionUpdate")) {
            "agent_message_chunk" -> update.obj("content")?.str("text")?.let { add(AgentEvent.AssistantText(it)) }
            "agent_thought_chunk" -> update.obj("content")?.str("text")?.let { add(AgentEvent.AssistantThinking(it)) }
            "usage_update" -> {
                update.long("size")?.takeIf { it > 0 }?.let { add(AgentEvent.RuntimeMeta(contextWindow = it)) }
                update.long("used")?.takeIf { it > 0 }?.let { add(AgentEvent.AssistantUsage(it, null, null)) }
            }
            "tool_call", "tool_call_update" -> {
                val id = update.str("toolCallId") ?: return@buildList
                val tool = tool(update, tools[id])
                if (tools.put(id, tool) == null) add(AgentEvent.AssistantToolUse(id, tool.name, tool.input))
                val status = update.str("status")
                if (status in setOf("completed", "failed", "cancelled")) {
                    tools.remove(id)
                    val text = update.arr("content")?.mapNotNull { item ->
                        (item as? JsonObject)?.obj("content")?.str("text")
                    }?.joinToString("\n")?.take(4000)
                    add(AgentEvent.ToolResult(id, text, status != "completed"))
                }
            }
        }
    }

    override suspend fun parse(line: String) = client.parse(line).also { events ->
        if (events.any { it is AgentEvent.TurnResult }) tools.clear()
    }
    override suspend fun sendPrompt(text: String, images: List<ImageData>) = client.sendPrompt(text, images)
    override suspend fun interrupt() = client.interrupt()
    override suspend fun respondPermission(
        askId: String, allow: Boolean, remember: Boolean, originalInput: JsonObject?, updatedInput: String?, denyMessage: String?,
    ) {
        client.respondPermission(askId, allow, remember = false)
    }
    override fun applySettings(mode: PermissionMode?, model: String?, effort: String?) = true
    override suspend fun onProcessEnded(sessionId: String?) {
        config.close()
        client.processEnded()
    }

    override val holdsTranscriptWhileIdle = true
    override fun externalWriterProbe(workdir: String, transcript: Path) = LiveProcesses.externalAntigravityAt(workdir, transcript)
    override fun transcriptPath(workdir: String, sessionId: String) = store.transcript(workdir, sessionId)
    override fun listSessions(workdir: String) = store.sessions(workdir)
    override fun replayHistory(workdir: String, sessionId: String) = replaySlice(workdir, sessionId).messages
    override fun replaySlice(workdir: String, sessionId: String, sinceSeq: Long?) =
        store.transcript(workdir, sessionId)?.let { AntigravityTranscript.slice(it, sinceSeq) }
            ?: ReplaySlice(emptyList(), delta = true, quality = "unavailable")
    override fun replayPage(workdir: String, sessionId: String, beforeSeq: Long, limit: Int) =
        store.transcript(workdir, sessionId)?.let { AntigravityTranscript.page(it, beforeSeq, limit) } ?: ReplaySlice.EMPTY
    override fun resumeContextTokens(workdir: String, sessionId: String): Long? = null
}
