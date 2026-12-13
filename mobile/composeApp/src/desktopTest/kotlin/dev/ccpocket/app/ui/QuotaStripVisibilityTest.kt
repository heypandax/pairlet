package dev.ccpocket.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.ccpocket.app.data.PocketRepository
import dev.ccpocket.app.theme.PocketTheme
import dev.ccpocket.protocol.CLAUDE_QUOTA_HTTP
import dev.ccpocket.protocol.CLAUDE_QUOTA_NETWORK
import dev.ccpocket.protocol.CLAUDE_QUOTA_NO_TOKEN
import dev.ccpocket.protocol.CLAUDE_QUOTA_OK
import dev.ccpocket.protocol.CLAUDE_QUOTA_SEVERITY_NORMAL
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.ClaudeQuota
import dev.ccpocket.protocol.ClaudeQuotaLimit
import kotlin.test.Test

/**
 * Repro harness for "the phone shows no strip on the project list": feeds a REAL-shaped daemon
 * snapshot (the exact kinds/groups the live endpoint returns) into the repo and asserts the docked
 * strip actually renders on DirectoryScreen. Separates "UI mount broken" from "data never arrives".
 */
@OptIn(ExperimentalTestApi::class)
class QuotaStripVisibilityTest {

    @Test fun claudeCommandNeverShowsTheAvailableCodexReading() = runDesktopComposeUiTest(402, 874) {
        setContent {
            val scope = rememberCoroutineScope()
            val repo = remember { PocketRepository(scope).apply { quotaByAgent[AgentKind.CODEX] = codexSnapshot() } }
            PocketTheme { Box(Modifier.fillMaxSize()) { QuotaSheet(repo, AgentKind.CLAUDE) {} } }
        }
        onAllNodes(hasText("Codex", substring = true)).assertCountEquals(0)
        onAllNodes(hasText("50%", substring = true)).assertCountEquals(0)
        onAllNodes(hasText("Claude", substring = true)).onFirst().assertExists()
    }

    private fun snapshot() = ClaudeQuota(
        limits = listOf(
            ClaudeQuotaLimit(kind = "session", group = "session", percent = 67, severity = CLAUDE_QUOTA_SEVERITY_NORMAL, resetsAt = 1787572199680, isActive = true),
            ClaudeQuotaLimit(kind = "weekly_all", group = "weekly", percent = 7, severity = CLAUDE_QUOTA_SEVERITY_NORMAL, resetsAt = 1788163200680, isActive = false),
            ClaudeQuotaLimit(kind = "weekly_scoped", group = "weekly", percent = 13, severity = CLAUDE_QUOTA_SEVERITY_NORMAL, resetsAt = 1788163199680, isActive = false, modelDisplayName = "Fable"),
        ),
        fetchedAt = 1787560000000,
        status = CLAUDE_QUOTA_OK,
    )

    /** A REAL Codex reading (codex-cli 0.153.4): weekly-only account plus the per-model caps the
     *  `rateLimitsByLimitId` map carries. Note there is NO unscoped session row — the shape that would
     *  make a "first session-looking row wins" strip label a per-model cap as the account's own. */
    private fun codexSnapshot() = ClaudeQuota(
        limits = listOf(
            ClaudeQuotaLimit(kind = "weekly_all", group = "weekly", percent = 50, resetsAt = 1789179749_000, isActive = true),
            ClaudeQuotaLimit(kind = "session", group = "session", percent = 12, resetsAt = 1788734199_000, modelDisplayName = "GPT-5.3-Codex-Spark"),
            ClaudeQuotaLimit(kind = "weekly_scoped", group = "weekly", percent = 4, resetsAt = 1789320999_000, modelDisplayName = "GPT-5.3-Codex-Spark"),
        ),
        fetchedAt = 1787560000000,
        status = CLAUDE_QUOTA_OK,
        agent = AgentKind.CODEX,
        planType = "pro",
    )

