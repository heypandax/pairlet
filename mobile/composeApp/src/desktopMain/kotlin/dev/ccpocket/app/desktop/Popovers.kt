package dev.ccpocket.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupPositionProvider
import dev.ccpocket.app.resources.Res
import dev.ccpocket.app.resources.label_agent
import dev.ccpocket.app.resources.label_effort
import dev.ccpocket.app.resources.label_mode
import dev.ccpocket.app.resources.label_thinking
import dev.ccpocket.app.resources.label_model
import dev.ccpocket.app.resources.cfg_preset_custom
import dev.ccpocket.app.resources.label_agent_preset
import dev.ccpocket.app.resources.value_model_default
import dev.ccpocket.app.resources.mode_accept_short
import dev.ccpocket.app.resources.mode_auto_short
import dev.ccpocket.app.resources.mode_bypass_short
import dev.ccpocket.app.resources.mode_default_short
import dev.ccpocket.app.resources.mode_plan_short
import dev.ccpocket.app.resources.model_custom_label
import dev.ccpocket.app.resources.model_gateway_alias_note
import dev.ccpocket.app.resources.model_gateway_note
import dev.ccpocket.app.resources.model_gateway_section
import dev.ccpocket.app.resources.model_gateway_show
import dev.ccpocket.app.resources.model_gateway_suggested
import dev.ccpocket.app.resources.model_next_turn_note
import dev.ccpocket.app.resources.model_section_anthropic
import dev.ccpocket.app.resources.new_path_start
import dev.ccpocket.app.resources.new_session_mode_unavailable
import dev.ccpocket.app.resources.new_session_title
import dev.ccpocket.app.resources.opencode_mode_note
import dev.ccpocket.app.resources.opencode_mode_title
import dev.ccpocket.app.resources.opencode_models_loading
import dev.ccpocket.app.resources.popover_where
import dev.ccpocket.app.resources.qa_clear
import dev.ccpocket.app.resources.qa_clear_armed
import dev.ccpocket.app.resources.qa_compact
import dev.ccpocket.app.resources.qa_terminal
import dev.ccpocket.app.resources.quick_actions_title
import dev.ccpocket.app.resources.fast_mode
import dev.ccpocket.app.ui.fastModeDetail
import dev.ccpocket.app.ui.fastModeChoices
import dev.ccpocket.app.ui.fastModeLabel
import dev.ccpocket.app.data.advertisesFastTier
import dev.ccpocket.app.resources.value_off
import dev.ccpocket.app.resources.value_on
import dev.ccpocket.app.resources.value_default
import dev.ccpocket.app.theme.Tok
import dev.ccpocket.app.ui.AgentGlyph
import kotlinx.coroutines.delay
import dev.ccpocket.app.ui.AutoSizeSingleLineText
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import dev.ccpocket.app.ui.CLAUDE_MODEL_OPTIONS
import dev.ccpocket.app.ui.CODEX_MODEL_OPTIONS
import dev.ccpocket.app.ui.CodexCatalogRefreshButton
import dev.ccpocket.app.ui.CodexCatalogStatus
import dev.ccpocket.app.ui.codexCatalogStatusText
import dev.ccpocket.app.ui.GatewayModelPreset
import dev.ccpocket.app.ui.GatewayVendorMonogram
import dev.ccpocket.app.ui.gatewayRowsFrom
import dev.ccpocket.app.ui.gatewayHostLabel
import dev.ccpocket.app.ui.matchesGatewayHost
import dev.ccpocket.app.ui.ModelChoice
import dev.ccpocket.app.ui.modelChipLabel
import dev.ccpocket.app.ui.supportsCustomModelId
import dev.ccpocket.app.ui.recommendedGatewayPresets
import dev.ccpocket.app.ui.agentColor
import dev.ccpocket.app.ui.agentName
import dev.ccpocket.app.ui.agentTintBorder
import dev.ccpocket.app.ui.agentTintFill
import dev.ccpocket.protocol.AGENT_DISPLAY_ORDER
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.AgentPresetInfo
import dev.ccpocket.protocol.CLAUDE_PERMISSION_MODE_AUTO
import dev.ccpocket.protocol.PermissionMode

internal data class DkMode(
    val label: StringResource,
    val token: String,
    val mode: PermissionMode,
    val dot: Color,
    val danger: Boolean = false,
    val nativeMode: String? = null,
)

internal val CLAUDE_MODES = listOf(
    DkMode(Res.string.mode_default_short, "default", PermissionMode.DEFAULT, Tok.tx2),
    DkMode(Res.string.mode_accept_short, "acceptEdits", PermissionMode.ACCEPT_EDITS, Tok.ok),
    DkMode(Res.string.mode_plan_short, "plan", PermissionMode.PLAN, Tok.info),
    DkMode(Res.string.mode_bypass_short, "bypass", PermissionMode.BYPASS_PERMISSIONS, Tok.warn, danger = true),
)
internal val CLAUDE_AUTO_MODE =
    DkMode(Res.string.mode_auto_short, CLAUDE_PERMISSION_MODE_AUTO, PermissionMode.DEFAULT, Tok.accent, nativeMode = CLAUDE_PERMISSION_MODE_AUTO)

/** Desktop's rendering model for the shared permission contract. */
internal fun desktopModeChoices(agent: AgentKind, autoAvailable: Boolean = false): List<DkMode> = when (agent) {
    AgentKind.CLAUDE -> CLAUDE_MODES + if (autoAvailable) listOf(CLAUDE_AUTO_MODE) else emptyList()
    // #333: Kimi and dsh drop Accept edits — neither backend has an equivalent, and the shared
    // agentModeChoices ladder has said so since #255. The desktop listing all four rungs was a
    // divergence, not a design: picking "Accept edits" here started the session on plain DEFAULT and the
    // label lied about it for the session's whole life.
    AgentKind.KIMI, AgentKind.DSH -> CLAUDE_MODES.filterNot { it.mode == PermissionMode.ACCEPT_EDITS }
    AgentKind.CODEX, AgentKind.OPENCODE, AgentKind.ZCODE, AgentKind.ANTIGRAVITY -> CLAUDE_MODES
}

