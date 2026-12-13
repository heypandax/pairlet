package dev.ccpocket.app.data

import dev.ccpocket.app.ui.session.SessionAttention
import dev.ccpocket.app.ui.session.duplicateTags
import dev.ccpocket.app.ui.session.sessionRows
import dev.ccpocket.app.ui.session.splitSessions
import dev.ccpocket.protocol.ActiveSession
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.SessionProgress
import dev.ccpocket.protocol.SessionSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionResultsTest {
    private val initial = SessionProgress("Private content", 10, completed = true)

    @Test fun baselineReconnectLateSnapshotAndExplicitRead() {
        val results = SessionResults()
        assertFalse(results.observe("s", initial, false))
        val raw = results.changes()!!
        assertFalse(raw.contains(initial.text))
        val reconnected = SessionResults(raw)
        assertFalse(reconnected.observe("s", initial, false))
        assertTrue(reconnected.observe("s", initial.copy(at = 20), false))
        val restarted = SessionResults(reconnected.changes())
        assertTrue(restarted.observe("s", initial.copy(at = 20), false))
        restarted.seen("s")
        assertFalse(restarted.observe("s", initial, false))
        assertFalse(restarted.observe("s", initial.copy(at = 20), false))
        assertTrue(restarted.observe("s", initial.copy(at = 30), false))
        restarted.seen("s", 50)
        assertFalse(restarted.observe("s", initial.copy(at = 49), false))
        assertFalse(restarted.observe("codex:s", initial.copy(at = 60), false))
    }

    @Test fun seeingActivityAndAnAbortedTurnCannotCreateResults() {
        val results = SessionResults()
        assertFalse(results.observe("s", initial.copy(completed = false), false))
        assertFalse(results.observe("s", initial.copy(at = 30, completed = false), false))
        assertTrue(results.observe("s", initial.copy(at = 40), false))
        assertFalse(results.observe("s", initial.copy(at = 40), true))
    }

    @Test fun tentativeTextNeverCreatesAnApprovalAndWorkTakesPrecedence() {
        val rows = listOf("a", "b", "c", "d").map { SessionSummary(it, "same", "task", 1, "/p", 12) }
        val active = rows.associate { it.sessionId to ActiveSession(it.sessionId, childActive = it.sessionId == "b",
            progress = initial.copy(possibleQuestion = it.sessionId != "d")) }
        val split = splitSessions(sessionRows(rows, listOf(SessionAttention("c", "/p", false)), setOf("d"),
            live = active, possible = { it.progress!!.possibleQuestion }))
        assertEquals(4, split.active.size)
        assertEquals(listOf(FocusSection.POSSIBLE, FocusSection.WORKING, FocusSection.PENDING, FocusSection.RESULT),
            split.active.map { it.section })
        assertNull(split.active.first().action)
        assertEquals(1, split.active.count { it.action != null })
        assertEquals(4, split.active.map { it.tag }.distinct().size)
        assertTrue(rows.all { it.title == "same" })
    }

    @Test fun sameTitleTagsAreStableWhenOrderReversesAndHandleSharedSuffixes() {
        val rows = listOf("first-a1234" to "task", "second-b1234" to "task", "third" to "other")
        val tags = duplicateTags(rows)
        assertEquals(tags, duplicateTags(rows.reversed()))
        assertEquals(setOf("a1234", "b1234"), tags.values.toSet())
    }

    @Test fun localDecisionsSurviveReopeningWithoutStoringTheTranscript() {
        val results = SessionResults("bad", "bad")
        assertTrue(results.choices.isEmpty())
        val bookmark = LaterBookmark("/sample", AgentKind.CODEX, "id", "title", 5)
        val key = managedRowKeyOf(bookmark.agent, bookmark.id)
        val choice = SessionChoice("Name", dismissedAt = 10, later = bookmark)
        results.observe(key, initial, false)
        assertTrue(results.edit(key) { choice })
        val encoded = encodeChoices(results.choices.toMap())
        assertFalse(initial.text in encoded)
        val restored = SessionResults(results.changes(), encoded)
        assertEquals(choice, restored.choices[key])
        assertFalse(restored.clearSuperseded(key, initial.copy(at = 9)))
        assertFalse(restored.clearSuperseded(key, initial.copy(at = 11, completed = false)))
        assertTrue(restored.clearSuperseded(key, initial.copy(at = 12)))
        assertEquals(choice.copy(dismissedAt = null), restored.choices[key])
        assertTrue(restored.edit(key) { SessionChoice() })
        assertTrue(restored.choices.isEmpty())
    }
}
