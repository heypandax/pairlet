package dev.ccpocket.daemon.disk

import dev.ccpocket.daemon.codex.CodexTranscriptScanner
import dev.ccpocket.protocol.ActiveSession
import java.nio.file.Files
import java.time.Instant
import kotlin.io.path.appendText
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionProgressTest {
    private val root = Files.createTempDirectory("progress")
    private val project = root.resolve("projects/p").createDirectories()
    private val a = project.resolve("a.jsonl")
    private val instant = Instant.parse("2026-12-09T02:03:04Z")
    private val user = """{"type":"user","cwd":"/work","message":{"content":"Start here"}}"""
    private fun assistant(body: String, stop: String = "end_turn") =
        """{"type":"assistant","timestamp":"$instant","message":{"stop_reason":"$stop","content":[{"type":"text","text":"$body"}]}}"""

    @AfterTest fun cleanup() { root.toFile().deleteRecursively() }

    @Test fun questionInMiddleIsOnlyAHintUntilNextRealUserTurn() {
        a.writeText(listOf(user, assistant("结果如下\\n**需要你定**\\n1. **选项一**\\n报告已保存"),
            """{"type":"user","isMeta":true,"message":{"content":"system"}}""",
            """{"type":"assistant","isSidechain":true,"message":{"content":"no"}}""",
            """{"type":"custom-title","customTitle":"My title"}""").joinToString("\n"))
        val row = TranscriptScanner.scan(project).single()
        assertEquals("My title", row.title)
        val p = row.progress!!
        assertTrue(p.possibleQuestion && p.completed)
        assertTrue(p.text.startsWith("需要你定") && p.text.contains("选项一"))
        assertEquals(instant.toEpochMilli(), p.at)
        a.appendText("\n$user")
        assertNull(TranscriptScanner.scan(project).single().progress)
    }

    @Test fun toolsReasoningQuotesAndNegationsAreNotQuestions() {
        for (line in listOf("不需要你确认", "> 请确认", "```\\n请确认\\n```", "已完成")) {
            a.writeText(user + "\n" + assistant(line))
            assertFalse(TranscriptScanner.summarize(a)!!.progress!!.possibleQuestion)
        }
        a.writeText(user + "\n" + assistant("Running tests", "tool_use") + "\n" +
            """{"type":"assistant","timestamp":"$instant","message":{"stop_reason":"tool_use","content":[{"type":"thinking","thinking":"private"},{"type":"tool_use","input":{"a":"请确认"}}]}}""")
        val p = TranscriptScanner.summarize(a)!!.progress!!
        assertEquals("Running tests", p.text)
        assertFalse(p.completed || p.possibleQuestion)
    }

    @Test fun codexVisibleCommentaryAndExplicitTurnEndAreSeparate() {
        a.writeText(listOf(
            """{"type":"session_meta","payload":{"id":"sid","cwd":"/work"}}""",
            """{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"Start"}]}}""",
            """{"type":"event_msg","timestamp":"$instant","payload":{"type":"task_started"}}""",
            """{"type":"response_item","timestamp":"$instant","payload":{"type":"message","role":"assistant","phase":"commentary","content":[{"type":"output_text","text":"Checking rows"}]}}"""
        ).joinToString("\n"))
        fun progress() = CodexTranscriptScanner.summarize(a, null, emptyMap())!!.progress
        assertEquals("Checking rows", progress()!!.text)
        assertFalse(progress()!!.completed)
        a.appendText("\n" + """{"type":"event_msg","timestamp":"${instant.plusSeconds(1)}","payload":{"type":"task_complete","last_agent_message":"Please confirm option A"}}""")
        assertTrue(progress()!!.possibleQuestion && progress()!!.completed)
        a.appendText("\n" + """{"type":"event_msg","timestamp":"$instant","payload":{"type":"turn_aborted"}}""")
        assertNull(progress())
    }

    @Test fun registryMergesTwoPidsAndKeepsSiblingsAndDaemonAuthority() {
        val registrations = root.resolve("sessions").createDirectories()
        fun register(pid: Int, id: String) {
            registrations.resolve("$pid.json").writeText(
                """{"pid":$pid,"pidDomain":"darwin","procStart":"Wed Dec  9 02:03:04 2026","cwd":"/work","sessionId":"$id","status":"busy"}""")
        }
        register(1,"a"); register(2,"a"); register(3,"b"); register(4,"old"); register(5,"../other")
        for (id in listOf("a", "b", "old")) {
            project.resolve("$id.jsonl").writeText(user + "\n" + assistant("Working", if (id == "a") "end_turn" else "tool_use"))
        }
        val dirs = DirectoryService(
            projectsRoot = { root.resolve("projects") }, liveClaudeCwds = { setOf("/work") },
            liveCodexCwds = { emptySet() }, codexCwds = { emptyMap() }, nowMillis = { instant.toEpochMilli() },
            claudeStarted = { if (it == 4L) instant.plusSeconds(10) else instant },
        )
        fun snapshot(owned: List<ActiveSession> = emptyList()) = dirs.listDirectories(null,
            liveByCwd = mapOf("/work" to owned), includeProgress = true,
            includeOpencode = false, includeKimi = false, includeZcode = false, includeDsh = false).single().activeSessions
        val rows = snapshot()
        assertEquals(listOf("b", "a"), rows.map { it.sessionId })
        assertTrue(rows.first().executing)
        assertFalse(rows.first().executingAuthoritative)
        assertEquals(2, rows.last().processCount)
        assertFalse(rows.last().executing)
        val known = snapshot(listOf(ActiveSession("b", executingAuthoritative = true))).single { it.sessionId == "b" }
        assertTrue(known.executingAuthoritative && !known.executing)
    }

    @Test fun onlyNamedRecentChildToolActivityCountsEvenWhenParentWasCached() {
        a.writeText(user + "\n" + """{"type":"user","toolUseResult":{"isAsync":true,"agentId":"child"}}""" + "\n" + assistant("Sent"))
        TranscriptScanner.scan(project)
        val ids = linkedSetOf<String>()
        TranscriptScanner.summarizeActive(a, ids)
        val child = project.resolve("a/subagents").createDirectories().resolve("agent-child.jsonl")
        fun event(stop: String) = """{"type":"assistant","agentId":"child","timestamp":"$instant","message":{"stop_reason":"$stop"}}"""
        child.writeText(event("tool_use"))
        assertTrue(ClaudeSessionProcesses.childActive(a, ids, instant.toEpochMilli()))
        assertFalse(ClaudeSessionProcesses.childActive(a, ids, instant.toEpochMilli() + 300_001))
        child.appendText("\n" + event("end_turn"))
        assertFalse(ClaudeSessionProcesses.childActive(a, ids, instant.toEpochMilli()))
    }
}