/**
 * The rung the popover should show for [agent], given whatever the user had selected for the PREVIOUS
 * agent (issue #333 review).
 *
 * WHY THIS IS NOT AN INDEX. The popover used to remember a positional `modeIdx` that was never re-keyed
 * on the agent, while [desktopModeChoices] returns ladders of DIFFERENT lengths and orders. Picking
 * "Plan" under Claude (index 2 of 4) and switching to dsh — whose ladder is default/plan/bypass — left
 * index 2 pointing at **Full access**, silently arming the dangerous rung under a label the user never
 * chose. With Claude's native Auto row present the index could also run off the end of the shorter
 * ladder, where `getOrElse` quietly substituted plain Default.
 *
 * Carrying the MEANING (mode + native mode) instead is both safe and what the user means: a rung the new
 * backend also has is kept, and one it does not have falls back to that backend's own default rather than
 * to whatever happens to sit at the same offset.
 */
internal fun carryModeAcrossAgents(
    previous: DkMode?,
    agent: AgentKind,
    defaultMode: PermissionMode,
    defaultPermissionMode: String?,
    autoAvailable: Boolean = false,
): DkMode {
    val ladder = desktopModeChoices(agent, autoAvailable)
    previous?.let { prev ->
        ladder.firstOrNull { it.mode == prev.mode && it.nativeMode == prev.nativeMode }?.let { return it }
    }
    val index = desktopDefaultModeIndex(agent, defaultMode, defaultPermissionMode, autoAvailable)
    return ladder.getOrElse(index) { ladder.first() }
}

internal fun desktopDefaultModeIndex(
    agent: AgentKind,
    defaultMode: PermissionMode,
    defaultPermissionMode: String?,
    autoAvailable: Boolean = false,
): Int = desktopModeChoices(agent, autoAvailable)
    .indexOfFirst { it.mode == defaultMode && it.nativeMode == defaultPermissionMode }
    .coerceAtLeast(0)

/**
 * Agent + model + mode picker with an EDITABLE path field seeded by whoever opened it (the current project
 * from ⌘N / the Sessions-pane row, "~/" from the Projects-group row, a RECENT header's ＋). A path whose
 * leaf folder doesn't exist yet is created by the daemon (one level, under an existing parent) — same
 * contract as mobile's NewPathSheet.
 *
 * Model (issue #199) reads the same [modelChoicesFor] table the live-session [ModelPopover] does and rides
 * [onStart] for this creation only — no per-project memory, no new default. [modelsFor] is a lambda because
 * the list follows the agent picked INSIDE the popover; [onAgentPicked] lets the host refresh it.
 */
/** Codex catalog cache: how long a typed new-session path must stay unchanged before the catalog is asked for it. */
internal const val CATALOG_PATH_DEBOUNCE_MS = 700L

