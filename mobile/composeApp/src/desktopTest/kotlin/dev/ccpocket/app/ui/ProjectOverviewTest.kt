package dev.ccpocket.app.ui

import dev.ccpocket.app.data.FocusSection
import dev.ccpocket.app.ui.session.SessionAttention
import dev.ccpocket.protocol.ActiveSession
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.DirectoryEntry
import dev.ccpocket.protocol.SessionProgress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProjectOverviewTest {
    private fun dir(path: String, vararg live: ActiveSession) = DirectoryEntry(
        path, path.substringAfterLast('/'), isDir = true, open = true, hasSessions = true,
        activeSessionId = live.firstOrNull()?.sessionId, activeSessionTitle = live.firstOrNull()?.title,
        activeSessions = live.toList(),
    )

    private fun overview(vararg dirs: DirectoryEntry, q: String = "") = projectOverview(
        dirs.toList(), listOf("/one"), q,
        listOf(SessionAttention("approve", "/two", false), SessionAttention("other", "/elsewhere", true)),
        setOf("result", "approve", "child", "hint"),
    ) { it.progress?.possibleQuestion == true }

    @Test
    fun onlyIdleCanFoldAndActualRequestsWinAcrossProjects() {
        val first = dir(
            "/one", ActiveSession("other"), ActiveSession("result"),
            ActiveSession("child", childActive = true),
            ActiveSession("hint", progress = SessionProgress("Confirm?", 10, true, true)),
        )
        val second = dir("/two", ActiveSession("approve", executing = true), ActiveSession("work", busy = true))
        val result = overview(first, second)
        assertEquals(listOf("approve", "hint", "child", "work", "result", "other"), result.sessions.map { it.session.sessionId })
        assertEquals(listOf(FocusSection.PENDING, FocusSection.POSSIBLE, FocusSection.WORKING,
            FocusSection.WORKING, FocusSection.RESULT, FocusSection.OPEN), result.sessions.map { it.section })
        assertEquals(0, result.foldable) // never hide just one
        assertEquals(2, overview(first, second, dir("/three", ActiveSession("idle"))).foldable)
        assertEquals(listOf(first), result.pinned)
        assertEquals(0, overview(first, second, q = "/").foldable)
    }

    @Test
    fun searchUsesEachSessionsOwnTitleProgressAndStableTag() {
        val first = ActiveSession("s-1234", "Same title", progress = SessionProgress("Build", 10))
        val second = ActiveSession("s-4567", "Same title", progress = SessionProgress("Upload", 20), agent = AgentKind.CODEX)
        val third = ActiveSession("s-9999", "New issue")
        val mixed = dir("/one", first, second, third)
        assertEquals(listOf(second, first, third), overview(mixed).sessions.map { it.session })
        for (term in listOf("upload", "#4567")) {
            val row = overview(mixed, q = term).sessions.single()
            assertEquals("4567", row.tag)
            assertEquals(second, row.session)
            assertEquals(mixed, row.project)
        }
        assertEquals(third, overview(mixed, q = "issue").sessions.single().session)
        assertTrue(overview(mixed, q = "absent").projects.isEmpty())
        val filtered = filterDirectoriesByAgent(listOf(mixed), setOf(AgentKind.CLAUDE))
        assertTrue(overview(filtered.single(), q = "upload").sessions.isEmpty())
    }

    @Test
    fun legacyPeerKeepsItsOwnResumeIdWithoutInventingAnUnidentifiedSession() {
        val legacy = dir("/one").copy(activeSessionId = "s", activeSessionTitle = "Old session", busy = true)
        val r = overview(legacy, dir("/two"))
        assertEquals(2, r.projects.size)
        assertEquals("s", r.sessions.single().session.sessionId)
        assertEquals(FocusSection.WORKING, r.sessions.single().section)
    }
}
