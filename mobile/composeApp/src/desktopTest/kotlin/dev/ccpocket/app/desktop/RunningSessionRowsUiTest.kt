package dev.ccpocket.app.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.ccpocket.app.theme.PocketTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Issue #358 — the RUNNING zone names the SESSION, not just its folder.
 *
 * Two turns running in one project used to collapse into a single row carrying the project name: which
 * of the two it would open was unknowable, and the second one had no row at all. The zone now expands to
 * one row per running session wherever the shell can name them, keeping the project as a muted second
 * fact, and falls back to the project row for a machine whose satellite link only reports the flag.
 */
@OptIn(ExperimentalTestApi::class)
class RunningSessionRowsUiTest {

    /**
     * Clear the seed's session pins to exercise both active rows together. The seed's s1
     * ("Refactor auth module") and s2 ("Fix stream parser test") are both running in that one project.
     */
    private class NoPinsModel : SeedDesktopModel() {
        override val pins: List<DkPin> = emptyList()
        val picked = mutableListOf<String>()
        override fun selectSession(s: DkSession) {
            picked += s.sessionId
            super.selectSession(s)
        }
    }

    @Test
    fun pendingAndRunningRowsShowTheirOwnExcerpts() = runComposeUiTest {
        val model = object : SeedDesktopModel() {
            override val runningRows: List<DkRunningRow> get() {
                val machine = machines.first { it.active }
                val project = machine.projects.first()
                return listOf(
                    DkRunningRow(machine, project, DkSession("task1", project.path, "Build", running = true,
                        progress = dev.ccpocket.protocol.SessionProgress("Testing on device", 10))),
                    DkRunningRow(machine, project, DkSession("task2", project.path, "Plan", possibleQuestion = true,
                        progress = dev.ccpocket.protocol.SessionProgress("Please confirm a target", 20, true, true))),
                )
            }
        }
        setContent { PocketTheme { Sidebar(model) } }
        waitForIdle()
        onAllNodes(hasTestTag("running:task1") and hasText("Testing on device")).assertCountEquals(1)
        onAllNodes(hasTestTag("running:task2") and hasText("Please confirm", substring = true)).assertCountEquals(1)
        val first = onNodeWithTag("running:task2").fetchSemanticsNode().positionInRoot.y
        val next = onNodeWithTag("running:task1").fetchSemanticsNode().positionInRoot.y
        kotlin.test.assertTrue(first < next)
    }

    @Test
    fun twoRunningSessionsInOneProjectRenderAsTwoRowsEachNamingItself() = runComposeUiTest {
        setContent { PocketTheme { Sidebar(NoPinsModel()) } }
        waitForIdle()

        onAllNodes(hasTestTag("running:s1")).assertCountEquals(1)
        onAllNodes(hasTestTag("running:s2")).assertCountEquals(1)
        // …and the project row they replaced is gone: one row per live turn, not one per folder
        onAllNodes(hasTestTag("running:~/code/pairlet")).assertCountEquals(0)

        // each row LEADS with its own title — the whole point of the issue. The row is clickable, so its
        // texts merge INTO the tagged node: match them on the node itself, not as descendants.
        onAllNodes(hasTestTag("running:s1") and hasText("Refactor auth module")).assertCountEquals(1)
        onAllNodes(hasTestTag("running:s2") and hasText("Fix stream parser test")).assertCountEquals(1)
        // the project stays on the row as the muted second fact
        onAllNodes(hasTestTag("running:s2") and hasText("pairlet")).assertCountEquals(1)
    }

    /** A machine reached through its satellite link reports [DkProject.running] with no sessions behind
     *  it — that row must keep naming the project rather than vanishing. */
    @Test
    fun anotherMachinesRunningProjectKeepsItsProjectRow() = runComposeUiTest {
        setContent { PocketTheme { Sidebar(NoPinsModel()) } }
        waitForIdle()

        onAllNodes(hasTestTag("running:~/work/api-server") and hasText("api-server")).assertCountEquals(1)
    }

    @Test
    fun clickingARunningSessionRowOpensThatSession() = runComposeUiTest {
        val model = NoPinsModel()
        setContent { PocketTheme { Sidebar(model) } }
        waitForIdle()

        onNodeWithTag("running:s2").performClick()
        waitForIdle()

        assertEquals(listOf("s2"), model.picked, "the row opens the session it names, not the project's live one")
    }
}