@Composable
fun NewSessionPopover(
    initialPath: String,
    defaultAgent: AgentKind = AgentKind.CLAUDE,
    // Same default as mobile's ConfigureSessionSheet: every backend in display order, narrowed by the host to what the
    // connected daemon accepts (issue #252 — a desktop-only whitelist here silently dropped Kimi).
    availableAgents: List<AgentKind> = AGENT_DISPLAY_ORDER,
    defaultMode: PermissionMode = PermissionMode.DEFAULT,
    defaultPermissionMode: String? = null,
    autoAvailable: Boolean = false,
    modelsFor: (AgentKind) -> List<ModelChoice> = { emptyList() },
    defaultModelFor: (AgentKind) -> String? = { null },
    /** Why [modelsFor]'s rows are only a built-in fallback (Codex today); null = nothing to explain. */
    modelsNoteFor: (AgentKind) -> String? = { null },
    /** Codex catalog cache: the state of [modelsFor]'s rows (updating / preview / …) and the manual refresh, which
     *  names the directory typed INSIDE the popover — the catalog is that project's, not the open chat's. */
    modelsStatusFor: (AgentKind) -> CodexCatalogStatus? = { null },
    onRefreshModels: ((AgentKind, String) -> Unit)? = null,
    /** issue #333 — the daemon's advertised agent presets for the agent picked INSIDE the popover.
     *  Empty = no preset row: a daemon that never advertised them never reads the choice back either. */
    agentPresetsFor: (AgentKind) -> List<AgentPresetInfo> = { emptyList() },
    onAgentPicked: (AgentKind) -> Unit = {},
    /** Codex catalog cache: the (agent, directory) the catalog should describe — fired when the agent is picked and,
     *  debounced by [CATALOG_PATH_DEBOUNCE_MS], when the typed path settles on a plausible directory, so typing does
     *  not start a CLI per keystroke. */
    onCatalogContext: (AgentKind, String) -> Unit = { _, _ -> },
    onStart: (String, AgentKind, PermissionMode, String?, String?, String?) -> Unit,
) {
    val selectableAgents = availableAgents.ifEmpty { listOf(AgentKind.CLAUDE) }
    var agent by remember { mutableStateOf(defaultAgent.takeIf { it in selectableAgents } ?: selectableAgents.first()) }
    val availableModes = desktopModeChoices(agent, autoAvailable)
    // The RUNG, never its offset — see [carryModeAcrossAgents] for the mis-selection that was.
    var selectedMode by remember {
        mutableStateOf(carryModeAcrossAgents(null, agent, defaultMode, defaultPermissionMode, autoAvailable))
    }
    // #363: the selection is either still the SEED (untouched) or the user's ANSWER (touched). A seed
    // re-resolves from Settings whenever the ladder changes — so a persisted native Auto is restored when its
    // capability lands a beat after the popover opened, instead of staying on per-step Default. An answer is
    // kept as its exact mode+nativeMode pair; a capability refresh never substitutes another rung for it
    // (the old re-carry fell back to the Settings default — Full access — when a picked Auto disappeared).
    var modeTouched by remember { mutableStateOf(false) }
    LaunchedEffect(agent, autoAvailable) {
        if (!modeTouched) selectedMode = carryModeAcrossAgents(null, agent, defaultMode, defaultPermissionMode, autoAvailable)
    }
    // an answer the ladder no longer offers cannot start: the popover says why and waits for a new pick
    val modeValid = agent == AgentKind.OPENCODE ||
        availableModes.any { it.mode == selectedMode.mode && it.nativeMode == selectedMode.nativeMode }
    // null = follow the per-agent default. Reset per agent: a Claude alias isn't a model Codex can run.
    var chosenModel by remember(agent) { mutableStateOf<String?>(null) }
    // #333: reset per agent, same as the model — a dsh preset id means nothing to Claude.
    val agentPresets = agentPresetsFor(agent)
    var chosenPreset by remember(agent) { mutableStateOf<String?>(null) }
    LaunchedEffect(agent) { onAgentPicked(agent) }
    var path by remember(initialPath) { mutableStateOf(TextFieldValue(initialPath, selection = TextRange(initialPath.length))) }
    val trimmed = path.text.trim()
    // light client check; the daemon is the authority (rejects a non-readable dir with a clear error)
    val looksAbsolute = trimmed.startsWith("/") || trimmed.startsWith("~") || Regex("^[A-Za-z]:[\\\\/].*").matches(trimmed)
    // the catalog target follows the typed directory: immediately on open / agent pick, debounced while typing
    LaunchedEffect(agent, trimmed) {
        if (!looksAbsolute) return@LaunchedEffect
        if (trimmed != initialPath.trim()) delay(CATALOG_PATH_DEBOUNCE_MS)
        onCatalogContext(agent, trimmed)
    }
    val pathFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { pathFocus.requestFocus() }
    Column(
        Modifier.width(300.dp).clip(RoundedCornerShape(14.dp)).background(Tok.raised).border(1.dp, Tok.hair, RoundedCornerShape(14.dp))
            // issue #209: the Overlay bounds this popover to the window height; scroll so the Start button
            // at the bottom stays reachable on a short window / high display scale instead of being clipped
            .verticalScroll(rememberScrollState())
            // Enter anywhere in the popover = the Start button (the path field holds focus)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter) && looksAbsolute && modeValid) {
                    val selected = selectedMode
                    onStart(
                        trimmed,
                        agent,
                        if (agent == AgentKind.OPENCODE) PermissionMode.BYPASS_PERMISSIONS else selected.mode,
                        selected.nativeMode.takeIf { agent == AgentKind.CLAUDE },
                        chosenModel,
                        chosenPreset?.takeIf { agentPresets.isNotEmpty() },
                    )
                    true
                } else false
            },
    ) {
        Text(stringResource(Res.string.new_session_title), color = Tok.tx, fontFamily = Dk.ui, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 15.dp, end = 15.dp, top = 13.dp))
        Column(Modifier.padding(15.dp)) {
            PopoverLabel(stringResource(Res.string.popover_where))
            Row(
                Modifier.fillMaxWidth().padding(bottom = 14.dp).clip(RoundedCornerShape(8.dp))
                    .border(1.dp, Tok.hair, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(Icons.Outlined.Folder, null, tint = Tok.muted, modifier = Modifier.size(12.dp))
                BasicTextField(
                    path, { path = it }, singleLine = true,
                    textStyle = TextStyle(color = Tok.tx, fontFamily = Dk.mono, fontSize = 11.sp),
                    cursorBrush = SolidColor(Tok.accent),
                    modifier = Modifier.weight(1f).focusRequester(pathFocus),
                )
            }
            PopoverLabel(stringResource(Res.string.label_agent))
            Column(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                selectableAgents.chunked(3).forEach { rowAgents ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        rowAgents.forEach { candidate ->
                            AgentCard(candidate, agent == candidate, Modifier.weight(1f)) {
                                // An untouched seed simply re-resolves from Settings for the new agent in the
                                // effect above. An ANSWER is carried only as the SAME rung (#333); when the target
                                // agent has no such rung it is kept as-is and the validity gate asks for a new
                                // pick (#363 review P1) — never the Settings-default fallback of
                                // [carryModeAcrossAgents], which with a Full-access default silently started BYPASS.
                                if (modeTouched && candidate != agent) {
                                    desktopModeChoices(candidate, autoAvailable)
                                        .firstOrNull { it.mode == selectedMode.mode && it.nativeMode == selectedMode.nativeMode }
                                        ?.let { selectedMode = it }
                                }
                                agent = candidate
                            }
                        }
                        repeat(3 - rowAgents.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            // mobile parity: a fallback list reads exactly like a real catalog, so the row says which one this is
            NewSessionModelRow(
                modelsFor(agent), chosenModel, defaultModelFor(agent), note = modelsNoteFor(agent),
                status = modelsStatusFor(agent),
                onRefresh = onRefreshModels?.takeIf { agent == AgentKind.CODEX }?.let { refresh -> { refresh(agent, trimmed) } },
            ) { chosenModel = it }
            PopoverLabel(stringResource(Res.string.label_mode))
            if (agent == AgentKind.OPENCODE) {
                // no selectable ladder: opencode has no approval protocol (daemon runs it --auto),
                // so every mode row here would promise approvals that never come — same honesty
                // rule as mobile's OpenCodeAutoApproveNotice. The stored mode is BYPASS (the truth).
                Column(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(8.dp))
                        .background(Tok.warn.copy(alpha = 0.08f))
                        .border(1.dp, Tok.warn.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Warning, null, tint = Tok.warn, modifier = Modifier.size(13.dp))
                        Text(stringResource(Res.string.opencode_mode_title), color = Tok.tx, fontFamily = Dk.ui, fontSize = 12.5.sp, style = tightCenter(12.5.sp), fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        stringResource(Res.string.opencode_mode_note),
                        color = Tok.tx2, fontFamily = Dk.ui, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            } else availableModes.forEach { m ->
                val picked = m.mode == selectedMode.mode && m.nativeMode == selectedMode.nativeMode
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (picked) Tok.surface else Color.Transparent)
                        .border(1.dp, if (picked) Tok.accent else Tok.hair, RoundedCornerShape(8.dp))
                        .clickable { selectedMode = m; modeTouched = true }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Dot(m.dot, 7.dp)
                    Text(stringResource(m.label), color = Tok.tx, fontFamily = Dk.ui, fontSize = 12.5.sp, style = tightCenter(12.5.sp))
                    if (m.danger) Icon(Icons.Rounded.Warning, null, tint = Tok.warn, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.weight(1f))
                    Text(m.token, color = Tok.muted, fontFamily = Dk.mono, fontSize = 10.sp, style = tightCenter(10.sp))
                }
            }
            if (!modeValid) {
                Text(
                    stringResource(Res.string.new_session_mode_unavailable),
                    color = Tok.warn, fontFamily = Dk.ui, fontSize = 11.sp, lineHeight = 15.sp,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            // #333: mobile parity — the preset sits under the mode ladder, and only when advertised.
            if (agentPresets.isNotEmpty()) {
                NewSessionPresetRow(agentPresets, chosenPreset) { chosenPreset = it }
            }
            Text(
                stringResource(Res.string.new_path_start), color = Tok.base, fontFamily = Dk.ui, fontSize = 13.5.sp, style = tightCenter(13.5.sp), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).alpha(if (looksAbsolute && modeValid) 1f else 0.45f)
                    .clip(RoundedCornerShape(10.dp)).background(Tok.accent)
                    .clickable(enabled = looksAbsolute && modeValid) {
                        // `enabled` only greys the pointer path; a semantics/accessibility OnClick still lands
                        // here, so the validity gate is repeated where the start actually happens
                        if (!looksAbsolute || !modeValid) return@clickable
                        val selected = selectedMode
                        onStart(
                            trimmed,
                            agent,
                            if (agent == AgentKind.OPENCODE) PermissionMode.BYPASS_PERMISSIONS else selected.mode,
                            selected.nativeMode.takeIf { agent == AgentKind.CLAUDE },
                            chosenModel,
                            chosenPreset?.takeIf { agentPresets.isNotEmpty() },
                        )
                    }.padding(vertical = 10.dp),
            )
        }
    }
}

/**
 * The new-session MODEL row (issue #199): one line saying what will actually run, click to reveal
 * "Default" + the agent's rows. [chosen] null = follow [fallback] (the per-agent Settings default, or the
 * CLI's own when that is null too), so the row stays honest even when the user never opens it.
 * [note] is one muted line under the row (and under the open list): why these rows are only a fallback. It
 * sits inside the row's own section gap, so it reads as part of the model row, not of what follows.
 */
@Composable
private fun NewSessionModelRow(
    choices: List<ModelChoice>, chosen: String?, fallback: String?, note: String? = null,
    /** Codex catalog cache: the state line under the row and the refresh control beside its label. */
    status: CodexCatalogStatus? = null, onRefresh: (() -> Unit)? = null,
    onChoose: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val defaultLabel = stringResource(Res.string.value_model_default)
    val summary = when {
        chosen != null -> choices.firstOrNull { it.pick.equals(chosen, ignoreCase = true) }?.name ?: modelChipLabel(chosen)
        !fallback.isNullOrBlank() -> modelChipLabel(fallback)
        else -> defaultLabel
    }
    if (onRefresh != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PopoverLabel(stringResource(Res.string.label_model)) }
            CodexCatalogRefreshButton(refreshing = status == CodexCatalogStatus.REFRESHING, onRefresh = onRefresh)
        }
    } else PopoverLabel(stringResource(Res.string.label_model))
    val hasNotes = status != null || (note != null && status != CodexCatalogStatus.REFRESHING && status != CodexCatalogStatus.PREVIEW)
    Row(
        Modifier.fillMaxWidth().padding(bottom = if (open || hasNotes) 6.dp else 14.dp).clip(RoundedCornerShape(8.dp))
            .border(1.dp, Tok.hair, RoundedCornerShape(8.dp))
            .clickable { open = !open }.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(summary, color = Tok.tx, fontFamily = Dk.ui, fontSize = 12.5.sp, style = tightCenter(12.5.sp), maxLines = 1, modifier = Modifier.weight(1f))
        if (chosen == null) Text(defaultLabel, color = Tok.muted, fontFamily = Dk.mono, fontSize = 10.sp, style = tightCenter(10.sp))
        Text(if (open) "⌃" else "›", color = Tok.muted, fontFamily = Dk.ui, fontSize = 13.sp, style = tightCenter(13.sp))
    }
    if (open) {
        Column(Modifier.padding(bottom = 8.dp)) {
            QaOption(defaultLabel, chosen == null, token = fallback?.takeIf { it.isNotBlank() }?.let { modelChipLabel(it) }) { onChoose(null); open = false }
            choices.forEach { c ->
                QaOption(c.name, chosen.equals(c.pick, ignoreCase = true), token = c.ctx.takeIf { it.isNotEmpty() }) { onChoose(c.pick); open = false }
            }
        }
    }
    if (hasNotes) DesktopCodexCatalogNotes(status, note, Modifier.padding(bottom = 14.dp))
}

