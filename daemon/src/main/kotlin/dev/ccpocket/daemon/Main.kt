package dev.ccpocket.daemon

import dev.ccpocket.protocol.RelayEndpoint
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import com.github.ajalt.clikt.parameters.options.versionOption
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.int
import dev.ccpocket.daemon.agent.AgentBackendFactory
import dev.ccpocket.daemon.claude.ClaudeBackend
import dev.ccpocket.daemon.claude.ClaudeLauncher
import dev.ccpocket.daemon.codex.CodexBackend
import dev.ccpocket.daemon.codex.CodexLauncher
import dev.ccpocket.daemon.LoopbackCli.withToken
import dev.ccpocket.daemon.identity.Identity
import dev.ccpocket.protocol.AccessTier
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.daemon.relay.LoopbackBridge
import dev.ccpocket.daemon.relay.LoopbackHeadlessCred
import dev.ccpocket.daemon.relay.LoopbackHeadlessReq
import dev.ccpocket.daemon.relay.LoopbackPair
import dev.ccpocket.daemon.relay.LoopbackStatus
import dev.ccpocket.daemon.relay.PairLoopback
import dev.ccpocket.daemon.relay.RelayClient
import dev.ccpocket.daemon.server.DaemonServer
import dev.ccpocket.daemon.server.LanE2E
import dev.ccpocket.daemon.service.ServiceInstaller
import dev.ccpocket.daemon.util.QrTerminal
import dev.ccpocket.protocol.PocketJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.net.Inet4Address
import java.net.NetworkInterface

/** Production relay; users connect here by default so `run`/`service-install` need no URL. */
const val DEFAULT_RELAY = RelayEndpoint.DEFAULT

/** Pick the most likely LAN IPv4 address: a physical, non-virtual site-local (RFC1918) address. */
fun lanIp(): String? {
    // Virtual / overlay / tunnel NICs look like ordinary interfaces to the JVM. On Linux/macOS the
    // hint is in the device name (zt*, utun*, docker0, veth*); on Windows the JVM hands out synthetic
    // names (eth7, net3) and the only hint is the friendly displayName — so we check both.
    val virtualHints = listOf("zt", "tun", "tap", "docker", "veth", "br-", "gif", "stf", "anpi",
        "awdl", "bridge", "llw", "utun", "vmnet", "vmware", "vbox", "virtualbox",
        "zerotier", "tailscale", "wireguard", "hyper-v", "loopback")
    fun looksVirtual(ni: NetworkInterface): Boolean {
        val name = ni.name.lowercase()
        val display = (ni.displayName ?: "").lowercase()
        return virtualHints.any { name.startsWith(it) || display.contains(it) }
    }
    return NetworkInterface.getNetworkInterfaces().asSequence()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual }
        .sortedBy { if (looksVirtual(it)) 1 else 0 } // de-prioritize overlay/tunnel NICs
        .flatMap { it.interfaceAddresses.asSequence() }
        .mapNotNull { it.address as? Inet4Address }
        .filter { it.isSiteLocalAddress } // RFC1918 only: 10/8, 172.16/12, 192.168/16
        .map { it.hostAddress }
        .firstOrNull()
}

/** The host's OS computer name, advertised in [dev.ccpocket.protocol.DaemonInfo] so a paired client can
 *  show it as the binding's default name (issue #62). COMPUTERNAME on Windows; the resolved local host
 *  name elsewhere; HOSTNAME as a last resort. The domain suffix (.local / FQDN) is stripped for a clean
 *  short name, and "localhost" is treated as no-name (fall through to the account-id fallback). */
fun daemonHostName(): String? {
    val raw = System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() }
        ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: System.getenv("HOSTNAME")?.takeIf { it.isNotBlank() }
    return raw?.substringBefore('.')?.takeIf { it.isNotBlank() && !it.equals("localhost", ignoreCase = true) }
}

/**
 * Startup gate for `run` (issue #130): each agent CLI is optional on its own — a codex-only machine must
 * boot with claude missing (and vice versa) — but with NEITHER resolvable the daemon has nothing to drive,
 * so refuse to start with an actionable message. Null = at least one agent found, start normally.
 */
internal fun missingAgentsMessage(claudeExe: java.nio.file.Path?, codexExe: java.nio.file.Path?, opencodeExe: java.nio.file.Path?, kimiExe: java.nio.file.Path? = null, zcodeExe: java.nio.file.Path? = null, dshExe: java.nio.file.Path? = null): String? =
    if (claudeExe == null && codexExe == null && opencodeExe == null && kimiExe == null && zcodeExe == null && dshExe == null) {
        "none of claude, codex, opencode, kimi, zcode, or dsh was found — install a supported agent CLI or ZCode, " +
            "or point the daemon at one with --claude-bin / --codex-bin / --opencode-bin / --kimi-bin / --zcode-bin / --dsh-bin."
    } else {
        null
    }

private class Root : CliktCommand(name = "pairlet") {
    // `--version` is where everyone reaches first when asked "which build are you on?" (issue #200);
    // `version` below answers the same question with the install layout and the upgrade command.
    init {
        versionOption(dev.ccpocket.daemon.update.UpdateState.current, names = setOf("--version", "-V"))
    }

    override fun run() {
        runCatching { CliAliases.ensureForManagedInstall() }.onFailure {
            // An optional CLI alias must never prevent the existing daemon from starting.
            System.err.println("pairlet alias: ${it.message}")
        }
    }
}

/**
 * `pairlet version` — what's running, how it was installed, and the one command that updates
 * it (issue #200). Deliberately offline and daemon-independent: `status` needs the loopback port (and
 * exits 1 when the daemon is down), `update` needs GitHub — but "which version am I on?" must answer
 * on a plane, with the service stopped. `--check` opts into the network round-trip.
 */
private class VersionCmd : CliktCommand(name = "version") {
    private val check by option("--check", help = "also ask GitHub whether a newer release exists").flag()

    override fun run() {
        val exe = dev.ccpocket.daemon.update.UpdateService.selfExe()
        val kind = dev.ccpocket.daemon.update.UpdateService.installKind(exe)
        echo("pairlet ${dev.ccpocket.daemon.update.UpdateState.current} (cc-pocket-daemon)")
        echo("  install:  ${installLabel(kind)}")
        exe?.let { echo("  path:     $it") }
        echo("  update:   ${dev.ccpocket.daemon.update.UpdateService.updateCommand(kind)}")
        if (!check) return
        val latest = dev.ccpocket.daemon.update.UpdateService.latestRelease()
        if (latest == null) {
            echo("  latest:   (could not reach GitHub releases — check network/proxy)")
            return
        }
        val current = dev.ccpocket.daemon.update.UpdateState.current
        echo(
            if (dev.ccpocket.daemon.update.UpdateService.isNewer(latest.version, current)) {
                "  latest:   ${latest.version} — update available"
            } else {
                "  latest:   ${latest.version} — up to date"
            },
        )
    }
}

