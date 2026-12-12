package dev.ccpocket.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import dev.ccpocket.app.advanceFrameAndWait
import dev.ccpocket.app.assertPresent
import dev.ccpocket.app.data.ALL_AGENTS
import dev.ccpocket.app.data.PocketRepository
import dev.ccpocket.app.epochMillis
import dev.ccpocket.app.pairing.PairedDaemon
import dev.ccpocket.app.present
import dev.ccpocket.app.resources.*
import dev.ccpocket.app.str
import dev.ccpocket.app.theme.PocketTheme
import dev.ccpocket.app.theme.Tok
import dev.ccpocket.protocol.ActiveSession
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.Directories
import dev.ccpocket.protocol.DirectoryEntry
import dev.ccpocket.protocol.SessionProgress
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Exercise the actual phone landing page, including multiple rows belonging to the same project. */
@OptIn(ExperimentalTestApi::class)
class ProjectOverviewUiTest {
    private fun snapshot(): Directories {
        val now = epochMillis()
        fun project(name: String, vararg live: ActiveSession) = DirectoryEntry(
            "/Users/test/$name", name, isDir = true, hasSessions = true, open = true,
            activeSessions = live.toList(), activeSessionId = live.first().sessionId,
            activeSessionTitle = live.first().title,
        )
        val title = "更新浏览器的账户额度和用量展示 (Branch)"
        return Directories(listOf(
            project("studio",
                ActiveSession("session-a123", title, gitBranch = "HEAD", progress = SessionProgress("用量数据已接入，测试通过。", now - 3600000, true)),
                ActiveSession("session-b234", title, gitBranch = "HEAD", progress = SessionProgress("请确认额度按自然周重置，还是沿用每个账户的结算周期？", now - 300000, true, true)),
                ActiveSession("session-c345", "修复同步延迟", progress = SessionProgress("已定位到重试队列。", now - 1200000, true)),
            ),
            project("sample", ActiveSession("session-d456", "验证构建脚本", agent = AgentKind.CODEX,
                executing = true, progress = SessionProgress("正在运行回归测试。", now - 10000))),
            project("client", ActiveSession("session-e567", "整理交付记录")),
        ))
    }

    @Test fun flatList() = landing(false)
    @Test fun treeRoot() = landing(true)

    @Test fun largeTextSearch() = landing(false, 1.8f)

    private fun landing(tree: Boolean, scale: Float = 1f) = runDesktopComposeUiTest(390, 844) {
        mainClock.autoAdvance = false
        lateinit var repo: PocketRepository
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                val scope = rememberCoroutineScope()
                repo = remember {
                    val account = PairedDaemon(
                        relay = "wss://test.invalid", accountId = "home-$tree-$scale", daemonPub = "pub",
                        deviceId = "test", credential = "test", hostName = "studio-mac",
                    )
                    PocketRepository(scope, account).apply {
                        enterDemo()
                        agentFilter.value = ALL_AGENTS
                        treeView.value = tree
                        pinnedPaths.clear()
                        receiveForTest(snapshot())
                    }
                }
                PocketTheme(dark = true) {
                    Box(Modifier.fillMaxSize().background(Tok.base)) { DirectoryScreen(repo) }
                }
            }
        }
        advanceFrameAndWait()
        assertPresent(str(Res.string.ses_question_hint))
        assertPresent(str(Res.string.st_running))
        if (scale > 1f) {
            onAllNodes(hasContentDescription(str(Res.string.proj_search))).onFirst().performClick()
            advanceFrameAndWait()
            onNodeWithTag("projects-search").performTextInput("用量数据已接入")
            advanceFrameAndWait()
            assertPresent("#a123")
            assertFalse(present("#b234"))
            return@runDesktopComposeUiTest
        }
        assertPresent("#a123")
        assertPresent("#b234")
        assertPresent("用量数据已接入", substring = true)
        assertPresent("sample · Codex", substring = true)
        assertFalse(present("HEAD", substring = true))
        assertPresent("整理交付记录")
        if (tree) {
            // A running shortcut and its project can both say "Running". Inspect the project rows only.
            val running = hasText(str(Res.string.running))
            onAllNodes(hasText("sample") and running).onFirst().assertExists()
            assertEquals(0, onAllNodes(hasText("studio") and running).fetchSemanticsNodes().size)
        }

        System.getenv("CCP_HOME_PREVIEW")?.let { dir ->
            val image = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap())
            File(File(dir).apply { mkdirs() }, "home-$tree.png").writeBytes(image.encodeToData()!!.bytes)
        }
        runOnUiThread {
            repo.directories.add(DirectoryEntry("/extra", "extra", isDir = true, open = true, activeSessionId = "extra-id"))
        }
        advanceFrameAndWait()
        assertFalse(present("整理交付记录"))
        onAllNodes(hasText(str(Res.string.dir_show_idle, 2))).onFirst().performClick()
        advanceFrameAndWait()
        assertPresent("整理交付记录")
        onAllNodes(hasText("studio")).onFirst().performClick()
        advanceFrameAndWait()
        assertEquals("/Users/test/studio", repo.sessionsDir.value)
        assertEquals(null, repo.sessionKey.value)
        onAllNodes(hasText("#b234")).onFirst().performClick()
        advanceFrameAndWait()
        assertEquals("session-b234", repo.sessionKey.value)
        assertEquals("/Users/test/studio", repo.workdir.value)
    }
}