/**
 * The desktop's Codex catalog footer — the twin of the phone's `CodexCatalogNotes`: the localized state line,
 * then the daemon's own sentence when the state is a failure worth a reason. A stale sentence is withheld while
 * a check runs or a preview shows (it describes a previous check, not the rows on screen).
 */
@Composable
internal fun DesktopCodexCatalogNotes(status: CodexCatalogStatus?, note: String?, modifier: Modifier = Modifier) {
    val detail = if (status == CodexCatalogStatus.REFRESHING || status == CodexCatalogStatus.PREVIEW) null else note
    if (status == null && detail == null) return
    Column(modifier) {
        status?.let { Text(codexCatalogStatusText(it), color = Tok.muted, fontFamily = Dk.ui, fontSize = 11.sp, lineHeight = 15.sp) }
        detail?.let {
            Text(it, color = Tok.muted, fontFamily = Dk.ui, fontSize = 11.sp, lineHeight = 15.sp, modifier = if (status != null) Modifier.padding(top = 3.dp) else Modifier)
        }
    }
}

/**
 * The new-session AGENT PRESET row (issue #333) — the disclosure shape of [NewSessionModelRow], because it
 * answers the same kind of question and is opened even less often.
 *
 * Copy is the backend's own ([AgentPresetInfo.label] / [AgentPresetInfo.detail]), so a preset this build
 * has never heard of still reads properly. "Default" leads and is the initial selection: the backend
 * already has one (marked [AgentPresetInfo.recommended], shown as this row's summary token), and
 * pre-selecting a named preset would send an explicit choice the user never made.
 */