private fun installLabel(kind: dev.ccpocket.daemon.update.UpdateService.InstallKind): String = when (kind) {
    dev.ccpocket.daemon.update.UpdateService.InstallKind.MANAGED -> "cc-pocket installer (self-update enabled)"
    dev.ccpocket.daemon.update.UpdateService.InstallKind.HOMEBREW -> "Homebrew cask"
    dev.ccpocket.daemon.update.UpdateService.InstallKind.SCOOP -> "Scoop"
    dev.ccpocket.daemon.update.UpdateService.InstallKind.UNKNOWN -> "unrecognized (dev build or manual copy)"
}

/** [exit] ends the process when another daemon already runs — injectable only so a test can watch a
 *  rejected second start without losing its JVM (see SecondInstanceNoSideEffectsTest). */
internal class RunCmd(
    private val exit: (Int) -> Nothing = { kotlin.system.exitProcess(it) },
) : CliktCommand(name = "run") {
    private val port by option().int().default(8765)
    private val claudeBin by option("--claude-bin", help = "claude executable (default: auto-detect the installed Claude Code)")
    private val codexBin by option("--codex-bin", help = "codex executable (default: auto-detect the installed Codex CLI)")
    private val opencodeBin by option("--opencode-bin", help = "opencode executable (default: auto-detect the installed OpenCode)")
    private val kimiBin by option("--kimi-bin", help = "kimi executable (default: auto-detect the installed Kimi Code CLI)")
    private val zcodeBin by option("--zcode-bin", help = "zcode executable (default: auto-detect the official ZCode app/CLI)")
    private val dshBin by option("--dsh-bin", help = "dsh executable (default: auto-detect the installed DeepSeek Harness)")
    private val relay by option("--relay", help = "relay wss base").default(DEFAULT_RELAY)
    // Removed options, kept hidden so an old command line gets an explanation instead of clikt's
    // "no such option": --local (the unencrypted LAN server) refuses to start; --host only ever applied
    // to it, so a launch script still carrying it just gets a warning.
    private val removedLocal by option("--local", hidden = true).flag()
    private val removedHost by option("--host", hidden = true)
    // No clikt default on purpose: null = "not given", so the persisted `config --direct-connect` applies;
    // any value typed here (even 127.0.0.1) overrides it. See DirectConnect.resolveBind.
    private val directBindFlag by option(
        "--direct-bind",
        help = "relay mode: also listen for E2E direct connections on this interface (paired devices skip the relay). " +
            "Default: the `pairlet config --direct-connect` setting (local = 127.0.0.1, same-machine apps only). " +
            "Pass 0.0.0.0 to open it to your LAN (still Noise-gated), or 'none' to disable; overrides the setting",
    )
    private val pairPort by option("--pair-port", help = "loopback port for the `pair` command").int().default(8799)
    private val takeover by option("--takeover", help = "if another cc-pocket daemon is already running, stop it and run this one instead (default: exit and leave it running)").flag()
    private val autoUpdate by option(
        "--auto-update",
        help = "force automatic daemon updates on — already the default for installer-managed macOS/Linux " +
            "installs (Homebrew/Scoop/dev builds and Windows always just get a notification). " +
            "Opt out with `pairlet config --auto-update off`",
    ).flag()

    override fun run() {
        // Before the single-instance check, so a refused `--local` never probes or takes over a running daemon.
        if (removedLocal) throw com.github.ajalt.clikt.core.CliktError(
            "`run --local` (unencrypted LAN mode) has been removed: it had no pairing, no authentication and no encryption.\n" +
                "Use `pairlet run` (relay mode) and pair with `pairlet pair`. Paired devices on the same network still connect " +
                "directly, end-to-end encrypted — open that to your LAN with `pairlet config --direct-connect lan` " +
                "(or `--direct-bind 0.0.0.0` on the command line) and restart the daemon.",
        )
        if (removedHost != null) {
            echo("note: --host only applied to the removed --local mode and is ignored; use --direct-bind for the E2E direct listener", err = true)
        }
        // A daemon is a singleton (owns the pair port + one relay identity). If another instance is
        // already up — the cask's KeepAlive LaunchAgent, or a stray dev run — exit cleanly (or --takeover
        // to replace it) BEFORE doing anything else (audit H1). Everything below touches state the running
        // daemon owns: it empties the voice-memo scratch, fires due schedules (whose agents a refused
        // instance would orphan), dials peer inboxes, writes identity/claude-home, binds the direct port.
        // A refused start must leave no trace — launchd replays it every ThrottleInterval.
        val tookOver = SingleInstance.ensureSolo(pairPort, takeover, exit) { echo(it) }
        // Loaded before the agent probes because they already need it: `config --dsh-bin` is the pinned
        // path a service-managed daemon carries across restarts (issue #365), so it has to be in hand
        // before the first resolveExecutable call, not after.
        val prefs = DaemonPrefs.load()
        // Flag beats pref beats the env/PATH search — the same precedence every other --*-bin follows,
        // with the persisted pin slotted in just under the explicit command line.
        val dshBinEffective = dshBin ?: prefs.dshBin
        dev.ccpocket.daemon.diagnostics.DaemonDiagnostics.start(dev.ccpocket.daemon.update.UpdateState.current)
        // Both agent CLIs are optional individually (issue #130): probe each for the banner, but resolve
        // lazily per session so a missing one never blocks startup — codex-only machines used to crash-loop
        // under launchd because claude was a hard dependency. An open on a missing backend fails with a
        // clear PocketError instead. Only BOTH missing refuses to start (nothing this daemon could drive).
        val exe = runCatching { ClaudeLauncher.resolveExecutable(claudeBin) }.getOrNull()
        val codexExe = runCatching { CodexLauncher.resolveExecutable(codexBin) }.getOrNull()
        val opencodeExe = runCatching { dev.ccpocket.daemon.opencode.OpenCodeLauncher.resolveExecutable(opencodeBin) }.getOrNull()
        val kimiExe = runCatching { dev.ccpocket.daemon.kimi.KimiLauncher.resolveExecutable(kimiBin) }.getOrNull()
        val zcodeExe = runCatching { dev.ccpocket.daemon.zcode.ZCodeLauncher.resolveExecutable(zcodeBin) }.getOrNull()
        val dshExe = runCatching { dev.ccpocket.daemon.dsh.DshLauncher.resolveExecutable(dshBinEffective) }.getOrNull()
        missingAgentsMessage(exe, codexExe, opencodeExe, kimiExe, zcodeExe, dshExe)?.let { throw com.github.ajalt.clikt.core.CliktError(it) }
        // credential isolation (issue #69, opt-in via `config --isolated-claude-auth on` or the env
        // toggle): the daemon's claude gets its own CLAUDE_CONFIG_DIR — its OAuth token refreshes can't
        // log out a terminal claude sharing the machine. History/settings stay shared (symlinks).
        val wantIsolation = prefs.isolatedClaudeAuth || System.getenv("CC_POCKET_ISOLATED_CLAUDE_AUTH") == "1"
        val claudeHome = if (wantIsolation) dev.ccpocket.daemon.claude.ClaudeHome.prepare() else null
        if (wantIsolation && claudeHome == null) {
            echo("⚠ claude credential isolation requested but claude-home setup failed — running WITHOUT isolation (see daemon log)")
        }
        // API presets (issue #113): ONE store shared by the service (CRUD/activate over the wire) and
        // every claude backend (per-launch env injection) — two instances would let them diverge
        val presetStore = dev.ccpocket.daemon.presets.PresetStore.load()
        // Codex model catalog: ONE instance for the router (FetchModels) and every Codex backend, so a session
        // normalises its effort/tier against the catalog confirmed for its own workdir — a per-backend instance
        // would never see a confirmed read and would either strip settings on stale data or know nothing.
        val codexModels = dev.ccpocket.daemon.codex.CodexModelService(codexBin = codexBin)
        val core = DaemonCore(
            mapOf(
                AgentKind.CLAUDE to AgentBackendFactory { ClaudeBackend(claudeBin, claudeHome, presetStore::activeEnv) }, // resolves the binary lazily on first launch
                AgentKind.CODEX to AgentBackendFactory { CodexBackend(codexBin, codexModels) }, // resolves the binary lazily on first launch
                AgentKind.OPENCODE to AgentBackendFactory { dev.ccpocket.daemon.opencode.OpenCodeBackend(opencodeBin) }, // resolves the binary lazily on first launch
                AgentKind.KIMI to AgentBackendFactory { dev.ccpocket.daemon.kimi.KimiBackend(kimiBin) }, // resolves the binary lazily on first launch
                AgentKind.ZCODE to AgentBackendFactory { dev.ccpocket.daemon.zcode.ZCodeBackend(zcodeBin) },
                AgentKind.ANTIGRAVITY to AgentBackendFactory { dev.ccpocket.daemon.antigravity.AntigravityBackend() },
                AgentKind.DSH to AgentBackendFactory { dev.ccpocket.daemon.dsh.DshBackend(dshBinEffective) }, // resolves the binary lazily on first launch
            ),
            prefs = prefs,
            claudeConfigDir = claudeHome,
            claudeBin = claudeBin,
            codexBin = codexBin, // #348: the allowance reader must resolve the same codex the backend does
            codexModels = codexModels,
            voiceMemoWorkRoot = dev.ccpocket.daemon.memo.MemoWorkDir.defaultRoot(),
            presetStore = presetStore,
            openCodeModels = dev.ccpocket.daemon.opencode.OpenCodeModelService(opencodeBin),
            kimiModels = dev.ccpocket.daemon.kimi.KimiModelService(kimiBin),
            zcodeModels = dev.ccpocket.daemon.zcode.ZCodeModelService(),
            dshModels = dev.ccpocket.daemon.dsh.DshModelService(dshBinEffective),
        )
        if (claudeHome != null) {
            echo("claude credential isolation: ON — daemon login store: $claudeHome")
            echo("(the daemon signs in separately: if sessions report auth errors, sign in from the app's Settings → Account)")
        }
        val identity = Identity.loadOrCreate()
        // Where the direct listener binds: `--direct-bind` if given, else `config --direct-connect`
        // (local / lan / off), else 127.0.0.1. Read once here — a changed setting needs a restart.
        val direct = DirectConnect.resolveBind(directBindFlag, prefs.directConnect)
        val directBind = direct.bind
        // What DaemonInfo advertises after each handshake: where paired devices can reach us without
        // the relay. Bind-specific IP → advertise it; 0.0.0.0 → advertise the current LAN IP (recomputed
        // per handshake, so a DHCP move heals itself); none/no usable interface → null (devices clear
        // any stored address and stay on the relay).
        val directUrl: () -> String? = { DirectConnect.advertisedUrl(directBind, port, ::lanIp) }
        var directListening = false // set once the bind below succeeds; reported by `pairlet status`
        // the OS computer name — advertised in DaemonInfo so a paired client shows "Pandas-MacBook-Pro"
        // as the default binding name instead of a truncated account-id hash (issue #62). A provider
        // like [directUrl], resolved lazily at the first handshake: getLocalHost() can stall seconds
        // behind fake-IP/TUN DNS setups, which must not delay startup. A user-set nickname still wins
        // client-side.
        val hostNameLazy = lazy { daemonHostName() }
        val hostName: () -> String? = { hostNameLazy.value }
        // third-party gateway detection (issue #139): advertised in DaemonInfo per handshake so the
        // client's model picker surfaces gateway model presets first. Re-evaluated each time (cheap
        // file/env reads) — an activated preset shows up on the device's next connect.
        val gatewayUrl: () -> String? = {
            runCatching {
                dev.ccpocket.daemon.claude.GatewayDetector.resolve(
                    presetBaseUrl = presetStore.activeEnv()?.get(dev.ccpocket.protocol.PresetEnv.BASE_URL),
                    userConfigDir = claudeHome,
                )
            }.getOrNull()
        }
        // Retired 2026-10: the review peer links' key material goes (RetiredPeerLinks); the collaborator
        // credentials are cleared by the credential registry the relay client builds next (BridgeRegistry).
        RetiredPeerLinks.clear(Identity.defaultPath().parentFile)
        val relayClient = RelayClient(relay, identity, core, lanUrl = directUrl, hostname = hostName, gatewayBaseUrl = gatewayUrl)
        echo("Pairlet daemon — claude=${exe ?: "(not found)"} — codex=${codexExe ?: "(not found)"} — opencode=${opencodeExe ?: "(not found)"} — zcode=${zcodeExe ?: "(not found)"} — relay=$relay")
        echo("account id: ${identity.accountId}")
        echo("(run `pairlet pair` in another terminal to add a phone)")
        // E2E-gated direct listener beside the relay: paired devices on this machine/LAN connect
        // straight to us (no proxy/relay leg — the fix for flaky-uplink send/receive). It REQUIRES the
        // Noise handshake, so a wide bind stays safe. A bind failure (port taken) degrades to relay-only
        // instead of killing the daemon.
        if (directBind != DirectConnect.NONE) {
            val gate = LanE2E(
                identity, directUrl, hostName, gatewayUrl,
                firstContactPending = relayClient::deviceFirstContactPending,
                restrictedCredential = relayClient::deviceIsRestrictedCredential, // #367
            )
            // after --takeover the old daemon frees its ports from parallel shutdown hooks, so the
            // direct port can lag the pair port the check waited on: retry briefly instead of
            // settling for relay-only for this instance's whole life
            val bindDirect = { DaemonServer(core, directBind, port, gate).start() }
            runCatching { if (tookOver) SingleInstance.retryBind(bind = bindDirect) else bindDirect() }
                .onSuccess {
                    directListening = true
                    echo("direct listener on ws://$directBind:$port/v1/ws (E2E, paired devices only)")
                }
                .onFailure {
                    dev.ccpocket.observability.Diagnostics.report(dev.ccpocket.observability.ErrorPath.STARTUP,
                        dev.ccpocket.observability.Stage.CONNECT, dev.ccpocket.observability.ErrorCode.UNAVAILABLE, it,
                        dev.ccpocket.observability.SafeMetrics(resultQuality = dev.ccpocket.observability.ResultQuality.FALLBACK))
                    echo("direct listener failed to bind $directBind:$port (${it.message}) — relay only") }
        }
        // Windows: if we're not yet registered as a logon background service, self-install so closing this
        // window no longer takes the daemon offline (issue #16). No-op on macOS/Linux and when already set up.
        ServiceInstaller.selfInstallIfMissingWindows(
            ProcessHandle.current().info().command().orElse(""),
            buildList {
                add("run"); add("--relay"); add(relay)
                claudeBin?.let { add("--claude-bin"); add(it) }
                codexBin?.let { add("--codex-bin"); add(it) }
                zcodeBin?.let { add("--zcode-bin"); add(it) }
            },
        )?.let { echo(it) }
        // the single-instance check ran first thing in run(); claim the pair port it probed
        PairLoopback(relayClient, relay, identity.e2ePubB64, pairPort, core, directStatus = {
            dev.ccpocket.daemon.relay.LoopbackDirect(
                mode = DirectConnect.modeOf(directBind), bind = directBind, port = port,
                listening = directListening, url = directUrl(), fromFlag = direct.fromFlag,
            )
        }).start()
        // daily new-version check: log + one phone push per version, and — for installer-managed
        // installs — a hot-swap to the new version. On by default (issue #244); --auto-update / the
        // env toggle / `config --auto-update off` override, see UpdateChecker.resolveAutoApply.
        val auto = dev.ccpocket.daemon.update.UpdateChecker.resolveAutoApply(
            flag = autoUpdate,
            env = System.getenv("CC_POCKET_AUTO_UPDATE"),
            pref = prefs.autoUpdate,
        )
        dev.ccpocket.daemon.update.UpdateChecker.start(relayClient, auto) {
            runBlocking { core.hasActiveWork() }
        }
        Runtime.getRuntime().addShutdownHook(Thread { runBlocking { core.shutdown() } })
        runBlocking { relayClient.run() }
    }
}

