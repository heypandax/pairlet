package dev.ccpocket.app.data

import dev.ccpocket.protocol.*
import kotlin.test.*

class HomeHistoryTest {
    private val a = HomeThread("/a", AgentKind.CLAUDE, "same")
    private val b = HomeThread("/b", AgentKind.CODEX, "same")
    private fun row(ref: HomeThread, at: Long) = HomeHistoryRow(ref, "title", SessionProgress("reply", at, true))

    @Test fun pagesAreEphemeralAndStaleRepliesCannotReplaceANewList() {
        val state = SessionResults()
        state.history.value = HomeHistory()
        assertNull(state.requestHistory("1")!!.cursor)
        assertNull(state.requestHistory("double"))
        val pending = state.history.value!!
        assertSame(pending, pending.receive(HomeHistoryPage("old")))
        state.history.value = pending.receive(HomeHistoryPage("1", listOf(row(a, 10)), "cursor"))
        assertEquals("cursor", state.requestHistory("2")!!.cursor)
        val second = state.history.value!!
        val done = second.receive(HomeHistoryPage("2", listOf(row(b, 4))))
        assertEquals(2, done.rows.size)
        assertFalse(done.canLoad)
        assertTrue(state.follow().isEmpty())
        assertNull(state.homeChanges())
        val refresh = done.restart()
        assertSame(refresh, refresh.receive(HomeHistoryPage("2")))
        assertEquals(1, refresh.copy(pending = "new").receive(HomeHistoryPage("new", listOf(row(a, 15)))).rows.size)
        val retry = second.receive(HomeHistoryPage("2", failed = true))
        assertTrue(retry.failed && retry.canLoad)
        assertNull(retry.cursor)
        assertEquals(1, retry.rows.size)
    }

    @Test fun shortcutsBeyondTheValidationLimitWaitForTheirHistoryRow() {
        val state = SessionResults()
        repeat(HOME_HISTORY_KNOWN + 2) { state.remember(HomeSession("/a", a.agent, "s$it", "", at = it.toLong())) }
        state.history.value = HomeHistory()
        val request = state.requestHistory("first")!!
        assertEquals(HOME_HISTORY_KNOWN, request.known.size)
        val first = state.history.value!!.receive(HomeHistoryPage("first", nextCursor = "more"))
        assertFalse("s0" in first.merge(state.home))
        state.history.value = first
        state.requestHistory("second")
        val last = state.history.value!!.receive(HomeHistoryPage("second", listOf(row(a.copy(sessionId = "s1"), 1))))
        assertFalse("s0" in last.merge(state.home))
        assertTrue("s1" in last.merge(state.home))
        assertTrue("s0" in state.home)
    }

    @Test fun historyRespectsLocalPinRemovalAndNewerLiveReply() {
        val state = SessionResults()
        val saved = HomeSession(a.workdir, a.agent, a.sessionId, "saved", at = 22, pin = 9,
            preview = SessionProgress("newer", 22, true))
        state.remember(saved)
        state.history.value = HomeHistory()
        assertEquals(listOf(a), state.requestHistory("1")!!.known)
        val page = state.history.value!!.receive(HomeHistoryPage("1", listOf(row(a, 10), row(b, 5))))
        val merged = page.merge(state.home)
        assertEquals(9L, merged.getValue(saved.key).pin)
        assertEquals("newer", merged.getValue(saved.key).preview?.text)
        assertEquals(1, page.copy(hidden = setOf(a)).merge(state.home).size)
        val removed = merged.getValue("codex:same").copy(removedThrough = 20)
        state.remember(removed)
        assertEquals(20L, page.merge(state.home).getValue(removed.key).removedThrough)
        val updated = page.restart().copy(pending = "3").receive(HomeHistoryPage("3", listOf(row(b, 21))))
        assertNull(updated.merge(state.home).getValue(removed.key).removedThrough)
        assertFalse(state.homeChanges()!!.contains("reply"))
    }
}