@Composable
private fun NewSessionPresetRow(presets: List<AgentPresetInfo>, chosen: String?, onChoose: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val defaultLabel = stringResource(Res.string.value_model_default)
    val customTag = stringResource(Res.string.cfg_preset_custom)
    val recommended = presets.firstOrNull { it.recommended }
    val summary = chosen?.let { id -> presets.firstOrNull { it.id == id }?.label ?: id } ?: defaultLabel
    PopoverLabel(stringResource(Res.string.label_agent_preset))
    Row(
        Modifier.fillMaxWidth().padding(bottom = if (open) 6.dp else 14.dp).clip(RoundedCornerShape(8.dp))
            .border(1.dp, Tok.hair, RoundedCornerShape(8.dp))
            .clickable { open = !open }.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // CLAUDE.md 铁律：同排三个不同字号的 Text（12.5 / 10 / 13sp），三个都要 tightCenter；
        // 只给其中一个，另外两个照旧按字体自带度量落点，肉眼就是没对齐。
        Text(
            summary, color = Tok.tx, fontFamily = Dk.ui, fontSize = 12.5.sp, style = tightCenter(12.5.sp),
            maxLines = 1, modifier = Modifier.weight(1f),
        )
        if (chosen == null) Text(
            recommended?.label ?: defaultLabel,
            color = Tok.muted, fontFamily = Dk.ui, fontSize = 10.sp, maxLines = 1, style = tightCenter(10.sp),
        )
        Text(
            if (open) "⌃" else "›", color = Tok.muted, fontFamily = Dk.ui, fontSize = 13.sp,
            style = tightCenter(13.sp),
        )
    }
    if (open) {
        Column(Modifier.padding(bottom = 8.dp)) {
            QaOption(defaultLabel, chosen == null, token = recommended?.label) { onChoose(null); open = false }
            presets.forEach { p ->
                QaOption(p.label, chosen == p.id, token = customTag.takeIf { p.custom }) { onChoose(p.id); open = false }
            }
        }
    }
}

// ── quick actions (the chat-header ⋯): model / effort / mode / terminal / compact / clear ──
// Mirrors mobile's QuickActionsSheet so the two shells stay in sync (mobile moved the mode
// switch here off the top bar); drives the same repo verbs via DesktopModel. Model is no longer
// a page here — the row shortcuts to the composer chip's anchored popover (issue #157).
private enum class QaPage { MAIN, EFFORT, MODE, THINKING, FAST }