private class TestClientCmd : CliktCommand(name = "test-client") {
    private val relay by option("--relay", help = "relay ws base, e.g. ws://host:9000").required()
    private val daemonPub by option("--daemon-pub", help = "daemon E2E public key from `pair`").required()
    private val ticket by option("--ticket", help = "pairing ticket from `pair`").required()

    override fun run() {
        TestClient.relay(relay, daemonPub, ticket).run()
    }
}

/** The per-OS way to (re)start the background daemon — shown whenever the loopback port is unreachable. */
private fun daemonStartHint(): String {
    val os = System.getProperty("os.name").lowercase()
    return when {
        os.contains("win") -> "start it:  schtasks /Run /TN ${ServiceInstaller.WINDOWS_TASK}    (or run it by hand: pairlet run)"
        os.contains("mac") -> "start it:  launchctl kickstart -k gui/$(id -u)/dev.ccpocket.daemon    (or run it by hand: pairlet run)"
        else -> "start it:  systemctl --user start cc-pocket-daemon    (or run it by hand: pairlet run)"
    }
}

internal class PairCmd : CliktCommand(name = "pair") {
    private val pairPort by option("--pair-port", help = "loopback port of the running daemon").int().default(8799)

    // ---- headless bridge issuance (issue #91) ----
    private val headless by option("--headless", help = "mint a RESTRICTED bridge credential for an external automation (IM bot, webhook) instead of a phone pairing QR").flag()
    private val name by option("--name", help = "headless only: a unique name for this bridge, e.g. feishu-bot — shown as \"via <name>\" in the app")
    private val workdir by option("--workdir", help = "headless only (repeatable, required): absolute directory the bridge may open sessions under").multiple()
    private val maxSessions by option("--max-sessions", help = "headless only: concurrent live sessions cap (default ${dev.ccpocket.daemon.bridge.BridgeSpec.DEFAULT_MAX_SESSIONS}, max 8)").int()
    private val opensPerMin by option("--open-per-min", help = "headless only: session.open rate cap (default ${dev.ccpocket.daemon.bridge.BridgeSpec.DEFAULT_OPENS_PER_MIN}/min)").int()
    private val promptsPerMin by option("--prompt-per-min", help = "headless only: prompt rate cap (default ${dev.ccpocket.daemon.bridge.BridgeSpec.DEFAULT_PROMPTS_PER_MIN}/min)").int()
    private val out by option("--out", help = "headless only: write the credential JSON to this file (0600) instead of printing it — the ticket is short-lived, so hand the path straight to the adapter")
    private val tier by option(
        "--tier",
        help = "headless only: what this bridge may do WITHOUT asking you. review (default) = every dangerous action prompts your phone; collaborate/autonomous = file edits apply silently, shell still prompts. Never reaches bypassPermissions.",
    ).choice("review", "collaborate", "autonomous").default("review")

