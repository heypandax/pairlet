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
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToIndex
import dev.ccpocket.protocol.HomeHistoryPage
import dev.ccpocket.protocol.HomeHistoryRow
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
import dev.ccpocket.protocol.HomeUpdate
import dev.ccpocket.protocol.HomeThread
import org.jetbrains.skia.Image
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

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
                ActiveSession("session-b234", title, gitBranch = "HEAD", progress = SessionProgress("需要你决定的： 1. 要不要把额度重置时间从自然周改为每个账户的结算日？", now - 300000, true, true)),
                ActiveSession("session-c345", "修复同步延迟", progress = SessionProgress("已定位到重试队列。", now - 1200000, true)),
            ),
            project("reader", ActiveSession("session-k321", "新建一个本地工作区，检查阅读器最新版本的交互问题",
                progress = SessionProgress("需要你选方案：翻页闪屏、单击响应慢。其他任务已完成。", now - 600000, true, true))),
            project("sample", ActiveSession("session-d456", "验证构建脚本", agent = AgentKind.CODEX,
                executing = true, progress = SessionProgress("正在运行回归测试。", now - 10000, userAt = now - 900000))),
            project("client", ActiveSession("session-e567", "整理交付记录")),
        ))
    }

    @Test fun historyLoadsOnScrollAndCanBeResumed() = historyLanding(search = false)

    @Test fun searchContinuesThroughEmptyResultsAndKeepsLocalActions() = historyLanding(search = true)

    private fun historyLanding(search: Boolean) = runDesktopComposeUiTest(390, 844) {
        mainClock.autoAdvance = false
        lateinit var repo: PocketRepository
        val directory = DirectoryEntry("/old", "old", true, hasSessions = true)
        val dirs = Directories(listOf(directory), homeHistoryAvailable = true)
        setContent {
            val scope = rememberCoroutineScope()
            repo = remember {
                PocketRepository(scope, PairedDaemon(relay = "wss://test.invalid", accountId = "history",
                    daemonPub = "pub", deviceId = "test", credential = "test", hostName = "mac")).apply {
                    enterDemo()
                    agentFilter.value = ALL_AGENTS
                    homeSessions.keys.toList().forEach { removeFromHome(it) }
                    // Old shortcuts below the loaded page must not postpone the next fetch.
                    if (!search) repeat(20) { rememberOpenedSession("/old", "old-$it", "旧记录 $it", AgentKind.CLAUDE) }
                    receiveForTest(dirs)
                }
            }
            PocketTheme(dark = true) { DirectoryScreen(repo) }
        }
        fun settle() {
            mainClock.advanceTimeBy(500)
            advanceFrameAndWait()
        }
        fun rows(range: IntRange) = range.map {
            HomeHistoryRow(HomeThread("/old", AgentKind.CODEX, "id-$it"), "历史任务 $it",
                SessionProgress("已完成第 ${it} 项。", epochMillis() - it * 60000, true))
        }
        settle()
        runOnIdle { repo.receiveForTest(HomeHistoryPage(repo.homeHistory!!.pending!!, rows(1..30), "next")) }
        settle()
        assertPresent("历史任务 1")
        assertEquals(null, repo.homeHistory!!.pending)
        runOnIdle { repo.receiveForTest(dirs) }
        settle()
        assertEquals(30, repo.homeHistory!!.rows.size)
        if (search) {
            onAllNodes(hasContentDescription(str(Res.string.home_search))).onFirst().performClick()
            settle()
            onNodeWithTag("projects-search").performTextInput("历史任务 61")
            settle()
            assertFalse(present(str(Res.string.home_no_match)))
            runOnIdle { repo.receiveForTest(HomeHistoryPage(repo.homeHistory!!.pending!!, rows(31..60), "last")) }
            settle()
            assertFalse(present(str(Res.string.home_no_match)))
            runOnIdle { repo.receiveForTest(HomeHistoryPage(repo.homeHistory!!.pending!!, rows(61..62))) }
            settle()
            assertPresent("历史任务 61")
            runOnIdle { repo.toggleHomePin("codex:id-61") }
            settle()
            assertEquals(1L, repo.homeSessions.getValue("codex:id-61").pin)
            runOnIdle { repo.removeFromHome("codex:id-61") }
            settle()
            assertPresent(str(Res.string.home_no_match))
            return@runDesktopComposeUiTest
        }
        onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(28)
        settle()
        assertNotNull(repo.homeHistory!!.pending, "fetch before scrolling past the page boundary")
        runOnIdle { repo.receiveForTest(HomeHistoryPage(repo.homeHistory!!.pending!!, rows(31..33))) }
        settle()
        assertEquals(33, repo.homeHistory!!.rows.size)
        assertEquals(null, repo.sessionsDir.value)
        assertEquals(null, repo.sessionKey.value)
        onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(32)
        settle()
        assertPresent("历史任务 33")
        onAllNodes(hasText("历史任务 33")).onFirst().performClick()
        settle()
        assertEquals("id-33", repo.sessionKey.value)
        assertEquals("/old", repo.workdir.value)
        assertEquals(AgentKind.CODEX, repo.sessionAgent.value)
    }

    @Test fun flatList() = landing(false)
    @Test fun treeRoot() = landing(true)

    @Test fun largeTextSearch() = landing(false, 1.8f)

    @Test fun actionsStayOnDevice() = landing(false, actions = true)

    private fun landing(tree: Boolean, scale: Float = 1f, actions: Boolean = false) = runDesktopComposeUiTest(390, 844) {
        mainClock.autoAdvance = false
        val initial = snapshot()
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
                        homeSessions.keys.toList().forEach { removeFromHome(it) }
                        receiveForTest(initial)
                        rememberOpenedSession("/Users/test/studio", "session-b234", initial.entries.first().activeSessions[1].title, AgentKind.CLAUDE)
                    }
                }
                PocketTheme(dark = true) {
                    Box(Modifier.fillMaxSize().background(Tok.base)) { DirectoryScreen(repo) }
                }
            }
        }
        advanceFrameAndWait()
        fun press(label: String) {
            onAllNodes(hasText(label)).onFirst().performClick()
            mainClock.advanceTimeBy(500)
            advanceFrameAndWait()
        }
        fun openMenu() {
            onAllNodes(hasContentDescription(str(Res.string.ses_more))).onFirst().performClick()
            mainClock.advanceTimeBy(500)
            advanceFrameAndWait()
        }
        fun capture(name: String) {
            System.getenv("CCP_HOME_PREVIEW")?.let { dir ->
                val image = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap())
                File(File(dir).apply { mkdirs() }, "$name.png").writeBytes(image.encodeToData()!!.bytes)
            }
        }
        assertPresent(str(Res.string.sessions_title))
        assertPresent("额度重置时间")
        assertPresent("翻页闪屏、单击响应慢")
        assertPresent(str(Res.string.st_running))
        assertFalse(present(str(Res.string.ses_possible), substring = true))
        assertFalse(present(str(Res.string.ses_other_open), substring = true))
        if (scale > 1f) {
            onAllNodes(hasContentDescription(str(Res.string.home_search))).onFirst().performClick()
            advanceFrameAndWait()
            onNodeWithTag("projects-search").performTextInput("用量数据已接入")
            advanceFrameAndWait()
            assertPresent("#a123", substring = true)
            assertFalse(present("#b234", substring = true))
            capture("search")
            return@runDesktopComposeUiTest
        }
        assertPresent("整理交付记录")
        assertPresent("sample · Codex", substring = true)
        assertFalse(present("HEAD", substring = true))
        if (actions) {
            openMenu()
            press(str(Res.string.home_local_name))
            onAllNodes(hasSetTextAction()).onFirst().performTextInput("每周额度")
            press(str(Res.string.done))
            assertPresent("每周额度")
            openMenu()
            press(str(Res.string.menu_pin_session))
            assertEquals(1, onAllNodes(hasContentDescription(str(Res.string.home_pinned))).fetchSemanticsNodes().size)
            val ref = HomeThread("/Users/test/sample", AgentKind.CODEX, "session-d456")
            val reply = SessionProgress("构建完成，已上传测试包。", epochMillis(), true)
            runOnIdle { repo.receiveForTest(Directories(emptyList(), updates = listOf(HomeUpdate(ref, reply)))) }
            advanceFrameAndWait()
            assertPresent("每周额度")
            assertPresent("构建完成，已上传测试包。")
            assertFalse(present(str(Res.string.st_running)))
            capture("pinned")
            openMenu()
            press(str(Res.string.menu_unpin_session))
            openMenu()
            press(str(Res.string.home_remove))
            assertFalse(present("验证构建脚本"))
            runOnIdle { repo.receiveForTest(initial) }
            advanceFrameAndWait()
            assertFalse(present("验证构建脚本"))
            runOnIdle { repo.receiveForTest(Directories(emptyList(), updates = listOf(
                HomeUpdate(ref, reply.copy(at = epochMillis() + 5000, text = "收到反馈。"))))) }
            advanceFrameAndWait()
            assertPresent("验证构建脚本")
            assertEquals(null, repo.sessionKey.value)
            press("验证构建脚本")
            assertEquals("session-d456", repo.sessionKey.value)
            assertEquals("/Users/test/sample", repo.workdir.value)
            assertEquals(AgentKind.CODEX, repo.sessionAgent.value)
            return@runDesktopComposeUiTest
        }
        capture("home")
        press(str(Res.string.dir_projects))
        assertFalse(present("额度重置时间"))
        assertPresent("studio")
        capture("projects-$tree")
        press(str(Res.string.sessions_title))
        assertPresent("额度重置时间")
        press("额度重置时间")
        assertEquals("session-b234", repo.sessionKey.value)
        assertEquals("/Users/test/studio", repo.workdir.value)
    }
}