@Composable
fun QuickActionsPopover(model: DesktopModel, onDismiss: () -> Unit) {
    var page by remember { mutableStateOf(QaPage.MAIN) }
    var clearArmed by remember { mutableStateOf(false) }
    LaunchedEffect(model.chatAgent) { model.fetchModels(model.chatAgent) }
    Column(
        Modifier.width(280.dp).clip(RoundedCornerShape(14.dp)).background(Tok.raised)
            .border(1.dp, Tok.hair, RoundedCornerShape(14.dp)).padding(15.dp),
    ) {
        when (page) {
            QaPage.MAIN -> {
                PopoverLabel(stringResource(Res.string.quick_actions_title))
                // Model is a plain shortcut now (issue #157): closes this menu and opens the SAME anchored
                // popover the composer chip owns — no second-level page. Hidden while observing: the read-only
                // view has no composer (no chip to anchor at), and you can't drive that session anyway.
                if (!model.observing) {
                    QaRow(stringResource(Res.string.label_model), value = modelChipLabel(model.chatModelId).ifBlank { stringResource(Res.string.value_default) }) { onDismiss(); model.showModelPopover = true }
                }
                if (model.effortOptions().isNotEmpty()) {
                    QaRow(stringResource(Res.string.label_effort), value = model.chatEffort ?: stringResource(Res.string.value_default), chevron = true) { page = QaPage.EFFORT }
                }
                // #345: the thinking tri-state, a peer of effort — only while the daemon advertises the
                // toggle (an old daemon silently ignores /thinking, and the row would claim "off" while
                // the CLI keeps thinking for itself).
                if (model.supportsThinkingToggle) {
                    QaRow(
                        stringResource(Res.string.label_thinking),
                        value = stringResource(
                            when (model.chatThinking) {
                                true -> Res.string.value_on
                                false -> Res.string.value_off
                                null -> Res.string.value_default
                            },
                        ),
                        chevron = true,
                    ) { page = QaPage.THINKING }
                }
                if (!model.observing && advertisesFastTier(model.serviceTierOptions())) {
                    QaRow(
                        stringResource(Res.string.fast_mode),
                        value = fastModeLabel(model.chatServiceTier), chevron = true,
                    ) { page = QaPage.FAST }
                }
                val modeChoices = desktopModeChoices(
                    model.chatAgent,
                    model.permissionModeAvailable(CLAUDE_PERMISSION_MODE_AUTO, model.chatAgent),
                )
                val activeMode = modeChoices.firstOrNull {
                    it.mode == model.chatMode && it.nativeMode == model.chatPermissionMode
                } ?: modeChoices.first()
                QaRow(stringResource(Res.string.label_mode), value = activeMode.token, chevron = true) { page = QaPage.MODE }
                // canOpen() stats the filesystem — key it on the workdir so it isn't re-run every
                // recomposition (this popover recomposes on every page/arm toggle); same as ChatSubHeader.
                // Routes by the user's default (issue #153): embedded dock unless Settings says external.
                val canOpenTerminal = remember(model.chatWorkdir) { TerminalLauncher.canOpen(model.chatWorkdir) }
                if (canOpenTerminal) {
                    QaRow(stringResource(Res.string.qa_terminal)) { model.openTerminalPreferred(); onDismiss() }
                }
                QaRow(stringResource(Res.string.qa_compact)) { model.compactConversation(); onDismiss() }
                QaRow(
                    stringResource(if (clearArmed) Res.string.qa_clear_armed else Res.string.qa_clear), danger = true,
                ) { if (clearArmed) { model.clearConversation(); onDismiss() } else clearArmed = true }
            }
            QaPage.EFFORT -> {
                QaBack(stringResource(Res.string.label_effort)) { page = QaPage.MAIN }
                val defaultLabel = stringResource(Res.string.value_default)
                QaOption(defaultLabel, model.chatEffort == null) { model.switchEffort(null); onDismiss() }
                model.effortOptions().forEach { opt ->
                    QaOption(opt, opt.equals(model.chatEffort, true)) { model.switchEffort(opt); onDismiss() }
                }
            }
            QaPage.FAST -> {
                QaBack(stringResource(Res.string.fast_mode)) { page = QaPage.MAIN }
                val choices = fastModeChoices(model.serviceTierOptions())
                choices.forEach { tier ->
                    QaOption(fastModeLabel(tier), model.chatServiceTier == tier) {
                        model.switchServiceTier(tier)
                        onDismiss()
                    }
                }
                Text(fastModeDetail(choices), color = Tok.muted, fontFamily = Dk.ui, fontSize = 12.sp)
            }
            QaPage.THINKING -> {
                QaBack(stringResource(Res.string.label_thinking)) { page = QaPage.MAIN }
                QaOption(stringResource(Res.string.value_default), model.chatThinking == null) { model.switchThinking(null); onDismiss() }
                QaOption(stringResource(Res.string.value_on), model.chatThinking == true) { model.switchThinking(true); onDismiss() }
                QaOption(stringResource(Res.string.value_off), model.chatThinking == false) { model.switchThinking(false); onDismiss() }
            }
            QaPage.MODE -> {
                QaBack(stringResource(Res.string.label_mode)) { page = QaPage.MAIN }
                val choices = desktopModeChoices(
                    model.chatAgent,
                    model.permissionModeAvailable(CLAUDE_PERMISSION_MODE_AUTO, model.chatAgent),
                )
                choices.forEach { m ->
                    QaOption(
                        stringResource(m.label),
                        m.mode == model.chatMode && m.nativeMode == model.chatPermissionMode,
                        dot = m.dot,
                        danger = m.danger,
                        token = m.token,
                    ) {
                        model.switchMode(m.mode, m.nativeMode)
                        onDismiss()
                    }
                }
            }
        }
    }
}

/**
 * The anchored model popover (issue #157, design model-chip.jsx): the composer chip's target — and the
 * ⋯ Model row's, which now shortcuts here instead of drilling a second-level page. Carries exactly the
 * rows the old ⋯ → Model page did: gateway presets (issue #139) leading when the daemon reports a
 * gateway, the Anthropic aliases, and the custom-id field (issue #54).
 */