    override fun run() = runBlocking {
        val client = HttpClient(CIO)
        try {
            // pairing security phase 0: every loopback route needs the local control token (see LoopbackCli)
            val token = LoopbackCli.token()
            if (headless) {
                if (token == null) { echo("✗ ${LoopbackCli.missingTokenMessage()}"); return@runBlocking }
                pairHeadless(client, token)
                return@runBlocking
            }
            if (token == null) fail(LoopbackCli.missingTokenMessage())
            // The daemon's relay link may legitimately be mid-reconnect (backoff reaches 30s) while the mint
            // window is only 10s — a one-shot pair failed spuriously on a HEALTHY daemon. Ride it out: retry
            // until the link comes back or the window closes, and only then diagnose.
            val deadline = System.currentTimeMillis() + PAIR_RETRY_WINDOW_MS
            var lastBody = ""
            var waiting = false
            while (true) {
                val reply = runCatching {
                    LoopbackCli.reply(client.post("http://127.0.0.1:$pairPort/pair") { withToken(token) })
                }.getOrElse { fail("no daemon on 127.0.0.1:$pairPort — ${daemonStartHint()}") }
                LoopbackCli.refusal(reply)?.let { fail(it) }
                val body = reply.body
                val info = runCatching { PocketJson.decodeFromString<LoopbackPair>(body) }.getOrNull()
                if (info != null) {
                    echo("")
                    echo("  Open Pairlet on your phone and scan this — or type the code (valid ${info.ttlSec}s):")
                    echo("")
                    echo(QrTerminal.render("ccpocket://pair?code=${info.code}"))
                    echo("        code:  ${info.code.chunked(3).joinToString(" ")}")
                    echo("")
                    awaitPairing(info)
                    return@runBlocking
                }
                lastBody = body
                if (System.currentTimeMillis() > deadline) break
                if (!waiting) {
                    waiting = true
                    echo("daemon is up but its relay link is down — waiting for it to reconnect (up to ${PAIR_RETRY_WINDOW_MS / 1000}s)…")
                }
                kotlinx.coroutines.delay(3_000)
            }
            echo("✗ pairing failed — the daemon can't reach the relay ($lastBody)")
            echo("  likely: no internet, or a proxy/firewall blocking $DEFAULT_RELAY, or the relay is down.")
            echo("  inspect: pairlet status")
            throw com.github.ajalt.clikt.core.ProgramResult(1)
        } finally {
            client.close()
        }
    }

