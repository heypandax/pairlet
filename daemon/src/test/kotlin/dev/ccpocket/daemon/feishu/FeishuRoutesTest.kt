package dev.ccpocket.daemon.feishu

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The built-in Feishu bridge's chat-side logic — routing, /commands, admin gating. Pure, no Feishu. */
class FeishuRoutesTest {
    private val tmp: File = Files.createTempDirectory("ccp-feishu").toFile()
    private val routesFile = File(tmp, "routes.json")
    private val workdirs = listOf("/p/alpha", "/p/Beta", "/p/gamma/")

    @AfterTest fun cleanup() { tmp.deleteRecursively() }

    // ── project name resolution (parity with the python adapter's resolve_project) ──

    @Test
    fun project_names_are_basenames_and_resolution_is_exact_then_unique_fold() {
        assertEquals("alpha", FeishuRoutes.projectName("/p/alpha"))
        assertEquals("gamma", FeishuRoutes.projectName("/p/gamma/"))
        assertEquals("/p/alpha", FeishuRoutes.resolveProject("alpha", workdirs))
        assertEquals("/p/Beta", FeishuRoutes.resolveProject("beta", workdirs))   // unique case-fold
        assertEquals("/p/alpha", FeishuRoutes.resolveProject("  alpha  ", workdirs))
        assertNull(FeishuRoutes.resolveProject("nope", workdirs))
        assertNull(FeishuRoutes.resolveProject("", workdirs))
        // ambiguous case-fold must FAIL, never pick for the user
        assertNull(FeishuRoutes.resolveProject("dup", listOf("/a/DUP", "/b/Dup")))
    }

    @Test
    fun exact_duplicate_project_basenames_fail_closed_instead_of_picking_by_list_order() {
        val duplicateFoos = listOf("/projects/one/foo", "/projects/two/foo")

        assertNull(FeishuRoutes.resolveProject("foo", duplicateFoos))
        assertNull(FeishuRoutes.resolveProject("  foo  ", duplicateFoos))
    }

    // ── the routes table ──

