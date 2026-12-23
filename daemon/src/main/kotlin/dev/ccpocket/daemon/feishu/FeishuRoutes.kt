package dev.ccpocket.daemon.feishu

import dev.ccpocket.protocol.AccessTier
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.OpenSession
import dev.ccpocket.protocol.PermissionMode
import dev.ccpocket.protocol.PocketJson
import kotlinx.serialization.encodeToString
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

internal enum class FeishuAgent(val label: String, private val kind: AgentKind) {
    CLAUDE("Claude Code", AgentKind.CLAUDE),
    CODEX("Codex", AgentKind.CODEX);

    fun openSession(workdir: String, resumeId: String?, tier: AccessTier) = OpenSession(
        workdir = workdir, resumeId = resumeId, agent = kind,
        // Codex's acceptEdits maps to approvalPolicy=never. Use its read-only sandbox and approval
        // channel so requests for writes and escalated commands can reach the bridge's turn grant.
        mode = if (this == CODEX) PermissionMode.PLAN else AccessTier.ceiling(tier),
    )
}

/**
 * chat → project routing for the built-in Feishu bridge — the Kotlin home of what
 * examples/feishu-bridge/routes.py does for the external adapter.
 *
 * The binding is established IN the chat with /bind, never configured ahead of time, because a chat_id
 * (oc_xxx) only exists inside event payloads — no operator can look one up. The table can only ever point
 * at a workdir the bridge's spec already allow-lists, and the daemon re-checks every session.open against
 * that same list (BridgeGuard.BAD_WORKDIR), so a bad row here is denied at open, not merely by good
 * behaviour. Projects are named by basename so nobody in a chat sees an absolute path.
 */
class FeishuRoutes(private val path: File) {
    private val map = LinkedHashMap<String, String>() // chat_id -> absolute workdir, or AUTO

    // A sidecar preserves the binding file format, including for a daemon downgrade.
    private val agentsPath = File(path.parentFile, "${path.nameWithoutExtension}-codex.json")
    private var codexGroups: Set<String> = if (agentsPath.exists()) PocketJson.decodeFromString(agentsPath.readText()) else emptySet()

    @Synchronized internal fun groupAgent(chatId: String) = if (chatId in codexGroups) FeishuAgent.CODEX else FeishuAgent.CLAUDE

    @Synchronized internal fun selectAgent(chatId: String, agent: FeishuAgent) {
        if (groupAgent(chatId) == agent) return
        val updated = if (agent == FeishuAgent.CODEX) codexGroups + chatId else codexGroups - chatId
        writeOwnerOnly(agentsPath, PocketJson.encodeToString(updated))
        codexGroups = updated
    }

    init {
        if (path.exists()) {
            // a corrupt table must FAIL the engine start, not silently become an empty one — that would
            // read as "all my chats got unbound" with no explanation
            val raw = PocketJson.decodeFromString<Map<String, String>>(path.readText())
            map.putAll(raw)
        }
    }

    /** The CONCRETE workdir this chat is bound to — null for an unbound chat AND for an auto-routing one
     *  (a caller that can handle auto checks [isAuto] explicitly; anything else must treat auto as "no
     *  single project", never as a path). */
    @Synchronized fun workdirFor(chatId: String): String? = map[chatId]?.takeIf { it != AUTO }
    /** Is this chat in auto-routing mode (/bind auto): each topic picks its own allow-listed project. */
    @Synchronized fun isAuto(chatId: String): Boolean = map[chatId] == AUTO
    /** Bound at all — to a concrete project or to auto? The "may this chat talk to us" gate. */
    @Synchronized fun isBound(chatId: String): Boolean = map.containsKey(chatId)
    @Synchronized fun bind(chatId: String, workdir: String) { map[chatId] = workdir; flush() }
    @Synchronized fun bindAuto(chatId: String) { map[chatId] = AUTO; flush() }
    @Synchronized fun unbind(chatId: String): Boolean = (map.remove(chatId) != null).also { if (it) flush() }
    @Synchronized fun chatsFor(workdir: String): Int = map.values.count { it == workdir }
    @Synchronized fun size(): Int = map.size

