package dev.ccpocket.daemon.antigravity

import dev.ccpocket.daemon.agent.AgentEvent
import dev.ccpocket.daemon.agent.AgentIo
import dev.ccpocket.daemon.agent.AgentSpec
import dev.ccpocket.protocol.ANTIGRAVITY_APP_PREFIX
import dev.ccpocket.protocol.ChatRole
import dev.ccpocket.protocol.PermissionMode
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.util.UUID
import kotlin.io.path.appendText
import kotlin.io.path.writeText
import kotlin.test.*

class AntigravityBackendTest {
    private val id = UUID.randomUUID().toString()
    private val root = Files.createTempDirectory("agy-fixture")
    private val store = AntigravityStore(root)
    private val backend = AntigravityBackend(store)
    private val sent = mutableListOf<String>()
    private val io = AgentIo(writeLine = { sent += it }, emit = {})
    private fun options(mode: String = "default") = """
        {"sessionId":"$id","configOptions":[{"id":"mode","currentValue":"$mode"},
        {"id":"model","currentValue":"gemini-4-neon"},{"id":"thought_level","currentValue":"high"}]}
    """.trimIndent()

    @AfterTest
    fun cleanup() {
        runBlocking { backend.onProcessEnded(null) }
        root.toFile().deleteRecursively()
    }

    private suspend fun reply(value: String): List<AgentEvent> {
        val requestId = Json.parseToJsonElement(sent.last()).jsonObject["id"]
        return backend.parse("""{"jsonrpc":"2.0","id":$requestId,"result":$value}""")
    }

    private suspend fun open(spec: AgentSpec = AgentSpec(root)): List<AgentEvent> {
        backend.attach(io, spec)
        backend.sendPrompt("first", emptyList())
        assertTrue("initialize" in sent.single())
        reply("{}")
        assertTrue("session/new" in sent.last())
        return reply(options())
    }

    @Test
    fun settingsBeforeFifoAndCancellation() = runBlocking<Unit> {
        open(AgentSpec(root, mode = PermissionMode.PLAN))
        assertTrue("session/set_config_option" in sent.last() && "plan" in sent.last())
        assertFalse(sent.any { "session/prompt" in it })
        val events = reply(options("plan"))
        assertEquals(id, events.filterIsInstance<AgentEvent.SessionInit>().single().sessionId)
        assertTrue("first" in sent.last())
        backend.sendPrompt("second", emptyList())
        assertFalse(sent.any { "second" in it })
        val result = reply("""{"stopReason":"end_turn"}""")
        assertFalse(result.filterIsInstance<AgentEvent.TurnResult>().single().isError)
        assertTrue("second" in sent.last())
        backend.interrupt()
        assertTrue("session/cancel" in sent.last())
    }

    @Test
    fun unappliedPlanCannotRunPendingTurn() = runBlocking<Unit> {
        open(AgentSpec(root, mode = PermissionMode.PLAN))
        val events = reply(options("default"))
        assertTrue(events.filterIsInstance<AgentEvent.TurnResult>().single().isError)
        assertFalse(sent.any { "session/prompt" in it })
    }

    @Test
    fun authFailureDoesNotCreateAReplacementSession() = runBlocking<Unit> {
        backend.attach(io, AgentSpec(root, resumeId = id))
        backend.sendPrompt("first", emptyList())
        reply("{}")
        assertTrue("session/resume" in sent.last())
        val events = backend.parse("""{"jsonrpc":"2.0","id":2,"error":{"code":-32000}}""")
        assertTrue(events.filterIsInstance<AgentEvent.TurnResult>().single().isError)
        assertFalse(sent.any { "session/new" in it || "session/prompt" in it })
    }

