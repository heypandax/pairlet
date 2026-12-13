package dev.ccpocket.app.ui

import dev.ccpocket.app.data.FocusSection
import dev.ccpocket.app.data.LaterBookmark
import dev.ccpocket.app.data.SessionChoice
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
    fun anExcludedSessionCannotReappearThroughALiveRowOrReminder() {
        val ref = dev.ccpocket.protocol.HomeThread("/one", AgentKind.CLAUDE, "same")
        val live = dir("/one", ActiveSession("same", executing = true), ActiveSession("same", agent = AgentKind.CODEX))
        val choice = SessionChoice(later = LaterBookmark(ref.workdir, ref.agent, ref.sessionId, "hidden", 10))
        val result = projectOverview(listOf(live), emptyList(), "", emptyList(), emptySet(),
            choices = mapOf("same" to choice), hidden = setOf(ref)) { false }
        assertEquals(listOf("codex:same"), result.sessions.map { it.key })
    }

    @Test
    fun statusDoesNotSortOrFoldConversations() {
        val first = dir(
            "/one", ActiveSession("other"), ActiveSession("result"),
            ActiveSession("child", childActive = true),
            ActiveSession("hint", progress = SessionProgress("Confirm?", 10, true, true)),
        )
        val second = dir("/two", ActiveSession("approve", executing = true), ActiveSession("work", busy = true))
        val result = overview(first, second)
        assertEquals(listOf("hint", "approve", "child", "other", "result", "work"), result.sessions.map { it.session.sessionId })
        assertEquals(listOf(FocusSection.POSSIBLE, FocusSection.PENDING, FocusSection.WORKING,
            FocusSection.OPEN, FocusSection.RESULT, FocusSection.WORKING), result.sessions.map { it.section })
        assertEquals(listOf(first), result.pinned)
        assertEquals(7, overview(first, second, dir("/three", ActiveSession("idle"))).sessions.size)
    }

    @Test
    fun searchUsesEachSessionsOwnTitleProgressAndStableTag() {
        val first = ActiveSession("s-1234", "Same title", progress = SessionProgress("Build", 10, true))
        val second = ActiveSession("s-4567", "Same title", progress = SessionProgress("Upload", 20, true), agent = AgentKind.CODEX)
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

    @Test
    fun anExplicitDecisionSurvivesReadingButNotAnotherTurnOrExpiry() {
        val now = 1_800_000_000_000L
        val question = "需要你决定的： 1. 要不要把 2.5 秒超时从单次重试扩展到整个请求？额外细节。"
        val p = SessionProgress(question, now - 1_000, true, true)
        val row = ActiveSession("a", "创建临时工作区 (Branch)", progress = p)
        fun afterReading(s: ActiveSession) = projectOverview(
            listOf(dir("/one", s)), emptyList(), "", emptyList(), emptySet(), now,
        ) { false }.sessions.single()
        assertEquals(FocusSection.POSSIBLE, afterReading(row).section)
        assertEquals("2.5 秒超时", afterReading(row).title)
        assertEquals("要不要把 2.5 秒超时从单次重试扩展到整个请求？", afterReading(row).preview)
        assertEquals("创建临时工作区 (Branch)", afterReading(row).session.title)
        assertEquals("网络诊断", afterReading(row.copy(title = "网络诊断")).title)
        for (next in listOf(
            row.copy(progress = null),
            row.copy(progress = p.copy(possibleQuestion = false)),
            row.copy(progress = p.copy(completed = false)),
            row.copy(progress = p.copy(at = now - 86_400_001)),
            row.copy(progress = p.copy(text = "要不要我继续？")),
            row.copy(progress = p.copy(text = "不需要你决定。")),
        )) {
            assertEquals(FocusSection.OPEN, afterReading(next).section)
            assertEquals(row.title, afterReading(next).title)
        }
        for (next in listOf(row.copy(executing = true), row.copy(busy = true), row.copy(childActive = true))) {
            assertEquals(FocusSection.WORKING, afterReading(next).section)
        }
        val pending = projectOverview(listOf(dir("/one", row)), emptyList(), "",
            listOf(SessionAttention("a", "/one", false)), emptySet(), now) { true }.sessions.single()
        assertEquals(FocusSection.PENDING, pending.section)
        assertEquals(null, pending.decision)
    }

    @Test
    fun topicAndQuestionStayTogetherAndKeepTheNativeTitleSearchable() {
        val native = "打开浏览器配置工作区 (Branch)"
        val p = SessionProgress("需要你选方案：手势冲突、滑动卡顿。还没提交。", 1000, true, true)
        val first = ActiveSession("a-2345", native, progress = p)
        val second = ActiveSession("b-9876", native, progress = p.copy(text = "需要你选方案：启动闪屏。"))
        fun search(q: String) = projectOverview(listOf(dir("/one", first, second)), emptyList(), q,
            emptyList(), emptySet(), 1500) { false }
        assertEquals(2, search("浏览器").sessions.size)
        val row = search("冲突").sessions.single()
        assertEquals("手势冲突、滑动卡顿", row.title)
        assertEquals("需要你选方案", row.preview)
        assertEquals("2345", row.tag)
        assertEquals("启动闪屏", search("#9876").sessions.single().title)
        assertEquals(first, search("还没提交").sessions.single().session)
    }

    @Test
    fun allIdleConversationsRemainVisible() {
        fun idle(n: Int) = dir("/one", *(1..n).map { ActiveSession("idle-$it", "Title $it") }.toTypedArray())
        assertEquals(5, overview(idle(5)).sessions.size)
        assertEquals(6, overview(idle(6)).sessions.size)
        assertEquals(7, overview(idle(7), q = "title").sessions.size)
    }

    @Test
    fun retainUnitsAndNeverTurnAnOptionIntoAClaim() {
        val reply = "Please confirm whether to change retry delay from 1.5 s to 3 s. Tests passed."
        val decision = decisionExcerpt(reply)!!
        assertEquals("retry delay", decision.subject)
        assertEquals("Please confirm whether to change retry delay from 1.5 s to 3 s.", decision.question)
        assertEquals("请确认：2.5 秒合适。", decisionExcerpt("请确认：2.5 秒合适。后续再看。")?.question)
        val options = "需要你选方案：1. 增加重试。2. 保持原样。"
        assertEquals(null, decisionExcerpt(options)?.subject)
        assertEquals(options, decisionExcerpt(options)?.question)
        assertEquals(null, decisionExcerpt("如果需要你确认，我会再问。"))
    }

    @Test
    fun descriptionAndDecisionFromTheSameQueue() {
        fun scan(text: String) = projectOverview(listOf(dir("/one", ActiveSession("a", "旧任务 (Branch)",
            progress = SessionProgress(text, 100, true, true)))), emptyList(), "", emptyList(), emptySet(), 200) { true }.sessions.single()
        for (report in listOf(
            "新版会优先展示需要你决定的事项，自动提取任务主题，折叠其他空闲会话。",
            "说明里提到了「需要你确认」这个标记。", "如果需要你确认，我会再问。",
            "不需要你决定是否发布。", "请确认", "No need to confirm this again.",
        )) assertEquals(FocusSection.OPEN, scan(report).section, report)
        val change = scan("需要你决定的：1. 要不要把 3 s 超时从“只管 TCP”扩成“整个握手 5 s 内连不上就放弃”？")
        assertEquals(FocusSection.POSSIBLE, change.section)
        assertEquals("握手超时范围", change.title)
        assertTrue(change.preview!!.contains("整个握手 5 s"))
        assertEquals("单击闪 logo、阅读页单击变慢", scan("没改，需要你选方案：单击闪 logo、阅读页单击变慢。").title)
        assertEquals("转给 P0 会话", scan("我已经把你的消息转给 P0 会话。").title)
        assertEquals("同步延迟排查", scan("当前目标：同步延迟排查。进展顺利。").title)
        assertEquals("旧任务 (Branch)", scan("检查通过。").title)
    }

    @Test
    fun savedDecisionAndDismissalAreScopedToAgentAndReply() {
        val old = ActiveSession("s", "原题", progress = SessionProgress("请确认是否发布？", 10, true, true))
        val next = old.copy(progress = old.progress!!.copy(at = 30))
        val saved = SessionChoice(alias = "本机名", later = LaterBookmark("/one", old.agent, "s", "发布", 10))
        fun home(row: ActiveSession?, choice: SessionChoice, ask: Boolean = false, unseen: Boolean = false, now: Long = 50) =
            projectOverview(if (row == null) emptyList() else listOf(dir("/one", row)), emptyList(), "",
                if (ask) listOf(SessionAttention("s", "/one", false)) else emptyList(),
                if (unseen) setOf("s") else emptySet(), now, mapOf("s" to choice)) { false }.sessions.single()
        val closed = home(null, saved)
        assertTrue(closed.closed)
        assertEquals("本机名", closed.title)
        assertEquals("/one", closed.project.path)
        assertEquals(FocusSection.LATER, home(old, saved, now = 99_000_000).section)
        assertEquals(FocusSection.PENDING, home(old, saved, ask = true).section)
        assertEquals(FocusSection.WORKING, home(old.copy(executing = true), saved).section)
        assertEquals(FocusSection.POSSIBLE, home(next, saved).section)
        assertEquals(FocusSection.RESULT, home(next.copy(progress = SessionProgress("完成", 35, true)), saved, unseen = true).section)
        val stillSaved = home(next, saved.copy(dismissedAt = 30))
        assertEquals(FocusSection.LATER, stillSaved.section)
        assertEquals("是否发布？", stillSaved.preview)
        assertEquals(30L, stillSaved.displayTime)
        val dismissed = SessionChoice(dismissedAt = 10)
        assertEquals(FocusSection.OPEN, home(old, dismissed, unseen = true).section)
        assertEquals(FocusSection.PENDING, home(old, dismissed, ask = true).section)
        assertEquals(FocusSection.POSSIBLE, home(next, dismissed).section)
        assertEquals("原题", home(old.copy(agent = AgentKind.CODEX), dismissed.copy(alias = "别名")).title)
        assertTrue(projectOverview(emptyList(), emptyList(), "", emptyList(), emptySet(), 50,
            mapOf("s" to saved), setOf(AgentKind.CODEX)) { false }.sessions.isEmpty())
    }
}