    /** Does this chat's CURRENT binding still cover running in [workdir]? A concrete binding covers exactly
     *  itself; auto covers any workdir still on the bridge's allow-list. The post-decision revalidation for
     *  auto-routed turns — the auto twin of `workdirFor(chatId) == workdir`. */
    @Synchronized fun coversWorkdir(chatId: String, workdir: String, workdirs: List<String>): Boolean =
        map[chatId] == workdir || (map[chatId] == AUTO && workdir in workdirs)

    private fun flush() = writeOwnerOnly(path, PocketJson.encodeToString(map.toMap()))

    companion object {
        /**
         * The routes-table (and trust-record) sentinel for "/bind auto": never a valid absolute path on any
         * OS, so it cannot collide with a real binding — and an OLDER daemon reading it treats it as a
         * workdir that BridgeGuard then denies (BAD_WORKDIR), which fails closed instead of misrouting.
         */
        const val AUTO = "::auto"

        /** The chat-facing display name for the auto binding — the sentinel itself must never be shown. */
        const val AUTO_DISPLAY = "自动路由（按消息内容选择项目）"

        /** The chat-facing name of a workdir: its basename. /bind uses this, never the full path. */
        fun projectName(workdir: String): String = workdir.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')

        /** Map a /bind argument back to an allow-listed workdir. Exact basename first, then a UNIQUE
         *  case-insensitive match — an ambiguous name must fail loudly rather than pick for the user. */
        fun resolveProject(name: String, workdirs: List<String>): String? {
            val n = name.trim()
            if (n.isEmpty()) return null
            val exact = workdirs.filter { projectName(it) == n }
            if (exact.isNotEmpty()) return exact.singleOrNull()
            val folded = workdirs.filter { projectName(it).equals(n, ignoreCase = true) }
            return folded.singleOrNull()
        }
    }
}

/** Write [text] to [path] atomically, owner-only where the filesystem supports it — the shape every
 *  engine-side state file in this package needs (a torn write reads as "all my chats got unbound", and the
 *  contents name the chats a machine answers to). Best-effort on the permission bit, like the credential
 *  stores: Windows ACLs inherit the profile dir instead. */