    /**
     * Pairing security phase 0: stay until THIS pairing has an outcome and show who joined. Success prints
     * the new device's fingerprint for the owner to compare with the phone; an expired code or a refused
     * device exits non-zero. Ctrl-C only stops this wait — the daemon is untouched and the code stays valid
     * until it expires. An older daemon hands out no pairing id: say so instead of guessing.
     */
    private suspend fun awaitPairing(info: LoopbackPair) {
        val pairingId = info.pairingId
        if (pairingId == null) {
            echo("  (the running daemon is older than this CLI, so it can't report which device pairs —")
            echo("   restart the daemon, then check what paired with: pairlet devices)")
            return
        }
        echo("  Waiting for a device to pair… (Ctrl-C stops waiting; the code stays valid until it expires)")
        val control = dev.ccpocket.daemon.control.LocalControlClient(
            pairPort, daemonStartHintText(),
            routeMissingHint = "the running daemon is older than this CLI and can't report pairing results — restart it",
        )
        // the daemon bounds the pairing itself; this only guards against a reply that never says so
        val deadline = System.currentTimeMillis() + info.ttlSec * 1000L + 60_000L
        while (System.currentTimeMillis() < deadline) {
            val res = control.get(
                "/pairing/$pairingId", dev.ccpocket.daemon.control.LocalPairingRes.serializer(),
                mapOf("waitMs" to dev.ccpocket.daemon.control.MAX_PAIRING_WAIT_MS.toString()),
            )
            when (res.state) {
                "pending" -> continue
                "paired" -> {
                    val id = res.deviceId.orEmpty()
                    echo("")
                    echo("  ✓ Paired: device ${id.take(8)}…")
                    echo("      device fingerprint:    ${res.fingerprint}")
                    res.computerFingerprint?.let { echo("      computer fingerprint:  $it") }
                    echo("    In the app (Settings → Support & about → About; desktop App: Settings → About) check that")
                    echo("    \"This device's fingerprint\" and \"Computer fingerprint\" show these SAME values — all five groups.")
                    echo("    Device value differs: that is not your device — pairlet devices revoke ${id.take(8)}")
                    echo("    Computer value differs: the app is not talking to this computer — delete it in the app and pair again.")
                    return
                }
                "expired" -> fail("no device paired before the code expired — run `pairlet pair` again")
                "refused" -> fail("a device redeemed this code but was refused (another pairing or bridge was in progress) — run `pairlet pair` again")
                else -> fail("the daemon no longer knows this pairing (was it restarted?) — run `pairlet pair` again; `pairlet devices` shows what is paired")
            }
        }
        fail("no answer from the daemon about this pairing — check with: pairlet devices")
    }

    /** Print a `✗` line and exit non-zero — the interactive pair's failures (headless keeps its own style). */
    private fun fail(message: String): Nothing {
        echo("✗ $message")
        throw com.github.ajalt.clikt.core.ProgramResult(1)
    }

    /** Mint a headless bridge credential and hand it to the adapter — written to [out] (0600) or printed. */
    private suspend fun pairHeadless(client: HttpClient, token: String) {
        val n = name?.trim().orEmpty()
        if (n.isEmpty()) { echo("✗ --headless requires --name <bridge-name> (e.g. --name feishu-bot)"); return }
        if (workdir.isEmpty()) {
            echo("✗ --headless requires at least one --workdir <absolute dir> — the ONLY directories this bridge may open sessions in.")
            echo("  (This is the blast-radius limiter: prompts arriving from the IM side can read whatever the agent")
            echo("  can read under these roots in its default mode. Point it at a dedicated, low-sensitivity checkout.)")
            return
        }
        val grantedTier = when (tier) {
            "collaborate" -> AccessTier.COLLABORATE
            "autonomous" -> AccessTier.AUTONOMOUS
            else -> AccessTier.REVIEW
        }
        val req = LoopbackHeadlessReq(n, workdir.toList(), maxSessions, opensPerMin, promptsPerMin, grantedTier)
        val reply = runCatching {
            LoopbackCli.reply(
                client.post("http://127.0.0.1:$pairPort/pair/headless") { withToken(token); setBody(PocketJson.encodeToString(req)) },
            )
        }.getOrElse {
            echo("✗ no daemon on 127.0.0.1:$pairPort — ${daemonStartHint()}")
            return
        }
        LoopbackCli.refusal(reply)?.let { echo("✗ headless pairing failed: $it"); return }
        val body = reply.body
        val cred = runCatching { PocketJson.decodeFromString<LoopbackHeadlessCred>(body) }.getOrNull()
        if (cred == null) {
            echo("✗ headless pairing failed: $body")
            return
        }
        val json = PocketJson.encodeToString(cred)
        val outPath = out?.trim().orEmpty()
        echo("")
        if (outPath.isEmpty()) {
            echo("  Bridge credential for \"${cred.name}\" — single-use, expires in ${cred.ttlSec}s.")
            echo("  Hand this JSON to the bridge adapter NOW (it redeems the ticket on first start, e.g.")
            echo("  save it as bridge-credential.json for examples/feishu-bridge — or re-run with --out to")
            echo("  skip the copy/paste):")
            echo("")
            echo(json)
        } else {
            val f = java.io.File(outPath).absoluteFile
            val written = runCatching {
                f.parentFile?.mkdirs()
                // Create 0600 BEFORE the secret lands: writeText on a fresh file would briefly expose the
                // ticket at the umask default. Pre-creating and chmod-ing an empty file closes that window.
                if (!f.exists()) f.createNewFile()
                runCatching {
                    java.nio.file.Files.setPosixFilePermissions(
                        f.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))
                }
                f.writeText(json)
            }.isSuccess
            if (!written) {
                echo("✗ could not write ${f.path} — falling back to stdout. The credential:")
                echo("")
                echo(json)
                echo("")
            } else {
                echo("  ✓ Bridge credential for \"${cred.name}\" written to ${f.path} (0600).")
                echo("    Single-use, expires in ${cred.ttlSec}s — start the adapter NOW; it redeems the")
                echo("    ticket on first start and caches its own device key from there on.")
            }
        }
        echo("")
        echo("  The bridge can ONLY: open sessions under ${cred.workdirs} / send prompts / read its own")
        echo("  sessions' replies. Permission prompts still go to YOUR phone; it cannot approve anything.")
        echo(
            when (grantedTier) {
                AccessTier.REVIEW -> "  Tier: review — every dangerous action (shell, writes) prompts your phone first."
                else -> "  Tier: $tier — file edits under those roots apply WITHOUT prompting you; shell still prompts."
            },
        )
        echo("  Manage it later:  pairlet bridges   |   pairlet bridges --revoke ${cred.name}")
    }

    private companion object { const val PAIR_RETRY_WINDOW_MS = 60_000L }
}

