@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.ccpocket.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.History
import dev.ccpocket.app.data.managedRowKey
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.TextUnit
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.ccpocket.app.APP_VERSION
import dev.ccpocket.app.SupportContext
import dev.ccpocket.app.supportPlatformLabel
import dev.ccpocket.app.data.ChatItem
import dev.ccpocket.app.data.ChatRow
import dev.ccpocket.app.ui.chat.HISTORY_PAGE_RETRY_MS
import dev.ccpocket.app.ui.chat.HistoryPageAsk
import dev.ccpocket.app.ui.chat.SHORT_WINDOW_AUTO_PAGES
import dev.ccpocket.app.ui.chat.SHORT_WINDOW_AUTO_PAGES_LEGACY
import dev.ccpocket.app.ui.chat.ShortWindowPaging
import dev.ccpocket.app.ui.chat.KeepChatReadingPosition
import dev.ccpocket.app.ui.chat.wantsOlderHistory
import dev.ccpocket.app.ui.chat.ProcessBlockHeader
import dev.ccpocket.app.ui.chat.ProcessMemberSegment
import dev.ccpocket.app.ui.chat.joinPreviousSegment
import dev.ccpocket.app.ui.chat.liveLineState
import dev.ccpocket.app.ui.chat.rememberChatPresentationState
import dev.ccpocket.app.data.ComposerProbe
import dev.ccpocket.app.data.ConnPhase
import dev.ccpocket.app.data.FileUpState
import dev.ccpocket.app.data.FocusSection
import dev.ccpocket.app.data.OpenFailure
import dev.ccpocket.app.data.PocketRepository
import dev.ccpocket.app.data.StatusMsg
import dev.ccpocket.app.data.VoiceBarMode
import dev.ccpocket.app.data.VoiceState
import dev.ccpocket.app.data.agentFilterIsAll
import dev.ccpocket.app.pairing.displayName
import dev.ccpocket.app.ui.chat.ChatHeader
import dev.ccpocket.app.ui.chat.NewSessionHeaderButton
import dev.ccpocket.app.ui.chat.ChatStateBlock
import dev.ccpocket.app.ui.chat.CONTEXT_SEP
import dev.ccpocket.app.ui.chat.ContextLine
import dev.ccpocket.app.ui.chat.LineageBanner
import dev.ccpocket.app.ui.chat.RewindConfirmBody
import dev.ccpocket.app.ui.chat.RewindErrorBar
import dev.ccpocket.app.ui.chat.RewindMenuItems
import dev.ccpocket.app.ui.chat.RewindSheetActionRow
import dev.ccpocket.app.ui.chat.ToolTurnBand
import dev.ccpocket.app.ui.session.forkParentTitle
import dev.ccpocket.app.ui.session.rewoundSuccessorTitle
import dev.ccpocket.app.ui.session.splitRewound
import dev.ccpocket.app.ui.chat.TurnSourceLabel
import dev.ccpocket.app.ui.chat.UserTurnContainer
import dev.ccpocket.app.ui.chat.ChatContextPanel
import dev.ccpocket.app.ui.chat.TURN_SOURCE_BODY_GAP
import dev.ccpocket.app.ui.chat.TurnSourceRow
import dev.ccpocket.app.ui.chat.chatStateUi
import dev.ccpocket.app.ui.fleet.attentionAsk
import dev.ccpocket.app.ui.fleet.crossMachineAttention
import dev.ccpocket.app.ui.fleet.ApprovalQueueFab
import dev.ccpocket.app.ui.fleet.fleetAttention
import dev.ccpocket.app.ui.fleet.fleetMachines
import dev.ccpocket.app.ui.fleet.MachineStatus
import dev.ccpocket.app.ui.entry.ComputersSurface
import dev.ccpocket.app.ui.entry.EntrySecondaryButton
import dev.ccpocket.app.ui.entry.connRecovery
import dev.ccpocket.app.ui.session.ConnBadge
import dev.ccpocket.app.ui.session.ForkLineageCaption
import dev.ccpocket.app.ui.session.Hairline
import dev.ccpocket.app.ui.session.NewSessionDock
import dev.ccpocket.app.ui.session.RewoundSessionRow
import dev.ccpocket.app.ui.session.SessionAttention
import dev.ccpocket.app.ui.session.SessionListRow
import dev.ccpocket.app.ui.session.SessionRowUi
import dev.ccpocket.app.ui.session.SessionSectionLabel
import dev.ccpocket.app.ui.session.SessionsContextHeader
import dev.ccpocket.app.ui.session.SessionsEmptyState
import dev.ccpocket.app.ui.session.StateMark
import dev.ccpocket.app.ui.session.StateMarkGlyph
import dev.ccpocket.app.ui.session.SurfaceState
import dev.ccpocket.app.ui.session.stateColor
import dev.ccpocket.app.ui.session.sessionRows
import dev.ccpocket.app.ui.session.splitSessions
import dev.ccpocket.app.resources.*
import dev.ccpocket.app.theme.LocalFontScale
import dev.ccpocket.app.theme.Metric
import dev.ccpocket.app.theme.PocketTheme
import dev.ccpocket.app.theme.Tok
import dev.ccpocket.app.theme.TypeRole
import dev.ccpocket.app.theme.tightCenter
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import dev.ccpocket.app.voice.openAppSettings
import dev.ccpocket.protocol.AGENT_DISPLAY_ORDER
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.displayOrder
import dev.ccpocket.protocol.SessionGroup
import dev.ccpocket.protocol.SessionSummary
import dev.ccpocket.protocol.CommandSource
import dev.ccpocket.protocol.DEFAULT_CONTEXT_WINDOW
import dev.ccpocket.protocol.Decision
import dev.ccpocket.protocol.PermissionAsk
import dev.ccpocket.protocol.DirectoryEntry
import dev.ccpocket.protocol.isQuestion
import dev.ccpocket.protocol.isSubagentTool
import dev.ccpocket.protocol.isWorkflowTool
import dev.ccpocket.protocol.PermissionMode
import dev.ccpocket.protocol.SlashCommand
import kotlinx.coroutines.CoroutineScope
import org.jetbrains.compose.resources.stringResource

/** A back gesture can beat the debounced save. Use the same session key as the editor on reopen. */
internal fun PocketRepository.backFromChat(text: String? = composerProbe?.invoke()?.text) {
    if (text != null) saveDraft(composerKey(), text)
    backToBrowse()
}

@Composable
fun App(scope: CoroutineScope) {
    val brandTransition = remember {
        dev.ccpocket.app.brand.BrandTransition(
            dev.ccpocket.app.secure.SecureStore::getString, dev.ccpocket.app.secure.SecureStore::putString,
        )
    }
    val repo = remember { PocketRepository(scope) }
    // one live link per paired computer: the primary repo keeps its exact semantics; the coordinator
    // maintains pinned satellites for the other bindings so the whole fleet is live at once
    val fleet = remember { dev.ccpocket.app.data.FleetCoordinator(scope, repo).also { dev.ccpocket.app.data.FleetRuntime.coordinator = it; it.start() } }
    // fleet surfaces (machine-first triage) overlay the content stack from anywhere: header machine
    // name → Fleet home; attention banner / cross-machine banner → inbox. UI-local like the sheets.
    var fleetOpen by remember { mutableStateOf(false) }
    var inboxOpen by remember { mutableStateOf(false) }
    var appForeground by remember { mutableStateOf(true) }
    // app_launch, the paired computer's reconnect, an OS-delivered link and a tapped push — all held until the
    // 5.1.2(i) data disclosure below is accepted (a route arriving earlier waits, it is not dropped)
    ConsentGatedLaunchEffects(repo)
    // issue #382: publish the open chat's session so a foreground turn push about it can skip the banner
    LaunchedEffect(repo) { androidx.compose.runtime.snapshotFlow { dev.ccpocket.app.push.foregroundSessionOf(repo.sessionKey.value, repo.convoId.value, repo.connected.value) }.collect { dev.ccpocket.app.push.ForegroundSession.update(it) } }
    val appLock = repo.appLock
    dev.ccpocket.app.OnAppForeground { // iOS kills sockets in background — reconnect the whole fleet on return
        appForeground = true
        fleet.onAppForeground()
        fleet.repos().forEach { it.refreshPendingApprovals() }
        appLock.onForeground() // App Lock (issue #109): re-lock per policy / drop the cover on return
    }
    // App Lock: arm auto-lock when fully backgrounded; draw the opaque privacy cover the instant the app is
    // obscured (before the OS app-switcher snapshot) so a session is never visible in the task switcher.
    dev.ccpocket.app.OnAppBackground {
        appForeground = false; appLock.onBackground()
        // A retiring Activity can stop after its replacement has installed a new global fleet.
        // Its lifecycle belongs to this root; it must never background the replacement's links.
        fleet.onAppBackground()
    }
    dev.ccpocket.app.OnAppObscured { appLock.onWillObscure() }
    // The Claude allowance refresh rules, mounted ONCE here rather than inside the pill: two instances
    // would mean two policies and two in-flight latches, i.e. double the traffic the de-duplication
    // exists to prevent — and the pill must keep refreshing on screens that are not currently showing it.
    ClaudeQuotaRefreshEffect(repo, appForeground)
    // Push is alert-only: while the app is visible, pull each live daemon's authoritative queue. The first
    // pull is immediate; a missed APNs notification therefore becomes visible within one foreground sync.
    LaunchedEffect(appForeground, repo.sessionActive.value) {
        if (!appForeground || !repo.sessionActive.value) return@LaunchedEffect
        while (true) {
            fleet.repos().forEach { it.refreshPendingApprovals() }
            delay(3_000)
        }
    }
    // #239: completion visibility is needed while the user is in Chat or Sessions too, not only while
    // the Projects screen happens to be mounted. The daemon's directory snapshot is the authoritative
    // cross-session executing/busy source; a quiet foreground poll lets the repository observe the edge.
    LaunchedEffect(appForeground, repo.sessionActive.value, repo.phase.value) {
        if (!appForeground || !repo.sessionActive.value || repo.phase.value != ConnPhase.Ready) return@LaunchedEffect
        while (true) {
            // #267: each refresh is a full-machine scan on the daemon (allProcesses + lsof fork + per-backend
            // transcript walks), so keep the cadence well clear of a hot loop, and skip it entirely while the
            // open chat is streaming — the live turn's own SessionLive is the authoritative state then, and a
            // machine scan per turn is exactly the self-inflicted amplification this repo has been bitten by.
            if (!repo.streaming.value) repo.refreshDirectoriesSilently()
            delay(12_000)
        }
    }
    // Android system back and iOS edge swipe walk the in-app stack (chat → sessions → directories) instead of leaving
    // the app; at the root it stays disabled so the system default (exit) applies. An open sheet
    // registers its own handler later in composition, which wins while it is showing (LIFO).
    //
    // #334: this ladder is width-independent ON PURPOSE — the routing it drives is derived state, and
    // the two-pane layout renders the SAME state in two columns. On a tablet the first back nulls
    // convoId, which empties the right pane back to the placeholder and leaves the left pane exactly
    // where it was; the second back nulls sessionsDir, which returns the left pane to Projects. So
    // "back closes the pane you are in" falls out of the existing calls rather than needing a wide
    // branch that could drift from the on-screen Back buttons.
    dev.ccpocket.app.SystemBackHandler(
        enabled = repo.sessionActive.value && (repo.convoId.value != null || repo.sessionsDir.value != null),
    ) {
        if (repo.convoId.value != null) repo.backFromChat() else repo.backToDirectories()
    }
    // registered after the content handler so it wins (LIFO) while a fleet overlay is up
    dev.ccpocket.app.SystemBackHandler(enabled = fleetOpen || inboxOpen) {
        if (inboxOpen) inboxOpen = false else fleetOpen = false
    }
    // appearance (issue #63): PocketTheme resolves the persisted mode against the OS, so a SYSTEM pick tracks a
    // live system flip while the app is foregrounded and LIGHT/DARK force it.
    PocketTheme(mode = repo.themeMode.value, accent = repo.accentTheme.value, fontScale = repo.fontScale.value) {
      // #334: the window width is measured ONCE, here, and published as LocalWideLayout. Everything
      // downstream — the two-pane router, the transcript's readable measure, the sheet caps — reads
      // that one answer, so an iPad and a phone can never disagree about which layout they are in.
      WideLayoutScope(Modifier.fillMaxSize()) {
        // App Review 5.1.2(i): nothing renders — pairing, Demo mode, chat — until the one-time data
        // disclosure is accepted, so no personal data can leave the device before consent. Demo sits
        // behind the same gate deliberately: it is the path App Review actually walks.
        if (!repo.privacyConsented.value) {
            PrivacyConsentScreen(onAgree = repo::acceptPrivacyConsent)
            return@WideLayoutScope
        }
        val approvalAsk = repo.pendingAsk.value?.takeIf { !it.isQuestion }
        // the double-tap guard (arrival times + card windows); the sheet and the question card share it
        dev.ccpocket.app.ui.approval.ProvideApprovalArrivalGuard(repo) {
        Surface(Modifier.fillMaxSize(), color = Tok.base) {
            // Secure Approval is pointer-modal by itself. Clearing the covered tree here also makes it
            // modal to TalkBack/VoiceOver: focus cannot traverse into chat/navigation under the scrim.
            val coveredContent = if (approvalAsk != null) Modifier.clearAndSetSemantics { } else Modifier
            // Full-bleed bottom edge: the root reserves only the TOP + HORIZONTAL system bars. The
            // nav-bar / home-indicator band belongs to whichever surface is bottom-most — docked chrome
            // (QuotaStrip, the new-session dock, the composer bars) extends into it and keeps its content
            // above it; plain full-screen routes reserve it via [NavBarPadded]. Padding the whole tree
            // with systemBars here is what used to stack a dead 34dp band UNDER every screen's own
            // bottom padding on iPhone/gesture-nav phones.
            Column(
                Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .imePadding()
                    .then(coveredContent),
            ) {
                if (!appLock.locked.value) BrandNotice(brandTransition)
                // #362: the one pin-sync notice, in flow — never under App Lock, its privacy cover, or an approval
                ProjectPinIssueNotice(
                    repo,
                    allowed = pinNoticeAllowedOnMobile(appForeground, appLock.locked.value, appLock.covered.value, approvalAsk != null),
                )
                // pushes content down instead of overlaying the header; steady while retrying (no flicker)
                // preview/recording mode hides the demo banner for a clean marketing capture
                if (repo.daemonControlsBlocked) StatusBanner(Tok.warn, stringResource(Res.string.updates_daemon_controls_paused))
                if (repo.demoMode.value && !dev.ccpocket.app.isPreviewMode()) StatusBanner(Tok.accent, stringResource(Res.string.demo_banner))
                if (repo.sessionActive.value && repo.phase.value == ConnPhase.Reconnecting) StatusBanner(Tok.danger, stringResource(Res.string.reconnect_banner))
                // entering a chat before the first link-up used to look identical to "connected" — say so (issue #41)
                if (repo.sessionActive.value && repo.phase.value == ConnPhase.Connecting && repo.convoId.value != null) StatusBanner(Tok.warn, stringResource(Res.string.conn_connecting_banner))
                if (repo.openTimedOut.value) {
                    // #340: the same deadline used to blame the computer even when the link was never up.
                    // Name the world the open actually died in — a down link needs the user to look at the
                    // connection, not to sit retrying against a computer that is very probably fine.
                    StatusBanner(
                        Tok.warn,
                        stringResource(
                            if (repo.openTimedOutReason.value == OpenFailure.LINK) {
                                Res.string.open_session_timeout_link
                            } else {
                                Res.string.open_session_timeout
                            },
                        ),
                    )
                    LaunchedEffect(Unit) { delay(6000); repo.openTimedOut.value = false } // transient; leaves composition → effect cancels
                }
                Box(Modifier.weight(1f)) {
                    when {
                        // a dead transport does NOT leave the content screens — ConnectionGate + auto-retry handle it
                        // issue #278 batch 2: a first run lands on the install guide, not on a code field for
                        // a code nothing is printing yet. entryLanding() holds that decision as a pure rule.
                        !repo.sessionActive.value -> NavBarPadded {
                            when (
                                dev.ccpocket.app.ui.entry.entryLanding(
                                    hasBindings = repo.pairedList.isNotEmpty(),
                                    addingDevice = repo.addingDevice.value,
                                )
                            ) {
                                dev.ccpocket.app.ui.entry.EntryLanding.FIRST_RUN_CONNECT -> PairingScreen(repo, firstRun = true)
                                dev.ccpocket.app.ui.entry.EntryLanding.PAIR -> PairingScreen(repo)
                                dev.ccpocket.app.ui.entry.EntryLanding.COMPUTERS -> ConnectScreen(repo)
                            }
                        }
                        repo.demoConnecting.value -> NavBarPadded { DemoConnectScreen { repo.finishDemoConnect() } } // PREVIEW opener
                        else -> Box(Modifier.fillMaxSize()) {
                            ConnectionGate(
                                repo,
                                onOpenComputers = { fleetOpen = true },
                            ) {
                                // one router, two shapes (#334): narrow keeps the single derived branch,
                                // wide runs the list branch and the chat branch side by side
                                ContentRouter(
                                    repo,
                                    onOpenFleet = { fleetOpen = true },
                                    onOpenInbox = { inboxOpen = true },
                                )
                            }
                            // fleet overlays ride ABOVE the gate: the fleet view is exactly where you
                            // want to be while this machine is reconnecting or another one has news
                            // voice memo → tasks: shown whenever it is open and no chat is. Entering the target
                            // chat to dispatch and coming back from it therefore need no route of their own, and
                            // stored memos stay readable while the computer is away (it rides above the gate).
                            if (repo.memoOpen.value && repo.memoFeatureOn.value && repo.convoId.value == null) {
                                val memoState by repo.memo.state.collectAsState()
                                val memoLevel by repo.memo.levels.collectAsState()
                                Surface(Modifier.fillMaxSize(), color = Tok.base) {
                                    dev.ccpocket.app.ui.memo.VoiceMemoScreen(
                                        state = memoState,
                                        level = memoLevel,
                                        onAction = repo.memo::accept,
                                        onExit = { repo.closeMemos() },
                                    )
                                }
                            }
                            if (fleetOpen) NavBarPadded { dev.ccpocket.app.ui.fleet.FleetHomeScreen(repo, onBack = { fleetOpen = false }, onOpenInbox = { inboxOpen = true }) }
                            if (inboxOpen) NavBarPadded { dev.ccpocket.app.ui.fleet.AttentionInboxScreen(repo) { inboxOpen = false } }
                        }
                    }
                }
            }
            // a permission decision never needs typing — drop the keyboard so the sheet isn't cramped
            val rootFocus = LocalFocusManager.current
            LaunchedEffect(repo.pendingAsk.value?.convoId, repo.pendingAsk.value?.askId) {
                if (repo.pendingAsk.value != null) rootFocus.clearFocus()
            }
            // tap a document → native preview, over whatever screen it was tapped on; below the approval sheet
            DocumentOpener(repo)
            repo.usageSheetAgent.value?.let { agent -> QuotaSheet(repo, agent) { repo.usageSheetAgent.value = null } }
            // AskUserQuestion (ask.questions != null) renders as the docked QuestionCard inside
            // ChatScreen instead — questions are conversation, not a safety gate, and the user
            // should be able to scroll the chat for context while answering.
            approvalAsk?.let { ask ->
                // M2 AttentionLease: while THIS card is on screen AND the app is foregrounded, a 30s
                // heartbeat pauses the daemon's no-response budget (grant-aware asks only). Backgrounding
                // releases the lease explicitly, so an Android process idling behind the launcher can't
                // pause the budget forever (design §10.4). The grantOptions gate sits OUTSIDE the effect:
                // under the Compose test clock an unconditional infinite delay-loop would keep the virtual
                // frame clock busy forever (desktopTest hang, 08-02).
                if (ask.grantOptions != null) {
                    LaunchedEffect(ask.convoId, ask.askId, appForeground) {
                        if (!appForeground) {
                            repo.sendAskHeartbeat(visible = false)
                            return@LaunchedEffect
                        }
                        while (true) {
                            repo.sendAskHeartbeat(visible = true)
                            kotlinx.coroutines.delay(30_000)
                        }
                    }
                }
                RepoSecureApprovalSheet(repo, ask)
            }
        }
        } // ProvideApprovalArrivalGuard
        // App Lock (issue #109): the gate blocks ALL content (incl. the permission sheet) until biometrics
        // pass; the cover masks the app-switcher snapshot while briefly backgrounded. Both reuse the same
        // branded lockup. Desktop never reaches App(), so this overlay is Android/iOS-only by construction.
        if (appLock.locked.value) AppLockGate(appLock)
        else if (appLock.covered.value) AppLockCover()
      }
    }
}

/**
 * The Secure Approval sheet for the focused [ask], wired to the repository's verdict funnel. Kept apart from
 * [App] only so a test can drive the real wiring (verdict frames, standing rules) without the whole shell.
 */
@Composable
internal fun RepoSecureApprovalSheet(repo: PocketRepository, ask: PermissionAsk) {
    // route adapter: the repository is read HERE and collapsed into one immutable value, so the
    // Secure Approval renderer stays a pure function of what the daemon actually said
    val approvalUi = dev.ccpocket.app.ui.approval.approvalUi(
        ask = ask,
        workdir = repo.workdir.value,
        risk = repo.riskDetailFor(ask), // M3: the FULL event (level + reason + codes + assessed)
        queueProgress = repo.askQueueProgress.value, // "n of m" while a burst is queued (design M1)
        timedOutSignal = repo.askTimedOut(ask), // issue #100 (composite-matched, P1-3)
    )
    // every verdict names the ask THIS sheet was composed with: in a burst the next card appears
    // in the same place, and a second tap must not approve a command nobody read (audit H1)
    dev.ccpocket.app.ui.approval.SecureApprovalSheet(
        approvalUi,
        onDeny = { repo.resolve(Decision.DENY, ask = ask) },
        onAllowOnce = { repo.resolve(Decision.ALLOW, ask = ask) },
        onAllowTask = { repo.resolve(Decision.ALLOW, grantScope = "task", ask = ask) },
        // legacy "Always allow" and the V2 session scope are the same effect: remember for old
        // daemons, the M2 session grant for new ones
        onAllowSession = { repo.resolve(Decision.ALLOW, remember = true, grantScope = "session", ask = ask) },
        onAlwaysAllow = { repo.resolve(Decision.ALLOW, remember = true, grantScope = "session", ask = ask) },
        onRetrySafer = { constraints -> repo.resolve(Decision.DENY, retrySafer = true, constraints = constraints, ask = ask) },
        onDismiss = { repo.dismissAsk(ask) },
    )
}

/**
 * The pre-edge-to-edge bottom for full-screen routes that own no docked chrome.
 *
 * The app root reserves only the TOP + HORIZONTAL system bars (see the root Column), so the
 * nav-bar/home-indicator band is handed to whichever surface is bottom-most:
 *  - screens with docked chrome (Projects/Sessions' [QuotaStrip] + new-session dock, Chat's composer
 *    bars) extend that chrome's background and tap area into the band and keep content above it;
 *  - every other full-screen route mounts inside THIS wrapper, which simply reserves the band on base —
 *    exactly what the old whole-tree systemBars padding gave it.
 * Wrapping a MOUNT covers the route's entire subtree: early-return sub-screens compose in the same
 * parent context. Nesting is safe — inset padding is consumption-aware, so a wrapped screen that later
 * grows its own inset handling will not double-pad. [PocketSheet] carries its own navigationBars
 * padding and needs neither.
 */
@Composable
private fun NavBarPadded(content: @Composable BoxScope.() -> Unit) {
    // base under the reserved band: overlay routes (fleet/inbox/review) sit ABOVE screens whose docked
    // chrome now reaches the physical edge — without the fill, that chrome would peek through the band
    Box(
        Modifier.fillMaxSize().background(Tok.base).windowInsetsPadding(WindowInsets.navigationBars),
        content = content,
    )
}

/** Slim status strip above the content — reconnecting (danger-red) or computer-offline (amber). */
@Composable
private fun StatusBanner(color: Color, text: String) {
    Row(
        Modifier.fillMaxWidth().background(color.copy(alpha = 0.14f)).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

/** PREVIEW: a brief "connecting → end-to-end encrypted" opener shown when entering the demo (scene 1). */
@Composable
private fun DemoConnectScreen(onDone: () -> Unit) {
    var secured by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1500); secured = true
        delay(2200); onDone()
    }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Pairlet", color = Tok.tx, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(44.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Icon(Icons.Rounded.Smartphone, null, tint = Tok.tx2, modifier = Modifier.size(40.dp))
            Icon(
                if (secured) Icons.Rounded.Lock else Icons.Rounded.MoreHoriz, null,
                tint = if (secured) Tok.ok else Tok.muted, modifier = Modifier.size(if (secured) 24.dp else 28.dp),
            )
            Icon(Icons.Rounded.Computer, null, tint = Tok.tx2, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(44.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PulseDot(if (secured) Tok.ok else Tok.warn, size = 8.dp)
            Text(
                stringResource(if (secured) Res.string.preview_encrypted else Res.string.preview_connecting),
                color = if (secured) Tok.ok else Tok.tx2,
                fontSize = 15.sp, fontWeight = if (secured) FontWeight.SemiBold else FontWeight.Normal,
                style = tightCenter(15.sp),
            )
        }
    }
}

/**
 * Gates the content screens on the honest connection [ConnPhase]. Replaces "blank screen on any failure"
 * with explicit, actionable states; self-heals (auto-retry) and only escalates to a full screen once a
 * failure persists. Reconnecting/Ready just show the content (the slim banner rides above it).
 */
@Composable
private fun ConnectionGate(
    repo: PocketRepository,
    // the skeleton wears the real Projects header, so it needs the same route the list has. Passed
    // through rather than invented here: this is the app root's existing overlay, not a new destination.
    onOpenComputers: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val recovery = connRecovery(repo.phase.value)
    when (repo.phase.value) {
        ConnPhase.PairingInvalid -> RecoverySurface(repo, recovery)
        ConnPhase.RelayUnreachable -> RecoverySurface(repo, recovery)
        ConnPhase.ComputerOffline ->
            // mid-chat: keep the history readable under a slim banner instead of a takeover
            if (repo.convoId.value != null) { StatusBanner(Tok.warn, stringResource(Res.string.conn_computer_offline_banner)); content() }
            else RecoverySurface(repo, recovery)
        // Connecting/Reconnecting/Ready share ONE call site (issue #261): the moment the list arrives, the
        // phase flips to Ready in the same event, so a skeleton composed inside the Connecting branch alone
        // would be torn out before it could fade. Here the same node survives the flip and the skeleton
        // fades out over the list that has already landed underneath it — a change of clothes, in place.
        ConnPhase.Connecting, ConnPhase.Reconnecting, ConnPhase.Ready -> {
            val waiting = repo.phase.value == ConnPhase.Connecting &&
                !repo.directoriesLoaded.value && repo.convoId.value == null
            val landing = remember { ProjectsLandingGate() }
            // what the list replaces is a skeleton only if one was actually shown
            LaunchedEffect(waiting) { if (waiting) landing.arm() }
            CompositionLocalProvider(LocalProjectsLanding provides landing) {
                Box(Modifier.fillMaxSize()) {
                    if (!waiting) content()
                    AnimatedVisibility(
                        visible = waiting,
                        enter = EnterTransition.None, // it is the FIRST thing on screen; it does not arrive
                        exit = fadeOut(tween(LoadingMotion.SKELETON_FADE_MS)),
                    ) { DirectorySkeleton(repo, onOpenComputers) }
                }
            }
        }
    }
}