internal fun writeOwnerOnly(path: File, text: String) {
    path.parentFile?.mkdirs()
    val tmp = File(path.parentFile, ".${path.name}.tmp")
    tmp.writeText(text)
    runCatching { Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------")) }
    Files.move(tmp.toPath(), path.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/** What the engine should do with one inbound chat line. */
sealed interface ChatAction {
    /** Reply [text] to the message (a /command's answer, or a refusal). */
    data class Reply(val text: String) : ChatAction
    /** Reply an INTERACTIVE card ([json] is a Feishu message-card payload) — the `/menu` control panel.
     *  [fallbackText] is posted as plain text instead when the card can't be delivered, so the command
     *  still answers on a tenant that blocks interactive messages. Clicking a button posts the button's
     *  command back through [FeishuCommands.handle]; the card grants nothing by existing. */
    data class Card(val json: String, val fallbackText: String) : ChatAction
    /** Run [prompt] as a turn in [workdir] and reply with the final text. Non-null [note] is replied
     *  IMMEDIATELY, before the turn runs — feedback for a side effect (an auto-bind) that must not wait
     *  the minutes a turn can take. A NON-bridge slash command ("/clear", "/compact", "/skill-name") is
     *  carried here verbatim: the daemon's session intercepts the ones it owns and the CLI resolves the
     *  rest, exactly as the phone/desktop app does — the tool-level guard still gates any tool a skill runs. */
    data class Ask(val workdir: String, val prompt: String, val note: String? = null) : ChatAction
    /** Run [prompt] in an AUTO-routing chat: the engine resolves WHICH allow-listed project this topic
     *  belongs to (sticky per topic, else deterministic name match, else the router model, else ask the
     *  user to name one) and then proceeds exactly as [Ask] — same guard, same trust rules, same single
     *  owner approval. The command layer stays IO-free, so resolution lives in the engine. */
    data class AskAuto(val prompt: String) : ChatAction
    /** Drop this chat's conversation so the next message opens a FRESH session ("/new"). [note] confirms it. */
    data class Reset(val note: String) : ChatAction
    /** Move this chat to [mode] (`/trust confirm`, `/review [purpose]`, `/untrust`)
     *  — authority already verified (machine owner only). [purpose] is the owner-typed Trust Contract for
     *  REVIEWED (null = the default contract). The engine persists it and replies, since only it
     *  knows whether the state actually changed — and whether the write LANDED. */
    data class SetTrust(val mode: FeishuTrustMode, val purpose: String? = null) : ChatAction
    /** Not addressed to us / nothing to do. */
    data object Ignore : ChatAction
}

/**
 * The chat-side command surface (/projects /bind /unbind /help) + admin gating — pure logic, no IO, so it
 * is testable without Feishu. Group binding receipts are public. The caller can obtain their own
 * open_id for the desktop configuration with a bare /bind in a direct chat.
 */
class FeishuCommands(
    private val routes: FeishuRoutes,
    private val workdirs: List<String>,
    private val adminOpenId: String?,
    /** The Feishu GROUP OWNER's open_id for a chat (cached), or null if unknown — the FALLBACK /bind
     *  authority when [adminOpenId] is unset. Injected by the engine; the pure default keeps this class
     *  IO-free and unit-testable. An explicit admin always WINS; the owner only fills the no-admin gap. */
    private val chatOwnerOf: (chatId: String) -> String? = { null },
    /** MASTER enable for the per-chat trust modes (issue #198), read off the owner-only bridge spec. False
     *  (the default) makes /trust and /review refuse: the chat side can never turn the feature on itself. */
    private val noApprovalEnabled: Boolean = false,
    /** This chat's stored trust record, whatever project it names — injected so this class stays IO-free.
     *  A record naming a project OTHER than the current binding is not in effect, but must still be
     *  revocable by /untrust and visible to /trust-status. */
    private val trustRecordOf: (chatId: String) -> FeishuTrustRecord? = { null },
) {
    fun handle(text: String, chatId: String, senderOpenId: String, isDirect: Boolean = false): ChatAction {
        // In a DIRECT chat the sender is the chat: /bind authority falls back to them (an explicit admin
        // still wins), a binding only selects an allow-listed project, and every action still hits the
        // owner's approval — the exact trust argument that admits a group's OWN owner as bind authority.
        val bindAuthority = adminOpenId?.takeIf { it.isNotBlank() }
            ?: (if (isDirect) senderOpenId else chatOwnerOf(chatId))
        if (!text.startsWith("/")) {
            // A setup question is read-only. Answer it before project routing, using public copy
            // instead of asking the coding agent to inspect the bridge configuration.
            if (!isDirect && GROUP_TRUST_SUBJECT.containsMatchIn(text) && SETUP_QUESTION.containsMatchIn(text)) {
                return ChatAction.Reply("请机主在本群 @机器人 发送 /trust。详细权限说明可私聊机器人查看。")
            }
            routes.workdirFor(chatId)?.let { return ChatAction.Ask(it, text) }
            if (routes.isAuto(chatId)) return ChatAction.AskAuto(text)
            // a DIRECT chat that isn't pinned to a project IS the unified inbox: no /bind ceremony, the
            // engine routes each request to an allow-listed project (approvals unchanged — the owner's
            // card still gates every non-owner request)
            if (isDirect) return ChatAction.AskAuto(text)
            // Unbound chat. The bridge allows exactly one project AND the binding AUTHORITY is the one
            // talking → bind automatically and answer: for the by-far-common single-project setup, the
            // owner's first message just works, no ceremony. Authority = the designated admin, or (when no
            // admin is set) the Feishu group owner. A stranger's message in a random group stays inert, and
            // if neither is known yet it stays inert too (binding is privileged; nobody's proven ownership).
            val authority = bindAuthority
            val only = workdirs.singleOrNull()
            if (only != null && authority != null && senderOpenId == authority) {
                routes.bind(chatId, only)
                return ChatAction.Ask(
                    only, text,
                    note = "本群已自动绑定项目。",
                )
            }
            return ChatAction.Reply(UNBOUND_GROUP)
        }
        val parts = text.drop(1).split(Regex("\\s+"), limit = 2)
        val cmd = parts.getOrNull(0)?.lowercase().orEmpty()
        val arg = parts.getOrNull(1)?.trim().orEmpty()
        // BRIDGE-LOCAL commands (chat/session management) are handled here; everything else that starts
        // with "/" is NOT ours — "/clear", "/compact", "/model", "/skill-name" — and passes through to the
        // bound session verbatim. Intercepting all slashes was the walled garden that made every real
        // command and skill report "unknown command".
        return when (cmd) {
            "help", "?" -> ChatAction.Reply(HELP)
            // /menu (#247): the same three quick actions the hand-configured bottom menu offers
            // (docs/FEISHU-BOT-MENU.md), as a card that needs no developer-console setup. Deliberately NOT
            // gated on a binding and NOT special-cased per chat type — like /help it only shows buttons,
            // and each button's command faces exactly the checks it faces when typed.
            "menu" -> ChatAction.Card(FeishuCards.menuCard(), FeishuCards.MENU_FALLBACK)
            "projects" -> ChatAction.Reply(if (isDirect) projectsText() else "请私聊机器人发送 /projects 查看可绑定项目。")
            "agent", "codex", "claude" -> {
                val usage = "在群里 @机器人 /codex 切到 Codex，/claude 切回 Claude Code。"
                val choice = if (cmd == "agent") arg.lowercase() else cmd
                when {
                    isDirect -> ChatAction.Reply("单聊使用 Claude Code。$usage")
                    choice.isEmpty() -> ChatAction.Reply("本群使用 ${routes.groupAgent(chatId).label}。$usage")
                    choice !in setOf("codex", "claude") || (cmd != "agent" && arg.isNotEmpty()) -> ChatAction.Reply(usage)
                    bindAuthority == null -> ChatAction.Reply("正在确认本群群主，请稍后重试。")
                    bindAuthority != senderOpenId -> ChatAction.Reply("只有负责绑定本群项目的管理员或群主可以切换 Agent。")
                    else -> {
                        val agent = if (choice == "codex") FeishuAgent.CODEX else FeishuAgent.CLAUDE
                        try {
                            routes.selectAgent(chatId, agent)
                            ChatAction.Reply("本群已选用 ${agent.label}，各话题的后续请求都会使用它。")
                        } catch (_: java.io.IOException) {
                            ChatAction.Reply("群设置保存失败，本群仍使用 ${routes.groupAgent(chatId).label}。")
                        }
                    }
                }
            }
            "new", "reset" -> {
                if (!routes.isBound(chatId) && !isDirect) ChatAction.Reply(UNBOUND_GROUP)
                else if (routes.isAuto(chatId) || (isDirect && !routes.isBound(chatId)))
                    ChatAction.Reset("🆕 已开新会话，之前的上下文已清空；下一条消息会重新选择项目。")
                else ChatAction.Reset("🆕 已开新会话，之前的上下文已清空。")
            }
            "bind", "unbind" -> ChatAction.Reply(
                run {
                    // authority to bind = the designated admin if set, else the Feishu GROUP OWNER (looked up
                    // live, no env / no restart) — or the DIRECT chat's own user. Binding only points a chat
                    // at an ALREADY allow-listed workdir and every action still hits owner approval, so both
                    // are sound low-privilege authorities; an explicit admin still WINS when configured.
                    val authority = bindAuthority
                    when {
                        isDirect && cmd == "bind" && arg.isEmpty() ->
                            if (senderOpenId.isBlank()) "暂时无法读取你的账号标识，请稍后重试。"
                            else "你的 open_id 是：$senderOpenId"
                        authority == null -> "暂时无法确认绑定权限，请稍后重试。"
                        senderOpenId != authority -> "只有管理员或群主可以绑定 / 解绑本群。"
                        cmd == "unbind" ->
                            if (routes.unbind(chatId)) "已解绑，本群不再响应。" else "本群本来就没有绑定项目。"
                        arg.isEmpty() -> "用法：@机器人 /bind <项目名>"
                        // "/bind auto": route each topic by its content instead of pinning one project. A
                        // REAL project whose basename is literally "auto" wins the name — resolveProject
                        // first — so no existing binding silently changes meaning.
                        arg.equals("auto", ignoreCase = true) && FeishuRoutes.resolveProject(arg, workdirs) == null -> {
                            routes.bindAuto(chatId)
                            if (isDirect) "已开启自动路由。" else "本群已开启自动路由。"
                        }
                        else -> {
                            val wd = FeishuRoutes.resolveProject(arg, workdirs)
                            if (wd == null && isDirect) "找不到项目。\n\n${projectsText()}"
                            else if (wd == null) "未能绑定。请核对项目名后重试。"
                            else {
                                routes.bind(chatId, wd)
                                if (isDirect) "已绑定项目「${FeishuRoutes.projectName(wd)}」。"
                                else "本群已绑定项目，@我即可开始。"
                            }
                        }
                    }
                },
            )
            // TRUST MODES (issue #198 + reviewed trust). Authority is the MACHINE OWNER alone — deliberately
            // NOT the /bind authority: a Feishu group owner may point their chat at an allow-listed project,
            // but waiving or conditioning the machine owner's review of what runs on their machine is not
            // theirs to grant. So no group-owner fallback here; with no admin configured the answer is
            // "can't". The owner can retrieve their own open_id privately with /bind in a direct chat.
            "trust", "untrust", "review", "full-auto" -> {
                val admin = adminOpenId?.takeIf { it.isNotBlank() }
                val record = trustRecordOf(chatId)
                // the trust-record key this chat's binding maps to: the concrete workdir, or the AUTO
                // sentinel for an auto-routing chat (explicit /bind auto, or a direct chat's implicit
                // unified inbox) — where a grant covers every allow-listed project a topic can be routed
                // to (the engine still re-checks the allow-list per turn)
                val bound = routes.workdirFor(chatId)
                    ?: FeishuRoutes.AUTO.takeIf { routes.isAuto(chatId) || (isDirect && !routes.isBound(chatId)) }
                val trustConfirmed = cmd == "trust" && arg.equals("confirm", ignoreCase = true)
                when {
                    admin == null -> ChatAction.Reply("暂时无法调整信任模式，请联系桥接负责人。")
                    senderOpenId != admin -> ChatAction.Reply("只有机主可以调整本群的信任模式。")
                    // /untrust always works, even with the master switch off or the chat unbound: turning
                    // trust DOWN must never be blocked by config state, or a bridge whose master switch later
                    // flips back on would silently resurrect an entry the owner meant to drop. The record may
                    // name a project the chat has since been rebound away from — still revocable.
                    cmd == "untrust" ->
                        if (record != null) ChatAction.SetTrust(FeishuTrustMode.UNTRUSTED)
                        else ChatAction.Reply("本群本来就是逐请求审批。")
                    // The historical bare /trust promised a restricted ceiling. It is now read-only so an
                    // old habit or cached instruction cannot silently consent to broader Bash/MCP authority.
                    cmd == "trust" && !trustConfirmed -> ChatAction.Reply(when {
                        isDirect -> TRUST_WARNING
                        bound == null -> UNBOUND_GROUP
                        bound == FeishuRoutes.AUTO -> "授权范围包括本群自动路由的所有项目。" + GROUP_TRUST_PROMPT
                        else -> GROUP_TRUST_PROMPT
                    })
                    // FULL_AUTO is no longer a separate mode. Every old spelling is read-only: its old
                    // confirmation included a Guardian gate and cannot silently become unconditional full.
                    cmd == "full-auto" -> ChatAction.Reply(if (isDirect) FULL_AUTO_COMPAT else "旧命令已停用。请机主发送 /trust 查看当前设置方式。")
                    !noApprovalEnabled -> ChatAction.Reply("暂时无法开启，请机主到桌面端检查桥接设置。")
                    bound == null -> ChatAction.Reply("本群还没有绑定项目，先 /bind 再设置信任模式。")
                    cmd == "trust" -> // exact /trust confirm
                        if (
                            record?.workdir == bound && record.mode == FeishuTrustMode.TRUSTED &&
                            record.fullAuthorityConfirmed
                        ) {
                            ChatAction.Reply("本群已经是完全信任了。")
                        } else {
                            ChatAction.SetTrust(FeishuTrustMode.TRUSTED)
                        }
                    cmd == "review" -> { // /review [purpose]
                        val purpose = arg.takeIf { it.isNotBlank() }?.take(FeishuTrust.MAX_PURPOSE_CHARS)
                        if (record?.workdir == bound && record.mode == FeishuTrustMode.REVIEWED && record.purpose == purpose) {
                            ChatAction.Reply("本群已经是智能审核了。用 /trust-status 查看当前模式。")
                        } else {
                            ChatAction.SetTrust(FeishuTrustMode.REVIEWED, purpose)
                        }
                    }
                    else -> error("unreachable trust command: $cmd")
                }
            }
            // read-only status — open to any member on purpose: it shows nothing but the mode, the bound
            // project's display name and the owner's declared contract, all of which the group already lives
            "trust-status" -> ChatAction.Reply(trustStatusText(chatId, isDirect))
            // a non-bridge slash → run it in the bound session (or teach if this chat has none yet). In an
            // auto chat the engine runs it in the topic's/conversation's ALREADY-routed session — a bare
            // slash carries no content to route by, so a not-yet-routed one gets told to state the need first.
            else -> routes.workdirFor(chatId)?.let { ChatAction.Ask(it, text) }
                ?: if (routes.isAuto(chatId) || isDirect) ChatAction.AskAuto(text)
                else ChatAction.Reply(UNBOUND_GROUP)
        }
    }

    /** The /trust-status answer: mode + bound project + contract summary — never internal paths. */
    private fun trustStatusText(chatId: String, isDirect: Boolean = false): String {
        val bound = routes.workdirFor(chatId)
            ?: FeishuRoutes.AUTO.takeIf { routes.isAuto(chatId) || (isDirect && !routes.isBound(chatId)) }
        val record = trustRecordOf(chatId)
        if (bound == null) {
            return "本群还没有绑定项目，当前所有请求都不会执行。先 /bind 绑定项目。"
        }
        val effective = record?.takeIf { it.workdir == bound }
        val legacyNeedsConfirmation = effective != null &&
            effective.mode in setOf(FeishuTrustMode.TRUSTED, FeishuTrustMode.FULL_AUTO) &&
            !effective.fullAuthorityConfirmed
        if (!isDirect) {
            val mode = when {
                !noApprovalEnabled || effective == null -> "每次审批"
                legacyNeedsConfirmation -> "每次审批（旧信任待机主重新确认）"
                effective.mode == FeishuTrustMode.REVIEWED -> "智能审核"
                effective.fullAuthorityConfirmed && effective.mode in setOf(FeishuTrustMode.TRUSTED, FeishuTrustMode.FULL_AUTO) -> "完全信任"
                else -> "每次审批"
            }
            return "本群当前模式：$mode。"
        }
        return buildString {
            // never show the sentinel — the auto binding reads as its display name
            appendLine("绑定项目：${if (bound == FeishuRoutes.AUTO) FeishuRoutes.AUTO_DISPLAY else FeishuRoutes.projectName(bound)}")
            when {
                legacyNeedsConfirmation -> {
                    appendLine("模式：每次审批（旧信任待重新确认）—— 历史授权不会被静默扩大为 full 权限。")
                    appendLine("机主如接受新版权限，请先发送 /trust 查看说明，再发送 /trust confirm；在此之前每条请求仍先发到机主手机。")
                }
                effective?.mode == FeishuTrustMode.TRUSTED || effective?.mode == FeishuTrustMode.FULL_AUTO -> {
                    appendLine("模式：完全信任 —— 机主已授权本群在该项目中直接执行；每条请求获得整轮 full 权限，不经 Guardian，也不逐工具询问。")
                    appendLine("能力：可运行未被确定性规则拦截的 Bash、MCP、网络工具和子代理，可能访问项目外数据或向外发送数据。")
                    appendLine("授权覆盖到这一轮派出的后台子代理跑完、汇总回帖为止。仍会询问：需要人类作答或确认的交互工具。已开始的请求不会因 /untrust 被中途撤销。")
                    appendLine("机主可随时发 /untrust，撤销后从下一条请求生效。")
                }
                effective?.mode == FeishuTrustMode.REVIEWED -> {
                    appendLine("模式：智能审核 —— 每条请求先经 Guardian，明确低风险且符合群用途的才在项目内受限执行，其余转机主审批。")
                    appendLine("契约（版本 ${effective.contractVersion}）：${effective.purpose ?: FeishuTrust.DEFAULT_CONTRACT}")
                }
                else -> appendLine("模式：每次审批 —— 每条请求都先发到机主手机。")
            }
            if (record != null && effective == null) {
                append("（另有一条旧信任记录指向别的项目，已不生效；机主可 /untrust 清除。）")
            }
        }.trimEnd()
    }

    private fun projectsText(): String = buildString {
        appendLine("可绑定的项目：")
        for (w in workdirs) {
            val bound = routes.chatsFor(w)
            append("  • ").append(FeishuRoutes.projectName(w))
            if (bound > 0) append("（已绑 $bound 个群）")
            appendLine()
        }
        append("\n绑定：@机器人 /bind <项目名>")
        if (workdirs.size > 1) append("\n自动路由（按消息内容选项目）：@机器人 /bind auto")
    }

    companion object {
        private const val UNBOUND_GROUP = "本群还没有绑定项目，请联系负责人完成绑定。"

        private val GROUP_TRUST_SUBJECT = Regex("""(?:这个群|本群|该群|群聊)\s*(?:作为|设为|设成|设置为|开启|启用)?\s*(?:trust\b|(?:完全)?信任)|群信任模式""", RegexOption.IGNORE_CASE)
        private val SETUP_QUESTION = Regex("(?:怎么|如何)(?:设置|配置|开启|启用|打开)|命令是什么|配置命令忘了|用什么命令")
        private const val GROUP_TRUST_PROMPT =
            "开启后，本群成员的请求将以机主授权直接执行，无需逐次批准。详情请私聊机器人发送 /trust。确认开启请在本群发送 /trust confirm。"
        const val TRUST_ENABLED = "本群已开启完全信任。机主可发送 /untrust 恢复逐次审批。"

        val HELP = """
            用法：
              @机器人 <你的需求>      在本群绑定的项目下干活
              @机器人 /menu           快捷操作卡片（新会话 / 项目列表 / 状态）
              @机器人 /agent          查看本群使用的 Agent（默认 Claude Code）
              @机器人 /codex          使用 Codex，/claude 切回 Claude Code（分别保留上下文）
              @机器人 /projects       列出可绑定的项目
              @机器人 /bind <项目>    把本群绑到某个项目（仅管理员）
              @机器人 /bind auto      自动路由：按消息内容选择项目，话题内延续（仅管理员）
              @机器人 /unbind         解绑本群（仅管理员）
              @机器人 /trust          查看完全信任的权限说明（只读）
              @机器人 /trust confirm  确认开启本群完全信任（仅机主）
              @机器人 /review [用途]  开启本群智能审核（仅机主）
              @机器人 /full-auto confirm [用途]
                                      旧命令迁移提示（只读）
              @机器人 /untrust        恢复逐请求审批（仅机主）
              @机器人 /trust-status   查看当前信任模式
        """.trimIndent()

        val TRUST_WARNING = """
            ⚠️ 完全信任不是沙箱。此命令尚未开启任何状态。
            开启后，本群对当前项目的每条请求都不经 Guardian，并获得整轮 full 权限（含这一轮派出的后台子代理，直到它们跑完并汇总）：可运行未被确定性规则拦截的 Bash、MCP、网络工具和子代理，不再逐工具询问。
            Shell、MCP、网络工具和子代理可能访问项目外数据或向外发送数据；未来未识别工具及需要人类作答或确认的交互工具仍会询问。
            ⚠️ 授权范围不止于「这一轮」：受信请求可以写入 .git/hooks、.claude/、CLAUDE.md、.envrc 等位置，这些内容会在你之后的会话或终端里自动执行。它们一旦落盘就不随 /untrust 失效——撤销收回的是后续请求的权限，收不回已经写进项目里的东西。

            要授权某个群，请机主回到目标群，@机器人 发送 /trust confirm。
            开启后可随时发 /untrust 撤销，撤销从下一条请求生效。
        """.trimIndent()

        val FULL_AUTO_COMPAT = """
            ℹ️ full-auto 已合并到完全信任模式，不再单独经过 Guardian。
            请先发送 @机器人 /trust 查看新版 full 权限说明，再精确发送 @机器人 /trust confirm 完成授权。
            旧命令 @机器人 /full-auto confirm 原本包含 Guardian 条件，因此现在只显示本提示，不会静默扩大授权。
            可随时发 /untrust 撤销，撤销从下一条请求生效。
        """.trimIndent()
    }
}