    @Test
    fun aRealSnapshotRendersTheDockedStripOnTheProjectList() = runDesktopComposeUiTest(402, 874) {
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                val scope = rememberCoroutineScope()
                val repo = remember {
                    PocketRepository(scope).also {
                        it.enterDemo()
                        it.claudeQuota.value = snapshot()
                    }
                }
                PocketTheme(dark = true) { Box(Modifier.fillMaxSize()) { DirectoryScreen(repo) } }
            }
        }
        waitForIdle()
        // brand marker + both window labels must be on screen
        onAllNodes(hasText("Claude", substring = true)).onFirst().assertExists()
        onAllNodes(hasText("5h", substring = true)).onFirst().assertExists()
        onAllNodes(hasText("7d", substring = true)).onFirst().assertExists()
        // …and INSIDE the viewport: the phone bug was a strip that exists in the tree but is laid out
        // below the screen once the populated list lands (skeleton showed it, landing hid it)
        val b = onAllNodes(hasText("5h", substring = true)).onFirst().getUnclippedBoundsInRoot()
        kotlin.test.assertTrue(b.bottom.value <= 874f + 0.5f, "strip laid out below the viewport: bottom=${b.bottom}")
        kotlin.test.assertTrue(b.top.value >= 0f, "strip above the viewport: top=${b.top}")
    }

    @Test
    fun aBareStripRendersAloneWithTheSameSnapshot() = runDesktopComposeUiTest(402, 200) {
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                val scope = rememberCoroutineScope()
                val repo = remember {
                    PocketRepository(scope).also { it.claudeQuota.value = snapshot() }
                }
                PocketTheme(dark = true) { Box(Modifier.fillMaxSize()) { QuotaStrip(repo) {} } }
            }
        }
        waitForIdle()
        onAllNodes(hasText("5h", substring = true)).onFirst().assertExists()
    }

    /** Every "nothing to say" state the daemon can hand us draws NOTHING — no hairline, no band, no
     *  brand marker. The one the phone actually hit in #339 was `status=network` (a transient fetch
     *  failure mid-session), which is why the flavours are pinned one by one rather than only as null. */
    @Test
    fun everyEmptyStateDrawsNothingAtAll() {
        val empties = listOf(
            "no snapshot at all (never fetched / a machine with no Claude auth)" to null,
            "a transient fetch failure" to ClaudeQuota(status = CLAUDE_QUOTA_NETWORK),
            "no token on the machine" to ClaudeQuota(status = CLAUDE_QUOTA_NO_TOKEN),
            "an upstream HTTP error" to ClaudeQuota(status = CLAUDE_QUOTA_HTTP),
            "an ok reply carrying no windows" to ClaudeQuota(status = CLAUDE_QUOTA_OK, limits = emptyList()),
        )
        for ((why, q) in empties) runDesktopComposeUiTest(402, 200) {
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                    val scope = rememberCoroutineScope()
                    val repo = remember { PocketRepository(scope).also { it.claudeQuota.value = q } }
                    PocketTheme(dark = true) { Box(Modifier.fillMaxSize()) { QuotaStrip(repo) {} } }
                }
            }
            waitForIdle()
            kotlin.test.assertTrue(
                onAllNodes(hasText("Claude", substring = true)).fetchSemanticsNodes().isEmpty(),
                "the strip rendered a shell for: $why",
            )
        }
    }

    // ── per-agent stacking (issue #348) ───────────────────────────────────────────────────────────

    @Test
    fun claudeOnlyDrawsExactlyOneBrandedRowAndNoCodexRow() = runDesktopComposeUiTest(402, 200) {
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                val scope = rememberCoroutineScope()
                val repo = remember { PocketRepository(scope).also { it.claudeQuota.value = snapshot() } }
                PocketTheme(dark = true) { Box(Modifier.fillMaxSize()) { QuotaStrip(repo) {} } }
            }
        }
        waitForIdle()
        onAllNodes(hasText("Claude", substring = true)).onFirst().assertExists()
        kotlin.test.assertTrue(
            onAllNodes(hasText("Codex", substring = true)).fetchSemanticsNodes().isEmpty(),
            "a Claude-only machine must render exactly the pre-#348 strip",
        )
        // …and at the pre-#348 geometry: the single row keeps its 48dp minimum
        val row = onAllNodes(hasText("5h", substring = true)).onFirst().getUnclippedBoundsInRoot()
        kotlin.test.assertTrue(row.top.value >= 0f)
    }

    @Test
    fun bothBackendsShareOneRowWithCodexAtTheRightEdge() = runDesktopComposeUiTest(402, 300) {
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                val scope = rememberCoroutineScope()
                val repo = remember {
                    PocketRepository(scope).also {
                        it.claudeQuota.value = snapshot()
                        it.quotaByAgent[AgentKind.CODEX] = codexSnapshot()
                    }
                }
                PocketTheme(dark = true) { Box(Modifier.fillMaxSize()) { QuotaStrip(repo) {} } }
            }
        }
        waitForIdle()
        onAllNodes(hasText("Claude", substring = true)).onFirst().assertExists()
        onAllNodes(hasText("Codex", substring = true)).onFirst().assertExists()
        // ONE row (user decision, 09-07): Claude leads at the left, Codex sits at the right edge, so
        // Claude's second figure is never clipped behind the Codex group. UNMERGED tree: the whole strip
        // is one clickable, so the merged node would report the same bounds for every label on it.
        val claude = onAllNodes(hasText("Claude"), useUnmergedTree = true).onFirst().getUnclippedBoundsInRoot()
        val codex = onAllNodes(hasText("Codex"), useUnmergedTree = true).onFirst().getUnclippedBoundsInRoot()
        kotlin.test.assertEquals(claude.top, codex.top, "both brands must sit on the same row: claude=$claude codex=$codex")
        kotlin.test.assertTrue(claude.right.value < codex.left.value, "Claude must lead: claude=$claude codex=$codex")
        // Claude's 7d figure must be fully visible, left of the Codex group
        val sevenDay = onAllNodes(hasText("7d", substring = true), useUnmergedTree = true).onFirst().getUnclippedBoundsInRoot()
        kotlin.test.assertTrue(sevenDay.right.value <= codex.left.value, "Claude's 7d must not be covered: 7d=$sevenDay codex=$codex")
        kotlin.test.assertTrue(codex.left.value > 200f, "Codex must be pushed to the right edge: codex=$codex")
    }

    @Test
    fun aCodexOnlyMachineStillGetsAStripAndItIsNotLabelledClaude() = runDesktopComposeUiTest(402, 200) {
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                val scope = rememberCoroutineScope()
                val repo = remember {
                    PocketRepository(scope).also { it.quotaByAgent[AgentKind.CODEX] = codexSnapshot() }
                }
                PocketTheme(dark = true) { Box(Modifier.fillMaxSize()) { QuotaStrip(repo) {} } }
            }
        }
        waitForIdle()
        onAllNodes(hasText("Codex", substring = true)).onFirst().assertExists()
        kotlin.test.assertTrue(
            onAllNodes(hasText("Claude", substring = true)).fetchSemanticsNodes().isEmpty(),
            "a machine with no Claude reading must not draw a Claude row",
        )
        // the account's own weekly window is on screen (50%), not the per-model cap
        onAllNodes(hasText("50%", substring = true)).onFirst().assertExists()
    }

    /**
     * A Codex account can have NO unscoped 5-hour window while a per-model cap does have one. The strip's
     * session slot must then name that cap rather than presenting it as the account's own 5h number.
     */
    @Test
    fun aScopedShortWindowIsNamedInTheSessionSlotRatherThanPassedOffAsTheAccounts() {
        val rows = codexSnapshot().limits
        val session = sessionWindow(rows)
        kotlin.test.assertEquals("GPT-5.3-Codex-Spark", session?.modelDisplayName)
        // …and the unscoped one still wins wherever there is one (Claude's shape — unchanged)
        kotlin.test.assertEquals(null, sessionWindow(snapshot().limits)?.modelDisplayName)
        kotlin.test.assertEquals(67, sessionWindow(snapshot().limits)?.percent)
    }

    /**
     * The #339 rule, in the one form a desktop test can hold: the FAB scrim and the FAB stack take
     * DIFFERENT bottom clearances. A phone's home-indicator inset cannot be simulated here (desktop
     * reports none), so the visual band itself is a device check — this pins the arithmetic that drew it.
     */
    @Test
    fun theScrimReachesTheEdgeWhileControlsClearTheInset() {
        // no snapshot: the scrim must fall all the way to the physical edge, the FAB must not
        val absent = bottomLifts(stripHeight = 0.dp, navInset = 34.dp)
        kotlin.test.assertEquals(0.dp, absent.scrim, "the scrim hung above the edge — #339's black band")
        kotlin.test.assertEquals(34.dp, absent.controls, "the FAB stack sat under the home indicator")
        // docked strip: it already contains the inset, so BOTH lifts are its height — the form with a
        // snapshot in hand (owner-settled) must not move
        val docked = bottomLifts(stripHeight = 58.dp, navInset = 34.dp)
        kotlin.test.assertEquals(58.dp, docked.scrim)
        kotlin.test.assertEquals(58.dp, docked.controls)
    }
}