    @Test
    fun approvalIsOnceOnlyAndCannotCrossSessions() = runBlocking<Unit> {
        open()
        suspend fun ask(session: String, once: Boolean) = backend.parse(
            """{"jsonrpc":"2.0","id":"req","method":"session/request_permission","params":{
                "sessionId":"$session","toolCall":{"name":"run_command","args":{"CommandLine":"pwd"}},
                "options":[{"kind":"allow_always","optionId":"persist"},{"kind":"reject_once","optionId":"no"}
                ${if (once) """,{"kind":"allow_once","optionId":"ok"}""" else ""}]}}""",
        )
        val card = ask(id, true).filterIsInstance<AgentEvent.ControlRequest>().single()
        assertEquals("Bash", card.toolName)
        assertEquals("\"pwd\"", card.input?.get("command").toString())
        backend.respondPermission(card.requestId, true, true, card.input, null, null)
        assertTrue("\"ok\"" in sent.last())
        assertTrue(ask("unrelated", true).isEmpty())
        assertTrue("\"no\"" in sent.last())
        ask(id, false)
        backend.respondPermission(card.requestId, true, false, card.input, null, null)
        assertTrue("cancelled" in sent.last())
    }

    @Test
    fun oneRowPerModelWithItsOwnEffortList() {
        val result = AntigravityModels.parse(listOf("agy-high\tHigh", "agy-low\tLow", "other\tOther", "unrelated"))
        assertEquals(listOf("agy", "other"), result.models)
        assertEquals(listOf("low", "high"), result.modelCapabilities.first().reasoningEfforts)
        assertTrue(result.modelCapabilities.last().reasoningEfforts.isEmpty())
    }

    private fun fixture(surface: String): Path {
        val base = Files.createDirectories(root.resolve(surface))
        val file = Files.createDirectories(base.resolve("brain/$id/.system_generated/logs")).resolve("transcript.jsonl")
        file.writeText(
            """
            {"type":"SYSTEM_MESSAGE","content":"private"}
            {"type":"USER_INPUT","source":"USER_EXPLICIT","content":"<USER_REQUEST>hello</USER_REQUEST><ADDITIONAL_METADATA>private"}
            {"type":"USER_INPUT","source":"SYSTEM","content":"<USER_REQUEST>private</USER_REQUEST>"}
            {"type":"GENERIC","content":"private"}
            {"type":"PLANNER_RESPONSE","content":"world","thinking":"private","tool_calls":[{"name":"read_file","args":{"Path":"a"}}]}
            """.trimIndent() + "\n",
        )
        DriverManager.getConnection("jdbc:sqlite:${base.resolve("conversation_summaries.db")}").use { db ->
            db.createStatement().execute("CREATE TABLE conversation_summaries(conversation_id,title,step_count,workspace_uris,app_data_dir,parent_conversation_id)")
            db.prepareStatement("INSERT INTO conversation_summaries VALUES (?, 'title', 5, ?, ?, '')").use { query ->
                query.setString(1, id)
                query.setString(2, """["${root.toUri()}"]""")
                query.setString(3, surface)
                query.executeUpdate()
            }
        }
        return file
    }

    @Test
    fun desktopAndCliStaySeparateAndMetadataIsNeverReplayed() {
        val appFile = fixture("antigravity")
        val wd = root.toString()
        val desktopId = ANTIGRAVITY_APP_PREFIX + id
        assertTrue(store.sessions(wd).single().observation?.readOnly == true)
        assertNull(store.transcript(wd, id))
        assertFailsWith<IllegalArgumentException> { backend.processBuilder(AgentSpec(root, resumeId = desktopId)) }
        val cliFile = fixture("antigravity-cli")
        assertEquals(appFile, store.transcript(wd, desktopId))
        assertEquals(cliFile, store.transcript(wd, id))
        assertNull(store.transcript(root.resolve("other").toString(), id))
        assertNull(store.transcript(wd, "../$id"))
        val history = backend.replaySlice(wd, desktopId, null)
        assertEquals(listOf(ChatRole.USER, ChatRole.ASSISTANT, ChatRole.TOOL), history.messages.map { it.role })
        assertFalse("private" in history.messages.toString())
        assertTrue(backend.replaySlice(wd, desktopId, history.lastSeq).messages.isEmpty())
        appFile.appendText("""{"type":"PLANNER_RESPONSE","content":"later"}""" + "\n")
        val delta = backend.replaySlice(wd, desktopId, history.lastSeq)
        assertTrue(delta.delta)
        assertEquals("later", delta.messages.single().text)
        val page = backend.replayPage(wd, desktopId, delta.firstSeq!!, 1)
        assertEquals(ChatRole.TOOL, page.messages.single().role)
        assertEquals(ChatRole.ASSISTANT, backend.replayPage(wd, desktopId, page.firstSeq!!, 1).messages.single().role)
    }
}