/** List / revoke headless bridge credentials (issue #91). */
private class BridgesCmd : CliktCommand(name = "bridges") {
    private val pairPort by option("--pair-port", help = "loopback port of the running daemon").int().default(8799)
    private val revoke by option("--revoke", help = "revoke a bridge by name or deviceId (cuts its live link and deletes its key)")

    override fun run() = runBlocking {
        val client = HttpClient(CIO)
        try {
            val token = LoopbackCli.token()
                ?: run { echo("✗ ${LoopbackCli.missingTokenMessage()}"); return@runBlocking }
            val toRevoke = revoke
            if (toRevoke != null) {
                val reply = runCatching {
                    LoopbackCli.reply(client.post("http://127.0.0.1:$pairPort/bridge/revoke") { withToken(token); setBody("""{"idOrName":"$toRevoke"}""") })
                }.getOrElse { echo("✗ no daemon on 127.0.0.1:$pairPort — ${daemonStartHint()}"); return@runBlocking }
                LoopbackCli.refusal(reply)?.let { echo("✗ revoke failed: $it"); return@runBlocking }
                val body = reply.body
                if ("\"revoked\"" in body) echo("✓ revoked: $body") else echo("✗ revoke failed: $body")
                return@runBlocking
            }
            val reply = runCatching { LoopbackCli.reply(client.get("http://127.0.0.1:$pairPort/bridges") { withToken(token) }) }
                .getOrElse { echo("✗ no daemon on 127.0.0.1:$pairPort — ${daemonStartHint()}"); return@runBlocking }
            LoopbackCli.refusal(reply)?.let { echo("✗ $it"); return@runBlocking }
            val body = reply.body
            val rows = runCatching { PocketJson.decodeFromString<List<LoopbackBridge>>(body) }.getOrNull()
            when {
                rows == null -> echo("✗ unexpected reply: $body")
                rows.isEmpty() -> echo("no bridge credentials — mint one with: pairlet pair --headless --name <n> --workdir <dir>")
                else -> {
                    echo("")
                    rows.forEach { b ->
                        echo("  ${b.name}")
                        echo("    deviceId:  ${b.deviceId}")
                        echo("    workdirs:  ${b.workdirs.joinToString(", ")}")
                        echo("    limits:    ${b.maxSessions} concurrent · ${b.opensPerMin} opens/min · ${b.promptsPerMin} prompts/min")
                    }
                    echo("")
                    echo("  revoke one:  pairlet bridges --revoke <name|deviceId>")
                }
            }
        } finally {
            client.close()
        }
    }
}

private class UpdateCmd : CliktCommand(name = "update") {
    private val check by option("--check", help = "only report whether a newer release exists").flag()
    private val pairPort by option(
        "--pair-port",
        help = "loopback port of the running daemon (used for the Windows update handoff)",
    ).int().default(8799)

    override fun run() {
        val current = dev.ccpocket.daemon.update.UpdateService.currentVersion()
        echo("current: $current")
        val latest = dev.ccpocket.daemon.update.UpdateService.latestRelease()
            ?: throw com.github.ajalt.clikt.core.CliktError("could not reach GitHub releases — check network/proxy")
        if (!dev.ccpocket.daemon.update.UpdateService.isNewer(latest.version, current)) {
            echo("already up to date (latest: ${latest.version})")
            return
        }
        echo("newer release available: ${latest.version}")
        if (check) return
        val exe = dev.ccpocket.daemon.update.UpdateService.selfExe()
        val install = dev.ccpocket.daemon.update.UpdateService.managedInstallOf(exe)
            ?: throw com.github.ajalt.clikt.core.CliktError(dev.ccpocket.daemon.update.UpdateService.ownerHint(exe))
        // progress goes to stderr (redrawn in place only on a real terminal); stdout lines stay as before (#381)
        val newLauncher = dev.ccpocket.daemon.update.UpdateService.apply(
            latest, install, dev.ccpocket.daemon.update.TerminalUpdateProgress.forStderr(),
        )
        echo("installed ${latest.version} → ${install.versionsDir.resolve(latest.version)}")
        echo("restarting the background service onto it…")
        if (System.getProperty("os.name").lowercase().contains("win")) {
            // Keep the installed task's --port/--pair-port/--relay/--*-bin (#415) instead of the defaults.
            dev.ccpocket.daemon.update.WindowsServiceArgs.restartKeepingArgs(newLauncher, pairPort)
        } else {
            dev.ccpocket.daemon.update.UpdateService.restartService(newLauncher, pairPort)
        }
        echo("✅ updated to ${latest.version}")
    }
}

private class StatusCmd : CliktCommand(name = "status") {
    private val pairPort by option("--pair-port", help = "loopback port of the running daemon").int().default(8799)