/** A failing phase lands on Computers: its own recovery region, with the paired list flat underneath —
 *  so switching machines reads as an ordinary choice rather than a second alarm (Entry Flow frames 09-11). */
@Composable
private fun RecoverySurface(repo: PocketRepository, recovery: dev.ccpocket.app.ui.entry.ConnRecoveryUi) {
    NavBarPadded {
        ComputersSurface(
            repo, recovery = recovery,
            onSwitch = { repo.switchDaemon(it) },
            onAdd = { repo.beginAddDevice() },
        )
    }
}

/**
 * The Projects header (Entry Flow UI 2.0 · Master **v2** — the confirmed header amendment).
 *
 * Two rows, so the top-right of the 402 pt release frame carries page-level actions instead of the empty
 * band the first pass left there:
 *
 * ```
 *   Projects                                          [🖵] [⋯]
 *   ● alex-macbook · online
 * ```
 *
 * Row 1 is the screen's name plus exactly two 48 dp controls: the computer doorway (an outlined display,
 * not a plus — it SWITCHES machines rather than creating anything) carrying the fleet's real waiting count,
 * and the overflow carrying the version-update dot. Row 2 keeps the state MARK beside the state WORD, so
 * the connection is legible in greyscale. (The review queue used to ride row 2's trailing edge; it left
 * with the P2P review surface, demoted 08-16 and retired 2026-10.)
 *
 * Help and Settings moved into the overflow: they are doorways to specialist surfaces, and as a leading
 * text band they competed with the machine state and the work below it.
 *
 * ONE implementation, shared by [DirectoryScreen] and its connecting skeleton, so the skeleton → list swap
 * can never shift the geometry. [body] is the rest of the screen — the header owns the column so the
 * overflow can be an ordinary in-tree overlay above it, the same grammar [PocketSheet] already uses.
 */
@Composable
private fun ProjectsHeader(
    title: String,
    phase: ConnPhase,
    machine: String?,
    fleetWaiting: Int,
    updateAvailable: Boolean,
    onOpenComputers: () -> Unit,
    onHelp: () -> Unit,
    onSettings: () -> Unit,
    onMemos: (() -> Unit)? = null,
    // ── inline search (issue #260) ──
    // The always-on filter field is gone from under the header: it cost a permanent row for a control most
    // sessions never touch, and the list is what the screen is for. It lives here now as a 48dp icon that
    // EXPANDS IN PLACE over the title row — search is a mode of this screen, not a second surface.
    searchOpen: Boolean = false,
    searchEnabled: Boolean = true,
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onCloseSearch: () -> Unit = {},
    // ── the wait, told once (issue #261) ──
    // While the directory list is still on its way, this line IS the whole wait narrative: it names the
    // computer being read rather than reporting the transport ("connecting…"), and nothing under the rows
    // repeats it. It also withholds Review — a queue whose count this machine has not reported yet.
    waitingForProjects: Boolean = false,
    projects: Boolean = false,
    onSwitchPage: (() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    val recovery = connRecovery(phase)
    val state = stringResource(
        when (phase) {
            ConnPhase.Ready -> Res.string.ses_conn_online
            ConnPhase.Connecting -> Res.string.ses_conn_connecting
            ConnPhase.Reconnecting -> Res.string.proj_state_reconnecting
            else -> Res.string.ses_conn_offline
        },
    )
    val machineName = machine?.takeIf { it.isNotBlank() }
    val stateLine = when {
        !waitingForProjects -> machineName?.let { stringResource(Res.string.proj_machine_line, it, state) } ?: state
        machineName != null -> stringResource(Res.string.proj_loading_on_machine, machineName)
        else -> stringResource(Res.string.proj_loading_projects)
    }
    var menuOpen by remember { mutableStateOf(false) }
    var titleRowPx by remember { mutableStateOf(0) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = Metric.gutter).padding(top = Metric.gapS)) {
                // ── row 1: the screen's name, and the page-level controls it leaves room for ──
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Metric.touch).onSizeChanged { titleRowPx = it.height },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (searchOpen) {
                        // the field takes the whole row: while searching, the list below IS the answer, so
                        // nothing else on this row can compete for the space
                        HeaderSearchField(query, onQueryChange, Modifier.weight(1f), projects)
                        Spacer(Modifier.width(Metric.gapS))
                        Text(
                            stringResource(Res.string.proj_search_cancel), color = Tok.accent, style = TypeRole.action,
                            maxLines = 1,
                            modifier = Modifier.heightIn(min = Metric.touch).clip(RoundedCornerShape(Metric.radiusS))
                                .clickable(role = Role.Button, onClick = onCloseSearch)
                                .padding(horizontal = Metric.gapS)
                                .wrapContentHeight(Alignment.CenterVertically),
                        )
                        return@Row
                    }
                    Text(
                        title, color = Tok.tx, style = TypeRole.screenTitle,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    HeaderIconAction(
                        Icons.Rounded.Search, stringResource(if (projects) Res.string.proj_search else Res.string.home_search),
                        enabled = searchEnabled, onClick = onOpenSearch,
                    )
                    HeaderIconAction(
                        Icons.Outlined.Computer, stringResource(Res.string.proj_open_computers),
                        onClick = onOpenComputers,
                    ) {
                        // the fleet's real waiting count rides its own doorway: one number, one target
                        if (fleetWaiting > 0) dev.ccpocket.app.ui.fleet.AttentionBadge(
                            fleetWaiting, Modifier.align(Alignment.TopEnd).padding(top = 4.dp),
                        )
                    }
                    HeaderIconAction(
                        Icons.Rounded.MoreHoriz, stringResource(Res.string.proj_more),
                        expanded = menuOpen, onClick = { menuOpen = !menuOpen },
                    ) {
                        // issue #200: the version nudge rides the entry to Settings, where the update
                        // instructions live. A DOT, not the review diamond — "there is an update" and
                        // "somebody is waiting" are different facts; the menu row below spells this one out.
                        if (updateAvailable) Box(
                            Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp)
                                .size(8.dp).clip(CircleShape).background(Tok.accent),
                        )
                    }
                }
                // ── row 2: the written machine state ──
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(bottom = Metric.gapXs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val markAlpha = if (waitingForProjects) breathingAlpha(0) else 1f
                    Box(
                        Modifier.height(with(LocalDensity.current) { TypeRole.preview.lineHeight.toDp() })
                            .graphicsLayer { alpha = markAlpha },
                        contentAlignment = Alignment.Center,
                    ) { StateMarkGlyph(recovery.mark, stateColor(recovery.tone)) }
                    Spacer(Modifier.width(Metric.gapS))
                    Text(
                        stateLine, modifier = Modifier.weight(1f),
                        color = Tok.tx2, fontSize = 13.sp, style = tightCenter(13.sp),
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    if (!searchOpen && onSwitchPage != null) {
                        Row(
                            Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
                                .clickable(role = Role.Button, onClick = onSwitchPage).padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            if (!projects) Icon(Icons.Outlined.Folder, null, tint = Tok.accent, modifier = Modifier.size(16.dp))
                            Text(stringResource(if (projects) Res.string.sessions_title else Res.string.dir_projects),
                                fontSize = 14.sp, style = tightCenter(14.sp), color = Tok.accent, fontWeight = FontWeight.Medium)
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Tok.accent, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            body()
        }
        if (menuOpen) ProjectsOverflowMenu(
            below = Metric.gapS + with(LocalDensity.current) { titleRowPx.toDp() },
            updateAvailable = updateAvailable,
            onHelp = { menuOpen = false; onHelp() },
            onSettings = { menuOpen = false; onSettings() },
            onDismiss = { menuOpen = false },
            onMemos = onMemos?.let { open -> { menuOpen = false; open() } },
        )
    }
}

/** A 48 dp page-level control in the header: an icon, its localized name, and room for one real mark.
 *  [enabled] = false keeps the control's BOX (the connecting skeleton must place the same geometry the
 *  loaded list does — EntryFlowUiTest pins exactly that) while making it inert and dimmed. */
@Composable
private fun HeaderIconAction(
    icon: ImageVector,
    label: String,
    expanded: Boolean? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    badge: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        Modifier.size(Metric.touch).clip(RoundedCornerShape(Metric.radiusS))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            // a disclosure announces whether it is already open, so a screen reader is never told to
            // "activate" a menu that is on screen in front of it
            .semantics { if (expanded == true) collapse { onClick(); true } else if (expanded == false) expand { onClick(); true } },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = if (enabled) Tok.tx2 else Tok.muted, modifier = Modifier.size(21.dp))
        badge()
    }
}

/**
 * The expanded search field (issue #260) — the title row, in its other mode.
 *
 * It lands focused, because expanding it IS the request to type; the caller clears the query when it
 * collapses, so leaving search can never strand the list under a filter nobody can see.
 */
@Composable
private fun HeaderSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier, projects: Boolean) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val shape = RoundedCornerShape(11.dp)
    Row(
        modifier.heightIn(min = 44.dp).clip(shape).background(Tok.surface)
            .border(Metric.hairline, Tok.accent, shape)
            .padding(horizontal = Metric.gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = Tok.tx2, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(9.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(stringResource(if (projects) Res.string.filter_hint else Res.string.home_search_hint), color = Tok.muted, style = TypeRole.preview, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TypeRole.preview.copy(color = Tok.tx),
                cursorBrush = SolidColor(Tok.accent),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("projects-search"),
            )
        }
    }
}

/**
 * The overflow: Help and Settings, one tap under the title row.
 *
 * A low container — hairline and raised fill, no glass and no card stack — with 48 dp rows that grow with
 * their labels. Opening it decides nothing: an outside tap anywhere, a second tap on the trigger, system
 * back, or choosing a row all close it.
 */
@Composable
private fun ProjectsOverflowMenu(
    below: Dp,
    updateAvailable: Boolean,
    onHelp: () -> Unit,
    onSettings: () -> Unit,
    onDismiss: () -> Unit,
    // voice memo → tasks: present only while the experimental switch is on (null = no row at all)
    onMemos: (() -> Unit)? = null,
) {
    dev.ccpocket.app.SystemBackHandler(enabled = true) { onDismiss() }
    val shape = RoundedCornerShape(Metric.radius)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDismiss() } })
        Column(
            Modifier.align(Alignment.TopEnd).padding(top = below, end = Metric.gap)
                .widthIn(min = 196.dp, max = 280.dp)
                .clip(shape).background(Tok.raised).border(Metric.hairline, Tok.hair, shape),
        ) {
            if (onMemos != null) {
                OverflowMenuRow(
                    stringResource(Res.string.memo_host_menu_entry),
                    note = stringResource(Res.string.memo_host_menu_experimental),
                    onClick = onMemos,
                )
                Hairline()
            }
            OverflowMenuRow(stringResource(Res.string.proj_help), onClick = onHelp)
            Hairline()
            // the version nudge is repeated here in WORDS — the dot on the trigger only points at it
            OverflowMenuRow(
                stringResource(Res.string.proj_settings),
                note = stringResource(Res.string.update_available).takeIf { updateAvailable },
                onClick = onSettings,
            )
        }
    }
}

@Composable
private fun OverflowMenuRow(label: String, note: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Metric.touch)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Metric.gapL, vertical = Metric.gapS),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Tok.tx, style = TypeRole.body.merge(tightCenter(TypeRole.body.fontSize)), modifier = Modifier.weight(1f))
        if (note != null) {
            Spacer(Modifier.width(Metric.gapS))
            Box(Modifier.size(7.dp).clip(CircleShape).background(Tok.accent))
            Spacer(Modifier.width(6.dp))
            Text(note, color = Tok.tx2, style = TypeRole.caption.merge(tightCenter(TypeRole.caption.fontSize)))
        }
    }
}

/**
 * The new-task FAB (issue #260) — the Projects screen's one and only way to start work.
 *
 * A filled 56 dp accent circle: deliberately the loudest thing on the screen, because everything else here
 * is a way back INTO existing work and this is the way to make new work. It is the only control on Projects
 * that is accent-filled, so "create" is never confused with "resume".
 *
 * The scrim it sits on is drawn by the caller (it has to span the whole frame, not just this circle).
 */
@Composable
private fun NewTaskFab(onClick: () -> Unit) {
    val label = stringResource(Res.string.new_task)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        Modifier.size(56.dp)
            // lifts the circle off the rows it overlaps — the shadow, not a border, is what separates it
            .shadow(10.dp, CircleShape, ambientColor = Tok.accent, spotColor = Tok.accent)
            .clip(CircleShape)
            .background(if (pressed) Tok.accentPressed else Tok.accent)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag("new-task-fab"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Add, null, tint = Tok.base, modifier = Modifier.size(26.dp))
    }
}

// The standalone "open any folder" ROW is gone from Projects (issue #260). Its capability did not go with
// it: the new-task sheet's project picker pins "Browse other folders…" to its bottom and triggers the very
// same [openFolderEntry] flow, and the empty-list state (#250) keeps its own anchor — with no projects, that
// is still the action that ends the state. What the row cost was a permanent band of chrome above the list
// for a doorway that belongs INSIDE the moment you are choosing a project.

/**
 * The wait, and the landing (issue #261) — transcribed from the design's board H
 * (`docs/design/claude-design-handoff/fast-start-260/README.md`).
 *
 * Two decisions are worth keeping stated, because both are easy to "improve" back into what they replaced:
 *  · the skeleton BREATHES (alpha), it does not sweep. A shimmer sweep on a mono/rectangle skeleton reads
 *    as a second material laid over the surface; a breath is the SAME fill the loaded list already uses.
 *  · rows are staggered by [STAGGER_MS]. In phase they read as a broken screen; out of phase they read as
 *    a list arriving.
 */
private object LoadingMotion {
    /** Five, matching the design board — and the count the landing reveal staggers before it stops. */
    const val ROWS = 5
    const val STAGGER_MS = 90
    /** `fsbreathe 1.4s ease-in-out infinite`, i.e. half a cycle per leg with [RepeatMode.Reverse]. */
    const val BREATHE_HALF_MS = 700
    const val BREATHE_MIN = 0.34f
    const val BREATHE_MAX = 0.72f
    /** `fsland 220ms cubic-bezier(.2,0,0,1)` — opacity 0→1 with a 3 dp lift. */
    const val LAND_MS = 220
    /** The skeleton's own exit, over the list that has already landed underneath it. */
    const val SKELETON_FADE_MS = 180
    val LIFT = 3.dp
    /** CSS `ease-in-out`. */
    val breathe = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
    val land = CubicBezierEasing(0.2f, 0f, 0f, 1f)
}

/**
 * "The system is set to reduce motion."
 *
 * Compose Multiplatform exposes no common accessibility signal for this (there is no `LocalAccessibility`
 * carrying it, and the platform APIs behind it — `UIAccessibility.isReduceMotionEnabled`,
 * `Settings.Global.ANIMATOR_DURATION_SCALE` — are not surfaced to common code by the framework). Rather than
 * guess per platform inside this screen, the switch is a composition local with a conservative default:
 * provide `true` at the app root once a platform probe exists (an `expect fun systemReducesMotion()`), and
 * everything below degrades in one place. `true` ⇒ no breathing, no stagger, no lift: an instant swap.
 */
internal val LocalReduceMotion = staticCompositionLocalOf { false }

/**
 * The one-shot gate for the landing reveal: the project list animates in the FIRST time it reaches the
 * screen and never again, so a pull-to-refresh — or coming back to Projects from a session — does not
 * replay an entrance for a list that was already there.
 *
 * Held by [ConnectionGate] (which outlives the skeleton→list swap) and read through [LocalProjectsLanding].
 */
internal class ProjectsLandingGate {
    private var armed = false
    private var spent = false

    /** A skeleton is on screen: what replaces it is a LANDING. Until this is said, the list is simply
     *  there (a cached list on open, a screenshot, the desktop shell) and an entrance would be a flicker
     *  on a screen nobody was waiting on. */
    fun arm() { armed = true }

    /** True at most once per gate — and never when motion is reduced (the claim is still spent, so the
     *  answer does not flip to `true` later just because the setting changed mid-flight). */
    fun claimFirstLanding(reduceMotion: Boolean = false): Boolean {
        val play = armed && !spent && !reduceMotion
        spent = true
        return play
    }

    private val rowPlayed = BooleanArray(LoadingMotion.ROWS)

    /** One-shot PER ROW, held here rather than in the item composition: LazyColumn disposes items that
     *  scroll away, so state remembered inside them restarts from zero on the way back — which replayed
     *  the reveal (alpha 0 + stagger delay) every time the top rows re-entered the viewport. A claim that
     *  outlives the item makes the reveal literally once (owner-reported flicker, issue #261 follow-up). */
    fun claimRow(index: Int): Boolean {
        if (index !in rowPlayed.indices || rowPlayed[index]) return false
        rowPlayed[index] = true
        return true
    }
}

internal val LocalProjectsLanding = staticCompositionLocalOf { ProjectsLandingGate() }

/** Connect/switch placeholder: the REAL Projects header over breathing rows shaped like project rows — so
 *  landing on a machine only swaps skeleton→list, instead of flashing a differently-shaped screen first.
 *  It claims nothing, and it says so ONCE: the header's own state line ("Reading projects on <computer>…")
 *  is the whole wait narrative, which is why nothing is written under the rows and why Review — a count
 *  this machine has not reported yet — is not offered until the list lands. The header's other controls are
 *  REAL here: waiting for a directory list is no reason to lose the way back to the computers or to Help. */
@Composable
internal fun DirectorySkeleton( // internal: EntryFlowUiTest pins its header against the Ready list's
    repo: PocketRepository,
    onOpenComputers: () -> Unit = {},
) {
    var showHelp by remember { mutableStateOf(false) }
    if (showHelp) { NavBarPadded { HelpCenterScreen(HelpEntryPoint.PROJECTS, onBack = { showHelp = false }) }; return }
    var showSettings by remember { mutableStateOf(false) }
    if (showSettings) { NavBarPadded { SettingsScreen(repo, onBack = { showSettings = false }) }; return }
    var showQuota by remember { mutableStateOf(false) }
    ProjectsHeader(
        title = stringResource(Res.string.sessions_title),
        phase = repo.phase.value,
        machine = repo.paired.value?.displayName(),
        // this machine has told us NOTHING yet: the label without a count, rather than a stale number
        fleetWaiting = 0,
        updateAvailable = repo.versionStatus.value.anyBehind, // a local fact — true with or without a link
        onOpenComputers = onOpenComputers,
        onHelp = { showHelp = true },
        onSettings = { showSettings = true },
        // the search control keeps its BOX here so skeleton → list never shifts the header (EntryFlowUiTest
        // pins exactly that), but it is inert: there is no list yet for a filter to act on
        searchEnabled = false,
        waitingForProjects = true,
    ) {
        // the list's own geometry: same gutter, same 6 dp between rows — the swap moves nothing.
        // weight, not fillMaxSize, for the same reason as the real list below: the docked strip needs
        // its height back. Identical measurement while the strip is absent.
        Column(
            Modifier.testTag("dir-skeleton").fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SkeletonSectionLabel()
            repeat(LoadingMotion.ROWS) { i -> SkeletonSessionRow(i) }
        }
        // the skeleton carries the strip too: on a RECONNECT the previous link's snapshot is already in
        // hand, and a strip that only appeared once the list landed would be exactly the skeleton→list
        // shift this header is built to avoid (EntryFlowUiTest pins it)
        QuotaStrip(repo) { showQuota = true }
    }
    // AFTER the header content, so the sheet paints over everything the skeleton drew (z-order bug
    // otherwise: composed first = painted under). AnimatedVisibility's scope stacks these two like a Box.
    if (showQuota) QuotaSheet(repo) { showQuota = false }
}

/** The breath, phase-shifted by [LoadingMotion.STAGGER_MS] per row. Flat (no animation at all, at the
 *  midpoint of the range) when motion is reduced — a still skeleton is a skeleton, not a broken one. */
@Composable
private fun breathingAlpha(index: Int): Float {
    if (LocalReduceMotion.current) return (LoadingMotion.BREATHE_MIN + LoadingMotion.BREATHE_MAX) / 2f
    val alpha by rememberInfiniteTransition(label = "skeletonBreathe").animateFloat(
        initialValue = LoadingMotion.BREATHE_MIN,
        targetValue = LoadingMotion.BREATHE_MAX,
        animationSpec = infiniteRepeatable(
            animation = tween(LoadingMotion.BREATHE_HALF_MS, easing = LoadingMotion.breathe),
            repeatMode = RepeatMode.Reverse,
            initialStartOffset = StartOffset(index * LoadingMotion.STAGGER_MS),
        ),
        label = "skeletonBreatheRow$index",
    )
    return alpha
}

/** The placeholder for the first section label the list will print (it always prints one — the view
 *  toggle rides it), so the rows below start where the real rows start. */
@Composable
private fun SkeletonSectionLabel() {
    val alpha = breathingAlpha(0)
    Box(
        Modifier.testTag("skeleton-label").heightIn(min = 44.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.height(9.dp).width(62.dp).clip(RoundedCornerShape(3.dp)).graphicsLayer { this.alpha = alpha }.background(Tok.hair))
    }
}

/** Match the title, final message and metadata row of a normal conversation. */
@Composable
private fun SkeletonSessionRow(index: Int) {
    val alpha = breathingAlpha(index)
    Column(
        Modifier.testTag("skeleton-row").fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .graphicsLayer { this.alpha = alpha }.background(Tok.surface)
            .padding(start = 13.dp, top = 12.dp, end = 6.dp),
    ) {
        Box(Modifier.height(17.dp), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.height(14.dp).fillMaxWidth(SKELETON_TITLE_W[index % SKELETON_TITLE_W.size])
                .clip(RoundedCornerShape(4.dp)).background(Tok.hair))
        }
        Box(Modifier.padding(top = 5.dp).height(19.dp), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.height(11.dp).fillMaxWidth(SKELETON_PATH_W[index % SKELETON_PATH_W.size])
                .clip(RoundedCornerShape(3.dp)).background(Tok.raised))
        }
        Box(Modifier.height(40.dp), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.height(9.dp).fillMaxWidth(.35f).clip(RoundedCornerShape(3.dp)).background(Tok.raised))
        }
    }
}

private val SKELETON_TITLE_W = listOf(0.54f, 0.43f, 0.61f, 0.38f, 0.50f)
private val SKELETON_PATH_W = listOf(0.76f, 0.64f, 0.82f, 0.58f, 0.71f)

/**
 * The landing (issue #261): the real row fades in over 220 ms with a 3 dp lift, on the SAME 90 ms stagger
 * the skeleton was breathing on, while the skeleton fades out above it — an in-place change of clothes, not
 * a screen transition. Rows past the skeleton's five, and every later composition (scrolling, refresh), get
 * the row unwrapped: an entrance animation on a row that scrolls into view months later is a glitch.
 */
@Composable
private fun LandingReveal(index: Int, play: Boolean, content: @Composable () -> Unit) {
    if (!play || index >= LoadingMotion.ROWS) { content(); return }
    // Claimed from the GATE, not remembered here: this composable lives inside a LazyColumn item, and an
    // item scrolled away is disposed — local state would restart the animation on every return trip.
    val gate = LocalProjectsLanding.current
    val playThis = remember { gate.claimRow(index) }
    if (!playThis) { content(); return }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            1f,
            tween(LoadingMotion.LAND_MS, delayMillis = index * LoadingMotion.STAGGER_MS, easing = LoadingMotion.land),
        )
    }
    val lift = with(LocalDensity.current) { LoadingMotion.LIFT.toPx() }
    // a draw-time transform only: the row occupies its final space from the first frame, so nothing reflows
    Box(
        Modifier.graphicsLayer {
            alpha = progress.value
            translationY = lift * (1f - progress.value)
        },
    ) { content() }
}

/**
 * Real empty-list state — connected, but the computer has no projects to report yet (not a blank screen).
 *
 * It carries the open-folder doorway, not just Refresh (#250): with nothing in the list, "open a folder" is
 * the action that ends this state, and refreshing an empty computer forever is the dead end it replaced.
 */
@Composable
private fun EmptyDirectories(onRefresh: () -> Unit, onOpenFolder: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(Res.string.dir_empty_title), color = Tok.tx, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(Res.string.dir_empty_body), color = Tok.tx2, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 19.sp)
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onOpenFolder) { Text(stringResource(Res.string.proj_open_any)) }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onRefresh) { Text(stringResource(Res.string.dir_refresh)) }
    }
}

/**
 * The agent filter — not a search term — emptied the list (issue #250).
 *
 * The old screen sent this case to [NoMatches], which read «No projects match ""» and offered a Clear
 * filter button wired to the (empty) query: a button that did nothing, blaming a search nobody ran. Here
 * the cause is named and the button clears the thing that is actually hiding the rows.
 */
@Composable
private fun NoAgentMatches(filter: Set<AgentKind>, onClear: () -> Unit, onOpenFolder: () -> Unit) {
    val shown = remember(filter) { AGENT_DISPLAY_ORDER.filter { it in filter } }
    val names = remember(shown) { shown.joinToString(" · ") { agentName(it) } }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = Metric.gutter).padding(top = 32.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Metric.gapS)) {
            StateMarkGlyph(StateMark.RING, Tok.muted)
            Text(
                stringResource(Res.string.proj_agent_filtered_title), color = Tok.tx, style = TypeRole.rowTitle,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            stringResource(Res.string.proj_agent_filtered_body, names), color = Tok.tx2, style = TypeRole.preview,
            modifier = Modifier.padding(top = Metric.gapS),
        )
        EntrySecondaryButton(stringResource(Res.string.proj_clear_agent_filter), Modifier.padding(top = Metric.gapL), onClick = onClear)
        EntrySecondaryButton(stringResource(Res.string.proj_open_any), Modifier.padding(top = Metric.gap), onClick = onOpenFolder)
    }
}

/**
 * No project matched the filter. Not an illustration: it names the query, says what was actually searched,
 * and offers the only two things that can help — clear the filter, or take the one open-folder doorway.
 */
@Composable
private fun NoMatches(query: String, onClear: () -> Unit, onOpenFolder: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = Metric.gutter).padding(top = 32.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Metric.gapS)) {
            StateMarkGlyph(StateMark.RING, Tok.muted)
            Text(
                stringResource(Res.string.proj_no_match_title, query), color = Tok.tx, style = TypeRole.rowTitle,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            stringResource(Res.string.proj_no_match_body), color = Tok.tx2, style = TypeRole.preview,
            modifier = Modifier.padding(top = Metric.gapS),
        )
        EntrySecondaryButton(stringResource(Res.string.proj_clear_filter), Modifier.padding(top = Metric.gapL), onClick = onClear)
        EntrySecondaryButton(stringResource(Res.string.proj_open_any), Modifier.padding(top = Metric.gap), onClick = onOpenFolder)
    }
}

/** Disconnected, with at least one bound computer: the device picker. Tap one to connect, or add another. */
@Composable
private fun ConnectScreen(repo: PocketRepository) = ComputersSurface(
    repo,
    onSwitch = { repo.switchDaemon(it) },
    onAdd = { repo.beginAddDevice() },
)

/** The two bottom clearances [DirectoryScreen]'s overlays sit on — see [bottomLifts]. */
internal data class BottomLifts(val scrim: Dp, val controls: Dp)

