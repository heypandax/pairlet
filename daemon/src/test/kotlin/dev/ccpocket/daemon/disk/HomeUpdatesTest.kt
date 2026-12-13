package dev.ccpocket.daemon.disk

import dev.ccpocket.protocol.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.*

class HomeUpdatesTest {
    private val ref = HomeThread("/example", AgentKind.CLAUDE, "aa-bb")
    private val dir = DirectoryEntry(ref.workdir, "example", true)
    private val progress = SessionProgress("ok", 1000, true)
    private val summary = SessionSummary(ref.sessionId, "test", "", 1, ref.workdir, 1111, progress = progress)

    @Test fun onlyFollowKnownThreadsAndVerifyActualIdentity() {
        val bad = listOf(ref.copy(workdir = "/else"), ref.copy(sessionId = "../aa"), ref.copy(agent = AgentKind.KIMI))
        assertEquals(emptyList(), homeUpdates(listOf(dir), bad) { error("must not read") })
        assertEquals(emptyList(), homeUpdates(listOf(dir), listOf(ref)) { summary.copy(cwd = "/else") })
        assertEquals(emptyList(), homeUpdates(listOf(dir), listOf(ref)) { summary.copy(sessionId = "another") })
        assertEquals(emptyList(), homeUpdates(listOf(dir), listOf(ref)) { summary.copy(agent = AgentKind.CODEX) })
        assertEquals(listOf(HomeUpdate(ref, progress)), homeUpdates(listOf(dir), listOf(ref, ref)) { summary })
        assertEquals(emptyList(), homeUpdates(listOf(dir.copy(activeSessions = listOf(
            ActiveSession(ref.sessionId, progress = progress)))), listOf(ref)) { summary })
        var reads = 0
        homeUpdates(listOf(dir), (0..99).map { ref.copy(sessionId = "s$it") }) { reads++; null }
        assertEquals(HOME_THREAD_BATCH, reads)
    }

    @Test fun syntheticFailureKeepsTheUserClockAndCannotBecomeAReply() {
        val reader = SessionProgressReader()
        reader.user(Json.parseToJsonElement("""{"timestamp":"1970-01-01T00:00:02Z"}""").jsonObject)
        reader.claudeAssistant(Json.parseToJsonElement(
            """{"timestamp":"1970-01-01T00:00:03Z","isApiErrorMessage":true,"message":{"model":"<synthetic>","content":"error"}}"""
        ).jsonObject)
        val progress = reader.snapshot()!!
        assertEquals(2000L, progress.userAt)
        assertEquals(2000L, progress.at)
        assertFalse(progress.completed)
        assertTrue(progress.text.isEmpty())
    }

    @Test fun cancelledOrFailedCodexTurnsKeepTheSendButDiscardPartialOutput() {
        fun event(type: String, secs: Int) = Json.parseToJsonElement(
            """{"timestamp":"1970-01-01T00:00:0${secs}Z","type":"event_msg","payload":{"type":"$type","message":"draft"}}"""
        ).jsonObject
        for (type in listOf("turn_aborted", "task_failed", "error")) {
            val reader = SessionProgressReader()
            reader.codex(event("user_message", 1))
            reader.codex(event("agent_message", 3))
            reader.codex(event(type, 4))
            assertEquals(SessionProgress("", 1000, userAt = 1000), reader.snapshot(), type)
        }
    }

    @Test fun assistantStreamCannotMoveTheUserClock() {
        val reader = SessionProgressReader()
        fun event(type: String, secs: Int) = Json.parseToJsonElement(
            """{"timestamp":"1970-01-01T00:00:0${secs}Z","type":"event_msg","payload":{"type":"$type","message":"test"}}"""
        ).jsonObject
        reader.codex(event("task_started", 1))
        assertNull(reader.snapshot()?.userAt)
        reader.codex(event("user_message", 2))
        reader.codex(event("agent_message", 4))
        assertEquals(2000L, reader.snapshot()?.userAt)
        assertFalse(reader.snapshot()!!.completed)
        reader.codex(event("task_complete", 6))
        assertEquals(2000L, reader.snapshot()?.userAt)
        assertEquals(6000L, reader.snapshot()?.at)
        assertTrue(reader.snapshot()!!.completed)
    }
}