    override fun run() = runBlocking {
        val client = HttpClient(CIO)
        var healthy = true
        val installKind = dev.ccpocket.daemon.update.UpdateService.installKind(dev.ccpocket.daemon.update.UpdateService.selfExe())
        echo("  version:  ${dev.ccpocket.daemon.update.UpdateState.current} (${installLabel(installKind)})")
        echo("  update:   ${dev.ccpocket.daemon.update.UpdateService.updateCommand(installKind)}")
        try {
            // 1. daemon process + relay link (via the loopback /status the running daemon serves; it needs the
            // local control token — sent when this user has one, and a refusal is reported as such)
            val token = LoopbackCli.token()
            val reply = runCatching {
                LoopbackCli.reply(client.get("http://127.0.0.1:$pairPort/status") { token?.let { withToken(it) } })
            }.getOrNull()
            val st = reply?.body?.let { runCatching { PocketJson.decodeFromString<LoopbackStatus>(it) }.getOrNull() }
            val refused = reply?.let { LoopbackCli.refusal(it) }
            if (st == null && refused != null) {
                healthy = false
                echo("  daemon:   ✓ running, but it refused this CLI — $refused")
            } else if (st == null) {
                healthy = false
                echo("  daemon:   ✗ not reachable on 127.0.0.1:$pairPort — ${daemonStartHint()}")
            } else {
                echo("  daemon:   ✓ running (account ${st.accountId.take(8)}…, relay ${st.relay})")
                if (st.attached) {
                    echo("  relay:    ✓ attached${st.lastPongAgeMs?.let { " — liveness ${it / 1000}s ago" } ?: ""}")
                } else {
                    healthy = false
                    echo("  relay:    ✗ link down (reconnecting — backoff reaches 30s; check network/proxy to $DEFAULT_RELAY)")
                }
            }
            // 1b. the E2E direct listener: what the daemon runs vs what `config --direct-connect` asks for
            val configuredDirect = runCatching { DaemonPrefs.load().directConnect }.getOrNull()
            DirectConnect.statusLines(st?.direct, configuredDirect, daemonUp = st != null).forEach { echo(it) }
            // 2. background service registered?
            val os = System.getProperty("os.name").lowercase()
            val service = when {
                os.contains("win") -> if (ServiceInstaller.isWindowsTaskInstalled()) "✓ logon Scheduled Task '${ServiceInstaller.WINDOWS_TASK}'" else "✗ no Scheduled Task — pairlet service-install --apply"
                os.contains("mac") -> {
                    val plist = java.io.File(System.getProperty("user.home"), "Library/LaunchAgents/dev.ccpocket.daemon.plist")
                    if (plist.exists()) "✓ launchd agent (${plist.path})" else "✗ no launchd agent — pairlet service-install --apply"
                }
                else -> {
                    val unit = java.io.File(System.getProperty("user.home"), ".config/systemd/user/cc-pocket-daemon.service")
                    if (unit.exists()) "✓ systemd user unit (${unit.path})" else "✗ no systemd unit — pairlet service-install --apply"
                }
            }
            echo("  service:  $service")
            // 3. agent CLIs resolvable?
            val claude = runCatching { ClaudeLauncher.resolveExecutable(null) }.getOrNull()
            echo("  claude:   ${claude?.let { "✓ $it" } ?: "✗ not found — install Claude Code first"}")
            if (claude == null) healthy = false
            val codex = runCatching { CodexLauncher.resolveExecutable(null) }.getOrNull()
            echo("  codex:    ${codex?.let { "✓ $it" } ?: "– not found (optional; Codex sessions unavailable)"}")
        } finally {
            client.close()
        }
        if (!healthy) throw com.github.ajalt.clikt.core.ProgramResult(1)
    }
}

/** [prefsFile] / [osName] are injectable only so a test can drive it against a temp file and a fixed OS. */
internal class ConfigCmd(
    private val prefsFile: java.io.File = DaemonPrefs.defaultPath(),
    private val osName: String = System.getProperty("os.name"),
) : CliktCommand(name = "config") {
    private val isolatedClaudeAuth by option(
        "--isolated-claude-auth",
        help = "on|off — give the daemon's claude its own login (separate CLAUDE_CONFIG_DIR; history and " +
            "settings stay shared). Fixes the terminal claude being logged out by token-refresh races " +
            "while the phone drives sessions (issue #69). Takes effect on daemon restart; sign in once " +
            "from the app afterwards (macOS — file-based credentials elsewhere migrate automatically).",
    )

    private val autoUpdate by option(
        "--auto-update",
        help = "on|off — apply new daemon versions automatically (issue #244). ON by default for " +
            "installer-managed installs; turn it off to pick your own upgrade moment. Homebrew/Scoop/dev " +
            "builds and Windows never auto-apply regardless. Takes effect on daemon restart.",
    )

    private val dshBin by option(
        "--dsh-bin",
        help = "PATH — pin the `dsh` executable the DeepSeek Harness backend launches (issue #365). Use this " +
            "when dsh is only ever run through `npx` (no `dsh` file exists to find) or lives somewhere a " +
            "background service's PATH never reaches. Unlike the `run --dsh-bin` flag this survives restarts " +
            "and daemon updates. Clear it with --clear-dsh-bin. Takes effect on daemon restart.",
        metavar = "PATH",
    )

    private val clearDshBin by option(
        "--clear-dsh-bin",
        help = "forget the pinned dsh path and go back to auto-detection",
    ).flag()

    private val directConnect by option(
        "--direct-connect",
        help = "local|lan|off — who can reach the daemon's end-to-end encrypted direct listener (port 8765), " +
            "which lets paired devices skip the relay. local (default) = only apps on this computer; lan = also " +
            "phones on the same network (listens on all interfaces; every connection must pass the paired-device " +
            "handshake); off = everything goes through the relay. `run --direct-bind` overrides it. " +
            "Takes effect on daemon restart.",
        metavar = "local|lan|off",
    )

    override fun run() {
        val prefs = DaemonPrefs.load(prefsFile)
        when (isolatedClaudeAuth?.lowercase()) {
            null -> {}
            "on", "true", "1" -> prefs.setIsolatedClaudeAuth(true)
            "off", "false", "0" -> prefs.setIsolatedClaudeAuth(false)
            else -> throw com.github.ajalt.clikt.core.CliktError("--isolated-claude-auth takes on|off")
        }
        when (autoUpdate?.lowercase()) {
            null -> {}
            "on", "true", "1" -> prefs.setAutoUpdate(true)
            "off", "false", "0" -> prefs.setAutoUpdate(false)
            "default", "unset" -> prefs.setAutoUpdate(null)
            else -> throw com.github.ajalt.clikt.core.CliktError("--auto-update takes on|off")
        }
        if (clearDshBin && dshBin != null) {
            throw com.github.ajalt.clikt.core.CliktError("pass either --dsh-bin or --clear-dsh-bin, not both")
        }
        if (clearDshBin) prefs.setDshBin(null)
        dshBin?.let { prefs.setDshBin(it) }
        directConnect?.let { raw ->
            when (raw.trim().lowercase()) {
                "default", "unset" -> prefs.setDirectConnect(null)
                else -> prefs.setDirectConnect(
                    DirectConnectMode.parse(raw)
                        ?: throw com.github.ajalt.clikt.core.CliktError("--direct-connect takes local|lan|off"),
                )
            }
        }
        echo("isolated-claude-auth: ${if (prefs.isolatedClaudeAuth) "on" else "off"}")
        val autoEffective = dev.ccpocket.daemon.update.UpdateChecker.resolveAutoApply(
            flag = false, // the `run` flag isn't in scope here; show what a plain `run` would resolve to
            env = System.getenv("CC_POCKET_AUTO_UPDATE"),
            pref = prefs.autoUpdate,
        )
        echo("auto-update: ${if (autoEffective) "on" else "off"}${if (prefs.autoUpdate == null) " (default)" else ""}")
        echo("dsh-bin: ${prefs.dshBin ?: "(auto-detect)"}")
        val directMode = prefs.directConnect ?: DirectConnect.DEFAULT
        echo("direct-connect: ${directMode.wire}${if (prefs.directConnect == null) " (default)" else ""}")
        if (directConnect != null) {
            when (directMode) {
                DirectConnectMode.LAN -> DirectConnect.lanNotice().forEach { echo(it) }
                DirectConnectMode.OFF -> echo("direct-connect off: the desktop App on this computer will use the relay too.")
                DirectConnectMode.LOCAL -> {}
            }
        }
        if (isolatedClaudeAuth != null || autoUpdate != null || dshBin != null || clearDshBin || directConnect != null) {
            // The background service has to be RESTARTED (not just started — it is already running), and never
            // replaced by a hand-run `pairlet run` next to it: that makes two daemons fight over one account.
            echo("restart the daemon for this to take effect:")
            echo("  ${DirectConnect.restartCommand(osName)}")
            if (directConnect != null) echo("  (a daemon started with `run --direct-bind` keeps that value instead)")
        }
    }
}