/**
 * Where the project list's two bottom overlays stop, given the docked [QuotaStrip]'s measured height and
 * the nav-bar/home-indicator inset. They are NOT the same number, and issue #339 is what happens when
 * they are.
 *
 * The FAB stack is a CONTROL: it may never sit under the home indicator, so it clears whichever band is
 * taller — the strip's when there is a snapshot, the bare inset when there is not (that clearance was the
 * root's whole-tree systemBars padding before the bottom went edge-to-edge).
 *
 * The scrim is a FADE INTO whatever owns the bottom edge, so it must REACH that owner: the strip's top
 * when one is docked, the physical edge when the strip is absent. Lifting it by the bare inset in the
 * strip-less state left its opaque end hanging a home-indicator's height above the edge — a hard-edged
 * empty black band with list rows still scrolling visibly underneath it, which is exactly the "empty
 * black bar where the allowance strip should be" of #339. A strip that IS docked always measures at
 * least its own inset (the inset lives inside its 48dp minimum), so with a snapshot in hand both lifts
 * are the strip's height and nothing about the docked form moves.
 */
internal fun bottomLifts(stripHeight: Dp, navInset: Dp) =
    BottomLifts(scrim = stripHeight, controls = maxOf(stripHeight, navInset))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DirectoryScreen( // internal: the Entry Flow hierarchy is asserted by EntryFlowUiTest (demo mode)
    repo: PocketRepository,
    onOpenFleet: () -> Unit = {},
    onOpenInbox: () -> Unit = {},
    projectPage: MutableState<Boolean> = remember(repo, repo.paired.value?.accountId) { mutableStateOf(false) },
) {
    var projects by projectPage
    // Search is a MODE of this screen now (issue #260): the field lives in the title row while it is open,
    // and collapsing it clears the query — so the filtered-empty state can only ever be reached from a
    // search that is visibly on screen, never inherited from a field nobody can see. The transitions live
    // in [ProjectSearch] so that invariant is pinned without a screen.
    var search by remember(projects, repo.paired.value?.accountId) { mutableStateOf(ProjectSearch()) }
    val query = search.query
    var showHelp by remember { mutableStateOf(false) }
    if (showHelp) {
        NavBarPadded { HelpCenterScreen(HelpEntryPoint.PROJECTS, onBack = { showHelp = false }) }
        return
    }
    var showSettings by remember { mutableStateOf(false) }
    if (showSettings) { NavBarPadded { SettingsScreen(repo, onBack = { showSettings = false }) }; return } // full-screen, replaces this screen
    // The docked strip opens this sheet. Rendered at the overlay END of the screen's Box (with the other
    // sheets), NOT here — composed this early it painted UNDER the FAB stack/scrim (same z-order bug as
    // the strip itself).
    var showQuota by remember { mutableStateOf(false) }
    // Pull-to-refresh remains available here; the app-level foreground poll keeps the same directory
    // truth fresh while Projects, Sessions, Chat, Settings, or an overlay is mounted (#239).

    // The landing reveal, claimed ONCE (issue #261): the first list to reach the screen animates in behind
    // the fading skeleton; every later visit — and every refresh of this one — gets the rows unwrapped.
    val reduceMotion = LocalReduceMotion.current
    val landingGate = LocalProjectsLanding.current
    val landing = remember { landingGate.claimFirstLanding(reduceMotion) }

    val tree = repo.treeView.value
    val dirsSnapshot = repo.directories.toList()
    val agentFilter = repo.agentFilter.value
    val visibleDirs = remember(dirsSnapshot, agentFilter) { filterDirectoriesByAgent(dirsSnapshot, agentFilter) }
    val root = remember(visibleDirs) { treeRoot(visibleDirs) }
    val browse = repo.browsePath.value
    // a browse path the daemon no longer has (dirs changed) falls back to root
    val base = remember(visibleDirs, browse, root) {
        browse?.takeIf { b -> visibleDirs.any { it.path == b || it.path.startsWith(b + sepOf(b)) } } ?: root // sep-aware: a Windows daemon's paths use '\' (issue #19/#22 — tree drill-in)
    }
    val treeMode = projects && tree && query.isBlank() // filtering or flat mode both render the flat grouped list

    val projectsLabel = stringResource(Res.string.dir_projects)
    val pinnedLabel = stringResource(Res.string.dir_pinned)
    val currentProjectLabel = stringResource(Res.string.dir_current_project)
    // Tree drill-down stays local to Projects.
    val headerTitle = when {
        !projects -> stringResource(Res.string.sessions_title)
        treeMode && base != root -> crumbs(base).lastOrNull() ?: projectsLabel
        else -> projectsLabel
    }
    val requests = repo.fleetAttention()
    val attention = requests.filter { it.current }.map { e ->
        SessionAttention(e.sessionId, e.workdir, isQuestion = repo.attentionAsk(e)?.isQuestion == true)
    }
    val history = if (projects) null else repo.homeHistory
    val overview = projectOverview(
        visibleDirs, repo.pinnedPaths, query, attention, repo.unseenSessions.value,
        choices = repo.sessionChoices, agents = agentFilter, home = if (projects) emptyMap() else repo.homeSessions,
        hidden = history?.hidden.orEmpty(), possible = repo::possibleQuestion,
    )
    dev.ccpocket.app.SystemBackHandler(
        enabled = (search.open || projects) && repo.convoId.value == null,
    ) {
        if (search.open) search = search.collapsed() else projects = false
    }
    val pinned = overview.pinned
    // at the root, also surface projects OUTSIDE it (other drives / off-home) as plain leaves
    val treeRows = remember(visibleDirs, base, root) { buildTree(visibleDirs, base, includeOrphans = base == root) }
    // when drilled into a folder that is itself a project, buildTree leads with its own leaf — split it out
    // as the "current project" row (the rest are its subfolders). Computed once here, not per recomposition.
    val currentLeaf = remember(treeRows, base, root) {
        (treeRows.firstOrNull() as? TreeRow.Leaf)?.takeIf { base != root && it.entry.path == base }
    }
    val childRows = remember(treeRows, currentLeaf) { if (currentLeaf != null) treeRows.drop(1) else treeRows }
    // long-press a project → a small sheet to pin/unpin it
    var sessionAction by remember(repo.paired.value?.accountId) { mutableStateOf<ProjectSession?>(null) }
    var actionTarget by remember { mutableStateOf<DirectoryEntry?>(null) }
    // "+" → type an arbitrary path to start a session in a folder with no prior history (issue #7)
    var showNewPath by remember { mutableStateOf(false) }
    var newPathTarget by remember { mutableStateOf<String?>(null) }
    // "open a project folder" browser (issue #152): the "+" entries land here
    var showDirPicker by remember { mutableStateOf(false) }
    val openFolderEntry = { showDirPicker = true }
    // the FAB's sheet (issue #260) — the screen's one new-task entry
    var showNewTask by remember { mutableStateOf(false) }
    // The docked allowance strip's measured height. The bottom overlays (FAB scrim, FAB stack, archive
    // toast) are aligned to the WHOLE screen's bottom edge, which is the strip's row once a snapshot is
    // in hand — without this lift the opaque end of the scrim paints straight over the strip (the phone
    // bug: skeleton showed it, the landed list "swallowed" it). 0 when the strip is absent, so the
    // no-snapshot layout stays pixel-identical.
    var quotaStripPx by remember { mutableStateOf(0) }
    val lifts = bottomLifts(
        stripHeight = with(LocalDensity.current) { quotaStripPx.toDp() },
        navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    )

    // typing in the filter then scrolling the list dismisses the keyboard (fires once per scroll gesture)
    val focus = LocalFocusManager.current
    val homeScroll = rememberLazyListState()
    val projectScroll = rememberLazyListState()
    val listState = if (projects) projectScroll else homeScroll
    val count = overview.sessions.size
    // Older local shortcuts may already sit below the last downloaded row. Fetch at the
    // history boundary so the next page doesn't land above the reader. A filter with no
    // matching history keeps looking, even when there are pinned or cached matches.
    val pageEnd = if (history?.cursor == null) 0 else overview.sessions.indexOfLast {
        it.pin == 0L && it.key in history.rows
    } + 1
    LaunchedEffect(history?.canLoad, history?.cursor, history?.failed, pageEnd, count, query, agentFilter) {
        if (history == null || !history.canLoad || history.failed) return@LaunchedEffect
        if (pageEnd > 0) {
            snapshotFlow {
                val layout = homeScroll.layoutInfo
                layout.totalItemsCount >= count && (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) >= pageEnd - 5
            }.first { it }
        }
        repo.loadHomeHistory()
    }
    val firstKey = overview.sessions.firstOrNull()?.key
    // Keys preserve a reader's position further down. At the top, show newly promoted rows
    // instead of letting LazyColumn follow the previous first key down the list.
    val wasAtTop by remember(homeScroll) {
        androidx.compose.runtime.derivedStateOf {
            homeScroll.firstVisibleItemIndex == 0 && homeScroll.firstVisibleItemScrollOffset == 0
        }
    }
    LaunchedEffect(firstKey, projects) {
        if (!projects && wasAtTop && !homeScroll.isScrollInProgress) homeScroll.scrollToItem(0)
    }
    LaunchedEffect(query) { if (query.isNotEmpty()) listState.scrollToItem(0) }
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) focus.clearFocus() }
    val approvalCount = requests.size
    val approvalsRefreshing = repo.fleetMachines().any { it.pending > 0 && it.status != MachineStatus.ONLINE }
    // Bottom clearance is now the sum of two stacked controls: the approval pill (when anything waits) and
    // the new-task FAB. Without this the last project row sits UNDER the FAB and its gradient — reachable
    // only by over-scrolling, which on a short list is not possible at all.
    val fabClearance = 92.dp
    val approvalClearance = (if (approvalCount > 0) 72.dp else 0.dp) + fabClearance

    Box(Modifier.fillMaxSize()) {
    // ── the header (Master v2): title + Computers/overflow, then the machine state ──
    // The machine line is no longer its own tap target: the Computers control beside the title is THE
    // fleet doorway now, and it carries the same real waiting count the old chevron did.
    ProjectsHeader(
        title = headerTitle,
        projects = projects,
        onSwitchPage = { projects = !projects },
        phase = repo.phase.value,
        machine = repo.paired.value?.displayName(),
        fleetWaiting = approvalCount,
        updateAvailable = repo.versionStatus.value.anyBehind,
        onOpenComputers = onOpenFleet,
        onHelp = { showHelp = true },
        onSettings = { showSettings = true },
        onMemos = if (repo.memoFeatureOn.value) ({ repo.openMemos() }) else null,
        searchOpen = search.open,
        query = query,
        onQueryChange = { search = search.typed(it) },
        onOpenSearch = { search = search.expanded() },
        onCloseSearch = { search = search.collapsed() },
    ) {
        // NOTE: the "was ready and dropped → keep the list under a slim warning" banner is NOT repeated
        // here. The root already renders exactly one Reconnecting strip above every content screen, and a
        // second copy on Projects would be the same sentence twice. Computer offline never reaches this
        // list outside Chat — ConnectionGate routes it to the recovery surface instead.
        // ── breadcrumb (tree, drilled below root) ──
        if (treeMode && base != root) {
            // labels + real drill targets anchored at root — a reconstruction from display labels broke
            // whenever root was deeper than one segment (common-prefix roots like /opt/x or C:\dev)
            val segs = remember(base, root) { crumbTargets(base, root) }
            Breadcrumb(
                segs.map { it.first },
                onUp = { repo.browsePath.value = segs.getOrNull(segs.size - 2)?.second?.takeIf { it != root } },
                onSegment = { i -> repo.browsePath.value = segs.getOrNull(i)?.second?.takeIf { it != root } },
            )
        }
        SessionsOpeningStrip(repo)
        // weight instead of fillMaxSize so the docked allowance strip below can claim its 48dp. With the
        // strip absent (no snapshot) this is the identical measurement: a lone weighted child in a Column
        // gets exactly the remaining height fillMaxSize was taking.
        PullToRefreshBox(isRefreshing = repo.refreshing.value, onRefresh = { repo.refreshDirectories() }, modifier = Modifier.fillMaxWidth().weight(1f)) {
            // #250: one classifier decides WHICH empty state, so no branch can print «matched ""» or offer a
            // button that clears a filter the user never set. `nothingToShow` keeps both old conditions.
            val nothingToShow = overview.projects.isEmpty()
            val emptyKind = dirEmptyKind(
                loaded = repo.directoriesLoaded.value,
                reportedCount = repo.directories.size,
                nothingToShow = nothingToShow,
                query = query,
                agentFiltered = !agentFilterIsAll(agentFilter),
            )
            when {
                !projects && overview.sessions.isEmpty() && history?.more != true -> Column(
                    Modifier.fillMaxSize().padding(30.dp), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val filtered = !agentFilterIsAll(agentFilter)
                    Text(stringResource(if (query.isNotBlank() || filtered) Res.string.home_no_match else Res.string.home_empty),
                        fontSize = 16.sp, color = Tok.tx, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(10.dp))
                    when {
                        query.isNotBlank() -> OutlinedButton({ search = search.collapsed() }) { Text(stringResource(Res.string.proj_search_cancel)) }
                        filtered -> OutlinedButton({ repo.clearAgentFilter() }) { Text(stringResource(Res.string.proj_clear_filter)) }
                        else -> {
                            Text(stringResource(Res.string.home_empty_hint), color = Tok.tx2, fontSize = 13.sp, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(16.dp))
                            OutlinedButton({ projects = true }) { Text(stringResource(Res.string.home_projects)) }
                        }
                    }
                }
                !projects -> LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp), state = homeScroll,
                    contentPadding = PaddingValues(bottom = approvalClearance),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(overview.sessions, key = { _, row -> row.key }) { i, row ->
                        LandingReveal(i, landing) {
                            HomeSessionCell(row, onOptions = { sessionAction = row }) {
                                val s = row.session
                                repo.openSession(row.project.path, s.sessionId, title = s.title, agent = s.agent)
                            }
                        }
                    }
                    if (history?.more == true) item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            if (history.failed) {
                                TextButton(onClick = repo::loadHomeHistory) {
                                    Text(stringResource(Res.string.home_history_retry), color = Tok.accent)
                                }
                            } else {
                                CircularProgressIndicator(Modifier.size(18.dp), color = Tok.accent, strokeWidth = 2.dp)
                            }
                        }
                    }
                }
                emptyKind == DirEmptyKind.NO_PROJECTS ->
                    EmptyDirectories({ repo.refreshDirectories() }, openFolderEntry)
                emptyKind == DirEmptyKind.AGENT_FILTERED ->
                    NoAgentMatches(agentFilter, onClear = { repo.clearAgentFilter() }, onOpenFolder = openFolderEntry)
                emptyKind == DirEmptyKind.NO_QUERY_MATCH ->
                    NoMatches(query, onClear = { search = search.collapsed() }, onOpenFolder = openFolderEntry)
                else -> LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    state = listState,
                    contentPadding = PaddingValues(bottom = approvalClearance),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // The view-mode toggle rides the FIRST section label (issue #260): it used to sit in the
                    // search row, which no longer exists. `firstLabel` is claimed at list-BUILD time (this
                    // lambda runs top-to-bottom on every rebuild), never from inside an item's composable —
                    // item bodies compose lazily and out of order, so a flag flipped there would land on
                    // whichever row scrolled into view first.
                    var toggleFree = true
                    fun claimToggle(): Boolean = toggleFree.also { toggleFree = false }
                    // the landing reveal's running order (issue #261) — claimed at list-BUILD time for the
                    // same reason the toggle is: an index taken inside an item body would follow scrolling,
                    // not the list, and the cascade would replay from wherever the eye happens to be
                    var revealSeq = 0
                    fun reveal(n: Int = 1): Int = revealSeq.also { revealSeq += n }
                    fun bareToggleIfNeeded() {
                        if (!claimToggle()) return
                        val at = reveal()
                        item { LandingReveal(at, landing) { SectionLabel(null, true, tree) { repo.setTreeView(!tree) } } }
                    }
                    if (!treeMode || base == root) {
                        fun heading(title: String) {
                            val withToggle = claimToggle()
                            val at = reveal()
                            item { LandingReveal(at, landing) { SectionLabel(title, withToggle, tree) { repo.setTreeView(!tree) } } }
                        }
                        fun projects(entries: List<DirectoryEntry>, prefix: String) {
                            val first = reveal(entries.size)
                            itemsIndexed(entries, key = { _, e -> prefix + e.path }) { i, e ->
                                LandingReveal(first + i, landing) {
                                    ProjectCell(repo, e, onLongPress = { actionTarget = e }, onNewSession = { newPathTarget = e.path })
                                }
                            }
                        }
                        if (pinned.isNotEmpty()) {
                            heading(pinnedLabel)
                            projects(pinned, "p:")
                        }
                        if (overview.projects.isNotEmpty() && pinned.isNotEmpty()) heading(projectsLabel)
                        if (!treeMode) {
                            bareToggleIfNeeded()
                            projects(overview.projects, "d:")
                            return@LazyColumn
                        }
                    }
                    // drilled into a folder that is itself a project → its own sessions lead as "current project"
                    if (currentLeaf != null) {
                        val withToggle = claimToggle()
                        val atLabel = reveal()
                        item { LandingReveal(atLabel, landing) { SectionLabel(currentProjectLabel, withToggle, tree) { repo.setTreeView(!tree) } } }
                        val atLeaf = reveal()
                        item(key = "cur:" + currentLeaf.entry.path) {
                            val e = currentLeaf.entry
                            LandingReveal(atLeaf, landing) {
                                LeafRow(e, pinned = repo.isPinned(e.path), onLongPress = { actionTarget = e }, onNewSession = { newPathTarget = e.path }) { repo.listSessions(e.path) }
                            }
                        }
                        val atTail = reveal()
                        item { LandingReveal(atTail, landing) { Label(projectsLabel) } }
                    }
                    // a root with neither pins nor live sessions prints no label at all — the toggle still
                    // needs a home, or the only way back to the flat list would be to pin something first
                    bareToggleIfNeeded()
                    val childBase = reveal(childRows.size)
                    itemsIndexed(childRows, key = { _, r -> when (r) { is TreeRow.Folder -> "f:" + r.path; is TreeRow.Leaf -> "l:" + r.entry.path } }) { i, r ->
                        LandingReveal(childBase + i, landing) {
                            when (r) {
                                is TreeRow.Folder -> {
                                    val proj = r.project
                                    FolderRow(
                                        name = r.name,
                                        project = proj,
                                        pinned = proj != null && repo.isPinned(proj.path),
                                        onLongPress = proj?.let { e -> { actionTarget = e } },
                                    ) { repo.browsePath.value = r.path }
                                }
                                is TreeRow.Leaf -> {
                                    val e = r.entry
                                    LeafRow(e, pinned = repo.isPinned(e.path), onLongPress = { actionTarget = e }, onNewSession = { newPathTarget = e.path }) { repo.listSessions(e.path) }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Direction B's docked strip: outside the scrolling list, permanent, zero height when there is
        // no snapshot. Last child of the header's Column, so it sits on the window's bottom edge.
        // Measured so the bottom overlays (scrim / FABs / toast) lift off it instead of painting over it.
        Box(Modifier.fillMaxWidth().onSizeChanged { quotaStripPx = it.height }) {
            QuotaStrip(repo) { showQuota = true }
        }
    }
        // ── the bottom-right stack: the approval pill above the new-task FAB ──
        // Both want the same corner. The FAB anchors it (it is always there and always means the same
        // thing); the pill stacks above, so a growing approval queue never displaces the primary action.
        // Hidden while searching: the field owns the screen then, and the list under it is the answer.
        if (!search.open) {
            // The scrim under the stack. Not decoration: the list scrolls beneath the FAB, and without it
            // the last row reads as struck through by the circle. Fading the rows out is also what says
            // there is more list down there. Untouchable, so it never steals a row's tap.
            // Shown ONLY while rows actually continue beneath (owner feedback on #260): at the end of the
            // list — and on a short list, always — nothing would be struck through, and the scrim stacked
            // on the 92dp clearance read as a dead band of wasted space.
            val scrimAlpha by animateFloatAsState(if (listState.canScrollForward) 1f else 0f, label = "fabScrim")
            if (scrimAlpha > 0f) Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = lifts.scrim).fillMaxWidth().height(96.dp)
                    .graphicsLayer { alpha = scrimAlpha }
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.62f to Tok.base, 1f to Tok.base)),
            )
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = Metric.gutter, bottom = Metric.gutter + lifts.controls),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(Metric.gap),
            ) {
                ApprovalQueueFab(count = approvalCount, refreshing = approvalsRefreshing, onClick = onOpenInbox)
                NewTaskFab { if (!repo.newTaskStarting.value) showNewTask = true }
            }
        }
        if (showNewTask) NewTaskSheet(
            repo = repo,
            dirs = visibleDirs,
            // the picker's pinned bottom row is the SAME doorway the removed standalone row used — one
            // implementation, reached from where the choice is actually being made
            onBrowseOther = { showNewTask = false; openFolderEntry() },
            onDismiss = { showNewTask = false; if (!repo.newTaskStarting.value) repo.newTaskError.value = null },
        )
        if (showQuota) QuotaSheet(repo) { showQuota = false }
        // Entering the new conversation needs no navigation call: the root router renders ChatScreen the
        // moment convoId lands, and the sheet closed on send — so a delivered prompt IS the chat opening.
        // The FAILURE direction is the one that needs wiring: nothing opened, so this screen is still here
        // and the sheet has to come back carrying the draft and one inline line saying what happened.
        LaunchedEffect(repo.newTaskError.value) { if (repo.newTaskError.value != null) showNewTask = true }
        sessionAction?.let { target ->
            val current = overview.sessions.firstOrNull { it.key == target.key }
            if (current != null) HomeSessionActions(repo, current) { sessionAction = null }
            else LaunchedEffect(target) { sessionAction = null }
        }
        actionTarget?.let { t -> ProjectActionsSheet(repo, t) { actionTarget = null } }
        if (showNewPath) NewPathSheet(
            // drilled into a folder → seed it as the parent so the user types only the new project's name (issue #7)
            parent = base.takeIf { it.length > 1 }, // seed the current location (root prefix or a drilled folder) so "type the rest of the path" is obvious (#32/#7)
            agent = repo.sessionDefaultAgent,
            mode = repo.defaultMode.value,
            onDismiss = { showNewPath = false },
            onOptions = { p -> showNewPath = false; newPathTarget = p },
        ) { p -> showNewPath = false; repo.openSession(p) } // one tap: start with the defaults right away
        // "open a project folder" (issue #152): browse the computer's home and start a session in ANY
        // existing directory — same two bottom actions as NewPathSheet (defaults chip → picker; primary →
        // open right away), and the manual sheet stays one tap away for off-home paths
        if (showDirPicker) DirectoryPickerSheet(
            repo,
            onDismiss = { showDirPicker = false },
            onTypePath = { showDirPicker = false; showNewPath = true },
            onOptions = { p -> showDirPicker = false; newPathTarget = p },
            onStart = { p -> showDirPicker = false; repo.openSession(p) },
        )
        // wants a different agent/mode for the new path → the standard picker, then open the session there
        newPathTarget?.let { path ->
            // the sheet's catalog is for the project being created in — never the still-open session's directory
            LaunchedEffect(path) { repo.fetchModels(AgentKind.CLAUDE, targetWorkdir = path) }
            StartSessionModeSheet(
                workdir = path,
                selected = repo.defaultMode.value,
                selectedNativeMode = repo.defaultPermissionMode.value,
                agent = repo.sessionDefaultAgent,
                computer = repo.paired.value?.displayName(),
                autoAvailable = repo.supportsPermissionMode(dev.ccpocket.protocol.CLAUDE_PERMISSION_MODE_AUTO),
                availableAgents = repo.availableAgents,
                modelsFor = { a -> repo.newSessionModelChoices(a) },
                defaultModelFor = { a -> repo.defaultModelFor(a) },
                modelsNoteFor = { a -> codexCatalogNote(a, repo.modelListFor(a)) },
                modelsStatusFor = { a -> codexCatalogStatus(a, repo.modelListFor(a), repo.agentModelsRefreshing[a] == true, repo.isModelListPreview(a)) },
                onRefreshModels = { a -> repo.refreshModels(a, targetWorkdir = path) },
                modePresetsFor = { a -> repo.modePresetsFor(a) },
                agentPresetsFor = { a -> repo.agentPresetsFor(a) },
                fullAccessConfirmed = repo.fullAccessConfirmed.value,
                onFullAccessConfirmed = repo::acknowledgeFullAccess,
                onAgentPicked = { a -> repo.fetchModels(a, targetWorkdir = path) },
                onPick = { m, a, native, model, preset ->
                    newPathTarget = null
                    repo.setDefaultAgent(a)
                    repo.openSession(
                        path, startMode = m, agent = a, startPermissionMode = native,
                        startModel = model, startAgentPreset = preset,
                    )
                },
                onDismiss = { newPathTarget = null },
            )
        }
    }
}

/** Start a session in a folder that has no prior cc-pocket/claude history by typing its absolute path (issue #7).
 *  The daemon validates the path is a readable directory; a not-yet-created folder can be made first via the
 *  in-chat terminal. [onStart] opens the session immediately with the default agent/mode (shown on the chip);
 *  [onOptions] routes the path through the full new-session picker instead. */
@Composable
private fun NewPathSheet(
    parent: String?, agent: AgentKind, mode: PermissionMode,
    onDismiss: () -> Unit, onOptions: (String) -> Unit, onStart: (String) -> Unit,
) {
    // drilled into a folder → seed the field with "<folder>/" and park the cursor at the end, so the user types
    // only the new project's leaf name. sepOf() keeps a Windows daemon's "\" paths native (issue #7).
    var field by remember(parent) {
        val seed = parent?.let { it.trimEnd('/', '\\') + sepOf(it) } ?: ""
        mutableStateOf(TextFieldValue(seed, selection = TextRange(seed.length)))
    }
    val trimmed = field.text.trim()
    // drop a trailing separator so we never open a session at "/foo/bar/", but keep a bare root ("/") intact
    val target = trimTrailingSep(trimmed)
    val looksAbsolute = looksAbsolutePath(trimmed)
    PocketSheet(onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 16.dp, top = 4.dp)) {
            Text(stringResource(Res.string.new_path_title), color = Tok.tx, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(Res.string.new_path_sub), color = Tok.muted, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp))
            OutlinedTextField(
                field, { field = it },
                placeholder = { Text("/Users/me/new-project", fontFamily = FontFamily.Monospace, fontSize = 13.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (looksAbsolute) onStart(target) }),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp).alpha(if (looksAbsolute) 1f else 0.4f),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // default agent+mode preview; tap → the full picker for this path (52dp to pair with the button)
                SessionDefaultsChip(agent, mode, Modifier.height(52.dp), enabled = looksAbsolute) { onOptions(target) }
                SheetButton(
                    stringResource(Res.string.new_path_start),
                    Modifier.weight(1f),
                    bg = Tok.accent, fg = Tok.base,
                ) { if (looksAbsolute) onStart(target) }
            }
        }
    }
}

/** "/" autocomplete: the query while the user is still typing the command word (no space yet), else null. */
internal fun slashQueryOf(input: String): String? =
    input.takeIf { it.startsWith("/") && ' ' !in it && '\n' !in it }?.drop(1)

/** What picking a command puts in the composer. Trailing space always: it closes the menu
 *  ([slashQueryOf] bails on a space) and leaves the cursor ready for arguments; send trims it off
 *  a bare command. Shared by the mobile composer and desktop ChatPane. */