@Composable
fun ModelPopover(model: DesktopModel, onDismiss: () -> Unit) {
    Column(
        Modifier.width(340.dp).heightIn(max = 560.dp)
            .clip(RoundedCornerShape(14.dp)).background(Tok.raised)
            .border(1.dp, Tok.hair, RoundedCornerShape(14.dp))
            // #406: gateway catalogs can exceed the window. Bound before scrolling so the last
            // model and custom-id field remain reachable, including in a shorter popup host.
            .verticalScroll(rememberScrollState()).padding(15.dp)
            // the focusable popup owns the keyboard while open — Esc must close from inside it
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { onDismiss(); true } else false
            },
    ) {
        val codexStatus = model.modelsStatusForAgent(AgentKind.CODEX)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PopoverLabel(stringResource(Res.string.label_model)) }
            // Codex catalog cache: the same light refresh the phone picker has; rows below stay clickable
            if (model.chatAgent == AgentKind.CODEX) {
                CodexCatalogRefreshButton(refreshing = codexStatus == CodexCatalogStatus.REFRESHING) { model.refreshModels(AgentKind.CODEX) }
            }
        }
        LaunchedEffect(model.chatAgent) { model.fetchModels(model.chatAgent) }
        val options = when (model.chatAgent) {
            // no answer yet → the static trio; an ANSWERED empty catalog stays empty (the status line says so).
            // Rows show the upstream display name; the value sent on click is the execution id, unchanged.
            AgentKind.CODEX -> (if (model.modelsKnownFor(AgentKind.CODEX)) model.modelsForAgent(AgentKind.CODEX) else CODEX_MODEL_OPTIONS)
                .map { model.modelDisplayName(AgentKind.CODEX, it) to it }
            // daemon truth or nothing — no static catalog (see SessionSheets' OPTIONS note); the
            // empty state renders below and the custom field still takes a provider/model id
            AgentKind.OPENCODE -> model.modelsForAgent(AgentKind.OPENCODE).map { it to it }
            // KIMI (issue #206): daemon-reported aliases only (from `kimi provider list --json`)
            AgentKind.KIMI -> model.modelsForAgent(AgentKind.KIMI).map { it to it }
            // ZCode (issue #228): daemon-reported ids only, the same contract as Kimi.
            AgentKind.ZCODE -> model.modelsForAgent(AgentKind.ZCODE).map { it to it }
            // DSH (issue #333, lifting #255): daemon-reported ids from dsh's own `llm.models`, the same
            // contract as Kimi/ZCode. The switch is applied LIVE by the daemon (`session.selectModel`) —
            // there is no relaunch behind these rows.
            AgentKind.DSH -> model.modelsForAgent(AgentKind.DSH).map { it to it }
            AgentKind.ANTIGRAVITY -> model.modelsForAgent(AgentKind.ANTIGRAVITY).map { it to it }
            // Claude keeps its static alias rows (labels + the 1M/200K semantics live in the shared
            // table) — the daemon's list for Claude is config-default + the same aliases anyway.
            AgentKind.CLAUDE -> CLAUDE_MODEL_OPTIONS.map { (label, alias) -> label to alias }
        }
        if (model.chatAgent == AgentKind.OPENCODE && options.isEmpty()) {
            Text(
                stringResource(Res.string.opencode_models_loading), color = Tok.muted, fontFamily = Dk.ui, fontSize = 11.5.sp,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        fun isActive(pick: String) = model.chatModelId.equals(pick, true) || model.chatModel.equals(pick, true)
        // gateway model presets (issue #139): mirrors mobile's ModelPicker off the same shared
        // table. Gateway reported by the daemon → the section LEADS (those users pick vendor
        // ids, not Claude aliases); official endpoint → it waits behind a collapsed toggle.
        val gatewayUrl = if (model.chatAgent != AgentKind.CLAUDE) null else model.gatewayBaseUrl
        @Composable
        // #167 ②: prefer the gateway's own list; the shared table degrades to a seed + a way to draw a row
        fun gatewayRows() = gatewayRowsFrom(model.gatewayModels, gatewayUrl).forEach { p ->
            GatewayPresetRow(p, isActive(p.id), suggested = p.matchesGatewayHost(gatewayUrl)) { model.switchModel(p.id); onDismiss() }
        }
        if (gatewayUrl != null) {
            // Issue #167: the Claude aliases LEAD on a gateway — compatible endpoints map
            // opus/sonnet/haiku onto their own tiers, so an alias follows the vendor across
            // generations while a hand-written native id rots (#168). Header keeps the
            // "· host" + live dot (0714 design); the vendor rows drop one group below.
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.model_section_anthropic).uppercase(), color = Tok.muted, fontFamily = Dk.ui, fontSize = 11.sp, style = tightCenter(11.sp), fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                Text("· ${gatewayHostLabel(gatewayUrl) ?: "?"}", color = Tok.tx2, fontFamily = Dk.mono, fontSize = 10.5.sp, style = tightCenter(10.5.sp))
                Spacer(Modifier.weight(1f))
                Dot(Tok.ok, 5.dp)
            }
            Text(
                stringResource(Res.string.model_gateway_alias_note),
                color = Tok.muted, fontFamily = Dk.ui, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        options.forEach { (label, pick) ->
            QaOption(label, isActive(pick)) { model.switchModel(pick); onDismiss() }
        }
        // a built-in fallback reads exactly like a real catalog — say which one these rows are: the state line
        // (cached / previewed / CLI built-ins / failed), then the daemon's own sentence when there is a failure
        DesktopCodexCatalogNotes(model.modelsStatusForAgent(model.chatAgent), model.modelsNoteForAgent(model.chatAgent), Modifier.padding(top = 4.dp, bottom = 8.dp))
        if (gatewayUrl != null) {
            PopoverLabel(stringResource(Res.string.model_gateway_section))
            gatewayRows()
            Text(
                stringResource(Res.string.model_gateway_note),
                color = Tok.muted, fontFamily = Dk.ui, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        if (gatewayUrl == null && model.chatAgent == AgentKind.CLAUDE) {
            var showGateway by remember { mutableStateOf(false) }
            QaRow(stringResource(Res.string.model_gateway_show), chevron = !showGateway) { showGateway = !showGateway }
            if (showGateway) gatewayRows()
        }
        // custom id (issue #54): third-party gateways route ids the preset list can't know;
        // `--model` takes any string, so pass it through. Enter submits. Prefilled when the
        // session already runs a non-preset id.
        //
        // #333 GATE: only for backends that take an arbitrary id. dsh routes a model through a
        // {provider, model} pair joined out of its OWN catalogue, so an id that is not in the rows above
        // has no provider and the daemon leaves the session on its current model — a field that accepts
        // anything and silently does nothing. The rows are the whole vocabulary there.
        val presetActive = options.any { (_, pick) -> isActive(pick) }
        if (supportsCustomModelId(model.chatAgent)) {
            var custom by remember {
                mutableStateOf(if (!presetActive) model.chatModelId.ifBlank { model.chatModel } else "")
            }
            PopoverLabel(stringResource(Res.string.model_custom_label))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .border(1.dp, Tok.hair, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                BasicTextField(
                    custom, { custom = it }, singleLine = true,
                    textStyle = TextStyle(color = Tok.tx, fontFamily = Dk.mono, fontSize = 11.sp),
                    cursorBrush = SolidColor(Tok.accent),
                    modifier = Modifier.weight(1f).onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter) && custom.isNotBlank()) {
                            model.switchModel(custom.trim()); onDismiss(); true
                        } else false
                    },
                )
                if (custom.isNotBlank()) Text(
                    "→", color = Tok.accent, fontFamily = Dk.ui, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    style = tightCenter(13.sp),
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        .clickable { model.switchModel(custom.trim()); onDismiss() }.padding(horizontal = 4.dp),
                )
            }
        }
        // mid-turn (issue #157): the running turn keeps its model — say the pick lands on the NEXT turn
        if (model.streaming) Text(
            stringResource(Res.string.model_next_turn_note),
            color = Tok.muted, fontFamily = Dk.ui, fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/** Places the chip's popup ABOVE its anchor with right edges aligned (design model-chip.jsx),
 *  clamped inside the window — the popover reads as growing out of the chip. */
internal class AboveAnchorEndPopupPositionProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.right - popupContentSize.width).coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val y = (anchorBounds.top - gapPx - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}

/** The left-edge mirror of [AboveAnchorEndPopupPositionProvider], for anchors on the LEFT side of the
 *  window — the sidebar footer's allowance strip. Right-aligning there would push a popover wider than
 *  the sidebar off its anchor entirely (clamped to x=0), which reads as a floating panel rather than
 *  something growing out of the strip. */
internal class AboveAnchorStartPopupPositionProvider(private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.left.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val y = (anchorBounds.top - gapPx - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}

@Composable
private fun QaRow(label: String, value: String? = null, danger: Boolean = false, chevron: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 4.dp).clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, color = if (danger) Tok.danger else Tok.tx, fontFamily = Dk.ui, fontSize = 12.5.sp, style = tightCenter(12.5.sp), modifier = Modifier.weight(1f))
        value?.let { Text(it, color = Tok.muted, fontFamily = Dk.mono, fontSize = 10.sp, style = tightCenter(10.sp)) }
        if (chevron) Text("›", color = Tok.muted, fontFamily = Dk.ui, fontSize = 13.sp, style = tightCenter(13.sp))
    }
}

