package dev.ccpocket.daemon.disk

import dev.ccpocket.daemon.server.RequestRouter
import dev.ccpocket.daemon.session.ScanCompleteness
import dev.ccpocket.daemon.session.SessionScan
import dev.ccpocket.protocol.*
import java.nio.file.Files
import kotlin.test.*

class HomeHistoryTest {
    private val claude = AgentKind.CLAUDE
    private val codex = AgentKind.CODEX
    private fun dir(path: String) = DirectoryEntry(path, "project", true, hasSessions = true, sessionAgents = listOf(claude, codex))
    private fun item(wd: String, id: String, agent: AgentKind, at: Long) =
        SessionSummary(id, "title", "not transmitted", 1, wd, 1000 - at, agent = agent, progress = SessionProgress("done", at, true))

    @Test fun pagingSerializesOnlyTheCurrentPageAndRejectsReplacedCursors() {
        val history = HomeHistory()
        assertTrue(history.page(ListHomeHistory("before")) { error("no directory list") }.failed)
        history.projects = listOf(dir("/a"))
        val rows = (1..71).map { HomeHistoryRow(HomeThread("/a", claude, "id$it"), "test") }
        val first = history.page(ListHomeHistory("a")) { HomeIndex(rows) }
        assertEquals(HOME_HISTORY_PAGE_SIZE, first.rows.size)
        val second = history.page(ListHomeHistory("b", first.nextCursor)) { error("must not rescan") }
        val third = history.page(ListHomeHistory("c", second.nextCursor)) { error("must not rescan") }
        assertEquals(rows, first.rows + second.rows + third.rows)
        assertNull(third.nextCursor)
        assertEquals(second, history.page(ListHomeHistory("b", first.nextCursor)) { error("retry") })
        history.page(ListHomeHistory("new")) { HomeIndex(rows.reversed()) }
        assertTrue(history.page(ListHomeHistory("stale", first.nextCursor)) { error("expired") }.failed)
        for (body in listOf(first, ListHomeHistory("request", first.nextCursor), Directories(emptyList(), homeHistoryAvailable = true))) {
            val wire = Envelope("wire", 0, body = body)
            assertEquals(wire, PocketJson.decodeFromString(Envelope.serializer(), PocketJson.encodeToString(Envelope.serializer(), wire)))
        }
        assertFalse(RequestRouter.allowedForCaps(first, null))
        assertFalse(RequestRouter.allowedForCaps(first, RequestRouter.ClientCapsHolder()))
        assertTrue(RequestRouter.allowedForCaps(first, RequestRouter.ClientCapsHolder().apply { supportsSessionProgress = true }))
    }

    @Test fun globalOrderUsesRealMessagesAndNativeIdentity() {
        val projects = listOf(dir("/a"), dir("/b"))
        val rows = homeHistoryIndex(projects, emptyList(), { it }, { wd, agent ->
            val items = when {
                wd == "/a" && agent == claude -> listOf(
                    item(wd, "same", agent, 10),
                    item(wd, "no-clock", agent, 33).copy(progress = null),
                    item(wd, "stream", agent, 44).copy(progress = SessionProgress("tool", 1000, false, userAt = 20)),
                    item("/else", "wrong", agent, 50),
                )
                wd == "/b" && agent == codex -> listOf(item(wd, "same", agent, 30), item(wd, "same", agent, 15))
                else -> emptyList()
            }
            SessionScan(agent, wd, items, ScanCompleteness.COMPLETE)
        }, { emptySet() }, null).rows
        assertEquals(listOf("same", "stream", "same", "no-clock"), rows.map { it.thread.sessionId })
        assertEquals(codex, rows.first().thread.agent)
        assertEquals("", rows[1].progress?.text)
        assertEquals(claude, rows[2].thread.agent)
    }

    @Test fun archivedLiveRowsAreExcludedEvenWithoutAPhoneShortcut() {
        val project = dir("/a").copy(open = true, activeSessions = listOf(ActiveSession("archived", agent = codex)))
        val index = homeHistoryIndex(listOf(project), emptyList(), { it }, { wd, agent ->
            SessionScan(agent, wd, emptyList(), ScanCompleteness.COMPLETE)
        }, { setOf("archived") }, null)
        assertEquals(listOf(HomeThread("/a", codex, "archived")), index.hidden)
    }

    @Test fun aHiddenRewindDoesNotSwallowItsPredecessor() {
        val original = HomeThread("/a", claude, "original")
        fun index(hidden: Set<String>) = homeHistoryIndex(listOf(dir("/a")), listOf(original), { it }, { wd, agent ->
            val items = if (agent == claude) listOf(item(wd, "original", agent, 10),
                item(wd, "rewind", agent, 12).copy(rewindOf = "original")) else emptyList()
            SessionScan(agent, wd, items, ScanCompleteness.COMPLETE)
        }, { hidden }, null)
        assertEquals(original, index(setOf("rewind")).rows.single().thread)
        val both = index(emptySet())
        assertEquals("rewind", both.rows.single().thread.sessionId)
        assertEquals(listOf(original), both.hidden)
    }

    @Test fun archivedAndNonMembersStayOutWithoutMigratingAnotherAgent() {
        val root = Files.createTempDirectory("ccp-home").toFile()
        try {
            val store = ManagedSessionStore(root.resolve("store"))
            val wd = root.resolve("project").apply { mkdirs() }.canonicalPath
            fun scan(agent: AgentKind, vararg ids: String) =
                SessionScan(agent, wd, ids.map { item(wd, it, agent, 1) }, ScanCompleteness.COMPLETE)
            assertIs<ManagedMutation.Committed>(store.migrate(wd, claude, scan(claude, "member", "archive")))
            val before = store.read(wd)
            val known = listOf("outside", "archive", "member").map { HomeThread(wd, claude, it) }
            val index = homeHistoryIndex(listOf(dir(wd)), known, { it }, { _, agent ->
                if (agent == claude) scan(agent, "member", "archive", "outside") else scan(agent, "legacy")
            }, { setOf("archive") }, store)
            assertEquals(setOf("member", "legacy"), index.rows.map { it.thread.sessionId }.toSet())
            assertEquals(known.take(2), index.hidden)
            assertEquals(before, store.read(wd))
        } finally {
            root.deleteRecursively()
        }
    }
}