internal fun SlashCommand.completion(): String = "/$name "

/** Matching commands for [query], prefix matches first — shared by the mobile composer and desktop ChatPane. */
internal fun slashSuggestions(query: String?, commands: List<SlashCommand>): List<SlashCommand> =
    if (query == null) emptyList()
    else commands.filter { it.name.contains(query, ignoreCase = true) }
        .sortedBy { !it.name.startsWith(query, ignoreCase = true) }

/** Glued-to-newest tracker for a transcript list: a user scroll away unpins, scrolling back to the very
 *  bottom re-pins. Shared by the mobile ChatScreen and desktop ChatPane — the unpin heuristic is subtle
 *  and has been tuned before; keep it in one place.
 *
 *  [userGesturesOnly] (touch platforms): only a real drag (and its fling tail) may change the pin.
 *  Programmatic follows — the ime-follow and stream-follow snaps — briefly sample as "scrolling & not
 *  at bottom" while the keyboard resizes the viewport, which used to permanently unpin after the first
 *  keyboard open. Desktop passes false: mouse-wheel scrolls emit no DragInteraction, and with no ime
 *  there is no corrupting resize in the first place. */
@Composable
internal fun rememberBottomPinned(
    listState: LazyListState,
    vararg resetKeys: Any?,
    userGesturesOnly: Boolean = true,
): MutableState<Boolean> {
    // ONE instance for the life of the screen, RESET BY VALUE per key — never re-minted. Keying the
    // remember itself handed every effect that had already captured the old instance a dead object: it
    // kept reading (and writing) a state nothing rendered from. That is what broke switching between
    // sessions (issue #165) — the transcript arrives via clear()+addAll(), which clamps the list back to
    // index 0, and the follow-the-stream effect that should have re-landed it was consulting the previous
    // conversation's pin. Entering a chat from the session list never hit it: that path remounts, so
    // there was only ever one instance.
    val pinned = remember { mutableStateOf(true) }
    LaunchedEffect(*resetKeys) { pinned.value = true }
    LaunchedEffect(listState, userGesturesOnly) {
        var userDriven = !userGesturesOnly
        if (userGesturesOnly) launch {
            listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) userDriven = true }
        }
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .collect { (scrolling, canFwd) ->
                if (scrolling && userDriven) pinned.value = !canFwd
                if (!scrolling && userGesturesOnly) userDriven = false // gesture + fling fully settled
            }
    }
    return pinned
}

/**
 * Scroll the transcript to its true end.
 *
 * Deliberately targets the last LIST item rather than `messages.lastIndex`: the chat list is not just the
 * messages. A paginated session puts an "earlier messages" loader at index 0, and a live turn appends
 * status rows (working / queued / no-response) after the last message — so the message index is short by
 * however many of those exist right now, and aiming at it parks the view a whole message above the end.
 * With a tall final message (a Bash block, a long reply) that reads as "it didn't scroll down" — which is
 * exactly how switching into a session with history looked (issue #165).
 *
 * The huge scrollOffset then lands at the bottom even when that last item is taller than the viewport.
 */
private suspend fun LazyListState.scrollToEnd() {
    val last = layoutInfo.totalItemsCount - 1
    if (last >= 0) scrollToItem(last, Int.MAX_VALUE)
}

/** Leaf recomposition scope for the keyboard-follow: reads the ime inset in composition (required on
 *  iOS) so the per-frame invalidation during the keyboard animation stays inside this empty leaf
 *  instead of re-executing the whole ChatScreen. ONE collector scrolls (no restart per frame). */
@Composable
private fun ImeFollower(listState: LazyListState, repo: PocketRepository, pinned: () -> Boolean) {
    val imeBottom = rememberUpdatedState(WindowInsets.ime.getBottom(LocalDensity.current))
    LaunchedEffect(listState) {
        snapshotFlow { imeBottom.value }.collect { bottom ->
            if (pinned() && bottom > 0 && repo.messages.isNotEmpty()) listState.scrollToEnd()
        }
    }
}

/** The Projects screen's answer to "I tapped a project and nothing happened": the tap only sends the
 *  request, so say it is in flight, and say so plainly when the computer has not answered in time. A reply
 *  that lands within [SESSIONS_OPENING_GRACE_MS] never shows the strip at all. */
@Composable
private fun SessionsOpeningStrip(repo: PocketRepository) {
    val opening = repo.sessionsOpening.value ?: return
    var shown by remember(opening.dir) { mutableStateOf(false) }
    LaunchedEffect(opening.dir) { delay(SESSIONS_OPENING_GRACE_MS); shown = true }
    if (!shown && !opening.timedOut) return
    val name = opening.dir.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifBlank { opening.dir }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(10.dp)).background(Tok.surface)
            .then(if (opening.timedOut) Modifier.clickable { repo.listSessions(opening.dir) } else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!opening.timedOut) {
            CircularProgressIndicator(Modifier.size(14.dp), color = Tok.accent, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            stringResource(if (opening.timedOut) Res.string.dir_sessions_open_timeout else Res.string.dir_sessions_opening, name),
            color = if (opening.timedOut) Tok.tx2 else Tok.muted, fontSize = 12.5.sp, lineHeight = 17.sp,
            style = tightCenter(12.5.sp), modifier = Modifier.weight(1f),
        )
    }
}

private const val SESSIONS_OPENING_GRACE_MS = 400L

/** The ＋ that starts a session right where the project name is (issue #199): same terracotta as every
 *  other "new session" call to action, sized as a real 32dp touch target inside a dense list row. */
@Composable
private fun NewSessionGlyph(onClick: () -> Unit) {
    Icon(
        Icons.Rounded.Add, stringResource(Res.string.new_session_here), tint = Tok.accent,
        modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(7.dp),
    )
}

/** Long-press a project → pin it to the top, or unpin it. Small sheet, mirrors the app's other actions. */
internal fun projectActionAgents(e: DirectoryEntry): List<AgentKind> {
    val active = e.activeSessions.map { it.agent }.distinct()
    return (if (active.isNotEmpty()) active else e.sessionAgents)
        .distinct()
        .sortedBy { it.displayOrder() }
}

@Composable
private fun ProjectActionsSheet(repo: PocketRepository, e: DirectoryEntry, onDismiss: () -> Unit) {
    val pinned = repo.isPinned(e.path)
    val agents = remember(e.activeSessions, e.sessionAgents) { projectActionAgents(e) }
    PocketSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp, top = 4.dp)) {
            Text(e.name.ifBlank { e.path }, color = Tok.tx, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TailPathText(e.path, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            if (agents.isNotEmpty()) {
                Row(
                    Modifier.padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // label sits next to the AgentTag pills — tightCenter or it rides off their center (CLAUDE.md)
                    Text(stringResource(Res.string.label_agent), color = Tok.muted, fontSize = 12.sp, style = tightCenter(12.sp))
                    agents.forEach { AgentTag(it) }
                }
            }
            Row(
                Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tok.surface)
                    .clickable { repo.togglePin(e.path); onDismiss() }.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, null, tint = Tok.accent, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(if (pinned) Res.string.unpin_project else Res.string.pin_project),
                    color = Tok.tx, fontSize = 14.5.sp, fontWeight = FontWeight.Medium,
                    style = tightCenter(14.5.sp),
                )
            }
        }
    }
}

/** A small filled pin marking a project that's pinned to the top. */
@Composable
private fun PinGlyph() = Icon(Icons.Filled.PushPin, null, tint = Tok.accent, modifier = Modifier.size(13.dp))

/** The terracotta "history" pill shown on a dir/folder/leaf that has Claude history. (internal: the
 *  #152 DirectoryPicker stamps the same pill on browsed folders that are already projects.) */
@Composable
internal fun HistoryBadge() {
    val base = Modifier.clip(RoundedCornerShape(999.dp)).background(Tok.accent.copy(alpha = 0.14f))
    Text(
        stringResource(Res.string.history_badge), color = Tok.accent, fontSize = 10.5.sp, style = tightCenter(10.5.sp),
        modifier = base.padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/**
 * The gear, with an accent dot when this app or the connected daemon is behind (issue #200). Settings is
 * where the versions and the update instructions live, so the nudge rides the entry to them rather than
 * interrupting with a banner — the whole point of the issue is that people don't KNOW they're stale, not
 * that they need blocking. Nothing to show until a version-reporting daemon has said so.
 */
@Composable
private fun SettingsIconButton(repo: PocketRepository, size: Dp, onClick: () -> Unit) {
    IconButton(onClick, modifier = Modifier.size(size)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Settings, stringResource(Res.string.settings_open), tint = Tok.tx2, modifier = Modifier.size(20.dp))
            if (repo.versionStatus.value.anyBehind) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-2).dp)
                        .size(7.dp).clip(CircleShape).background(Tok.accent),
                )
            }
        }
    }
}

/** Flat ⇄ tree view-mode toggle (top-bar right). Tapping flips the persisted mode. */
@Composable
private fun ViewToggle(tree: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(9.dp)).background(Tok.surface).border(1.dp, Tok.hair, RoundedCornerShape(9.dp))
            .clickable(onClick = onToggle).padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ViewSeg(on = !tree, icon = Icons.Rounded.Reorder)
        ViewSeg(on = tree, icon = Icons.Rounded.AccountTree)
    }
}

@Composable
private fun ViewSeg(on: Boolean, icon: ImageVector) {
    Box(
        Modifier.size(width = 30.dp, height = 26.dp).clip(RoundedCornerShape(7.dp)).then(if (on) Modifier.background(Tok.accent) else Modifier),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (on) Tok.base else Tok.tx2, modifier = Modifier.size(16.dp)) }
}

/** Path breadcrumb shown when drilled into a subfolder: back ‹ + tappable mono segments (current bolded).
 *  (internal: the #152 DirectoryPicker renders the same crumb over its home-anchored browse.) */
@Composable
internal fun Breadcrumb(segs: List<String>, onUp: () -> Unit, onSegment: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("‹", color = Tok.tx2, fontSize = 18.sp, style = tightCenter(18.sp), modifier = Modifier.clickable(onClick = onUp).padding(end = 2.dp))
        segs.forEachIndexed { i, s ->
            val last = i == segs.lastIndex
            Text(
                s, color = if (last) Tok.tx else Tok.tx2, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                fontWeight = if (last) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
                style = tightCenter(12.sp),
                modifier = Modifier.clickable(enabled = !last) { onSegment(i) },
            )
            if (!last) Text("›", color = Tok.muted, fontFamily = FontFamily.Monospace, fontSize = 12.sp, style = tightCenter(12.sp))
        }
    }
}

/**
 * A folder row in the tree — tap drills in. [project] != null means the folder is ALSO a project
 * (history/running hint shown); drilling in surfaces its own sessions as the "current project" row at
 * the top of that level, so it's reachable without the row itself hijacking the drill gesture.
 */
@Composable
private fun FolderRow(
    name: String,
    project: DirectoryEntry?,
    pinned: Boolean,
    onLongPress: (() -> Unit)?,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(horizontal = 4.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Folder, null, tint = Tok.tx2, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(name, color = Tok.tx, fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = tightCenter(13.5.sp), modifier = Modifier.weight(1f))
        if (pinned) { PinGlyph(); Spacer(Modifier.width(8.dp)) }
        if (project != null) {
            if (project.hasOngoingWork) {
                PulseDot(Tok.accent, size = 6.dp)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(Res.string.running), color = Tok.accent, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, style = tightCenter(10.5.sp))
                Spacer(Modifier.width(8.dp))
            } else {
                HistoryBadge()
                Spacer(Modifier.width(8.dp))
            }
        }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Tok.muted, modifier = Modifier.size(18.dp))
    }
}

/** A project leaf opens its list. Only the session shortcuts resume a particular conversation. */
@Composable
private fun LeafRow(e: DirectoryEntry, pinned: Boolean, onLongPress: (() -> Unit)?, onNewSession: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).combinedClickable(onClick = onClick, onLongClick = onLongPress)
            .padding(start = 4.dp, end = if (onNewSession != null) 0.dp else 4.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("⑂", color = Tok.accent, fontSize = 14.sp, style = tightCenter(14.sp), modifier = Modifier.padding(end = 9.dp)) // project marker
        Text(e.name.ifBlank { e.path }, color = Tok.tx, fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = tightCenter(13.5.sp), modifier = Modifier.weight(1f))
        if (pinned) { PinGlyph(); Spacer(Modifier.width(8.dp)) }
        if (e.hasOngoingWork) {
            PulseDot(Tok.accent, size = 6.dp)
            Spacer(Modifier.width(4.dp))
            Text(stringResource(Res.string.running), color = Tok.accent, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, style = tightCenter(10.5.sp))
            Spacer(Modifier.width(8.dp))
        }
        e.gitBranch?.takeUnless { it.isBlank() || it == "HEAD" }?.let {
            Text(it, color = Tok.tx2, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, maxLines = 1, style = tightCenter(11.5.sp))
            Spacer(Modifier.width(8.dp))
        }
        if (e.hasSessions) HistoryBadge()
        onNewSession?.let { NewSessionGlyph(it) }
    }
}

/** A pin belongs to the project. Never pick an arbitrary session on a project tap. */
@Composable
private fun ProjectCell(repo: PocketRepository, e: DirectoryEntry, onLongPress: () -> Unit, onNewSession: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Tok.surface)
            .combinedClickable(onClick = { repo.listSessions(e.path) }, onLongClick = onLongPress)
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(e.name.ifBlank { e.path }, color = Tok.tx, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1)
            Text(tilde(e.path), color = Tok.muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1)
            e.worktreeOf?.let { WorktreeOfCaption(it) }
        }
        if (repo.isPinned(e.path)) PinGlyph()
        Spacer(Modifier.width(4.dp))
        NewSessionGlyph(onNewSession)
    }
}

/** One conversation, one tap target. Metadata and attention stay on the row as its position changes. */
@Composable
private fun HomeSessionCell(row: ProjectSession, onOptions: () -> Unit, onClick: () -> Unit) {
    val s = row.session
    val e = row.project
    val pinned = row.pin > 0
    val status = when (row.section) {
        FocusSection.PENDING -> if (row.needsAnswer) Res.string.st_answer else Res.string.ap_required
        FocusSection.WORKING -> if (s.childActive) Res.string.ses_child else Res.string.st_running
        FocusSection.LATER -> Res.string.ses_later
        else -> null
    }
    val statusColor = when (row.section) {
        FocusSection.PENDING -> Tok.warn
        FocusSection.WORKING -> Tok.ok
        else -> Tok.info
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (pinned) Tok.raised else Tok.surface)
            .combinedClickable(onClick = onClick, onLongClick = onOptions)
            .padding(start = 13.dp, top = 12.dp, end = 6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(end = 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (pinned) Icon(Icons.Filled.PushPin, stringResource(Res.string.home_pinned), tint = Tok.accent, modifier = Modifier.size(14.dp))
            Text(
                row.title ?: stringResource(Res.string.session_fallback),
                color = Tok.tx, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, style = tightCenter(15.sp),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            row.displayTime?.let {
                Text(relativeTime(it), color = Tok.muted, fontSize = 11.sp, style = tightCenter(11.sp), maxLines = 1)
            }
        }
        row.preview?.let {
            Text(
                it, color = Tok.tx2, fontSize = 13.sp, lineHeight = 19.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp, end = 7.dp),
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val context = buildList {
                add(e.name.ifBlank { e.path })
                add(agentName(s.agent))
                row.tag?.let { add("#$it") }
                if (s.processCount > 1) add(stringResource(Res.string.ses_processes, s.processCount))
                s.origin?.let { add("via $it") }
                s.gitBranch?.takeUnless { it.isBlank() || it == "HEAD" }?.let { add("⑂ $it") }
            }
            Text(
                context.joinToString(" · "), color = Tok.muted, fontSize = 11.sp, style = tightCenter(11.sp),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (status != null) Text(stringResource(status), color = statusColor, fontSize = 11.sp, style = tightCenter(11.sp), maxLines = 1)
            if (row.unread) Text(stringResource(Res.string.home_unread), color = Tok.accent, fontSize = 11.sp, style = tightCenter(11.sp), maxLines = 1)
            Icon(
                Icons.Rounded.MoreHoriz, stringResource(Res.string.ses_more), tint = Tok.tx2,
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOptions).padding(10.dp),
            )
        }
    }
}

/** "⎇ part of cc-pocket" — the one-line annotation a linked worktree's row carries (#281 Screen D).
 *  Only the repository's BASENAME: the full path is already on the row above it, and what this line
 *  answers is "which family is this", not "where is it". */
@Composable
private fun WorktreeOfCaption(mainWorktreePath: String) {
    Row(
        Modifier.padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("⎇", color = Tok.muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        Text(
            stringResource(Res.string.wt_part_of, dev.ccpocket.app.data.repoBasename(mainWorktreePath)),
            color = Tok.muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Removable filter chip pinned atop the Sessions list whenever the agent filter hides something (#31/#248). */
@Composable
private fun AgentFilterChip(filter: Set<AgentKind>, onClear: () -> Unit) {
    val shown = remember(filter) { AGENT_DISPLAY_ORDER.filter { it in filter } }
    // one agent keeps its own identity color; a multi-agent selection has no single owner, so it reads in
    // the neutral secondary ink rather than borrowing (and mislabeling) one member's color
    val color = shown.singleOrNull()?.let(::agentColor) ?: Tok.tx2
    val label = remember(shown) { shown.joinToString(" · ") { agentName(it) } }
    Row(
        Modifier.clip(RoundedCornerShape(999.dp)).background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClear).padding(start = 11.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(color))
        Spacer(Modifier.width(7.dp))
        Text(label, color = color, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = tightCenter(12.5.sp), modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(6.dp))
        Text("✕", color = color, fontSize = 12.sp, style = tightCenter(12.sp))
    }
}

/** A session with no stamped backend is a Claude one (the field postdates Claude-only builds), so the
 *  Claude arm of the filter must own the nulls — same rule as before, now expressed against a set. */
internal fun filterSessionsByAgent(sessions: List<SessionSummary>, filter: Set<AgentKind>): List<SessionSummary> =
    if (agentFilterIsAll(filter)) sessions
    else sessions.filter { (it.agent ?: AgentKind.CLAUDE) in filter }

@OptIn(ExperimentalMaterial3Api::class) // PullToRefreshBox
@Composable
internal fun SessionsScreen(repo: PocketRepository, onOpenInbox: () -> Unit = {}) { // internal: driven end-to-end by MobileNewSessionUiTest (demo mode)
    val dir = repo.sessionsDir.value ?: return
    var pickMode by remember { mutableStateOf(false) }
    // an open is in flight (the screen only switches once the daemon answers with the live convo).
    // Repo-owned so every entry point is guarded: entries disable — a double-tap can't open two fresh
    // sessions — and the repo clears it on SessionLive/PocketError (8s safety net).
    val starting = repo.opening.value
    var showHelp by remember { mutableStateOf(false) }
    if (showHelp) {
        NavBarPadded { HelpCenterScreen(HelpEntryPoint.SESSIONS, onBack = { showHelp = false }) }
        return
    }
    var showSettings by remember { mutableStateOf(false) }
    if (showSettings) { NavBarPadded { SettingsScreen(repo, onBack = { showSettings = false }) }; return } // full-screen, replaces this screen
    // the cross-project archive (issue #202) — a full-screen route like Help/Settings. It hangs off THIS
    // screen because archiveSupported arrives on the Sessions frame, so the capability is already known
    // here; there is no gating-order problem to solve.
    var showArchived by remember { mutableStateOf(false) }
    if (showArchived) { NavBarPadded { ArchivedSessionsScreen(repo, onBack = { showArchived = false }) }; return }
    // #360 stage 2: "Import from local history…" for THIS project (explicit [dir]). Offered only on a computer that
    // advertised the managed list; a successful import comes back here and scrolls to the session — nothing is sent.
    var showImport by remember { mutableStateOf(false) }
    var locateId by remember(dir) { mutableStateOf<String?>(null) }
    // #360: a tapped managed row whose original record is gone — explained (and removable), never opened
    // keyed by computer too: a notice raised on one computer must not survive a switch to another's list of the same path
    var unavailableTarget by remember(dir, repo.paired.value?.accountId) { mutableStateOf<SessionSummary?>(null) }
    if (showImport) {
        dev.ccpocket.app.SystemBackHandler(enabled = true) { showImport = false }
        NavBarPadded {
            dev.ccpocket.app.ui.session.ManagedImportRoute(
                repo, dir,
                onLocate = { locateId = it.key.nativeId; showImport = false },
                onClose = { showImport = false },
            )
        }
        return
    }
    var showQuota by remember { mutableStateOf(false) } // the allowance pill's detail sheet
    // Session groups (issue #119). Membership + the group list are daemon-owned; these hold only the
    // transient UI: which manage-sheet/dialog is open, and (client-only) which sections are collapsed —
    // kept per group id and reset per project (keyed on [dir]), so folding a group doesn't leak across projects.
    var showNewGroup by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SessionGroup?>(null) }
    var deleteTarget by remember { mutableStateOf<SessionGroup?>(null) }
    var manageTarget by remember { mutableStateOf<SessionGroup?>(null) }
    var moveTarget by remember { mutableStateOf<SessionSummary?>(null) }
    var renameSession by remember(dir, repo.paired.value?.accountId) { mutableStateOf<SessionSummary?>(null) }
    fun canRename(s: SessionSummary) = repo.renameSupported.value && (s.agent ?: AgentKind.CLAUDE) == AgentKind.CLAUDE &&
        !repo.isManagedMissing(s) && s.observation?.readOnly != true
    val collapsed = remember(dir) { mutableStateMapOf<String, Boolean>() }
    // #282: the "rewound sessions" bucket, collapsed by default and per project like every other fold.
    // Its default is the whole point of the group — a rewind must leave the visible list the size it was.
    var rewoundOpen by remember(dir) { mutableStateOf(false) }
    val approvalCount = repo.fleetAttention().size
    val approvalsRefreshing = repo.fleetMachines().any { it.pending > 0 && it.status != MachineStatus.ONLINE }
    // Mobile UI 2.0: the state a row may claim is decided once, by the pure mapper, from real facts only —
    // a fleet attention row's own sessionId/workdir plus its real ask's isQuestion. Sessions and Chat read
    // the same ladder, which is what keeps them from naming one session two different things in one frame.
    val attention = repo.fleetAttention().filter { it.current }.map { e ->
        SessionAttention(e.sessionId, e.workdir, isQuestion = repo.attentionAsk(e)?.isQuestion == true)
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // quiet utility row: everything stays reachable at 48dp, nothing competes with the title below
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackTarget({ repo.backToDirectories() })
                Spacer(Modifier.weight(1f))
                if (repo.archiveSupported.value) {
                    IconButton({ showArchived = true }, modifier = Modifier.size(Metric.touch)) {
                        Icon(Icons.Outlined.Inventory2, stringResource(Res.string.archive_title), tint = Tok.tx2, modifier = Modifier.size(20.dp))
                    }
                }
                if (repo.managedImportAvailable()) { // #360: only on a computer that advertised the managed list
                    IconButton({ showImport = true }, modifier = Modifier.size(Metric.touch)) {
                        Icon(Icons.Outlined.History, stringResource(Res.string.managed_sessions_import_entry), tint = Tok.tx2, modifier = Modifier.size(20.dp))
                    }
                }
                IconButton({ showHelp = true }, modifier = Modifier.size(Metric.touch)) {
                    Icon(Icons.AutoMirrored.Outlined.HelpOutline, stringResource(Res.string.support_title), tint = Tok.tx2, modifier = Modifier.size(20.dp))
                }
                SettingsIconButton(repo, size = Metric.touch) { showSettings = true }
            }
            SessionsContextHeader(
                machine = repo.paired.value?.displayName(),
                conn = when (repo.phase.value) {
                    ConnPhase.Ready -> ConnBadge.ONLINE
                    ConnPhase.Connecting, ConnPhase.Reconnecting -> ConnBadge.CONNECTING
                    else -> ConnBadge.OFFLINE
                },
                workdir = dir,
                modifier = Modifier.padding(top = 4.dp),
            )
            val af = repo.agentFilter.value
            val allForDir = filterSessionsByAgent(repo.sessions, af)
            // #282: a rewound original is folded out of the default list BEFORE the Active/Recent split,
            // not inside one of them — the session it was replaced by can land in either half, and the
            // "a rewind never grows the list" rule has to hold across both.
            val lineage = splitRewound(allForDir)
            val filtered = lineage.visible
            val split = splitSessions(
                sessionRows(
                    filtered,
                    attention,
                    repo.unseenSessions.value,
                    repo.currentlyWorkingSessionIds().takeIf { repo.directoriesLoaded.value },
                    live = repo.directories.flatMap { it.activeSessions }.associateBy {
                        dev.ccpocket.app.data.managedRowKeyOf(it.agent, it.sessionId)
                    },
                    possible = repo::possibleQuestion,
                ),
            )
            val recentRows = split.recent.associateBy { it.session.managedRowKey() }
            // #202: the row menu is no longer gated on the project having groups — archive is available
            // regardless, so a project with no groups still long-presses.
            val grouped = repo.sessionGroups.isNotEmpty()
            val hasRowMenu = grouped || repo.archiveSupported.value
            // #360: after an import, bring its row on screen — unfold its group, lift an agent filter hiding it, then
            // page down until the list has laid it out. Waits (bounded) for the managed re-read to list it.
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(locateId) {
                val id = locateId ?: return@LaunchedEffect
                val row = kotlinx.coroutines.withTimeoutOrNull(5_000) {
                    snapshotFlow { repo.sessions.firstOrNull { it.sessionId == id } }.filterNotNull().first()
                }
                if (row != null) {
                    if (filterSessionsByAgent(listOf(row), repo.agentFilter.value).isEmpty()) repo.clearAgentFilter()
                    val key = row.managedRowKey()
                    // a rewound original lives in its own collapsed bucket, not a group: unfold that bucket instead
                    val rewound = splitRewound(filterSessionsByAgent(repo.sessions, repo.agentFilter.value)).rewound
                    if (rewound.any { it.managedRowKey() == key }) rewoundOpen = true
                    else collapsed.remove(row.group ?: UNGROUPED_KEY)
                    val targets = setOf(key, "act:$key", "rw:$key")
                    listState.scrollToItem(0)
                    for (step in 0 until 80) {
                        if (listState.layoutInfo.visibleItemsInfo.any { (it.key as? String) in targets }) break
                        if (!listState.canScrollForward) break
                        listState.scrollBy(listState.layoutInfo.viewportSize.height * 0.8f)
                    }
                }
                locateId = null
            }
            Box(Modifier.weight(1f)) {
            PullToRefreshBox(isRefreshing = repo.sessionsRefreshing.value, onRefresh = { repo.refreshSessions() }, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = Metric.gutter),
                state = listState,
                contentPadding = PaddingValues(top = Metric.gapL, bottom = if (approvalCount > 0) 88.dp else Metric.gapL),
            ) {
                if (!agentFilterIsAll(af)) item { Box(Modifier.padding(bottom = Metric.gap)) { AgentFilterChip(af) { repo.clearAgentFilter() } } }
                // #360: while the managed list's first read is on its way, say so — never "no sessions" in the meantime
                // #360: the latest managed read failed — the list is the last accepted one (plus this app's own and running sessions)
                if (repo.managedListStale.value) item(key = "managed-stale") {
                    Text(
                        stringResource(Res.string.managed_sessions_list_stale), color = Tok.warn, fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = Metric.gap),
                    )
                }
                if (repo.managedListLoading.value) item(key = "managed-loading") {
                    Text(
                        stringResource(Res.string.managed_sessions_list_loading), color = Tok.muted, fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = Metric.gap),
                    )
                }
                if (filtered.isEmpty() && !repo.managedListLoading.value) item { SessionsEmptyState() }
                // Group live work by attention first. Preserve membership and order inside each section.
                // A peer with no progress snapshots retains its original flat Active list.
                val legacy = split.active.all { it.session.progress == null && it.active?.progress == null }
                val sections = split.active.groupBy { if (legacy) dev.ccpocket.app.data.FocusSection.WORKING else it.section }
                for (section in dev.ccpocket.app.data.FocusSection.entries) {
                    val rows = sections[section] ?: continue
                    item(key = "hdr:active:$section") {
                        val label = if (legacy) stringResource(Res.string.ses_active)
                            else dev.ccpocket.app.ui.session.focusLabel(section) + " · " + rows.size
                        SessionSectionLabel(label, Modifier.padding(bottom = 10.dp))
                    }
                    items(rows, key = { "act:" + it.session.managedRowKey() }) { row ->
                        Column {
                            Hairline()
                            SessionListRow(
                                row,
                                onOpen = {
                                    // #360: a member whose original record is gone has nothing to resume — explain, don't open
                                    if (repo.isManagedMissing(row.session)) unavailableTarget = row.session
                                    else repo.openSession(dir, row.session.sessionId, title = row.session.title, agent = row.session.agent ?: AgentKind.CLAUDE)
                                },
                                onLongPress = if (hasRowMenu || canRename(row.session)) ({ moveTarget = row.session }) else null,
                                caption = managedCaptionOf(row.session, allForDir, repo.managedMissing.value, repo.managedAmbiguous.value),
                            )
                        }
                    }
                }
                // ── Recent: the organisation half. Groups keep their headers here, including empty ones,
                // so a freshly created group stays visible and manageable (issue #119).
                // The "+ New group" affordance rides the section header's trailing edge — shown whenever the
                // daemon is group-aware (groupsSupported), including zero groups yet so the FIRST group stays
                // creatable, but hidden on an older daemon that omits groups entirely
                // (sessionSections then returns one flat section). Inline rather than a full-width row of its
                // own: a bootstrap affordance must stay discoverable without owning a whole list line.
                if (split.recent.isNotEmpty() || repo.groupsSupported.value) {
                    item(key = "hdr:recent") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = if (split.active.isEmpty()) 0.dp else 14.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SessionSectionLabel(stringResource(Res.string.ses_recent))
                            Spacer(Modifier.weight(1f))
                            if (repo.groupsSupported.value) NewGroupRow { showNewGroup = true }
                        }
                    }
                }
                for (section in sessionSections(split.recent.map { it.session }, repo.sessionGroups)) {
                    val g = section.group
                    val key = g?.id ?: UNGROUPED_KEY
                    val isCollapsed = collapsed[key] == true
                    if (grouped) {
                        item(key = "grp:$key") {
                            GroupHeader(
                                name = g?.name ?: stringResource(Res.string.group_ungrouped),
                                // rows filed HERE, not the group's whole membership: this header is a
                                // collapse control, so its number has to match what folding it hides —
                                // a member currently in Active is listed above, under its own state
                                count = section.sessions.size,
                                collapsed = isCollapsed,
                                onToggle = { collapsed[key] = !isCollapsed },
                                onManage = g?.let { { manageTarget = it } }, // ungrouped bucket: nothing to manage
                            )
                        }
                    }
                    if (!isCollapsed) {
                        items(section.sessions, key = { it.managedRowKey() }) { s ->
                            Column {
                                Hairline()
                                SessionListRow(
                                    recentRows.getValue(s.managedRowKey()),
                                    onOpen = { if (repo.isManagedMissing(s)) unavailableTarget = s else repo.openSession(dir, s.sessionId, title = s.title, agent = s.agent ?: AgentKind.CLAUDE) },
                                    onLongPress = if (hasRowMenu || canRename(s)) ({ moveTarget = s }) else null,
                                    caption = managedCaptionOf(s, allForDir, repo.managedMissing.value, repo.managedAmbiguous.value),
                                )
                            }
                        }
                    }
                }
                // ── Rewound sessions (issue #282, design frame D): the originals a rewind replaced.
                // Last, collapsed by default, and counted in the header — the list did not get longer,
                // the superseded rows just moved somewhere they can still be found.
                if (lineage.rewound.isNotEmpty()) {
                    item(key = "grp:rewound") {
                        val open = rewoundOpen
                        Row(
                            Modifier.fillMaxWidth().padding(top = Metric.gapS).clip(RoundedCornerShape(8.dp))
                                .clickable { rewoundOpen = !open }
                                .padding(horizontal = 4.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (open) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowRight,
                                null, tint = Tok.muted, modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                stringResource(Res.string.rewind_group_rewound, lineage.rewound.size),
                                color = Tok.tx2, fontSize = 13.sp, style = tightCenter(13.sp),
                            )
                        }
                    }
                    if (rewoundOpen) {
                        items(lineage.rewound, key = { "rw:" + it.managedRowKey() }) { s ->
                            Column {
                                Hairline()
                                // the quiet D2 row, not a full SessionListRow: no state mark colour, no
                                // preview, no meta line — just the title and where it went. A folded row
                                // with no forward pointer is just a session that vanished.
                                RewoundSessionRow(
                                    s,
                                    successorTitle = rewoundSuccessorTitle(s, allForDir),
                                    onOpen = { if (repo.isManagedMissing(s)) unavailableTarget = s else repo.openSession(dir, s.sessionId, title = s.title, agent = s.agent ?: AgentKind.CLAUDE) },
                                    onLongPress = if (hasRowMenu || canRename(s)) ({ moveTarget = s }) else null,
                                )
                            }
                        }
                    }
                }
            }
            }
            ApprovalQueueFab(
                count = approvalCount,
                refreshing = approvalsRefreshing,
                onClick = onOpenInbox,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp),
            )
            // #202: the archive receipt. The row it refers to has already vanished from this list, so the
            // toast is the only thing that says where it went — and its action is the reverse verb, not Undo.
            ArchiveToastBar(repo, Modifier.align(Alignment.BottomCenter).padding(bottom = if (approvalCount > 0) 88.dp else 12.dp))
            // #360: a tapped managed row whose original record is gone — why it didn't open, and the one verb that helps
            unavailableTarget?.let { gone ->
                // removal is two steps (what it does / doesn't do, then confirm) and reports a refusal instead of vanishing
                var noticeUi by remember(gone.managedRowKey()) { mutableStateOf(dev.ccpocket.app.ui.session.UnavailableNoticeUi(gone.title)) }
                dev.ccpocket.app.ui.session.UnavailableNoticeCard(
                    noticeUi,
                    onAskRemove = { noticeUi = noticeUi.copy(confirming = true, error = null) },
                    onConfirmRemove = {
                        noticeUi = noticeUi.copy(busy = true, confirming = false, error = null)
                        repo.removeManagedMember(dir, gone.agent ?: AgentKind.CLAUDE, gone.sessionId) { result ->
                            when (result) {
                                dev.ccpocket.app.ui.session.RemoveResult.Removed -> unavailableTarget = null
                                is dev.ccpocket.app.ui.session.RemoveResult.Failure -> noticeUi = noticeUi.copy(busy = false, error = result.error)
                            }
                        }
                    },
                    onCancel = { unavailableTarget = null },
                    onDismiss = { unavailableTarget = null },
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .padding(start = 14.dp, end = 14.dp, bottom = if (approvalCount > 0) 88.dp else 12.dp),
                )
            }
            }
            // Direction B's docked strip, ABOVE the new-session dock rather than under it. The handoff's
            // Sessions frame has no dock and puts the strip on the bare bottom edge; this screen does have
            // one, and the board's own rule for that case is that the strip merges with the bottom bar
            // instead of stacking below it — two docked bands fighting for the same edge is exactly what
            // that note forbids. Zero height when there is no snapshot.
            // The dock below is the true bottom band and takes the nav-bar/home-indicator inset itself;
            // this consume-only mark (no padding of its own) is what stops the strip from ALSO padding a
            // full inset — siblings don't see each other's inset handling, consumption for descendants
            // is the only way to say "someone below you owns the edge".
            Box(Modifier.fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) {
                QuotaStrip(repo) { showQuota = true }
            }
            // one tap starts right away with the persisted defaults (openSession's own fallbacks); the
            // trailing chip shows those defaults and opens the full agent+mode picker instead
            NewSessionDock(starting = starting, onStart = { repo.openSession(dir) }) {
                SessionDefaultsChip(repo.sessionDefaultAgent, repo.defaultMode.value, enabled = !starting) { pickMode = true }
            }
        }
        if (showQuota) QuotaSheet(repo) { showQuota = false }
        if (pickMode) {
            // the sheet's catalog is for the project being created in — never the still-open session's directory
            LaunchedEffect(dir) { repo.fetchModels(AgentKind.CLAUDE, targetWorkdir = dir) }
            StartSessionModeSheet(
                workdir = dir,
                selected = repo.defaultMode.value,
                selectedNativeMode = repo.defaultPermissionMode.value,
                agent = repo.sessionDefaultAgent,
                computer = repo.paired.value?.displayName(),
                autoAvailable = repo.supportsPermissionMode(dev.ccpocket.protocol.CLAUDE_PERMISSION_MODE_AUTO),
                availableAgents = repo.availableAgents,
                modelsFor = { a -> repo.newSessionModelChoices(a) },
                defaultModelFor = { a -> repo.defaultModelFor(a) },
                modelsNoteFor = { a -> codexCatalogNote(a, repo.modelListFor(a)) },
                modelsStatusFor = { a -> codexCatalogStatus(a, repo.modelListFor(a), repo.agentModelsRefreshing[a] == true, repo.isModelListPreview(a)) },
                onRefreshModels = { a -> repo.refreshModels(a, targetWorkdir = dir) },
                modePresetsFor = { a -> repo.modePresetsFor(a) },
                agentPresetsFor = { a -> repo.agentPresetsFor(a) },
                fullAccessConfirmed = repo.fullAccessConfirmed.value,
                onFullAccessConfirmed = repo::acknowledgeFullAccess,
                onAgentPicked = { a -> repo.fetchModels(a, targetWorkdir = dir) },
                onPick = { m, a, native, model, preset ->
                    pickMode = false
                    repo.setDefaultAgent(a)
                    repo.openSession(
                        dir, startMode = m, agent = a, startPermissionMode = native,
                        startModel = model, startAgentPreset = preset,
                    )
                },
                onDismiss = { pickMode = false },
            )
        }
        // issue #119 group management — the daemon re-pushes the Sessions frame after every mutation, so the
        // list/headers refresh themselves (no optimistic edit here).
        if (showNewGroup) NewGroupDialog(onConfirm = { repo.createGroup(it) }, onDismiss = { showNewGroup = false })
        manageTarget?.let { g ->
            GroupActionsSheet(
                group = g,
                onRename = { renameTarget = g },
                onDelete = { deleteTarget = g },
                onDismiss = { manageTarget = null },
            )
        }
        renameTarget?.let { g ->
            RenameGroupDialog(group = g, onConfirm = { repo.renameGroup(g.id, it) }, onDismiss = { renameTarget = null })
        }
        deleteTarget?.let { g ->
            DeleteGroupConfirm(group = g, onConfirm = { repo.deleteGroup(g.id) }, onDismiss = { deleteTarget = null })
        }
        renameSession?.let { s ->
            RenameSessionDialog(s.title, { repo.renameSession(s.sessionId, it, dir) }, { renameSession = null })
        }
        repo.renameError.value?.let { error ->
            if (repo.sessions.any { it.sessionId == error.sessionId }) AlertDialog(
                onDismissRequest = repo::dismissRenameError,
                title = { Text(stringResource(Res.string.session_rename)) },
                text = { Text(error.message) },
                confirmButton = { TextButton(onClick = repo::dismissRenameError) { Text(stringResource(Res.string.done)) } },
            )
        }
        moveTarget?.let { s ->
            MoveSessionSheet(
                onRename = if (canRename(s)) ({ renameSession = s }) else null,
                session = s,
                groups = repo.sessionGroups,
                onAssign = { repo.assignGroup(s.sessionId, it) },
                onArchive = if (repo.archiveSupported.value) ({
                    repo.setSessionArchived(
                        dir, s.sessionId, archived = true,
                        title = s.title, running = s.live || s.busy,
                    )
                }) else null,
                onDismiss = { moveTarget = null },
            )
        }
    }
}

