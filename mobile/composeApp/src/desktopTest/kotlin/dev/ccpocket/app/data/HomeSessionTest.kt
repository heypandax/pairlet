package dev.ccpocket.app.data

import dev.ccpocket.app.ui.projectOverview
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.HOME_THREAD_BATCH
import dev.ccpocket.protocol.SessionProgress
import dev.ccpocket.protocol.TurnDone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.*

class HomeSessionTest {
    private val claude = AgentKind.CLAUDE
    private val codex = AgentKind.CODEX
    private val current = HomeSession("/pairlet", codex, "same", "Pairlet")
    private val older = HomeSession("/another", claude, "same", "Other", at = 12)
    private fun rows(vararg items: HomeSession) = projectOverview(emptyList(), emptyList(), "",
        emptyList(), setOf("same"), home = items.associateBy { it.key }) { false }.sessions

    @Test fun openingReadingToolsAndStalePollsCannotJumpTheQueue() {
        val state = SessionResults()
        state.migrate(listOf(WorkingSetEntry(current.path, current.id, current.title, "project", 9000, codex)))
        val fresh = state.home.getValue(current.key)
        assertEquals(0L, fresh.at)
        val user = fresh.update(null, 10)
        val tools = user.update(SessionProgress("tool", 500, false, userAt = 10))
        assertEquals(listOf(older.key, current.key), rows(tools, older).map { it.key })
        val reply = tools.update(SessionProgress("reply", 14, true))
        assertEquals(listOf(current.key, older.key), rows(reply, older).map { it.key })
        assertEquals(reply, reply.update(SessionProgress("late", 9, true)))
        assertEquals(reply, reply.update(SessionProgress("thinking", 1001, false, userAt = 10)))
        val sent = reply.update(SessionProgress("working", 1001, false, userAt = 17))
        assertEquals(17, sent.at)
        assertNull(sent.preview)
        state.remember(sent)
        state.track(current.path, codex, current.id, "Renamed")
        assertEquals(17, state.home.getValue(current.key).at)
    }

    @Test fun pinsAndRemovalSurviveRestartWithNoTranscriptBody() {
        val state = SessionResults()
        val pinned = older.copy(pin = 2)
        val another = older.copy(id = "b", pin = 1, at = 40)
        val reply = current.update(SessionProgress("private reply", 55, true))
        listOf(pinned, another, reply).forEach { state.remember(it) }
        val raw = state.homeChanges()!!
        assertFalse(raw.contains("private reply"))
        val restored = SessionResults(timeline = raw)
        assertEquals(listOf(pinned.key, another.key, reply.key), rows(*restored.home.values.toTypedArray()).map { it.key })
        val hidden = reply.copy(removedThrough = 60)
        assertTrue(rows(hidden.update(SessionProgress("replayed", 55, true))).isEmpty())
        assertTrue(rows(hidden.update(SessionProgress("tool", 200, false))).isEmpty())
        assertEquals(reply.key, rows(hidden.update(SessionProgress("new", 65, true))).single().key)
        assertEquals(reply.key, rows(hidden.update(null, sentAt = 70)).single().key)
        assertTrue(SessionResults(timeline = "malformed").home.isEmpty())
    }

    @Test fun aSilentTurnCannotReuseAnEarlierAnswer() {
        val repo = PocketRepository(CoroutineScope(Dispatchers.Unconfined))
        repo.enterDemo()
        repo.convoId.value = "current"
        repo.sessionKey.value = "silent"
        repo.workdir.value = "/example"
        repo.sessionAgent.value = claude
        repo.messages.add(ChatItem.Assistant("unrelated answer"))
        repo.messages.add(ChatItem.User("next task"))
        repo.streaming.value = true
        repo.receiveForTest(TurnDone("current", endedAt = 200))
        val entry = repo.homeSessions.getValue("silent")
        assertEquals(200L, entry.at)
        assertEquals("", entry.preview?.text)
        repo.messages.add(ChatItem.Assistant("fresh answer"))
        repo.streaming.value = true
        repo.receiveForTest(TurnDone("current", endedAt = 300))
        assertEquals("fresh answer", repo.homeSessions.getValue("silent").preview?.text)
    }

    @Test fun backgroundChecksRotateWithoutImportingHistory() {
        val state = SessionResults()
        state.track("/pairlet", codex, "history", "A", SessionProgress("older", 2, true), allowNew = false)
        assertTrue(state.home.isEmpty())
        repeat(43) { state.remember(current.copy(id = "s$it", at = it.toLong())) }
        val visited = mutableSetOf<String>()
        repeat(10) {
            val watch = state.follow()
            assertEquals(HOME_THREAD_BATCH, watch.distinct().size)
            assertEquals("s42", watch.first().sessionId)
            visited.addAll(watch.map { it.sessionId })
        }
        assertEquals(43, visited.size)
    }
}