internal class ServiceInstallCmd : CliktCommand(name = "service-install") {
    private val exec by option("--exec", help = "path to the cc-pocket-daemon launcher (default: auto-detect)")
    private val pairPort by option("--pair-port", help = "loopback control port; choose a different port for each OS user").int()
    private val port by option("--port", help = "encrypted direct-listener port; choose a different port for each OS user").int()
    private val relay by option("--relay").default(DEFAULT_RELAY)
    private val claudeBin by option("--claude-bin")
    private val codexBin by option("--codex-bin")
    private val opencodeBin by option("--opencode-bin")
    private val kimiBin by option("--kimi-bin")
    private val zcodeBin by option("--zcode-bin")
    private val dshBin by option("--dsh-bin")
    private val apply by option("--apply", help = "actually write + load the service (default: print only)").flag()

    override fun run() {
        if (pairPort != null && pairPort !in 1..65535) throw com.github.ajalt.clikt.core.CliktError("--pair-port must be between 1 and 65535")
        if (port != null && port !in 1..65535) throw com.github.ajalt.clikt.core.CliktError("--port must be between 1 and 65535")
        if ((pairPort ?: 8799) == (port ?: 8765)) throw com.github.ajalt.clikt.core.CliktError("--pair-port and --port must be different")
        val launcher = exec ?: resolveLauncher()
        // Every backend `run` accepts a --*-bin for must pass through here (issue #286): the launcher
        // resolvers tell users to "pass --dsh-bin", and for a service-managed daemon THIS command is the
        // only place that flag can be baked in.
        val runArgs = buildList {
            add("run")
            add("--relay"); add(relay)
            pairPort?.let { add("--pair-port"); add(it.toString()) }
            port?.let { add("--port"); add(it.toString()) }
            claudeBin?.let { add("--claude-bin"); add(it) }
            codexBin?.let { add("--codex-bin"); add(it) }
            opencodeBin?.let { add("--opencode-bin"); add(it) }
            kimiBin?.let { add("--kimi-bin"); add(it) }
            zcodeBin?.let { add("--zcode-bin"); add(it) }
            dshBin?.let { add("--dsh-bin"); add(it) }
        }
        echo(ServiceInstaller.install(launcher, runArgs, apply))
    }

    /**
     * Find the launcher to put in the service's ExecStart. Prefer a stable on-PATH symlink (survives
     * `brew upgrade`); the Homebrew prefix differs by arch (/opt/homebrew on arm64, /usr/local on Intel).
     * Fall back to THIS process's own launcher (the jpackage native binary inside the .app).
     */
    private fun resolveLauncher(): String {
        listOf(
            "/opt/homebrew/bin/cc-pocket-daemon",            // Homebrew on Apple Silicon
            "/home/linuxbrew/.linuxbrew/bin/cc-pocket-daemon", // Homebrew on Linux
            "/usr/local/bin/cc-pocket-daemon",               // Homebrew on Intel / manual installs
            "/usr/bin/cc-pocket-daemon",                     // distro package / manual install on Linux
        ).firstOrNull { java.io.File(it).canExecute() }?.let { return it }
        return ProcessHandle.current().info().command().orElse("/usr/local/bin/cc-pocket-daemon")
    }
}

fun main(args: Array<String>) {
    // BEFORE the first logger materializes: slf4j-simple freezes its config at init, and bare
    // timestamp-less lines made the 07-04 observe/fork incident unreconstructable from the logs
    System.setProperty("org.slf4j.simpleLogger.showDateTime", "true")
    System.setProperty("org.slf4j.simpleLogger.dateTimeFormat", "MM-dd HH:mm:ss.SSS")
    Root().subcommands(
        RunCmd(), TestClientCmd(), PairCmd(), BridgesCmd(), StatusCmd(), VersionCmd(),
        UpdateCmd(), ConfigCmd(), ServiceInstallCmd(), dev.ccpocket.daemon.diagnostics.DiagnosticsCommand(),
        // retired names, hidden: they only say so and exit non-zero (see RetiredCli)
        retiredCollaboratorCommand(), retiredReviewCommand(), retiredShareCommand(),
        // #367: drive an already-authorised OTHER computer's agent, and manage those authorisations here.
        // It only ever talks to the running daemon's token-authenticated loopback control API.
        agentCommand(),
        // pairing security phase 0: list / fingerprint / revoke the full-access devices, over the same API
        devicesCommand(),
    ).main(args)
}