@Composable
internal fun ChatScreen( // internal: rendered offscreen by ShowcaseRender (marketing frames), same precedent as SessionsScreen
    repo: PocketRepository,
    onOpenFleet: () -> Unit = {},
    onOpenInbox: () -> Unit = {},
    // injectable so a test can assert where the transcript actually PARKED — "is the last line on screen"
    // is not a usable proxy (a roomy test scene shows the whole transcript either way), and that blind
    // spot is how the switcher shipped opening mid-transcript twice (issue #165)
    listStateForTest: LazyListState? = null,
) {
    LaunchedEffect(repo) { repo.exposeFeature(dev.ccpocket.app.telemetry.ProductFeature.SESSION_VIEW) }
    LaunchedEffect(repo, repo.observing.value, repo.convoId.value) {
        if (!repo.observing.value && repo.convoId.value != null)
            repo.exposeFeature(dev.ccpocket.app.telemetry.ProductFeature.PROMPT_TASK)
    }

    // Restore the composer draft (keyed per conversation, workdir for a brand-new session). Re-inits on a
    // REAL switch only — keyed off composerEpoch, NOT draftKey (#29 semantics kept): the key chain flips in
    // place mid-typing (brand-new session materializing, forked resume corrected by SessionLive), and
    // re-reading the ≤400ms-stale draft then yanked the live text out from under the IME — on the iOS pinyin
    // keyboard that committed the space-segmented marked text as raw letters, "claude"→"c l a u d e" (#108,
    // #93's wild signature). The debounced saver below re-homes the text under the flipped key.
    // voice memo → tasks: nothing is collected (and the memo repository is never even created) while the
    // experimental switch is off
    val memoDispatch = if (repo.memoFeatureOn.value) {
        val memoState by repo.memo.state.collectAsState()
        memoState.dispatch?.takeIf { it.convoId != null && it.convoId == repo.convoId.value }
    } else null
    val memoSending = memoDispatch?.phase == dev.ccpocket.app.memo.MemoDispatchPhase.SENDING

    val draftKey = repo.composerKey()
    val composer = remember(repo.composerEpoch.value) { ComposerState(repo.draftFor(draftKey)) }
    val input = composer.text // reads track the field; writes go through composer's explicit methods
    // voice input v2: whether a dictation may be sent is asked of THIS composer as it stands — its live text and
    // whether an IME composition is open — never of the 400 ms-debounced draft (review §10 item 7). Registered while
    // the chat is composed (its full-screen children keep the composer, so they keep the probe); without one no
    // capture is ever eligible.
    DisposableEffect(repo, composer) {
        val probe: () -> ComposerProbe = { ComposerProbe(composer.text, composer.composing) }
        repo.composerProbe = probe
        onDispose { if (repo.composerProbe === probe) repo.composerProbe = null }
    }
    var viewer by remember { mutableStateOf<Pair<ChatImages, Int>?>(null) } // tapped images → full-screen
    var videoViewer by remember { mutableStateOf<dev.ccpocket.app.data.SentFile?>(null) } // tapped sent video → player (issue #98)
    var showSwitcher by remember { mutableStateOf(false) } // machine name in the connection bar → switch computer
    var showSessions by remember { mutableStateOf(false) } // stack chip → cross-project session switcher (issue #165)
    var showModeSheet by remember { mutableStateOf(false) }
    var showSessionInfo by remember { mutableStateOf(false) }
    // header context disclosure (Mobile UI 2.0): collapsed by default so the stream keeps the viewport;
    // per conversation, so switching sessions never lands you inside the previous one's expanded context
    var contextExpanded by remember(repo.convoId.value) { mutableStateOf(false) }
    var showQuickActions by remember { mutableStateOf(false) }
    // the long-pressed user turn whose rewind/fork menu is up (issue #282). Reset per conversation:
    // a menu left open across a session switch would act on a message that is no longer on screen.
    var rewindMenuFor by remember(repo.convoId.value) { mutableStateOf<ChatItem.User?>(null) }
    var showModelSheet by remember { mutableStateOf(false) } // composer model chip → the picker, one tap (issue #157)
    var showBgJobs by remember { mutableStateOf(false) }
    var showTerminal by remember { mutableStateOf(false) }
    var showChangedFiles by remember { mutableStateOf(false) }
    // the Git tab and the worktree surface (issues #280/#281) — per conversation, like the panel's own
    // state in the repo: leaving a chat must not reopen on another repository's status
    var showGit by remember(repo.convoId.value) { mutableStateOf(false) }
    var showWorktrees by remember(repo.convoId.value) { mutableStateOf(false) }
    var lastGitDiffPath by remember(repo.convoId.value) { mutableStateOf<String?>(null) }
    var showScheduleSheet by remember { mutableStateOf(false) } // send long-press → schedule send (issue #137)
    // ── new session from this chat: the header "+" (new-session-from-chat-v1) ──
    // The Fast Start sheet's project/agent picks are the Projects FAB's sticky choice (repo.newTaskDir/newTaskAgent).
    // This chat LENDS them its own conversation's project and agent while its sheet is up and keeps what it borrowed,
    // to hand back on a plain dismiss here — or, once a task sent from here is delivered, via followNewTaskFromChat.
    var showNewTask by remember { mutableStateOf(false) }
    var lentPicks by remember { mutableStateOf<NewTaskPicks?>(null) }
    var sentFromHere by remember { mutableStateOf(false) } // a task this "+" sent that hasn't settled yet
    val openNewTask = {
        repo.noteNewSessionEntry()
        if (lentPicks == null) lentPicks = NewTaskPicks(repo.newTaskDir.value, repo.newTaskAgent.value)
        repo.newTaskDir.value = repo.workdir.value
        repo.newTaskAgent.value = repo.sessionAgent.value ?: repo.sessionDefaultAgent
        showNewTask = true
    }
    val closeNewTask = {
        showNewTask = false
        // a send has handed the borrowed picks on: back on delivery, kept beside the held draft on a failure
        if (!sentFromHere) { repo.newTaskError.value = null; lentPicks?.restore(repo); lentPicks = null }
    }
    // The task sent from here settled. Failed while this chat is still on screen (the open landed, the send was
    // refused): reopen the sheet with the draft and the picks as sent — the Projects FAB's rule (#260). A failed OPEN
    // takes the chat away with the hold, and the draft and picks wait in the repository for the next sheet instead.
    LaunchedEffect(sentFromHere, repo.newTaskError.value, repo.newTaskStarting.value) {
        if (repo.newTaskStarting.value) return@LaunchedEffect
        // A task launched from Projects can also fail AFTER routing to Chat (e.g. a video upload).
        if (!sentFromHere) {
            if (repo.newTaskError.value == PocketRepository.NewTaskError.SEND_REFUSED) showNewTask = true
            return@LaunchedEffect
        }
        sentFromHere = false
        if (repo.newTaskError.value != null) showNewTask = true else lentPicks = null
    }
    var showHelp by remember { mutableStateOf(false) }
    if (showHelp) {
        NavBarPadded {
            HelpCenterScreen(
                entryPoint = HelpEntryPoint.CHAT,
                onBack = { showHelp = false },
                onOpenChanges = {
                    showHelp = false
                    repo.fetchChangedFiles()
                    showChangedFiles = true
                },
                supportContext = SupportContext(
                    screen = "chat",
                    platform = supportPlatformLabel(),
                    appVersion = APP_VERSION,
                    agent = (repo.sessionAgent.value ?: AgentKind.CLAUDE).name.lowercase(),
                    model = repo.model.value?.take(96),
                    state = when {
                        !repo.connected.value -> "disconnected"
                        repo.streaming.value -> "generating"
                        repo.observing.value -> "observing"
                        else -> "idle"
                    },
                    controls = listOf("composer", "quick_actions", "changed_files", "terminal", "model_picker"),
                ),
            )
        }
        return
    }
    if (showTerminal) { NavBarPadded { TerminalScreen(repo) { showTerminal = false } }; return } // full-screen, replaces chat (issue #3)
    // ── Git tab (#280) / worktrees (#281): full-screen, same early-return shape as the terminal.
    // Order matters — the worktree surface is raised FROM the panel, and the diff screen from the
    // list, so the innermost destination is tested first and Back unwinds one level at a time.
    if (showWorktrees) {
        NavBarPadded {
            dev.ccpocket.app.ui.git.WorktreesScreen(
                repo,
                // "Open session here" is the ordinary OpenSession at that cwd — leave the git surfaces
                // first so the new session lands in the chat rather than behind two overlays
                onOpenSessionHere = { path -> showWorktrees = false; showGit = false; repo.openSession(path) },
                onBack = { showWorktrees = false },
            )
        }
        return
    }
    if (repo.gitDiffPath.value != null) {
        // the last path opened from the panel, so its Diff tab has somewhere to return to (the diff
        // screen replaces the panel, taking the panel's own remembered state with it)
        lastGitDiffPath = repo.gitDiffPath.value
        NavBarPadded {
            dev.ccpocket.app.ui.git.GitDiffScreen(
                repo,
                onBack = { repo.closeGitDiff() },
                onOpenFiles = { repo.closeGitDiff(); showGit = false; repo.fetchChangedFiles(); showChangedFiles = true },
                onOpenTerminal = { repo.closeGitDiff(); showGit = false; showTerminal = true },
            )
        }
        return
    }
    if (showGit) {
        NavBarPadded {
            dev.ccpocket.app.ui.git.GitPanelScreen(
                repo,
                onBack = { showGit = false },
                onOpenFiles = { showGit = false; repo.fetchChangedFiles(); showChangedFiles = true },
                onOpenWorktrees = { showWorktrees = true },
                lastDiffPath = lastGitDiffPath,
            )
        }
        return
    }
    // a tapped document still on its way to the native preview keeps the current screen (DocumentOpener)
    if (repo.viewedFilePath.value != null && !repo.viewerDeferred.value) { // changed-file viewer (issue #36); back → the still-open files list, ✕ → chat (issue #53)
        NavBarPadded { FileViewerScreen(repo, onExit = if (showChangedFiles) ({ repo.closeFileViewer(); showChangedFiles = false }) else null) { repo.closeFileViewer() } }
        return
    }
    if (repo.viewedWorkflowRunId.value != null) { // workflow run view (issue #106): full-screen tree/journal over the chat
        NavBarPadded { WorkflowRunScreen(repo) { repo.closeWorkflow() } }
        return
    }
    var attachSheet by remember(composer) { mutableStateOf(false) }
    var preparingAttachment by remember(composer) { mutableStateOf(false) }
    val listState = listStateForTest ?: rememberLazyListState()
    // stick to the bottom only while the user is there ("pinned"); scrolling up unpins and shows
    // the Jump-to-latest pill instead of yanking the viewport down on every streamed chunk.
    // Keyed on the conversation (as the desktop pane always was): the switcher (#165) made chat→chat
    // possible without remounting, so an un-keyed pinned carried the PREVIOUS session's "user scrolled
    // up" over to the next one — which then opened parked mid-transcript instead of at the latest.
    var pinned by rememberBottomPinned(listState, repo.convoId.value)
    // #380: the display projection over repo.messages (tool-process folding + source↔row mapping). Keyed on
    // the repository, not the conversation: a reconnect re-opens under a new convoId and must keep the row
    // identities (list keys → reading position) and the folds this screen opened; a replaced history is
    // detected by the projection's own generation instead.
    val toolProcess = rememberChatPresentationState(
        repo,
        source = { repo.messages },
        // finished tool steps always fold (the per-session switch was removed 2026-09-15 by user decision)
        collapse = { true },
        // a running turn's trailing steps are one live fold from the first step (Tool Process Live v1)
        live = { repo.streaming.value },
        liveOutcomes = { repo.toolOutcomesLive.value },
    )
    // the Jump-to-latest scroll must survive the pill leaving composition. The pill's onClick sets
    // pinned=true, and that same recomposition removes the `if (!pinned)` block below — a
    // rememberCoroutineScope declared INSIDE that block is cancelled the instant it's forgotten,
    // killing the launched animateScrollToItem before it can run (tap → pill vanishes, list never
    // reaches the bottom). Hoisting the scope to ChatScreen lets the animation complete.
    val jumpScope = rememberCoroutineScope()
    // keep the message list hidden until it's first parked at the bottom, so opening a session with
    // history doesn't flash the top then visibly scroll down. Resets per session (convoId); a short
    // grace reveals an empty/new session that has no history to position on.
    var landed by remember(repo.convoId.value) { mutableStateOf(false) }
    LaunchedEffect(repo.convoId.value) { delay(180); landed = true }
    // A conversation you switch INTO opens at its latest message (issue #165). Resetting `pinned` per
    // conversation is not enough on its own: the follow-the-stream effect below keys on the MESSAGE list,
    // so whether it re-runs late enough to observe the freshly reset pin is a race — and when it lost,
    // the session opened parked wherever the previous one had been scrolled to. This lands it outright,
    // keyed on the conversation and waiting for its transcript, so it cannot depend on that ordering.
    LaunchedEffect(repo.convoId.value) {
        if (repo.convoId.value == null) return@LaunchedEffect
        // wait for the transcript AND for the list to have measured it — the target below is read from
        // layout, so scrolling before the new content is laid out would aim at the previous session's
        snapshotFlow { repo.messages.size to listState.layoutInfo.totalItemsCount }.first { (m, t) -> m > 0 && t > 0 }
        listState.scrollToEnd()
        pinned = true // …and it follows the stream from here, as a freshly opened session always has
        landed = true
    }
    // a just-created session opens on an empty chat — focus the composer and raise the keyboard
    // right away instead of making the user tap the field first. openSession arms the flag only
    // for resumeId == null (never on resume/reattach/fleet-follow); consumed here exactly once.
    val composerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(repo.convoId.value, repo.newTaskStarting.value) {
        if (!repo.newTaskStarting.value && repo.convoId.value != null && repo.autoFocusComposer.value && !repo.observing.value) {
            repo.autoFocusComposer.value = false
            delay(250) // let the screen land (180ms grace above) before the IME animates in
            composerFocus.requestFocus()
            keyboard?.show()
        }
    }
    // Voice result review (issue #221): a finished transcript no longer auto-sends — it lands in the
    // composer for the user to confirm/fix first. Append it AFTER any existing draft (one space between
    // when the draft doesn't already end on whitespace), route through ComposerState.setText so the caret
    // lands at the end and a live IME composition is respected (#93/#118), then focus + raise the keyboard
    // for immediate edits. Consume the slot so the same phrase spoken twice still re-fires.
    // The text right after the append is what the reason line's "first edit" is measured against (below).
    var landedVoiceText by remember(composer) { mutableStateOf<String?>(null) }
    val pendingVoice = repo.pendingVoiceText.value
    LaunchedEffect(pendingVoice) {
        if (pendingVoice != null) {
            repo.pendingVoiceText.value = null
            val existing = composer.text
            val landed = appendVoiceTranscript(existing, pendingVoice)
            composer.setText(landed)
            landedVoiceText = landed
            runCatching { composerFocus.requestFocus() }
            keyboard?.show()
        }
    }
    // Voice input v2's reason line (why that dictation was not sent) stays until the user's first EDIT of what landed;
    // a send and leaving the chat clear it in the repository. The landing above is a programmatic append, not an edit:
    // while one is still on its way (or held behind an IME composition) nothing counts, and after it only a text that
    // differs from what it left behind does.
    val voiceReason = repo.voiceComposerReason.value
    LaunchedEffect(composer, voiceReason != null) {
        if (voiceReason == null) return@LaunchedEffect
        snapshotFlow { Triple(composer.text, landedVoiceText, repo.pendingVoiceText.value) }.collect { (text, landed, incoming) ->
            if (incoming == null && landed != null && composer.pending == null && text != landed) repo.clearVoiceComposerReason()
        }
    }
    // Page in older history when the reader is genuinely parked at the top of the loaded window — NOT
    // when the loader row merely composes. Every transcript lands via clear()+addAll(), which clamps the
    // list to index 0, so composition fired on each history frame; each page prepended rows and clamped
    // again, paging the entire session in while the view fought to stay at the bottom (issue #165).
    // "Parked at the top" means: at index 0, and either the reader scrolled away from the bottom to get
    // there, or the window is too short to scroll at all (where there is no other way to ask).
    //
    // Lean history (SLOW-LINK-RESILIENCE §6) made the second case real: the daemon may open a session with
    // only the newest rows that fit a byte budget, which can be less than a screenful. The old collector
    // watched the position alone, and a list that cannot scroll never changes position — it reported "at the
    // top" once, before the transcript had even arrived, and never again. So the decision now also reads what
    // it depends on ([wantsOlderHistory]), and is taken again after every page that lands: a window still too
    // short keeps paging until it fills the screen, runs out of history, or spends its budget ([ShortWindowPaging]).
    // Keyed on the window generation too: a full window that replaces this conversation's history (a reattach
    // after a reconnect, a long-absence delta) is a new window with a new budget.
    LaunchedEffect(repo.convoId.value, repo.historyWindowGen.value) {
        // the budget for pages fetched because the list cannot scroll — per window on screen
        val shortWindow = ShortWindowPaging()
        snapshotFlow {
            val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
            if (atTop && !pinned) {
                // The READER scrolled up here. Exactly the old rule, and deliberately nothing more in the value:
                // rows streaming in or a page landing must not look like a new arrival at the top — the reader
                // asks again by scrolling, as before.
                HistoryPageAsk(wanted = landed && repo.historyHasMore.value, byReader = true, rows = 0, pageGen = 0)
            } else {
                val rows = toolProcess.presentation.rows.size
                val more = repo.historyHasMore.value
                HistoryPageAsk(
                    wanted = wantsOlderHistory(
                        parkedAtTop = atTop && pinned && !listState.canScrollForward, landed, more,
                        // the loader row is an item too while there is more above: not counting it would let the
                        // previous layout's item count pass for "the new rows are measured"
                        laidOutItems = listState.layoutInfo.totalItemsCount - (if (more) 1 else 0), rows = rows,
                    ),
                    byReader = false, rows = rows,
                    pageGen = repo.historyPrependGen.value, // a landed page is a new question even when the answer is unchanged
                )
            }
        }.collectLatest { ask ->
            if (!ask.wanted) return@collectLatest
            // a reader at the top gets their page; a list too short to scroll pages within its budget (tool
            // rows fold, so "until the screen is full" alone could walk the whole session in)
            val autoPages = if (repo.daemonLeanHistory.value) SHORT_WINDOW_AUTO_PAGES else SHORT_WINDOW_AUTO_PAGES_LEGACY
            if (!ask.byReader && !shortWindow.mayAsk(ask.pageGen, ask.rows, autoPages)) return@collectLatest
            // Asked again only for THIS page, while it has not landed and the list is still parked here:
            // collectLatest cancels the wait when anything above changes, and once a page lands the next one is
            // a new decision (a new value for a short window; a new scroll for a reader), never this loop's.
            val landedPages = repo.historyPrependGen.value
            while (repo.historyPrependGen.value == landedPages) {
                repo.loadOlderHistory()
                delay(HISTORY_PAGE_RETRY_MS)
            }
        }
    }
    // persist the composer draft per project (debounced) so leaving mid-message doesn't lose it. A write to this key's
    // draft made while the debounce waits is newer than the text it holds and wins — voice input v2 appends a
    // dictation to the draft of the conversation being left (the leave paths save this composer first, then the
    // repository appends) — so this stale save is skipped rather than overwriting it.
    LaunchedEffect(input, draftKey) {
        val stored = repo.draftFor(draftKey)
        delay(400)
        if (repo.draftFor(draftKey) == stored) repo.saveDraft(draftKey, input)
    }
    // a huge scrollOffset lands at the bottom even when the last message is taller than the viewport
    LaunchedEffect(repo.messages.size, repo.messages.lastOrNull(), repo.streaming.value) {
        if (pinned && repo.messages.isNotEmpty()) { listState.scrollToEnd(); landed = true }
    }
    // #380: folding changes the row count without touching messages — a reader at the end stays there.
    // Only for THAT case: a message-count change is the effect above's (and a prepended page's landing
    // below), so following it here too would race the page back to the bottom.
    // (the collector lives inside the list's Box below, where the loader row's visibility is known)
    // keyboard-follow lives in its own leaf composable: the ime inset must be a COMPOSITION read
    // (iOS misses the animation otherwise), and reading it here would re-execute all of ChatScreen
    // every animation frame — the leaf confines that per-frame invalidation to itself.
    ImeFollower(listState, repo) { pinned }
    val focus = LocalFocusManager.current
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) focus.clearFocus() } // scrolling dismisses the keyboard
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // ── header (Mobile UI 2.0 · Core frame 02) ──────────────────────────────────────────────
            // The title leads and may wrap; everything that used to be crammed onto one mono line is now a
            // collapsible context region. Only facts the daemon actually supplied appear — no branch (it is
            // per-session truth, not a project fact), no timestamp, no duration.
            val machineName = repo.paired.value?.displayName()
            val modelLabel = modelLabelForAgent(repo.sessionAgent.value, repo.model.value)
            val switchLabel = stringResource(Res.string.switcher_open)
            val modeLabel = stringResource(
                if (repo.permissionMode.value == dev.ccpocket.protocol.CLAUDE_PERMISSION_MODE_AUTO) AUTO_MODE.short
                else MODE_BY[repo.mode.value]?.short ?: MODES[0].short,
            )
            // Grouped, not one fact per line. Listed vertically, an ordinary session's five short facts
            // plus the path plus the action outgrew the expanded region's bound on a standard iPhone, and
            // Session info ended up below the fold. Two rows of the SAME facts fit with room to spare.
            val contextLines = buildList {
                // what is answering, under which rules, as which model. The model joins only once it is
                // known — a pre-first-turn session (lazy start #61) has none until init names it (#96).
                // Chat Rhythm v1: the collapsed header leaves the model out — the composer's model chip is where
                // it is read and changed, so saying it twice only crowded the header; expanded still states it.
                val identity = listOf(agentName(repo.sessionAgent.value ?: AgentKind.CLAUDE), modeLabel)
                add(
                    ContextLine(
                        (identity + listOfNotNull(modelLabel.takeIf { it.isNotBlank() })).joinToString(CONTEXT_SEP),
                        collapsedText = identity.joinToString(CONTEXT_SEP),
                    ),
                )
                // where this conversation lives: computer, then project folder. Still one control — switch
                // machines without leaving the chat — and only when a machine is really known; an unpaired
                // view gets the folder as plain text rather than a switcher that switches nothing.
                val place = listOfNotNull(machineName, repo.workdir.value?.let(::folderName)?.takeIf { it.isNotBlank() })
                if (place.isNotEmpty()) {
                    add(
                        if (machineName != null) {
                            ContextLine(place.joinToString(CONTEXT_SEP), onClick = { showSwitcher = true }, clickLabel = switchLabel)
                        } else {
                            ContextLine(place.joinToString(CONTEXT_SEP))
                        },
                    )
                }
                // external trigger source (issue #91): a bridge-opened session says so — the owner should
                // know an IM bot, not a person, is driving this conversation
                repo.sessionOrigin.value?.let { add(ContextLine("via $it")) }
            }
            ChatHeader(
                title = repo.chatTitle.value ?: stringResource(Res.string.chat_title),
                summary = contextLines,
                workdir = repo.workdir.value,
                expanded = contextExpanded,
                onToggleContext = { contextExpanded = !contextExpanded },
                onBack = { repo.backFromChat(composer.text) },
                onSessionInfo = { showSessionInfo = true },
                // Chat Rhythm v1: the expanded facts float over the stream (drawn in the list's box below)
                // instead of pushing it down — at 320pt and large type the inline region left no transcript
                panelInline = false,
                summaryMaxLines = 1,
            ) {
                // new session from this chat (new-session-from-chat-v1): left of "⋯", 6dp apart, and still here while
                // observing, when "⋯" leaves. Reachability reads the session list's own source for this computer
                // (repo.phase, its connection badge; NewSessionDock itself takes none), and Ready is the open path's
                // own line between "may arrive" and "cannot arrive" (#340).
                val newSessionAvailable = repo.phase.value == ConnPhase.Ready && !repo.newTaskStarting.value && !preparingAttachment
                NewSessionHeaderButton(
                    available = newSessionAvailable,
                    onClick = {
                        when {
                            repo.newTaskStarting.value || preparingAttachment -> repo.noteNewSessionAttachmentsStaged()
                            !newSessionAvailable -> repo.noteNewSessionUnavailable()
                            // Don't leave this chat while it still owns unsent attachments or an upload.
                            repo.pendingImages.isNotEmpty() || repo.pendingFiles.isNotEmpty() -> repo.noteNewSessionAttachmentsStaged()
                            else -> openNewTask()
                        }
                    },
                )
                if (!repo.observing.value) {
                    Spacer(Modifier.width(6.dp))
                    // the streaming chip is gone from here: execution state (issue #52) is now the pinned
                    // state block below, which states it in words instead of as one more header badge
                    Box(
                        Modifier.size(Metric.touch).clip(CircleShape).clickable { showQuickActions = true },
                        contentAlignment = Alignment.Center,
                    ) { Text("⋯", color = Tok.tx2, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                }
            }
            // Branch lineage (issue #282, design frame C): sits where the context line does, because it
            // answers the same question — "which conversation am I in" — and right after a rewind that is
            // the only question. Shown only while THIS app's own branch is on screen; a session opened
            // from the list gets its lineage from the list row's caption instead.
            repo.sessionLineage.value
                ?.takeIf { it.convoId == repo.convoId.value }
                ?.let { LineageBanner(it.mode, it.fromTitle) }
            // voice memo → tasks: the batch dispatched into THIS chat — delivery only, never execution
            memoDispatch?.let { batch ->
                dev.ccpocket.app.ui.memo.MemoDispatchNotice(
                    batch,
                    onReturnToMemo = { repo.memo.accept(dev.ccpocket.app.memo.MemoAction.ReturnToMemo) },
                )
            }
            // ── the one pinned state, chosen by the shared ladder from real facts only ────────────────
            // Approval/Answer lead; a streaming turn under them is demoted to a qualifying line, and
            // streaming ALONE pins nothing — the composer note + Stop write it once, where the user acts.
            // The block is actionless by design — Secure Approval (modal) and QuestionCard own their decisions.
            chatStateUi(repo.pendingAsk.value, repo.sessionDegraded.value, repo.streaming.value)
                ?.let { ChatStateBlock(it) }
            Box(Modifier.weight(1f)) {
                // plain breathing room under the last message. This used to be a MEASURED reserve for the
                // floating context pill, which covered the last line + its copy button (issues #15, #81);
                // the pill now lives inline on the accessory row, so nothing hovers here and the gutter
                // goes back to being a constant.
                val bottomGutter = 24.dp
                // older-history lazy load (issue #147): a prepended page shifts every index — scroll by
                // the prepend count (+ the loader row when it stays) so the viewport keeps the row the
                // user was reading instead of jumping to the newly loaded region. Visuals per the 0714
                // chat-components handoff (B): the loader lingers through its silent-failure fade, and
                // a landed page marks the seam above the re-anchored row for a beat.
                val historyLoaderVisible = rememberEarlierLoaderVisible(repo.historyHasMore.value)
                val historySeamAt = rememberHistorySeam(repo.historyPrependGen.value, repo.lastHistoryPrependCount)
                LaunchedEffect(repo.historyPrependGen.value) {
                    val n = repo.lastHistoryPrependCount
                    if (repo.historyPrependGen.value > 0 && n > 0) {
                        // #380: n is a SOURCE index (the old window's first row); folding can show it on another row
                        val row = toolProcess.presentation.rowOfSource(n).takeIf { it >= 0 } ?: n
                        listState.scrollToItem(row + (if (historyLoaderVisible) 1 else 0))
                    }
                }
                // #380: flipping the switch / opening a fold / a tool merging into a fold keeps the reader's row
                KeepChatReadingPosition(listState, toolProcess, leadingRows = if (historyLoaderVisible) 1 else 0, followingTail = pinned)
                // #380 tail follow for fold-only changes (see the note above). Target: the list's EXACT last item
                // — loader + rows + the one live status row — with an unbounded offset. An index past the end is
                // clamped with its offset reset to 0, which parks the view at the TOP of a last reply taller than
                // the viewport. requestScrollToItem never forces a remeasure; skipped while the reader's own scroll
                // is in progress, so a drag that has just started is not yanked back to the bottom.
                val loaderNow = androidx.compose.runtime.rememberUpdatedState(historyLoaderVisible)
                LaunchedEffect(toolProcess) {
                    var lastSourceSize = -1
                    snapshotFlow { toolProcess.presentation.let { it.rows.size to it.sourceSize } }
                        .collect { (rows, sourceSize) ->
                            if (sourceSize == lastSourceSize && sourceSize > 0 && pinned && !listState.isScrollInProgress) {
                                // the last ROW, not the live status row after it: that row can vanish the very next
                                // frame (streaming ends), and an index one past the end is clamped with offset 0. An
                                // index at or before the end is safe — the unbounded offset scrolls on past any status
                                // row to the real end.
                                listState.requestScrollToItem((if (loaderNow.value) 1 else 0) + rows - 1, Int.MAX_VALUE)
                            }
                            lastSourceSize = sourceSize
                        }
                }
                // read-doc-inline handoff: give the mobile transcript a PathOpener so file paths in
                // assistant markdown / tool cards become tappable — the phone can't stat a local disk, so
                // this opener is optimistic (every regex-matched path lights up) and hands taps to the
                // daemon read, which opens the same full-screen viewer the changed-files list uses.
                val pathOpener = remember(repo) { RemotePathOpener { repo.openTappedFile(it) } }
                CompositionLocalProvider(LocalPathCwd provides repo.workdir.value, LocalPathOpener provides pathOpener) {
                LazyColumn(
                    // Chat Rhythm v1: the top/bottom 16dp gutter is CONTENT padding, not an outer inset — at rest the
                    // rows sit exactly where they did, but a turn's copy square, which rises 12–16dp out of its source
                    // row, stays inside the list's clip and hit area even on the first row; scrolled, rows pass through
                    // the gutter as ordinary content. The square grows up and inward (toward the label) only, never past
                    // the text column, so the 16dp side gutters stay outside the list as before.
                    Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag(dev.ccpocket.app.ui.chat.CHAT_STREAM_TAG)
                        .observeHistoryLayout({ repo.contentLayoutToken.takeIf { landed } }) { token ->
                            val offset = if (historyLoaderVisible) 1 else 0
                            // #380: display rows → SOURCE indices. A folded group proves content landed, but
                            // the tool output hidden inside it is never reported as output the reader saw.
                            val evidence = toolProcess.presentation
                                .layoutEvidence(listState.layoutInfo.visibleItemsInfo.map { it.index - offset })
                            repo.onHistoryLaidOut(token, evidence.hasVisibleContent, evidence.lastVisibleOutput)
                        }
                        .graphicsLayer { alpha = if (landed) 1f else 0f }
                        .pointerInput(Unit) { detectTapGestures { focus.clearFocus() } },
                    // Chat Rhythm v1: 12dp between rows of one turn; each row adds its own step above it on top
                    // (rhythmExtraAbove: 24dp where the speaker changes, 16dp above a copy-bearing source row)
                    state = listState, verticalArrangement = Arrangement.spacedBy(12.dp),
                    // #334: on a tablet the turns are capped at a readable measure and this centres
                    // them; on a phone the alignment is Start and every row is fillMaxWidth, so the
                    // property is inert there
                    horizontalAlignment = wideColumnAlignment,
                    contentPadding = PaddingValues(top = 16.dp, bottom = 16.dp + bottomGutter),
                ) {
                    // scroll-to-top loader (issue #147). The REQUEST no longer rides this row's composition
                    // (see the effect above ChatScreen's list): a transcript lands through clear()+addAll(),
                    // which clamps the list to index 0 for a beat, so "the row composed" fired on every
                    // history frame and not on reaching the top. Each spurious page prepended more rows,
                    // clamped again, and paged again — a self-driving loop that walked the whole history
                    // while the view fought to stay at the bottom, which is what "switching doesn't land at
                    // the latest message" actually was (issue #165). The row is now purely the indicator:
                    // an ambient status line, never a button (0714 handoff B1); a dead request fades out
                    // silently instead of snapping away (B2).
                    if (historyLoaderVisible) item(key = "history-loader") {
                        LoadEarlierRow(fading = !repo.historyHasMore.value)
                    }
                    // #380: rows of the shared projection, keyed by client row identity. With the switch off
                    // this is exactly one Original row per message, in order.
                    val shown = toolProcess.presentation
                    val seamRow = shown.seamRow(historySeamAt)
                    itemsIndexed(shown.rows, key = { _, row -> row.key }) { ri, row ->
                        if (row is ChatRow.ProcessGroup) {
                            Column(Modifier.readableMeasure().padding(top = shown.rhythmExtraAbove(ri)), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (ri == seamRow) EarlierMessagesSeam(repo.historyPrependGen.value)
                                ProcessBlockHeader(
                                    row, shown.items,
                                    liveLine = if (row.carriesLive) liveLineState(shown, row, repo.pendingAsk.value?.takeUnless(repo::askTimedOut), repo.workdir.value) else null,
                                    cwd = repo.workdir.value,
                                    onToggle = {
                                        // opening/closing a fold ABOVE the end is reading, not following: unpin so
                                        // the reading-position keeper holds the header where it is. The last row
                                        // keeps following the end — and so does a list that cannot scroll at all,
                                        // where nothing moved and no gesture would ever re-pin it.
                                        val scrollable = listState.canScrollForward || listState.canScrollBackward
                                        if (pinned && scrollable && !toolProcess.isLastRow(row.groupKey)) pinned = false
                                        toolProcess.toggle(row.groupKey)
                                    },
                                )
                            }
                            return@itemsIndexed
                        }
                        val orig = row as ChatRow.Original
                        val mi = orig.sourceIndex
                        val m = shown.items[mi]
                        if (orig.groupKey != null) {
                            // a member of an opened fold: inside the fold's card, flush under the segment above
                            val liveGroup = if (orig.liveTail) {
                                shown.rows.firstOrNull { it is ChatRow.ProcessGroup && it.groupKey == orig.groupKey } as? ChatRow.ProcessGroup
                            } else null
                            ProcessMemberSegment(
                                last = orig.last,
                                liveLine = liveGroup?.let { liveLineState(shown, it, repo.pendingAsk.value?.takeUnless(repo::askTimedOut), repo.workdir.value) },
                                modifier = Modifier.joinPreviousSegment(12.dp).readableMeasure(),
                            ) {
                                MessageItem(
                                    m,
                                    agent = repo.sessionAgent.value,
                                    onOpenImages = { imgs, i -> viewer = imgs to i },
                                    onOpenVideo = { videoViewer = it },
                                    onTightenAutoRun = repo::tightenAutoRun,
                                    inProcessBlock = true,
                                    processStep = shown.stepState(mi),
                                )
                            }
                            return@itemsIndexed
                        }
                        // a prompt the daemon hasn't acknowledged while the link is down — or while the link
                        // CLAIMS up but receipts stalled past the deadline (issue #78, multi-computer links):
                        // say so under the bubble instead of letting it look sent (issue #41 — frames queue
                        // silently offline)
                        // (a memo bubble says its own delivery state; it has no resend and is never "queued offline")
                        val undelivered = m is ChatItem.User && m.pending && m.memoTodo == null && (repo.phase.value != ConnPhase.Ready || repo.sendStalled.value)
                        Column(Modifier.readableMeasure().padding(top = shown.rhythmExtraAbove(ri)), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            // seam (0714 handoff B3): for a beat after a page of older history lands,
                            // mark where the old window began so the reader keeps their place
                            if (ri == seamRow) EarlierMessagesSeam(repo.historyPrependGen.value)
                            MessageItem(
                                m,
                                workflowRun = (m as? ChatItem.Tool)?.let(repo::workflowFor),
                                agent = repo.sessionAgent.value,
                                // short-circuit keeps non-tool rows from reading the list in their own
                                // recompose scope — a whole-list read here re-runs every visible row on
                                // every streaming delta
                                // (display-row neighbour: a tool right after a fold — its header or an opened
                                // member inside its card — gets its own label)
                                toolSourceLabeled = m !is ChatItem.Tool ||
                                    (shown.rows.getOrNull(ri - 1) as? ChatRow.Original)?.takeIf { it.groupKey == null }
                                        ?.let { shown.items[it.sourceIndex] } !is ChatItem.Tool,
                                onOpenWorkflow = repo::openWorkflow,
                                onOpenImages = { imgs, i -> viewer = imgs to i },
                                onOpenVideo = { videoViewer = it },
                                onTightenAutoRun = repo::tightenAutoRun,
                                // rewind/fork (issue #282): offered only on rows the daemon gave
                                // transcript coordinates to — see PocketRepository.canRewind
                                onLongPressUser = if (m is ChatItem.User && repo.canRewind(m)) {
                                    { u -> rewindMenuFor = u }
                                } else null,
                                memoSending = memoSending,
                            )
                            when {
                                undelivered -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    PulseDot(Tok.warn, size = 5.dp)
                                    Text(stringResource(Res.string.msg_pending_undelivered), color = Tok.warn, fontSize = 11.sp, style = tightCenter(11.sp))
                                }
                                // link is up but the daemon hasn't receipted yet (issue #66): quiet "sending…"
                                // after a short grace so a normal instant ack never flashes it
                                m is ChatItem.User && m.pending -> {
                                    var slow by remember(m) { mutableStateOf(false) }
                                    LaunchedEffect(m) { delay(1200); slow = true }
                                    if (slow) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        PulseDot(Tok.muted, size = 5.dp)
                                        Text(stringResource(Res.string.msg_sending), color = Tok.muted, fontSize = 11.sp, style = tightCenter(11.sp))
                                    }
                                }
                                // receipted (issue #66) — shows until the reply starts streaming (this bubble
                                // stops being the last item), so a slow agent start still reads as "it got there"
                                m is ChatItem.User && m.delivered && mi == shown.items.lastIndex ->
                                    Text("✓ " + stringResource(Res.string.msg_delivered), color = Tok.muted, fontSize = 11.sp)
                            }
                        }
                    }
                    // a running turn ALWAYS ends the stream with something alive (issue #52 — desktop's
                    // blinking tail cursor equivalent): the full "Thinking…" row when nothing live is on
                    // screen yet, else just a pulsing dot — a replayed Assistant tail (re-entered mid-turn
                    // session) doesn't move on its own, so without this the screen looks dead.
                    val last = repo.messages.lastOrNull()
                    val liveContent = (last is ChatItem.Thinking && last.seconds == null) || last is ChatItem.Assistant
                    // a live fold ending the stream carries its own pulse (Tool Process Live v1): a second live
                    // signal under it would only repeat it
                    val liveFoldAtEnd = shown.rows.lastOrNull().let {
                        (it as? ChatRow.ProcessGroup)?.live != null || (it as? ChatRow.Original)?.liveTail == true
                    }
                    when {
                        // delivered, but the agent produced no turn within the deadline (issue #104): the prompt
                        // was swallowed (wedged / mid-relaunch). Offer a resend instead of an endless spinner.
                        repo.turnStalled.value -> item { NoResponseRow { repo.resendStalledPrompt() } }
                        // sent mid-turn and the running turn has gone quiet: the prompt is queued, not swallowed
                        repo.turnQueued.value -> item { QueuedRow() }
                        repo.streaming.value && !liveFoldAtEnd -> item { if (liveContent) PulseDot(Tok.accent) else WorkingRow() }
                    }
                }
                }
                if (!pinned) {
                    JumpToLatestPill(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)) {
                        pinned = true
                        jumpScope.launch {
                            if (repo.messages.isNotEmpty()) listState.animateScrollToItem(toolProcess.presentation.rows.lastIndex + (if (historyLoaderVisible) 1 else 0), Int.MAX_VALUE)
                        }
                    }
                }
                // approvals waiting on OTHER machines pull you over without reflowing this stream —
                // floats under the connection bar; this machine's own ask keeps its sheet (Fleet ⑤)
                dev.ccpocket.app.ui.fleet.CrossMachineBanner(
                    repo.crossMachineAttention(),
                    onReview = onOpenInbox,
                    modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 12.dp).padding(top = 8.dp),
                )
                // the header's expanded context, as an overlay bounded by this box: it covers the top of the
                // stream rather than shrinking it, and never reaches the composer below the box
                if (contextExpanded) {
                    ChatContextPanel(
                        summary = contextLines,
                        workdir = repo.workdir.value,
                        modifier = Modifier.align(Alignment.TopCenter),
                        onSessionInfo = { showSessionInfo = true },
                    )
                }
            }
            // session health (issue #65) no longer gets its own strip here: `sessionDegraded` is the
            // Failure rung of the shared state ladder, so the pinned block above states it once, in the
            // same grammar as every other state, and stays on screen for the whole session — the warning
            // still precedes the next prompt without the same fact being drawn twice.
            // A refused rewind (issue #282, design "State · stale anchor"). Docks above the composer
            // like every other transient chat notice, and self-dismisses: the commonest refusal is a
            // stale anchor, which is information ("reload and point again"), not a decision to make.
            repo.rewindError.value?.let { reason ->
                RewindErrorBar(
                    reason, onDismiss = { repo.dismissRewindError() },
                    modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 10.dp),
                )
            }
            // Claude paused its turn to ask questions — the card docks above the composer; the
            // stream above stays scrollable so the user can re-read context before answering.
            // While one of the card's text fields owns input, the composer hides (design ③).
            var cardOwnsInput by remember(repo.pendingAsk.value?.askId) { mutableStateOf(false) }
            val questionAsk = repo.pendingAsk.value?.takeIf { it.isQuestion }
            questionAsk?.let { ask ->
                val skipMessage = stringResource(Res.string.question_skip_message)
                QuestionCard(
                    ask,
                    onAnswer = { answers, response -> repo.answerQuestions(answers, response, ask = ask) },
                    onSkip = { repo.resolve(Decision.DENY, message = skipMessage, ask = ask) },
                    onOwnsInput = { cardOwnsInput = it },
                )
            }
            if (repo.daemonControlsBlocked) {
                Row(
                    Modifier.fillMaxWidth().background(Tok.surface)
                        .windowInsetsPadding(WindowInsets.navigationBars).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(Res.string.updates_daemon_controls_paused),
                        color = Tok.tx2, style = tightCenter(13.sp), modifier = Modifier.weight(1f),
                    )
                    if (repo.streaming.value || repo.pendingAsk.value != null) StopButton { repo.cancelTurn() }
                }
            } else if (questionAsk != null && cardOwnsInput) {
                // composer yields while the card's field has the keyboard
            } else if (repo.newTaskStarting.value && repo.newTaskFiles.isNotEmpty()) {
                // The first turn owns this upload queue. A cancellation must stop the whole prompt.
                Column(Modifier.fillMaxWidth().background(Tok.surface).windowInsetsPadding(WindowInsets.navigationBars)) {
                    PendingFilesStrip(repo.pendingFiles, onCancel = repo::cancelNewTaskFile, onRetry = {})
                }
            } else if (repo.observing.value) {
                val observation = repo.sessionObservation.value
                if (observation?.readOnly == true) {
                    // read-only by policy (docs/design/DOTS-SESSION-OBSERVABILITY.md §4.3): no "Continue here", no send —
                    // the daemon refuses a take-over anyway; this bar says who drives it and what the record proves
                    dev.ccpocket.app.ui.session.ObservedReadOnlyBar(
                        observation,
                        Modifier.fillMaxWidth().background(Tok.surface).windowInsetsPadding(WindowInsets.navigationBars).padding(12.dp),
                        antigravityApp = repo.sessionAgent.value == AgentKind.ANTIGRAVITY &&
                            repo.sessionKey.value?.startsWith(dev.ccpocket.protocol.ANTIGRAVITY_APP_PREFIX) == true,
                    )
                } else {
                    Row(Modifier.fillMaxWidth().background(Tok.surface).windowInsetsPadding(WindowInsets.navigationBars).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.observing_notice), color = Tok.tx2, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Button({ repo.takeOver() }) { Text(stringResource(Res.string.continue_here)) }
                    }
                }
            } else {
                val hasReady = repo.hasReadyImages()
                val hasLanded = repo.hasLandedFiles()      // files already in the workspace inbox (issue #90)
                val uploadsBusy = repo.uploadsBusy()       // uploads still moving → send waits
                val compressing = repo.imagesCompressing() // a photo still downscaling → send waits too
                val voiceState = repo.voice.value
                // the timer stays visible (frozen) through S3, after Recording stopped carrying it
                var recElapsed by remember { mutableStateOf(0L) }
                if (voiceState is VoiceState.Recording) recElapsed = voiceState.elapsedMs
                val slashQuery = slashQueryOf(input)
                val suggestions = remember(slashQuery, repo.slashCommands.toList(), repo.sessionAgent.value) {
                    val commands = repo.slashCommands.toMutableList()
                    // Local system commands remain available before metadata/CommandList arrives.
                    if (repo.sessionAgent.value in setOf(AgentKind.CLAUDE, AgentKind.CODEX) && commands.none { it.name == "usage" }) {
                        commands.add(0, SlashCommand("usage", "Show account usage and available resets"))
                    }
                    slashSuggestions(slashQuery, commands)
                }
                // "@file" completion (issue #75): tap-only and cursor-at-end (the common mobile case) — the
                // daemon browses the session cwd, a folder tap drills in, a file tap inserts its path. Yields
                // to the slash menu when that's showing. sep is the daemon host's separator (Windows-safe).
                val atSep = repo.workdir.value?.let { if (it.contains('\\')) '\\' else '/' } ?: '/'
                val atToken = if (suggestions.isEmpty()) atTokenAt(input, input.length) else null
                val atDir = atToken?.let { atDirOf(it.query, atSep) } ?: ""
                val atLeaf = atToken?.let { atLeafOf(it.query, atSep) } ?: ""
                LaunchedEffect(atToken != null, atDir) { if (atToken != null) repo.browseFiles(atDir) }
                val atListing = repo.pathListing.value
                val atFileMatches = remember(atListing, atToken, atDir, atLeaf) {
                    if (atToken == null || atListing?.subPath != atDir) emptyList() else atMatches(atListing.entries, atLeaf)
                }
                // the composer surface owns the bottom edge: its fill runs to the physical edge and the
                // inset pads INSIDE it. With the keyboard up the root's imePadding has already consumed
                // the bottom, so this collapses to zero and the field sits flush on the IME as before.
                Column(
                    Modifier.fillMaxWidth().background(Tok.surface).windowInsetsPadding(WindowInsets.navigationBars),
                    // #334: the BAR keeps the full bleed (it owns the bottom edge); only its capped
                    // children — the two-layer composer — are centred inside it on a tablet
                    horizontalAlignment = wideColumnAlignment,
                ) {
                    LimitResetBanner(repo) // usage-limit hit → one-tap "auto-continue after reset" (issue #137)
                    AgentRepairBanner(repo) // dsh incomplete install → one-tap reinstall
                    BackgroundJobsStrip(repo.backgroundJobs) { showBgJobs = true } // ≥1 running bg task → tap to expand
                    // voice input v2: the send bar's waiting states (correcting, the corrections on show) keep the bar up
                    val capturing = voiceState is VoiceState.Recording || voiceState is VoiceState.Transcribing ||
                        voiceState is VoiceState.Refining || voiceState is VoiceState.Preview
                    LaunchedEffect(capturing) { if (capturing) attachSheet = false }
                    if (suggestions.isNotEmpty() && !capturing) {
                        SlashCommandMenu(suggestions) { cmd -> composer.setText(cmd.completion()) }
                    } else if (atFileMatches.isNotEmpty() && !capturing) {
                        FileCompletionMenu(
                            atFileMatches, atDir, atSep,
                            // issue #133: the quiet eye on a file row opens it in the viewer (the daemon
                            // now serves any path inside the session's project tree, not just changed ones)
                            onView = { entry -> repo.openTappedFile((if (atDir.isEmpty()) "" else atDir + atSep) + entry.name) },
                        ) { entry ->
                            atToken?.let { composer.setText(input.substring(0, it.at + 1) + atInsertText(atDir, entry, atSep) + input.substring(it.end)) }
                        }
                    }
                    key(repo, repo.paired.value?.accountId, composer) {
                        AttachmentPicker(
                            repo, expanded = attachSheet && !capturing, newTask = false,
                            onClose = { attachSheet = false }, onPreparing = { preparingAttachment = it },
                        )
                    }
                    PendingFilesStrip(repo.pendingFiles, onCancel = repo::removePendingFile, onRetry = repo::retryPendingFile)
                    AttachTray(repo.pendingImages, repo::removePendingImage)
                    repo.voiceNotice.value?.let { n ->
                        Text(stringResource(n), color = Tok.tx2, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                    }
                    if (capturing) {
                        val barMode = repo.voiceBarMode.value
                        when {
                            // the send bar after ✓: the original while it is corrected, then the corrections on show
                            voiceState is VoiceState.Refining -> VoiceTextPreview(AnnotatedString(voiceState.original))
                            voiceState is VoiceState.Preview ->
                                VoiceTextPreview(voicePreviewText(voiceState.text, voiceState.ranges, voiceCorrectionMark()))
                            repo.liveDictation.value && voiceState is VoiceState.Recording ->
                                LiveTranscriptField(repo.liveFinal.value, repo.livePartial.value)
                            // a send bar keeps iOS's live words in place through transcription, read-only, so the field
                            // does not flash out between ✓ and "correcting"; today's bar drops it there, as it always did
                            barMode != VoiceBarMode.LEGACY && repo.liveDictation.value && voiceState is VoiceState.Transcribing &&
                                (repo.liveFinal.value + repo.livePartial.value).isNotBlank() ->
                                VoiceTextPreview(liveTranscriptText(repo.liveFinal.value, repo.livePartial.value))
                        }
                        RecordingBar(
                            elapsedMs = recElapsed,
                            transcribing = voiceState is VoiceState.Transcribing,
                            levels = repo.voiceLevels,
                            onCancel = repo::cancelVoice,
                            onDone = repo::stopVoice,
                            uploading = voiceState is VoiceState.Transcribing && repo.voiceUploading.value,
                            mode = barMode,
                            onFinishEdit = repo::finishAndEditVoice,
                            onFinishSend = repo::finishAndSendVoice,
                            wait = when (voiceState) {
                                is VoiceState.Refining -> VoiceBarWait.Correcting(refinerDisplayName(voiceState.agent))
                                is VoiceState.Preview -> VoiceBarWait.Sending
                                else -> null
                            },
                        )
                        // RecordingBar's ✕/✓ own the voice capture. If an agent turn is also running,
                        // keep its separate interrupt reachable instead of hiding it for the entire recording
                        // and transcription window (#238). A dedicated row avoids putting a fourth 48dp
                        // action into the already-tight recording bar on compact phones.
                        if (repo.streaming.value) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                                    .heightIn(min = Metric.touch),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StopButton { repo.cancelTurn() }
                            }
                        }
                    } else {
                        val failed = voiceState as? VoiceState.Failed
                        // the computer is slow to answer: not a failure, but Mic offers the same retry
                        val stillWaiting = voiceState is VoiceState.StillWaiting
                        // Two-layer composer (issue #157 follow-up, design: mobile-composer.jsx): the field
                        // owns the full width on top; attach + model chip + the action slot live on an
                        // accessory row below — the chip no longer squeezes what you type on narrow phones.
                        Column(Modifier.readableMeasure().fillMaxWidth().padding(top = 10.dp, bottom = 8.dp)) {
                            // all that survives of the old full-width amber strip: one slim line, and only
                            // once turns are actually about to drop (design: context-occupancy.jsx)
                            val ctxUsed = repo.contextUsed.value
                            val ctxWindow = repo.contextWindow.value
                            if (ctxUsed != null && ctxWindow != null && ctxWindow > 0L &&
                                ctxUsed.toFloat() / ctxWindow >= CONTEXT_CRITICAL_AT
                            ) {
                                ContextCriticalCaption()
                            }
                            // why the action slot reads the way it does, as a NOTE rather than a placeholder
                            // (Chat Master v2). Mid-turn the field stays enabled because sends queue into the
                            // running turn, and saying so is what keeps an editable composer under a "running"
                            // session from reading as disconnected (issue #52) — but as a placeholder that
                            // sentence vanished on the first character typed, which is exactly when it starts
                            // being true. Uploading leads: send waits on the landing, queueing comes after.
                            // Exactly one state ribbon owns this slot. Voice failure leads because Retry is
                            // actionable now; upload progress remains written in the file strip/action slot,
                            // and a running turn still keeps Stop below. Stacking multiple polite live regions
                            // here made the same composer announce two competing states (#238).
                            when {
                                failed != null -> {
                                    val setup = failed.setupIssue
                                    if (setup == null) {
                                        VoiceErrorChip(failed.detail ?: stringResource(failed.res))
                                    } else {
                                        val prompt = stringResource(Res.string.voice_setup_request, failed.detail.orEmpty())
                                        val conversation = repo.convoId.value
                                        VoiceSetupChip(setup, enabled = repo.connected.value && conversation != null) {
                                            repo.requestVoiceSetup(failed, conversation, prompt)
                                        }
                                    }
                                }
                                // the wait is still on and a late transcript will land: the quiet note, not the danger ribbon
                                stillWaiting -> ComposerNote(stringResource(Res.string.voice_still_waiting))
                                // voice input v2: why the dictation in the field was not sent — until the first edit or
                                // send. It outranks the upload, compression and queue notes: a wait still reads in the
                                // action slot, and the queue note is back after that first edit
                                voiceReason != null -> ComposerNote(stringResource(voiceReasonRes(voiceReason)))
                                uploadsBusy -> ComposerNote(
                                    stringResource(
                                        Res.string.composer_uploading,
                                        repo.pendingFiles.count { it.state == FileUpState.Uploading || it.state == FileUpState.Queued },
                                        repo.pendingFiles.size,
                                    ),
                                )
                                compressing -> ComposerNote(stringResource(Res.string.composer_compressing))
                                repo.streaming.value -> ComposerNote(stringResource(Res.string.message_queued_hint))
                            }
                            val stagedContent = input.isNotBlank() || hasReady || hasLanded
                            // Chat Rhythm v1: field and tool row share ONE surface/hairline container (16dp radius)
                            // instead of a bordered field over a lane of bordered pills — every control stays, the
                            // repeated frames go. Its 16dp inset keeps the field's trailing Mic flush with the edge.
                            val composerShape = RoundedCornerShape(16.dp)
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(composerShape)
                                    .background(Tok.surface).border(1.dp, Tok.hair, composerShape),
                            ) {
                                ComposerField(
                                    composer,
                                    // the placeholder names the REAL backend of this session — a Codex/OpenCode/Kimi
                                    // conversation invited you to "Message Claude…" for as long as it was hardcoded
                                    placeholder = if (repo.pendingImages.isNotEmpty() || repo.pendingFiles.isNotEmpty()) {
                                        stringResource(Res.string.add_message_hint)
                                    } else {
                                        stringResource(Res.string.message_agent_hint, agentName(repo.sessionAgent.value ?: AgentKind.CLAUDE))
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    focusRequester = composerFocus,
                                    framed = false,
                                    // #238: neither Send nor Stop may evict voice. Mic lives inside the
                                    // full-width field rather than competing for the accessory lane's width, so
                                    // the ordinary composer offers it in every state it is shown — idle, staged,
                                    // uploading, and mid-turn with nothing typed, which is precisely when you
                                    // want to dictate the message the ribbon above promises to queue.
                                    trailingAction = {
                                        val retry = failed != null || stillWaiting
                                        VoiceActionButton(retry) { if (retry) repo.retryVoice() else repo.startVoice() }
                                    },
                                )
                                // one tap to any other session you're juggling, across projects (issue #165).
                                // Came DOWN here from the header, which had no width left to give and made a
                                // bare count square read as a badge — same cure the model chip got, so the two
                                // shallow entrances share the lane.
                                val workingSet = repo.workingSet()
                                // uploads still moving → send WAITS: the landing must finish before the
                                // @-references exist. Staged content earns Send even mid-turn, because Claude's
                                // stream-json input queues a mid-turn user message and weaves it into the
                                // running turn at the next tool boundary (verified on 2.1.201).
                                // a compressing photo holds the send the same way (sendPrompt refuses it): the
                                // status slot stands in Send's place instead of a Send that does nothing
                                val sendWaits = preparingAttachment || uploadsBusy || (compressing && stagedContent)
                                val showSend = stagedContent && !sendWaits
                                val showStop = repo.streaming.value
                                ComposerAccessoryLane(
                                    actionCount = (if (showStop) 1 else 0) + (if (sendWaits || showSend) 1 else 0),
                                    leading = {
                                        val attachInteraction = remember { MutableInteractionSource() }
                                        val attachPressed by attachInteraction.collectIsPressedAsState()
                                        // "+" now opens the attach sheet (Photo · File) and rotates into "×" while
                                        // it's up (issue #90, design: file-attach.jsx); the image flow is one tap
                                        // deeper but unchanged. The glyph is drawn, so the button has to carry the
                                        // name itself — icon-only actions get an accessible name (Chat Master v2).
                                        val attachLabel = stringResource(Res.string.attach_menu)
                                        IconButton(
                                            enabled = !preparingAttachment,
                                            onClick = {
                                                attachSheet = !attachSheet
                                                if (attachSheet) focus.clearFocus()
                                            }, interactionSource = attachInteraction,
                                            modifier = Modifier.size(Metric.touch).semantics { contentDescription = attachLabel },
                                        ) {
                                            AttachPlusGlyph(
                                                open = attachSheet,
                                                tint = if (attachSheet || repo.pendingImages.isNotEmpty() || repo.pendingFiles.isNotEmpty() || attachPressed) Tok.accent else Tok.tx2,
                                            )
                                        }
                                        // model chip (issue #157): the high-frequency switch rides the composer — one tap
                                        // straight to the picker (the ⋯ → Model path stays; this is the shallow entrance).
                                        // Dimmed mid-turn: the running turn keeps its model, so the entrance rests until
                                        // the next turn can take a switch.
                                        ModelChip(
                                            label = modelChipLabel(repo.model.value).ifBlank { stringResource(Res.string.value_model_default) },
                                            open = showModelSheet,
                                            enabled = !repo.streaming.value,
                                            contentDescription = stringResource(Res.string.qa_model),
                                            // relaxed on the accessory row (mobile-composer.jsx; desktop keeps 82), and
                                            // lowered by the lane itself when that keeps the tool row on one line
                                            labelMax = LocalComposerModelLabelMax.current,
                                            flat = true, // Chat Rhythm v1: a text control inside the one container
                                        ) { showModelSheet = true }
                                        SessionStackChip(workingSet.otherCount, workingSet.attention, flat = true) { showSessions = true }
                                        // context occupancy came IN here from a pill that floated over the message
                                        // tail — unreadable as a control, and it covered the last line (design:
                                        // context-occupancy.jsx, Option C). Last in the leading group, so it is the
                                        // first thing to WRAP — never the first thing to be dropped.
                                        ContextGauge(
                                            repo.contextUsed.value,
                                            repo.contextWindow.value,
                                            // the actions are a sibling group with their own width now, so nothing
                                            // outside this group is hidden from the gauge's own constraints
                                            reserveEnd = 0.dp,
                                            flat = true,
                                        ) { showSessionInfo = true }
                                    },
                                    actions = { actionModifier ->
                                        // the ■ stays put while a turn runs; typed text adds Send NEXT TO it instead
                                        // of replacing it — mirrors Claude Code, where interrupt (Esc) and
                                        // queue-a-message (Enter) coexist
                                        if (showStop) StopButton(actionModifier) { repo.cancelTurn() }
                                        if (uploadsBusy) {
                                            UploadStatusSlot(
                                                stringResource(
                                                    Res.string.composer_uploading,
                                                    repo.pendingFiles.count { it.state == FileUpState.Uploading || it.state == FileUpState.Queued },
                                                    repo.pendingFiles.size,
                                                ),
                                                modifier = actionModifier,
                                            )
                                        } else if (sendWaits) {
                                            UploadStatusSlot(stringResource(if (preparingAttachment) Res.string.attach_preparing else Res.string.composer_compressing), modifier = actionModifier)
                                        } else if (showSend) {
                                            val sendLabel = stringResource(Res.string.send)
                                            ComposerLaneActionButton(
                                                onClick = {
                                                    // read the state at TAP time (composer.text), not the composition-captured
                                                    // `input` — a same-frame IME commit racing the tap must still be sent
                                                    val t = composer.text.trim()
                                                    // a gated send (degraded session, issue #65) returns false — keep the text for the retry
                                                    if ((t.isNotBlank() || hasReady || hasLanded) && repo.sendPrompt(t)) { composer.clear(); repo.clearDraft(draftKey) }
                                                },
                                                filled = true, contentDescription = sendLabel, modifier = actionModifier,
                                                // long-press → schedule this message for later (issue #137). Text-only:
                                                // images/files can't ride a schedule (nothing is uploaded at fire time).
                                                onLongClick = { if (composer.text.isNotBlank()) showScheduleSheet = true },
                                            )
                                        }
                                    },
                                    // inside the container: its border is the edge, so the 48dp slots sit close to it
                                    contentPadding = PaddingValues(start = 2.dp, end = 4.dp, bottom = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        viewer?.let { (set, idx) ->
            // lean history: a row's pictures may be previews. Each page shows the full version once the
            // repository holds it, and the page in view asks for it — reading the two state maps here is what
            // swaps the picture in place when the reply lands.
            ImageViewer(
                images = set.images.mapIndexed { i, preview -> set.refAt(i)?.let { repo.fullImages[it] } ?: preview },
                startIndex = idx,
                pictureAt = { i ->
                    val ref = set.refAt(i)
                    when {
                        ref == null || ref in repo.fullImages -> ViewerPicture.FULL
                        repo.fullImageUnavailable[ref] == true -> ViewerPicture.UNAVAILABLE
                        else -> ViewerPicture.LOADING
                    }
                },
                onPageShown = { i -> set.refAt(i)?.let { repo.requestFullImage(it, set.seq, i) } },
            ) { viewer = null }
        }
        videoViewer?.let { VideoPlayerOverlay(it) { videoViewer = null } } // issue #98
        if (repo.micPermissionSheet.value) {
            MicPermissionSheet(
                onOpenSettings = { openAppSettings(); repo.dismissMicSheet() },
                onDismiss = repo::dismissMicSheet,
            )
        }
        if (showModeSheet) {
            ModeSheet(
                current = repo.mode.value, rules = repo.allowRules, switching = repo.switching.value, workdir = repo.workdir.value,
                agent = repo.sessionAgent.value, // OpenCode renders the immutable full-access notice, not a ladder
                nativeMode = repo.permissionMode.value,
                autoAvailable = repo.supportsPermissionMode(dev.ccpocket.protocol.CLAUDE_PERMISSION_MODE_AUTO),
                // the connected daemon's own permission vocabulary; empty (older daemon) → built-in table
                modePresets = repo.sessionAgent.value?.let { repo.modePresetsFor(it) }.orEmpty(),
                onSelect = { mode, native -> repo.switchMode(mode, native) }, // keep the sheet open so the "switching" state shows
                onClearRule = { repo.clearRule(it) }, onClearAll = { repo.clearAllRules() },
                onDismiss = { showModeSheet = false },
            )
        }
        if (showScheduleSheet) {
            // schedule send (issue #137): fires the composer text into THIS session later
            val scheduledNote = stringResource(Res.string.schedule_created_note)
            ScheduleSendSheet(
                text = composer.text.trim(),
                onSchedule = { runAtMs, repeat ->
                    val t = composer.text.trim()
                    if (t.isNotBlank() && repo.createSchedule(t, runAtMs, repeat = repeat)) {
                        composer.clear(); repo.clearDraft(draftKey)
                        repo.messages.add(dev.ccpocket.app.data.ChatItem.Sys(scheduledNote))
                    }
                },
                onDismiss = { showScheduleSheet = false },
            )
        }
        if (showSessionInfo) SessionInfoSheet(
            repo,
            onDismiss = { showSessionInfo = false },
        )
        if (showQuickActions) {
            QuickActionsSheet(
                repo,
                onTerminal = { showTerminal = true },
                onMode = { showModeSheet = true },
                onFiles = { repo.fetchChangedFiles(); showChangedFiles = true },
                // the Git tab's entrance (issue #280). Owner-only on the wire; here it is simply the
                // peer of Terminal and Changed files it is drawn as.
                onGit = { showGit = true },
                onHelp = { showHelp = true },
            ) { showQuickActions = false }
        }
        // ── rewind / fork (issue #282, design frames A + B) ──
        // Two sheets, never both: the long-press menu hands off to the confirmation, which is the only
        // path to an actual cut. The menu carries Copy as well, so the gesture answers the whole "what
        // can I do with this message" question rather than just the new half of it.
        rewindMenuFor?.let { turn ->
            val clip = LocalClipboardManager.current
            PocketSheet({ rewindMenuFor = null }) {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp, top = 4.dp)) {
                    Text(
                        renderClip(turn.text), color = Tok.tx2, fontSize = 13.sp, lineHeight = 18.sp,
                        maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    RewindSheetActionRow(stringResource(Res.string.code_copy)) {
                        clip.setText(AnnotatedString(turn.text)); rewindMenuFor = null
                    }
                    RewindMenuItems(enabled = !repo.rewindBlockedByTurn()) { mode ->
                        rewindMenuFor = null
                        repo.startRewind(turn, mode)
                    }
                }
            }
        }
        repo.rewindSheet.value?.let { sheet ->
            PocketSheet({ repo.cancelRewind() }) {
                RewindConfirmBody(sheet, onCancel = { repo.cancelRewind() }, onConfirm = { repo.confirmRewind() })
            }
        }
        // the composer chip's direct model sheet (issue #157) — same picker, no quick-actions detour
        if (showModelSheet) ModelSheet(repo) { showModelSheet = false }
        if (showChangedFiles) ChangedFilesSheet(repo, onOpen = { repo.openTappedFile(it) }) { showChangedFiles = false }
        if (showBgJobs) BackgroundJobsSheet(repo.backgroundJobs, onStop = { repo.stopBackgroundJob(it.id) }) { showBgJobs = false }
        if (showSwitcher) dev.ccpocket.app.ui.fleet.MachineSwitcherSheet(repo, onDismiss = { showSwitcher = false }, onManage = onOpenFleet)
        // #165: leaving for another session saves this one's draft first — same contract as the back button,
        // which is the only other way out of a chat
        // The general foreground poll pauses while streaming. Keep the other agents fresh only
        // while the cross-project list is actually visible during that turn.
        if (showSessions && repo.streaming.value && repo.inForeground && repo.phase.value == ConnPhase.Ready) {
            LaunchedEffect(repo) {
                while (true) {
                    repo.refreshDirectoriesSilently()
                    delay(12_000)
                }
            }
        }
        if (showSessions) SessionSwitcherSheet(
            set = repo.workingSet(),
            onSelect = { repo.saveDraft(draftKey, input); repo.switchToSession(it) },
            onAllProjects = { repo.saveDraft(draftKey, input); repo.backToDirectories() },
            onDismiss = { showSessions = false },
        )
        // the header "+": the Projects FAB's own sheet (#260), its chips prefilled with this conversation's project
        // and agent, and one calm line on what happens to the chat being left (new-session-from-chat-v1)
        if (showNewTask) {
            val dirsSnapshot = repo.directories.toList()
            val agentFilter = repo.agentFilter.value
            val dirs = remember(dirsSnapshot, agentFilter) { filterDirectoriesByAgent(dirsSnapshot, agentFilter) }
            val ask = repo.pendingAsk.value
            // only what is TRUE of the chat being left: a pending question or approval keeps waiting, a running turn
            // keeps running — and an idle chat gets no line at all, since nothing of it would "keep running"
            val leaving = when {
                ask != null && ask.isQuestion -> Res.string.new_task_keeps_running_question
                ask != null -> Res.string.new_task_keeps_running_approval
                repo.streaming.value -> Res.string.new_task_keeps_running
                else -> null
            }
            NewTaskSheet(
                repo = repo,
                dirs = dirs, // the Projects list's own source and filter
                // the folder browser (DirectoryPickerSheet and the two sheets it hands off to) is wired on the
                // Projects screen only; the chat has no route to it, so here the row just closes the sheet
                onBrowseOther = closeNewTask,
                onDismiss = closeNewTask,
                quietStatus = leaving?.let { stringResource(it) },
                onStarted = {
                    // leaving this chat starts here: its draft is saved first — the switcher's contract above
                    repo.saveDraft(draftKey, input)
                    sentFromHere = true
                    val lent = lentPicks
                    repo.followNewTaskFromChat(onDelivered = { lent?.restore(repo) })
                },
            )
        }
    }
}

/** The Projects FAB's Fast Start picks a chat borrowed while its own "+" sheet is up (see [ChatScreen]). */
private data class NewTaskPicks(val dir: String?, val agent: AgentKind?) {
    fun restore(repo: PocketRepository) {
        repo.newTaskDir.value = dir
        repo.newTaskAgent.value = agent
    }
}

/** The "/" autocomplete panel above the composer: tap a row to fill the input with the command. */
@Composable
private fun SlashCommandMenu(commands: List<SlashCommand>, onPick: (SlashCommand) -> Unit) {
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp).background(Tok.raised).padding(vertical = 4.dp)) {
        items(commands) { cmd ->
            Column(Modifier.fillMaxWidth().clickable { onPick(cmd) }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "/${cmd.name}", color = Tok.accent, fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        style = tightCenter(13.sp),
                    )
                    cmd.argumentHint?.let {
                        Text(" $it", color = Tok.muted, fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 1, style = tightCenter(12.sp))
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        stringResource(
                            when (cmd.source) {
                                CommandSource.BUILTIN -> Res.string.cmd_source_builtin
                                CommandSource.USER -> Res.string.cmd_source_user
                                CommandSource.PROJECT -> Res.string.cmd_source_project
                                CommandSource.SKILL -> Res.string.cmd_source_skill
                            },
                        ),
                        color = Tok.muted, fontSize = 10.sp,
                        style = tightCenter(10.sp),
                    )
                }
                if (cmd.description.isNotBlank()) {
                    Text(cmd.description, color = Tok.tx2, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The composer's "@file" completion panel (issue #75): tap a row to insert its relative path — a folder
 *  drills in (trailing separator, the daemon re-lists it), a file completes the reference. [onView]
 *  (issue #133) docks a quiet eye at a file row's end that opens the file in the viewer instead. */
@Composable
private fun FileCompletionMenu(
    entries: List<dev.ccpocket.protocol.PathEntry>,
    dir: String,
    sep: Char,
    onView: ((dev.ccpocket.protocol.PathEntry) -> Unit)? = null,
    onPick: (dev.ccpocket.protocol.PathEntry) -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(Tok.raised)) {
        Text(
            "@ " + dir.ifEmpty { "." },
            color = Tok.muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 220.dp).padding(bottom = 4.dp)) {
            items(entries) { entry ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(entry) }.padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (entry.isDir) "▸" else " ", color = Tok.muted,
                        fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.width(16.dp),
                    )
                    Text(
                        entry.name + if (entry.isDir) sep.toString() else "",
                        color = if (entry.isDir) Tok.tx else Tok.tx2,
                        fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                        fontWeight = if (entry.isDir) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(vertical = 9.dp),
                    )
                    if (!entry.isDir && onView != null) {
                        IconButton(onClick = { onView(entry) }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                Icons.Rounded.Visibility, stringResource(Res.string.file_view),
                                tint = Tok.muted, modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * #360: the lineage caption, plus the managed-list markers keyed by agent + id ([managedRowKey]) — "original record
 * unavailable" for a member whose native record is gone, "group unclear" for one whose group placement cannot be
 * attributed to a single agent.
 */
private fun managedCaptionOf(
    s: SessionSummary,
    all: List<SessionSummary>,
    missing: Set<String>,
    ambiguous: Set<String> = emptySet(),
): (@Composable () -> Unit)? {
    val fork = forkCaptionOf(s, all)
    val key = s.managedRowKey()
    val gone = key in missing
    val unclear = key in ambiguous
    if (!gone && !unclear) return fork
    return {
        fork?.invoke()
        if (gone) dev.ccpocket.app.ui.session.LineageCaption("⊘", stringResource(Res.string.managed_sessions_unavailable))
        if (unclear) dev.ccpocket.app.ui.session.LineageCaption("?", stringResource(Res.string.managed_sessions_group_ambiguous))
    }
}

/**
 * A fork child's list caption (issue #282, design frame D1): "⑂ fork of ‹original›", as a [SessionListRow]
 * caption slot so it sits inside the row's text column — aligned under the title, above the metadata —
 * instead of dangling below the row as an unowned line.
 *
 * Null (no slot at all) when [s] is not a fork, or when its parent is not in this view: a caption naming a
 * session you cannot reach from here is worse than no caption. A rewind child gets none either — its
 * lineage is told from the other end, by the folded original's own "↩ rewound → …".
 */
private fun forkCaptionOf(s: SessionSummary, all: List<SessionSummary>): (@Composable () -> Unit)? =
    forkParentTitle(s, all)?.let { parent -> { ForkLineageCaption(parent) } }

@Composable
private fun MessageItem(
    m: ChatItem,
    // Workflow run bound to a Workflow tool card (issue #106) — null with an old daemon or for other tools
    workflowRun: dev.ccpocket.protocol.WorkflowRun? = null,
    // which backend is speaking — the Agent turn is labeled with its real name, never a generic "Assistant"
    agent: AgentKind? = null,
    // false inside a run of consecutive tool calls: the run shares ONE "Tool" source label, because each
    // band's own tool chip already names its call and repeating the label between bands only cost air
    toolSourceLabeled: Boolean = true,
    onOpenWorkflow: (String) -> Unit = {},
    onOpenImages: (ChatImages, Int) -> Unit = { _, _ -> },
    onOpenVideo: (dev.ccpocket.app.data.SentFile) -> Unit = {},
    onTightenAutoRun: (ChatItem.AutoRun) -> Unit = {},
    // long-press on a USER turn opens the rewind/fork menu (issue #282). Null = no entry at all: the
    // caller passes null when the row has no transcript coordinates (old daemon / non-Claude backend),
    // so the affordance is absent rather than present-and-broken.
    onLongPressUser: ((ChatItem.User) -> Unit)? = null,
    // a member of an opened process fold (Tool Process Live v1): drawn inside the fold's card, whose header is
    // its label and whose hairlines are its rules — so no "Tool" source label and an unframed band
    inProcessBlock: Boolean = false,
    // …and the fold's verdict on a tool member, so the band says "No result" exactly when the header counts it so
    processStep: dev.ccpocket.app.data.StepState? = null,
    // voice memo → tasks: a batch is sending into this chat right now — what a still-pending memo bubble means
    memoSending: Boolean = false,
) {
    when (m) {
        // Mobile UI 2.0: a quiet uppercase source label above each ordinary turn is all the structure the
        // stream needs to tell User / Agent / Tool apart — no permanent timeline rail, no card stack.
        // Chat Master v2: the user turn is a full-width LIST entry, not a bubble. The trailing source
        // label is what says "you"; the container that used to say it cost a 300dp cap, so a pasted log or
        // a long prompt reflowed into a narrow ribbon while the agent's reply beside it read at full
        // measure — two grammars for the same conversation. Everything the turn carries is unchanged.
        // The rewind/fork gesture (issue #282) rides the WHOLE turn — label, images, chips, gutters —
        // but deliberately does NOT replace the inner SelectionContainer: drag-select-to-copy is the
        // iOS text path (issue #5) and the project's selection contract is load-bearing, so a long press
        // landing on the glyphs themselves still starts a selection. Indication is suppressed and the
        // tap arm left empty so the row keeps behaving exactly as before for every non-long gesture.
        is ChatItem.User -> if (m.compactSummary) CompactSummaryCard(m.text) else Column(
            Modifier.fillMaxWidth().let { base ->
                if (onLongPressUser == null) base else base.combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                    onLongClick = { onLongPressUser(m) },
                )
            },
        ) {
            // issue #397: users read their own prompts and the agent's replies as one undifferentiated
            // stream ("都混在一起，不容易分辨"). The turn keeps every affordance and its full measure — the
            // neutral enclosure marks "mine" without reopening the Chat Master v2 layout
            // above (still no 300dp cap: a pasted log reflows at the same width as the agent's answer).
            // Chat Rhythm v1: the whole-turn copy rides the source row's trailing end instead of a 复制 line under
            // the text. Unclipped, so the copy target may rise into the gap above the container (see TurnCopyButton);
            // the smaller top inset centres the 28dp row where the old label sat.
            UserTurnContainer(Modifier.fillMaxWidth(), clipContent = false, topPadding = 4.dp) {
                // one-tap copy of the ORIGINAL text, whole — the reliable path on iOS where select-to-copy has no
                // menu (issue #5); renderClip below trims only what is drawn
                TurnSourceRow(
                    stringResource(if (m.memoTodo != null) Res.string.memo_host_bubble_source else Res.string.chat_you),
                    // a memo bubble copies what the user confirmed, not the fixed prefix it was sent with
                    copyText = (m.memoTodo ?: m.text).takeIf { it.isNotBlank() },
                    user = true,
                )
                Column(
                    Modifier.fillMaxWidth().padding(top = TURN_SOURCE_BODY_GAP),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // images ride the turn whether it was composed here or at the computer (issue #254:
                    // the replay carries them now); imagesTruncated still renders with no tiles at all,
                    // because an image-ONLY prompt the budget shed would otherwise read as an empty turn
                    if (m.images.isNotEmpty() || m.imagesTruncated) {
                        SentImages(m.images, m.imagesTruncated) { i -> onOpenImages(ChatImages(m.images, m.imageRefs, m.seq), i) }
                    }
                    // uploaded files (issue #90): chip per file with its @inbox landing path. Videos (issue
                    // #98) render as a 16:9 card that opens the player; both share the "in workspace" grammar.
                    m.files.forEach { f ->
                        if (isVideoAttachment(f.mediaType, f.name)) SentVideoCard(f) { onOpenVideo(f) } else SentFileChip(f)
                    }
                    val body = m.memoTodo ?: m.text
                    if (body.isNotBlank()) {
                        // renderClip: this row is a single Text paragraph — an ~800 KB replayed prompt
                        // (skill injection) OOM'd iOS on open; render a prefix, copy keeps the whole thing
                        val shown = renderClip(body)
                        SelectionContainer { // drag-select to copy (no native toolbar on iOS)
                            Text(shown, color = Tok.tx, fontSize = 14.sp * LocalFontScale.current, lineHeight = CHAT_BODY_LINE * LocalFontScale.current)
                        }
                        if (shown.length < body.length) TruncatedNote(body.length)
                    }
                    if (m.memoTodo != null) {
                        // Delivery only. A bubble proven unsent is removed, so one that is still pending after
                        // its batch stopped is exactly "submitted, no receipt" — never offered for resend here.
                        dev.ccpocket.app.ui.memo.MemoDeliveryMark(
                            when {
                                m.delivered || !m.pending -> dev.ccpocket.app.memo.MemoTodoState.DELIVERED
                                memoSending -> dev.ccpocket.app.memo.MemoTodoState.SENDING
                                else -> dev.ccpocket.app.memo.MemoTodoState.UNKNOWN
                            },
                        )
                    }
                }
            }
        }
        // the agent flows in the base surface: no container at all, so long prose reads as prose
        // Chat Rhythm v1: the source row names the agent; the body follows 2dp under it, 14/22 with a 10dp paragraph
        // step. The one-tap copy of the whole reply — the raw text as received so far, Markdown included (a quote's
        // own glyph copies plain text, a code block's its code) — sits at the reply's END, where reading it ends and
        // the next step is decided. Every reply segment has its own, so a step between tool calls copies alone.
        is ChatItem.Assistant -> Column {
            TurnSourceRow(agentName(agent ?: AgentKind.CLAUDE), copyText = null)
            Spacer(Modifier.height(TURN_SOURCE_BODY_GAP))
            val scale = LocalFontScale.current
            CompositionLocalProvider(
                LocalTextStyle provides LocalTextStyle.current.copy(lineHeight = CHAT_BODY_LINE * scale),
                LocalMdParagraphGap provides 4.dp,
            ) {
                SelectionContainer { MarkdownText(m.text, Tok.tx) } // drag-select any span to copy
            }
            if (m.text.isNotBlank()) dev.ccpocket.app.ui.chat.TurnCopyFooter(m.text)
        }
        is ChatItem.Thinking -> ThinkingRow(m)
        // a Workflow tool call with a bound run renders the orchestration card (issue #106);
        // without one (old daemon / run trimmed) it falls through to the plain tool row
        is ChatItem.Tool -> if (isWorkflowTool(m.tool) && workflowRun != null) {
            WorkflowCard(workflowRun) { onOpenWorkflow(workflowRun.runId) }
        } else if (isSubagentTool(m.tool)) SubagentCard(m) else {
            val isPlan = m.tool == "ExitPlanMode" || m.tool == "exit_plan_mode"
            var expanded by remember(m) { mutableStateOf(isPlan) } // plans read open by default (issue #10)
            // read-doc-inline handoff (Component 2): a Write/Edit tool card carries the written file's path as
            // its preview (ToolMeta tilde-abbreviates it) — render that path as an openable chip so a tap opens
            // the file in the viewer, while the rest of the card keeps its expand/collapse. Only for file-path
            // tools and only when the preview truly reads as a path (Bash/other previews stay plain text).
            val opener = LocalPathOpener.current
            val openablePath = m.tool in TOOL_FILE_PATH_TOOLS && opener != null && looksLikePath(m.preview)
            Column {
                if (toolSourceLabeled && !inProcessBlock) TurnSourceLabel(stringResource(Res.string.chat_src_tool), Modifier.padding(bottom = 7.dp))
                ToolTurnBand(
                    framed = !inProcessBlock,
                    unknownOutcome = processStep == dev.ccpocket.app.data.StepState.UNKNOWN,
                    // the real tool token, verbatim — "Plan" is the one rename, because that is what
                    // ExitPlanMode's payload actually is
                    tool = if (isPlan) "Plan" else m.tool,
                    preview = m.preview,
                    // ONLY a real outcome. `ok == null` means running or unknown, and neither is a result
                    // worth claiming — the row simply carries no status rather than inventing one.
                    status = m.ok,
                    expanded = expanded,
                    onToggle = { expanded = !expanded },
                    previewSlot = when {
                        m.preview.isBlank() -> null
                        openablePath -> ({ OpenablePathChip(m.preview) { opener!!.open(m.preview) } })
                        isPlan && expanded -> ({ MarkdownText(m.preview, Tok.tx2) }) // plan rendered as markdown
                        else -> null
                    },
                    // the pictures the tool's RESULT returned (issue #332) — a browser screenshot, a
                    // `Read` of a PNG. Tapping opens the same full-screen viewer a sent attachment does,
                    // so there is one way to look at an image in this app.
                    footerSlot = if (m.images.isEmpty() && !m.imagesTruncated) {
                        null
                    } else {
                        ({ ToolResultImages(m.images, m.imagesTruncated) { i -> onOpenImages(ChatImages(m.images, m.imageRefs, m.seq), i) } })
                    },
                )
            }
        }
        is ChatItem.Sys -> Text(
            if (m.isError) stringResource(Res.string.error_prefix, m.text) else m.text,
            color = if (m.isError) Tok.danger else Tok.tx2, fontSize = 12.sp,
        )
        is ChatItem.RuleChip -> AllowChip(m.rule)
        // approval design M2 §9.6: grant-covered auto-run — light audit chip with the 收紧 affordance
        is ChatItem.AutoRun -> AutoRunChip(m) { onTightenAutoRun(m) }
        // the quiet residue of a question exchange: an expandable answered row / a muted withdrawn note
        is ChatItem.QuestionsAnswered -> QuestionsAnsweredRow(m.items)
        is ChatItem.QuestionsWithdrawn -> QuestionsWithdrawnRow()
        // …and asked-but-never-answered (issue #321): read-only and labelled as such, so it can't be
        // mistaken for the live card docked above the composer
        is ChatItem.QuestionsUnanswered -> QuestionsUnansweredRow(m.text)
        // OpenCode asked a question — read-only card (no answer channel yet, issue #210)
        is ChatItem.OpenCodeQuestion -> OpenCodeQuestionCard(m.questions)
        // a live turn's end: quiet ✓ line so "finished" stays visible in the transcript
        is ChatItem.TurnEnded -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Text(
                "✓ " + stringResource(Res.string.turn_done_marker) + (m.seconds?.let { " · ${turnDurLabel(it)}" } ?: ""),
                color = Tok.ok, fontSize = 11.sp,
            )
        }
    }
}

/**
 * Chat Rhythm v1 list rhythm: the space display row [ri] adds above itself, on top of the list's 12dp in-turn step.
 * Where the speaker changes (user ↔ agent side) it makes 24dp. Above a turn with a source row it makes at least
 * 16dp: a user turn's copy target is a 44dp square rising 16dp out of the 28dp row (TurnCopyButton), and the gap is
 * what keeps it off the row above — the one deliberate step past the 12dp in-turn spec. BELOW an agent reply it makes
 * the same 16dp, for the mirror reason: the reply's copy sits at its end (TurnCopyFooter) and its square reaches 16dp
 * down out of the footer row.
 */
private fun dev.ccpocket.app.data.ChatPresentation.rhythmExtraAbove(ri: Int): Dp {
    if (ri <= 0) return 0.dp
    fun itemOf(r: ChatRow?) = (r as? ChatRow.Original)?.takeIf { it.groupKey == null }?.let { items.getOrNull(it.sourceIndex) }
    val cur = itemOf(rows.getOrNull(ri))
    val prev = itemOf(rows.getOrNull(ri - 1))
    return when {
        (cur is ChatItem.User) != (prev is ChatItem.User) -> 12.dp
        (cur is ChatItem.User && !cur.compactSummary) || cur is ChatItem.Assistant || prev is ChatItem.Assistant -> 4.dp
        else -> 0.dp
    }
}

/** Chat Rhythm v1 body line height (with the 14sp body); multiplied by the chat text scale like the size is. */
private val CHAT_BODY_LINE = 22.sp

/** The built-in tools whose ToolMeta preview is a file path (ToolMeta.kt) — the ones whose transcript
 *  card can turn its path into an openable chip (read-doc-inline handoff, Component 2). */
private val TOOL_FILE_PATH_TOOLS = setOf("Write", "Edit", "MultiEdit", "NotebookEdit")

/** A conservative "does this preview read as a single filesystem path?" guard, so only a real path gets
 *  the openable chip — a multi-line or slash-less preview stays plain text. The `{`/`"` reject is the
 *  mixed-version guard: an OLD daemon still sends a file-write preview as raw input JSON (which contains a
 *  slash), and that must NOT be mistaken for a path — a new daemon sends the clean tilde path instead. */
private fun looksLikePath(s: String): Boolean =
    s.isNotBlank() && '\n' !in s && '{' !in s && '"' !in s &&
        (s.startsWith("~/") || s.startsWith("/") || (s.length >= 2 && s[1] == ':') || '/' in s || '\\' in s)

/** read-doc-inline handoff (Component 2): the openable file-path chip on a Write/Edit tool card — a
 *  terracotta-tinted bordered pill that reads as "tap to open", its own hit target so tapping it opens
 *  the file while the rest of the card still toggles expand. Monospace path + a trailing open glyph. */
@Composable
private fun OpenablePathChip(path: String, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Tok.accent.copy(alpha = 0.10f))
            .border(1.dp, Tok.accent.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            path, color = Tok.tx, fontFamily = FontFamily.Monospace, fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, style = tightCenter(12.sp), modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(7.dp))
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = Tok.accent, modifier = Modifier.size(13.dp))
    }
}

/** A turn's wall-clock as "42s" / "1m 3s". `internal` so the desktop ChatPane renderer shares it. */
internal fun turnDurLabel(s: Int) = if (s >= 60) "${s / 60}m ${s % 60}s" else "${s}s"

/** The ■ interrupt button in the composer action slot — same glyph whether it rides beside Send or stands alone. */
@Composable
private fun StopButton(modifier: Modifier? = null, onClick: () -> Unit) {
    val stopLabel = stringResource(Res.string.stop)
    if (modifier == null) {
        // Capture mode keeps the existing compact circular interrupt beside the round recording controls.
        RoundActionButton(onClick = onClick, filled = false, contentDescription = stopLabel) {
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(2.dp)).background(Tok.accent))
        }
    } else {
        ComposerLaneActionButton(
            onClick = onClick,
            filled = false,
            contentDescription = stopLabel,
            modifier = modifier,
        )
    }
}

/**
 * Uploads still moving: the trailing slot holds STATUS, not an action (#238 · V3).
 *
 * The spinner ring around a muted arrow is the design's own upload treatment (file-attach.jsx), and it
 * keeps the same 48 dp slot the live actions use so the lane does not shift when the file lands. What it
 * must never be is a Button: a disabled Send would announce itself as a send you are not allowed to make,
 * when the truth is that there is nothing to send until the workspace path exists. So it carries the
 * upload sentence as its name, offers no click, and claims no role.
 */
@Composable
private fun UploadStatusSlot(label: String, modifier: Modifier = Modifier) {
    val target = if (LocalDensity.current.fontScale >= 1.5f) 58.dp else Metric.touch
    Box(
        modifier.widthIn(min = 84.dp).height(target).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Tok.base).border(1.dp, Tok.hair, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            SpinnerRing(30.dp, 2.dp)
            Icon(SendArrowIcon, null, tint = Tok.muted, modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * The one named Mic action, riding the composer field's trailing slot (#238).
 *
 * Deliberately NOT a [RoundActionButton]. That button draws a 44dp hairline circle, which inside the field
 * lands a second outline a couple of points inside the field's own rounded hairline — a frame within a
 * frame, and the heaviest thing in a composer whose whole grammar is quiet. Here the visible mark is an
 * inset 34dp plate with no border of its own; the [Metric.touch] target and the accessible name are
 * unchanged. The bordered circle stays the grammar of the free-standing round actions (recording Done,
 * capture Stop), which have no field around them to collide with.
 */
@Composable
private fun VoiceActionButton(failed: Boolean, onClick: () -> Unit) {
    // Failed always invokes retryVoice(): it re-transcribes a retained capture when available, or falls
    // back to a new recording. Calling that action "Dictate" concealed the retry from screen readers.
    val actionLabel = stringResource(if (failed) Res.string.retry_voice_input else Res.string.dictate)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val plate = RoundedCornerShape(11.dp)
    // The target stays the full 48dp square, but it is transparent — so the default ripple would flood a
    // block half again the size of the mark it belongs to. Press is drawn on the plate instead, the same
    // interaction-source pattern the attach button and the approval FAB already use.
    Box(
        Modifier.size(Metric.touch)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = actionLabel },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(34.dp).clip(plate).background(
                when {
                    pressed -> Tok.accent.copy(alpha = 0.14f)
                    // failure keeps the accent at rest: retrying is the one thing left to do here
                    failed -> Tok.accent.copy(alpha = 0.10f)
                    else -> Tok.raised
                },
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MicIcon, null, tint = if (failed || pressed) Tok.accent else Tok.tx2, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun Label(text: String) =
    Text(text, color = Tok.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))

/**
 * A section label that can carry the list's view-mode toggle on its trailing edge (issue #260).
 *
 * The toggle used to live in the search row above the list; with that row gone it rides the FIRST group
 * label instead — beside the thing it reshapes, rather than in chrome of its own. [label] may be null for
 * the case where the list leads straight into rows and there is no group to name: the control still needs
 * a home, and a bare 44 dp row is a smaller price than an invented heading.
 */
@Composable
private fun SectionLabel(label: String?, showToggle: Boolean, tree: Boolean, onToggle: () -> Unit) {
    if (!showToggle) { label?.let { Label(it) }; return }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { label?.let { Label(it) } }
        ViewToggle(tree, onToggle)
    }
}

/**
 * "Thinking…" activity row: a pulsing dot + label shown while a turn is running but nothing live is on
 * screen yet (just-sent, or re-entered mid-turn where the streamed reasoning wasn't in the transcript).
 */
@Composable
private fun WorkingRow() {
    Row(
        Modifier.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PulseDot(Tok.muted)
        Text(stringResource(Res.string.thinking_streaming), color = Tok.muted, fontSize = 12.5.sp, fontStyle = FontStyle.Italic, style = tightCenter(12.5.sp))
    }
}

/** Queued-behind-a-running-turn cue: the ack'd prompt sits in the CLI's queue while the in-flight turn
 *  stays silent past the deadline. Calm status (the queued case is healthy) in [WorkingRow]'s visual family,
 *  and deliberately NOT tappable — the original is still queued, so a resend would run it twice. */
@Composable
private fun QueuedRow() {
    Row(
        Modifier.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PulseDot(Tok.muted, size = 5.dp)
        Text(stringResource(Res.string.msg_queued), color = Tok.muted, fontSize = 12.5.sp, fontStyle = FontStyle.Italic, style = tightCenter(12.5.sp))
    }
}

/** Delivered-but-no-turn cue (issue #104): a restrained, tappable row that replaces the "thinking" tail
 *  when a prompt was acked but produced nothing. Warn-toned (not an alarming error), one tap re-runs it. */
@Composable
private fun NoResponseRow(onResend: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onResend).padding(vertical = 3.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PulseDot(Tok.warn, size = 5.dp)
        Text(stringResource(Res.string.msg_no_response), color = Tok.warn, fontSize = 12.5.sp, style = tightCenter(12.5.sp))
    }
}

/** Extended reasoning, collapsed to one italic line; expands to the full text behind a hairline rule. */
@Composable
private fun ThinkingRow(m: ChatItem.Thinking) {
    var expanded by remember(m.seconds == null) { mutableStateOf(false) }
    Column {
        Row(
            Modifier.clip(RoundedCornerShape(6.dp)).clickable { expanded = !expanded }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (expanded) "▾ " else "▸ ", color = Tok.muted, fontSize = 11.sp, style = tightCenter(11.sp))
            Text(
                m.seconds?.let { stringResource(Res.string.thought_for, it) } ?: stringResource(Res.string.thinking_streaming),
                color = Tok.muted, fontSize = 12.5.sp, fontStyle = FontStyle.Italic,
                style = tightCenter(12.5.sp),
            )
        }
        if (expanded && m.text.isNotBlank()) {
            Row(Modifier.height(IntrinsicSize.Min).padding(start = 5.dp, top = 2.dp)) {
                Box(Modifier.width(1.dp).fillMaxHeight().background(Tok.hair))
                Text(
                    m.text, color = Tok.muted, fontSize = 12.5.sp, fontStyle = FontStyle.Italic, lineHeight = 18.sp,
                    modifier = Modifier.padding(start = 13.dp),
                )
            }
        }
    }
}

/** The design's connection/live indicator: a softly pulsing dot (scale 1→0.82, alpha 1→0.45, ~1.25s). */
@Composable
internal fun PulseDot(color: Color, size: Dp = 6.dp) {
    val pulse by rememberInfiniteTransition().animateFloat(
        initialValue = 1f, targetValue = 0.45f,
        animationSpec = infiniteRepeatable(tween(625), RepeatMode.Reverse),
    )
    Box(
        Modifier.size(size)
            .graphicsLayer { alpha = pulse; scaleX = 0.82f + 0.18f * pulse; scaleY = 0.82f + 0.18f * pulse }
            .clip(CircleShape).background(color),
    )
}

/** Floating pill over the message list when the user has scrolled away from the bottom. */
@Composable
private fun JumpToLatestPill(modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier.shadow(6.dp, shape).clip(shape).background(Tok.raised).border(1.dp, Tok.hair, shape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Tok.tx2, modifier = Modifier.size(14.dp))
        Text(stringResource(Res.string.jump_to_latest), color = Tok.tx2, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, style = tightCenter(12.5.sp))
    }
}

/** "2h ago"-style relative time; tolerates daemon timestamps in seconds or millis. */
@Composable
internal fun relativeTime(epoch: Long): String {
    val ms = if (epoch < 1_000_000_000_000L) epoch * 1000 else epoch
    val min = ((dev.ccpocket.app.epochMillis() - ms).coerceAtLeast(0)) / 60_000
    return when {
        min < 1 -> stringResource(Res.string.time_just_now)
        min < 60 -> stringResource(Res.string.time_minutes_ago, min)
        min < 24 * 60 -> stringResource(Res.string.time_hours_ago, min / 60)
        min < 48 * 60 -> stringResource(Res.string.time_yesterday)
        else -> stringResource(Res.string.time_days_ago, min / (24 * 60))
    }
}

/** Resolve a repo [StatusMsg] into display text — substitutes the optional %1$s detail argument. */
@Composable
internal fun StatusMsg.resolve(): String = arg?.let { stringResource(res, it) } ?: stringResource(res)