    @Test
    fun routes_persist_atomically_at_0600_and_survive_reload() {
        val r = FeishuRoutes(routesFile)
        r.bind("oc_1", "/p/alpha"); r.bind("oc_2", "/p/alpha"); r.bind("oc_3", "/p/Beta")
        assertEquals("/p/alpha", r.workdirFor("oc_1"))
        assertEquals(2, r.chatsFor("/p/alpha"))
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(routesFile.toPath())))

        val reloaded = FeishuRoutes(routesFile)
        assertEquals("/p/Beta", reloaded.workdirFor("oc_3"))
        assertTrue(reloaded.unbind("oc_3"))
        assertFalse(reloaded.unbind("oc_3"))
        assertNull(FeishuRoutes(routesFile).workdirFor("oc_3"))
    }

    @Test
    fun a_corrupt_routes_table_fails_engine_start_not_silently_empty() {
        routesFile.writeText("{ broken")
        val boom = runCatching { FeishuRoutes(routesFile) }
        assertTrue(boom.isFailure, "corrupt table must throw — an empty table would read as 'all chats unbound'")
    }

    // ── the command surface ──

    private fun commands(admin: String? = "ou_admin", r: FeishuRoutes = FeishuRoutes(routesFile)) =
        r to FeishuCommands(r, workdirs, admin)

    @Test
    fun agent_selection_is_durable_per_group_and_uses_binding_authority() {
        val routes = FeishuRoutes(routesFile)
        val cmd = FeishuCommands(routes, workdirs, null, chatOwnerOf = { "owner" })
        routes.bindAuto("group-a")
        fun reply(text: String, sender: String = "owner", direct: Boolean = false) =
            assertIs<ChatAction.Reply>(cmd.handle(text, "group-a", sender, isDirect = direct)).text

        assertTrue(reply("/agent").startsWith("本群使用 Claude Code"))
        assertTrue(reply("/codex", "member").contains("只有"))
        assertEquals(FeishuAgent.CLAUDE, routes.groupAgent("group-a"))
        assertTrue(reply("/codex").contains("已选用 Codex"))
        assertTrue(routes.isAuto("group-a"))
        assertEquals(FeishuAgent.CODEX, FeishuRoutes(routesFile).groupAgent("group-a"))
        assertEquals(FeishuAgent.CLAUDE, routes.groupAgent("group-b"))
        assertTrue(reply("/agent", "member").startsWith("本群使用 Codex"))
        assertIs<ChatAction.Reset>(cmd.handle("/new", "group-a", "owner"))
        assertTrue(reply("/agent invalid").contains("/codex"))
        assertEquals(FeishuAgent.CODEX, routes.groupAgent("group-a"))
        assertTrue(reply("/claude", direct = true).contains("单聊使用 Claude Code"))
        assertEquals(FeishuAgent.CODEX, routes.groupAgent("group-a"))
        val withAdmin = FeishuCommands(routes, workdirs, "admin", chatOwnerOf = { "owner" })
        assertTrue(assertIs<ChatAction.Reply>(withAdmin.handle("/claude", "group-a", "owner")).text.contains("只有"))
        withAdmin.handle("/agent claude", "group-a", "admin")
        assertEquals(FeishuAgent.CLAUDE, FeishuRoutes(routesFile).groupAgent("group-a"))
    }

    @Test
    fun a_plain_prompt_in_a_bound_chat_asks_and_in_an_unbound_chat_teaches() {
        val (r, c) = commands()
        // Multi-project: an unbound group gets a generic setup hint.
        assertIs<ChatAction.Reply>(c.handle("帮我看下 git status", "oc_x", "ou_someone")).let {
            assertTrue("还没有绑定项目" in it.text)
            assertEquals("本群还没有绑定项目，请联系负责人完成绑定。", it.text)
        }
        r.bind("oc_x", "/p/alpha")
        val ask = assertIs<ChatAction.Ask>(c.handle("帮我看下 git status", "oc_x", "ou_someone"))
        assertEquals("/p/alpha", ask.workdir)
        assertEquals("帮我看下 git status", ask.prompt)
        assertNull(ask.note, "an already-bound chat must not re-announce a bind")
    }

    @Test
    fun single_project_auto_binds_for_the_admin_and_only_the_admin() {
        val single = listOf("/p/alpha")
        // the admin's first message in an unbound chat: bind + proceed, with immediate feedback
        val r1 = FeishuRoutes(File(tmp, "r1.json"))
        val c1 = FeishuCommands(r1, single, "ou_admin")
        val ask = assertIs<ChatAction.Ask>(c1.handle("你好", "oc_1", "ou_admin"))
        assertEquals("/p/alpha", ask.workdir)
        assertEquals("本群已自动绑定项目。", ask.note)
        assertEquals("/p/alpha", r1.workdirFor("oc_1"), "the bind must persist")

        // Other senders get the same public hint, even when there is only one project.
        val r2 = FeishuRoutes(File(tmp, "r2.json"))
        val c2 = FeishuCommands(r2, single, "ou_admin")
        val teach = assertIs<ChatAction.Reply>(c2.handle("你好", "oc_2", "ou_stranger"))
        assertEquals("本群还没有绑定项目，请联系负责人完成绑定。", teach.text)
        assertNull(r2.workdirFor("oc_2"), "a stranger's message must not bind anything")

        // admin unset: inert too — nobody has proven ownership, auto-binding would hand it to whoever speaks first
        val r3 = FeishuRoutes(File(tmp, "r3.json"))
        val c3 = FeishuCommands(r3, single, null)
        assertIs<ChatAction.Reply>(c3.handle("你好", "oc_3", "ou_whoever"))
        assertNull(r3.workdirFor("oc_3"))
    }

    @Test
    fun binding_keeps_project_names_and_account_ids_out_of_group_replies() {
        // The user can retrieve their own ID in a direct chat.
        val (r0, c0) = commands(admin = null)
        val boot = assertIs<ChatAction.Reply>(c0.handle("/bind alpha", "oc_1", "ou_caller_9"))
        assertEquals("暂时无法确认绑定权限，请稍后重试。", boot.text)
        assertEquals("你的 open_id 是：ou_caller_9", assertIs<ChatAction.Reply>(
            c0.handle("/bind", "dm", "ou_caller_9", isDirect = true),
        ).text)
        assertNull(r0.workdirFor("dm"))
        assertNull(r0.workdirFor("oc_1"), "a refused bind must not persist")

        // admin set: others refused, admin binds; case-insensitive resolution; rebind switches
        val (r, c) = commands()
        assertTrue("只有管理员" in assertIs<ChatAction.Reply>(c.handle("/bind alpha", "oc_1", "ou_other")).text)
        assertEquals("本群已绑定项目，@我即可开始。", assertIs<ChatAction.Reply>(c.handle("/bind alpha", "oc_1", "ou_admin")).text)
        assertEquals("/p/alpha", r.workdirFor("oc_1"))
        c.handle("/bind BETA", "oc_1", "ou_admin")
        assertEquals("/p/Beta", r.workdirFor("oc_1"))
        // unknown project: helpful, not bound
        val miss = assertIs<ChatAction.Reply>(c.handle("/bind nope", "oc_2", "ou_admin"))
        assertEquals("未能绑定。请核对项目名后重试。", miss.text)
        assertNull(r.workdirFor("oc_2"))
        // unbind
        assertTrue("已解绑" in assertIs<ChatAction.Reply>(c.handle("/unbind", "oc_1", "ou_admin")).text)
        assertNull(r.workdirFor("oc_1"))
    }

    @Test
    fun bind_falls_back_to_the_group_owner_when_no_admin_is_set() {
        // no admin configured, but the Feishu group owner is known → the owner (and only the owner) can bind
        val r = FeishuRoutes(routesFile)
        val c = FeishuCommands(r, workdirs, adminOpenId = null, chatOwnerOf = { if (it == "oc_1") "ou_owner" else null })
        // a non-owner is refused, and nothing persists
        assertTrue("只有管理员或群主" in assertIs<ChatAction.Reply>(c.handle("/bind alpha", "oc_1", "ou_stranger")).text)
        assertNull(r.workdirFor("oc_1"))
        // the group owner binds
        assertTrue("已绑定" in assertIs<ChatAction.Reply>(c.handle("/bind alpha", "oc_1", "ou_owner")).text)
        assertEquals("/p/alpha", r.workdirFor("oc_1"))
        // owner not resolved yet (cache miss) → "confirming, retry"
        val pending = assertIs<ChatAction.Reply>(c.handle("/bind alpha", "oc_2", "ou_someone")).text
        assertEquals("暂时无法确认绑定权限，请稍后重试。", pending)
    }

    @Test
    fun an_explicit_admin_wins_over_the_group_owner() {
        // admin set AND a group owner known: the owner must NOT be able to bind — the designated admin wins
        val r = FeishuRoutes(routesFile)
        val c = FeishuCommands(r, workdirs, adminOpenId = "ou_admin", chatOwnerOf = { "ou_owner" })
        assertTrue("只有管理员或群主" in assertIs<ChatAction.Reply>(c.handle("/bind alpha", "oc_1", "ou_owner")).text)
        assertNull(r.workdirFor("oc_1"))
        assertEquals("本群已绑定项目，@我即可开始。", assertIs<ChatAction.Reply>(c.handle("/bind alpha", "oc_1", "ou_admin")).text)
    }

    @Test
    fun projects_lists_basenames_with_bind_counts_and_never_absolute_paths() {
        val (r, c) = commands()
        r.bind("oc_1", "/p/alpha")
        assertEquals("请私聊机器人发送 /projects 查看可绑定项目。",
            assertIs<ChatAction.Reply>(c.handle("/projects", "oc_9", "ou_x")).text)
        val out = assertIs<ChatAction.Reply>(c.handle("/projects", "dm", "ou_x", isDirect = true)).text
        assertTrue("alpha" in out && "Beta" in out && "gamma" in out, out)
        assertTrue("已绑 1 个群" in out, out)
        assertFalse("/p/alpha" in out, "chat-facing text must not leak machine paths: $out")
    }

    @Test
    fun help_answers_with_usage() {
        val (_, c) = commands()
        val out = assertIs<ChatAction.Reply>(c.handle("/help", "oc_1", "ou_x")).text
        assertTrue("用法" in out)
        assertTrue("/trust confirm" in out && "完全信任" in out && "full 权限" !in out, out)
        assertTrue("/full-auto confirm" in out && "旧命令迁移" in out, out)
        assertTrue("/untrust" in out, out)
    }

    @Test
    fun a_non_bridge_slash_passes_through_to_the_bound_session_verbatim() {
        // the walled-garden fix: /clear /compact /model /skill-name are NOT ours — they run in the bound
        // session exactly as the app sends them, instead of reporting "unknown command"
        val (r, c) = commands()
        r.bind("oc_1", "/p/alpha")
        for (cmd in listOf("/clear", "/compact", "/model opus", "/deep-research something")) {
            val a = assertIs<ChatAction.Ask>(c.handle(cmd, "oc_1", "ou_x"), "$cmd should pass through")
            assertEquals("/p/alpha", a.workdir)
            assertEquals(cmd, a.prompt, "the slash command reaches the session verbatim")
        }
        // ...but an unbound chat can't run one — it teaches instead
        assertIs<ChatAction.Reply>(c.handle("/clear", "oc_unbound", "ou_x"))
    }

    // ── TRUST MODES (issue #198 + reviewed trust): only the machine owner, only with the master switch on ──

    private fun trustCommands(
        admin: String? = "ou_admin",
        masterOn: Boolean = true,
        records: MutableMap<String, FeishuTrustRecord> = mutableMapOf(),
        r: FeishuRoutes = FeishuRoutes(routesFile),
    ) = Triple(
        r,
        FeishuCommands(
            r, workdirs, admin, noApprovalEnabled = masterOn,
            trustRecordOf = { records[it] },
        ),
        records,
    )

    private fun record(
        mode: FeishuTrustMode,
        workdir: String = "/p/alpha",
        purpose: String? = null,
        fullAuthorityConfirmed: Boolean = mode == FeishuTrustMode.TRUSTED,
    ) = FeishuTrustRecord(
        workdir = workdir,
        mode = mode,
        purpose = purpose,
        fullAuthorityConfirmed = fullAuthorityConfirmed,
        contractVersion = 1,
    )

    @Test
    fun trust_is_the_machine_owners_alone_never_the_group_owners() {
        val r = FeishuRoutes(routesFile)
        r.bind("oc_1", "/p/alpha")
        // a group owner may /bind, but waiving the machine owner's review is not theirs to grant — so the
        // chatOwnerOf fallback that /bind honors must NOT apply here
        val c = FeishuCommands(
            r, workdirs, adminOpenId = "ou_admin", chatOwnerOf = { "ou_groupowner" },
            noApprovalEnabled = true,
        )
        for (cmd in listOf("/trust", "/trust confirm", "/review", "/review 只做评审", "/full-auto", "/full-auto confirm")) {
            assertTrue("只有机主" in assertIs<ChatAction.Reply>(c.handle(cmd, "oc_1", "ou_groupowner")).text)
            assertTrue("只有机主" in assertIs<ChatAction.Reply>(c.handle(cmd, "oc_1", "ou_stranger")).text)
        }
        assertIs<ChatAction.Reply>(c.handle("/trust", "oc_1", "ou_admin"))
        assertIs<ChatAction.SetTrust>(c.handle("/trust confirm", "oc_1", "ou_admin"))
        assertIs<ChatAction.SetTrust>(c.handle("/review", "oc_1", "ou_admin"))
        assertIs<ChatAction.Reply>(c.handle("/full-auto confirm", "oc_1", "ou_admin"))
    }

    @Test
    fun trust_modes_refuse_until_the_owner_enabled_them_on_the_machine() {
        val (r, c, _) = trustCommands(masterOn = false)
        r.bind("oc_1", "/p/alpha")
        for (cmd in listOf("/trust confirm", "/review 只做评审")) {
            val out = assertIs<ChatAction.Reply>(c.handle(cmd, "oc_1", "ou_admin")).text
            assertTrue("桌面端" in out, out) // points at the master switch instead of silently doing nothing
        }
        assertTrue("旧命令已停用" in assertIs<ChatAction.Reply>(c.handle("/full-auto confirm", "oc_1", "ou_admin")).text)
    }

    @Test
    fun missing_admin_never_echoes_an_account_id_to_the_group() {
        val (r, c, _) = trustCommands(admin = null)
        r.bind("oc_1", "/p/alpha")
        for (cmd in listOf("/trust", "/trust confirm", "/review", "/full-auto", "/full-auto confirm")) {
            val out = assertIs<ChatAction.Reply>(c.handle(cmd, "oc_1", "ou_me")).text
            assertEquals("暂时无法调整信任模式，请联系桥接负责人。", out)
        }
    }

    @Test
    fun legacy_full_auto_without_exact_confirm_only_explains_migration_and_cannot_reach_persistence() {
        val (r, c, records) = trustCommands()
        r.bind("oc_1", "/p/alpha")
        for (cmd in listOf("/full-auto", "/full-auto confirmed", "/full-auto confirm-now")) {
            val out = assertIs<ChatAction.Reply>(c.handle(cmd, "oc_1", "ou_admin"), cmd).text
            assertEquals("旧命令已停用。请机主发送 /trust 查看当前设置方式。", out)
            assertTrue(records.isEmpty(), "an information-only command must not change any trust record")
        }
    }

    @Test
    fun legacy_full_auto_confirm_is_owner_only_and_read_only() {
        val (r, c, records) = trustCommands()
        r.bind("oc_1", "/p/alpha")

        assertTrue(
            "只有机主" in assertIs<ChatAction.Reply>(c.handle("/full-auto confirm 只跑测试", "oc_1", "ou_member")).text,
        )
        assertTrue(records.isEmpty(), "a non-owner refusal cannot mutate trust")

        assertTrue("旧命令已停用" in assertIs<ChatAction.Reply>(
            c.handle("/full-auto confirm 只跑测试", "oc_1", "ou_admin"),
        ).text)
        assertIs<ChatAction.Reply>(c.handle("/full-auto confirm", "oc_1", "ou_admin"))
        assertTrue(records.isEmpty())
    }

    @Test
    fun group_trust_setup_is_read_only_and_detailed_consent_is_private() {
        val (routes, c, records) = trustCommands()
        routes.bind("oc_1", "/p/alpha")
        fun reply(text: String, direct: Boolean = false) = assertIs<ChatAction.Reply>(
            c.handle(text, if (direct) "dm" else "oc_1", "ou_admin", isDirect = direct),
        ).text
        assertEquals("请机主在本群 @机器人 发送 /trust。详细权限说明可私聊机器人查看。",
            reply("我想把这个群作为 trust，配置命令忘了，怎么设置？"))
        assertIs<ChatAction.Ask>(c.handle("如何测试项目中的 trust 函数？", "oc_1", "ou_admin"))
        val prompt = reply("/trust")
        assertTrue("无需逐次批准" in prompt && "/trust confirm" in prompt && "私聊" in prompt)
        val details = reply("/trust", direct = true)
        for (term in listOf("Guardian", "MCP", ".git/hooks", ".envrc")) {
            assertFalse(term in prompt)
            assertFalse(term in FeishuCommands.TRUST_ENABLED)
            assertTrue(term in details)
        }
        assertEquals("本群已开启完全信任。机主可发送 /untrust 恢复逐次审批。", FeishuCommands.TRUST_ENABLED)
        assertTrue(records.isEmpty())
    }

    @Test
    fun trust_requires_a_bound_project_and_reports_a_no_op_instead_of_re_trusting() {
        val (r, c, records) = trustCommands()
        val hint = assertIs<ChatAction.Reply>(c.handle("/trust", "oc_1", "ou_admin")).text
        assertTrue("绑定" in hint && "/trust confirm" !in hint)
        assertTrue("绑定" in assertIs<ChatAction.Reply>(c.handle("/trust confirm", "oc_1", "ou_admin")).text)
        r.bind("oc_1", "/p/alpha")
        assertIs<ChatAction.SetTrust>(c.handle("/trust confirm", "oc_1", "ou_admin")).let {
            assertEquals(FeishuTrustMode.TRUSTED, it.mode)
        }
        records["oc_1"] = record(FeishuTrustMode.TRUSTED)
        assertTrue("已经是完全信任" in assertIs<ChatAction.Reply>(c.handle("/trust confirm", "oc_1", "ou_admin")).text)
        // …but a TRUSTED chat may still be MOVED to reviewed (and back) — a mode change is not a no-op
        assertIs<ChatAction.SetTrust>(c.handle("/review", "oc_1", "ou_admin")).let {
            assertEquals(FeishuTrustMode.REVIEWED, it.mode)
        }
    }

    @Test
    fun review_carries_the_owner_typed_purpose_and_null_means_default_contract() {
        val (r, c, records) = trustCommands()
        r.bind("oc_1", "/p/alpha")
        assertIs<ChatAction.SetTrust>(c.handle("/review", "oc_1", "ou_admin")).let {
            assertEquals(FeishuTrustMode.REVIEWED, it.mode)
            assertNull(it.purpose)
        }
        assertIs<ChatAction.SetTrust>(c.handle("/review 只用于代码评审和测试", "oc_1", "ou_admin")).let {
            assertEquals("只用于代码评审和测试", it.purpose)
        }
        // same purpose again is a no-op; a DIFFERENT purpose is a change
        records["oc_1"] = record(FeishuTrustMode.REVIEWED, purpose = "只用于代码评审和测试")
        assertTrue("已经是智能审核" in assertIs<ChatAction.Reply>(c.handle("/review 只用于代码评审和测试", "oc_1", "ou_admin")).text)
        assertIs<ChatAction.SetTrust>(c.handle("/review 换个用途", "oc_1", "ou_admin"))
    }

    @Test
    fun untrust_works_even_with_the_master_switch_off_or_after_a_rebind() {
        // turning trust DOWN must never depend on config state, or flipping the master switch back on would
        // resurrect an entry the owner meant to drop — and a record naming ANOTHER project is still revocable
        val (r, c, _) = trustCommands(
            masterOn = false,
            records = mutableMapOf("oc_1" to record(FeishuTrustMode.REVIEWED, workdir = "/p/gamma")),
        )
        r.bind("oc_1", "/p/alpha")
        assertIs<ChatAction.SetTrust>(c.handle("/untrust", "oc_1", "ou_admin")).let {
            assertEquals(FeishuTrustMode.UNTRUSTED, it.mode)
        }
        // ...and an untrusted chat says so rather than writing anything
        val (r2, c2, _) = trustCommands(masterOn = false)
        r2.bind("oc_1", "/p/alpha")
        assertTrue("逐请求审批" in assertIs<ChatAction.Reply>(c2.handle("/untrust", "oc_1", "ou_admin")).text)
    }

    @Test
    fun group_trust_status_shows_only_the_effective_mode() {
        val (r, c, records) = trustCommands()
        // unbound: says so
        assertTrue("还没有绑定项目" in assertIs<ChatAction.Reply>(c.handle("/trust-status", "oc_0", "ou_x")).text)
        r.bind("oc_1", "/p/alpha")
        // default (no record): per-request approval — readable by ANY member, it's their group's policy
        assertTrue("每次审批" in assertIs<ChatAction.Reply>(c.handle("/trust-status", "oc_1", "ou_stranger")).text)
        // A reviewed contract may contain private project details.
        records["oc_1"] = FeishuTrustRecord("/p/alpha", FeishuTrustMode.REVIEWED, "只做评审", contractVersion = 3)
        val out = assertIs<ChatAction.Reply>(c.handle("/trust-status", "oc_1", "ou_stranger")).text
        assertEquals("本群当前模式：智能审核。", out)
        assertFalse("/p/alpha" in out, "chat-facing text must not leak machine paths: $out")
        // trusted: status must make the broad authority and revocation visible
        records["oc_1"] = FeishuTrustRecord(
            "/p/alpha", FeishuTrustMode.TRUSTED, fullAuthorityConfirmed = true, contractVersion = 4,
        )
        val full = assertIs<ChatAction.Reply>(c.handle("/trust-status", "oc_1", "ou_stranger")).text
        assertEquals("本群当前模式：完全信任。", full)
        // a historical TRUSTED row has not consented to the new broad contract and remains fail-closed
        records["oc_1"] = record(FeishuTrustMode.TRUSTED, fullAuthorityConfirmed = false)
        val legacy = assertIs<ChatAction.Reply>(c.handle("/trust-status", "oc_1", "ou_stranger")).text
        assertTrue("每次审批" in legacy && "待机主重新确认" in legacy, legacy)
        // a stale record for another project reads as not in effect
        records["oc_1"] = record(FeishuTrustMode.TRUSTED, workdir = "/p/gamma")
        val stale = assertIs<ChatAction.Reply>(c.handle("/trust-status", "oc_1", "ou_stranger")).text
        assertEquals("本群当前模式：每次审批。", stale)
    }

    @Test
    fun the_trust_log_is_durable_and_rotates_instead_of_growing_without_bound() {
        // with no-approval on there is no PermissionAsk and therefore no push: this file is the whole trail,
        // so unlike the runner's 200-line in-memory ring it must survive a restart
        val f = File(tmp, "trust.log")
        val log = FeishuTrustLog(f)
        log.record("ran chat=oc_1 免审核执行")
        log.record("multi\nline collapses to one")
        val lines = f.readLines()
        assertEquals(2, lines.size)
        assertTrue("oc_1" in lines[0])
        assertFalse("\n" in lines[1])
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath())))
        // one generation is kept when it grows past the cap
        f.writeText("x".repeat((FeishuTrustLog.MAX_BYTES + 1).toInt()))
        log.record("after rotation")
        assertEquals("after rotation", f.readText().trim())
        assertTrue(File(tmp, "trust.log.1").exists())
    }

    // ── AUTO routing (/bind auto) + the direct-chat unified inbox ──

    @Test
    fun bind_auto_is_admin_only_persists_a_sentinel_and_survives_reload() {
        val (r, c) = commands()
        assertTrue("只有管理员" in assertIs<ChatAction.Reply>(c.handle("/bind auto", "oc_1", "ou_other")).text)
        assertFalse(r.isAuto("oc_1"))
        assertTrue("自动路由" in assertIs<ChatAction.Reply>(c.handle("/bind auto", "oc_1", "ou_admin")).text)
        assertTrue(r.isAuto("oc_1"))
        assertNull(r.workdirFor("oc_1"), "auto is not a concrete workdir — nothing may treat it as a path")
        assertTrue(r.isBound("oc_1"))
        // survives reload; /bind <project> and /unbind take it back over
        assertTrue(FeishuRoutes(routesFile).isAuto("oc_1"))
        c.handle("/bind alpha", "oc_1", "ou_admin")
        assertEquals("/p/alpha", r.workdirFor("oc_1"))
        assertFalse(r.isAuto("oc_1"))
        c.handle("/bind auto", "oc_1", "ou_admin")
        assertTrue(r.unbind("oc_1"))
        assertFalse(FeishuRoutes(routesFile).isAuto("oc_1"))
    }

    @Test
    fun a_real_project_named_auto_wins_over_auto_mode() {
        val r = FeishuRoutes(routesFile)
        val c = FeishuCommands(r, listOf("/p/auto", "/p/beta"), "ou_admin")
        assertTrue("已绑定" in assertIs<ChatAction.Reply>(c.handle("/bind auto", "oc_1", "ou_admin")).text)
        assertEquals("/p/auto", r.workdirFor("oc_1"))
        assertFalse(r.isAuto("oc_1"))
    }

    @Test
    fun an_auto_chat_asks_auto_for_prompts_and_slash_passthroughs_and_can_reset() {
        val (r, c) = commands()
        r.bindAuto("oc_1")
        assertEquals("帮我修个 bug", assertIs<ChatAction.AskAuto>(c.handle("帮我修个 bug", "oc_1", "ou_x")).prompt)
        assertEquals("/compact", assertIs<ChatAction.AskAuto>(c.handle("/compact", "oc_1", "ou_x")).prompt)
        assertTrue("重新选择项目" in assertIs<ChatAction.Reset>(c.handle("/new", "oc_1", "ou_x")).note)
        // binding survives the reset — /new clears context, not the auto mode
        assertTrue(r.isAuto("oc_1"))
    }

    @Test
    fun covers_workdir_is_exact_for_concrete_bindings_and_allowlist_wide_for_auto() {
        val r = FeishuRoutes(routesFile)
        r.bind("oc_1", "/p/alpha")
        assertTrue(r.coversWorkdir("oc_1", "/p/alpha", workdirs))
        assertFalse(r.coversWorkdir("oc_1", "/p/Beta", workdirs))
        r.bindAuto("oc_2")
        assertTrue(r.coversWorkdir("oc_2", "/p/alpha", workdirs))
        assertTrue(r.coversWorkdir("oc_2", "/p/Beta", workdirs))
        assertFalse(r.coversWorkdir("oc_2", "/p/other", workdirs), "auto still may not leave the allow-list")
        assertFalse(r.coversWorkdir("oc_unbound", "/p/alpha", workdirs))
    }

    @Test
    fun a_direct_chat_is_an_implicit_unified_inbox_and_its_user_may_bind() {
        val (r, c) = commands()
        // unbound direct chat: prompts and slash pass-throughs route automatically, /new resets
        assertIs<ChatAction.AskAuto>(c.handle("帮我查下 relay 的日志", "p2p_1", "ou_someone", isDirect = true))
        assertIs<ChatAction.AskAuto>(c.handle("/compact", "p2p_1", "ou_someone", isDirect = true))
        assertIs<ChatAction.Reset>(c.handle("/new", "p2p_1", "ou_someone", isDirect = true))
        // the DM user can pin their own chat (admin unset ⇒ the direct user is the bind authority)…
        val c2 = FeishuCommands(FeishuRoutes(File(tmp, "r-direct.json")).also { it.size() }, workdirs, null)
        assertTrue("已绑定" in assertIs<ChatAction.Reply>(c2.handle("/bind alpha", "p2p_2", "ou_someone", isDirect = true)).text)
        // …and an explicit admin still wins over the DM user
        val (r3, c3) = commands()
        assertTrue("只有管理员" in assertIs<ChatAction.Reply>(c3.handle("/bind alpha", "p2p_3", "ou_someone", isDirect = true)).text)
        assertNull(r3.workdirFor("p2p_3"))
        // a PINNED direct chat behaves like a bound chat again
        r.bind("p2p_1", "/p/alpha")
        assertEquals("/p/alpha", assertIs<ChatAction.Ask>(c.handle("继续", "p2p_1", "ou_someone", isDirect = true)).workdir)
    }

    @Test
    fun trust_in_an_auto_chat_keys_on_the_auto_sentinel_and_status_never_leaks_it() {
        val (r, c, records) = trustCommands()
        r.bindAuto("oc_1")
        // /trust confirm works without a concrete binding — the grant covers the routed allow-list
        assertIs<ChatAction.SetTrust>(c.handle("/trust confirm", "oc_1", "ou_admin")).let {
            assertEquals(FeishuTrustMode.TRUSTED, it.mode)
        }
        records["oc_1"] = record(FeishuTrustMode.TRUSTED, workdir = FeishuRoutes.AUTO)
        assertTrue("已经是完全信任" in assertIs<ChatAction.Reply>(c.handle("/trust confirm", "oc_1", "ou_admin")).text)
        val status = assertIs<ChatAction.Reply>(c.handle("/trust-status", "oc_1", "ou_stranger")).text
        assertTrue("完全信任" in status, status)
        assertEquals("本群当前模式：完全信任。", status)
        assertFalse("::auto" in status, "the sentinel must never be user-visible: $status")
        // a stale record for a CONCRETE project grants nothing in auto mode (and vice versa)
        records["oc_1"] = record(FeishuTrustMode.TRUSTED, workdir = "/p/alpha")
        val stale = assertIs<ChatAction.Reply>(c.handle("/trust-status", "oc_1", "ou_stranger")).text
        assertEquals("本群当前模式：每次审批。", stale)
    }

    @Test
    fun projects_and_help_teach_bind_auto() {
        val (_, c) = commands()
        assertTrue("/bind auto" in assertIs<ChatAction.Reply>(c.handle("/projects", "dm", "ou_x", isDirect = true)).text)
        assertTrue("/bind auto" in assertIs<ChatAction.Reply>(c.handle("/help", "oc_1", "ou_x")).text)
    }

    @Test
    fun new_resets_the_chat_conversation() {
        val (r, c) = commands()
        r.bind("oc_1", "/p/alpha")
        assertIs<ChatAction.Reset>(c.handle("/new", "oc_1", "ou_x"))
        assertIs<ChatAction.Reset>(c.handle("/reset", "oc_1", "ou_x"))
        // still bound after a reset — /new clears context, not the binding
        assertEquals("/p/alpha", r.workdirFor("oc_1"))
        // unbound chat: /new has nothing to reset
        assertIs<ChatAction.Reply>(c.handle("/new", "oc_unbound", "ou_x"))
    }
}