@Composable
private fun QaBack(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 9.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("‹", color = Tok.tx2, fontFamily = Dk.ui, fontSize = 15.sp, style = tightCenter(15.sp))
        Text(title.uppercase(), color = Tok.muted, fontFamily = Dk.ui, fontSize = 11.sp, style = tightCenter(11.sp), fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
    }
}

@Composable
private fun QaOption(label: String, selected: Boolean, dot: Color? = null, danger: Boolean = false, token: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(8.dp))
            .background(if (selected) Tok.surface else Color.Transparent)
            .border(1.dp, if (selected) Tok.accent else Tok.hair, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        dot?.let { Dot(it, 7.dp) }
        Text(label, color = Tok.tx, fontFamily = Dk.ui, fontSize = 12.5.sp, style = tightCenter(12.5.sp))
        if (danger) Icon(Icons.Rounded.Warning, null, tint = Tok.warn, modifier = Modifier.size(13.dp))
        Spacer(Modifier.weight(1f))
        token?.let { Text(it, color = Tok.muted, fontFamily = Dk.mono, fontSize = 10.sp, style = tightCenter(10.sp)) }
        if (selected && token == null) Text("✓", color = Tok.accent, fontFamily = Dk.ui, fontSize = 12.sp, style = tightCenter(12.sp))
    }
}

/** Gateway preset row (0714 design): 24dp tinted vendor monogram, name with an optional terracotta
 *  "suggested" tick (host names that vendor), mono id underneath, accent ✓ when active. */
@Composable
private fun GatewayPresetRow(p: GatewayModelPreset, active: Boolean, suggested: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 4.dp).clip(RoundedCornerShape(8.dp))
            .background(if (active) Tok.surface else Color.Transparent)
            .then(if (active) Modifier.border(1.dp, Tok.hair, RoundedCornerShape(8.dp)) else Modifier)
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GatewayVendorMonogram(p, 24.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(p.vendor, color = Tok.tx, fontFamily = Dk.ui, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, style = tightCenter(12.5.sp))
                if (suggested) Text("✓ " + stringResource(Res.string.model_gateway_suggested), color = Tok.accent, fontFamily = Dk.ui, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, style = tightCenter(9.5.sp))
            }
            Text(p.id, color = Tok.tx2, fontFamily = Dk.mono, fontSize = 10.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
        }
        if (active) Text("✓", color = Tok.accent, fontFamily = Dk.ui, fontSize = 12.sp, style = tightCenter(12.sp))
    }
}

@Composable
private fun PopoverLabel(text: String) {
    Text(text.uppercase(), color = Tok.muted, fontFamily = Dk.ui, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, modifier = Modifier.padding(bottom = 9.dp))
}

@Composable
internal fun AgentCard(agent: AgentKind, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = agentColor(agent)
    Column(
        modifier.clip(RoundedCornerShape(10.dp))
            .background(if (selected) c.agentTintFill() else Tok.surface)
            .border(1.5.dp, if (selected) c else Tok.hair, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AgentGlyph(agent, size = 17)
        AutoSizeSingleLineText(
            agentName(agent), fontSize = 13.sp, minFontSize = 9.sp,
            color = if (selected) Tok.tx else Tok.tx2, fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFamily = Dk.ui),
        )
    }
}
