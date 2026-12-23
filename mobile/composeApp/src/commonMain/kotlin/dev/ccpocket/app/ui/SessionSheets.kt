package dev.ccpocket.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardHide
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SubdirectoryArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ccpocket.app.data.PocketRepository
import dev.ccpocket.app.data.FAST_SERVICE_TIER
import dev.ccpocket.app.data.advertisesFastTier
import dev.ccpocket.protocol.ModelServiceTier
import dev.ccpocket.protocol.STANDARD_SERVICE_TIER
import dev.ccpocket.app.epochMillis
import dev.ccpocket.app.resources.*
import dev.ccpocket.app.ui.session.messageRes
import dev.ccpocket.app.ui.session.observationSourceText
import dev.ccpocket.app.ui.session.observedProgressText
import dev.ccpocket.app.theme.Metric
import dev.ccpocket.app.theme.Tok
import dev.ccpocket.app.theme.tightCenter
import dev.ccpocket.protocol.LARGE_CONTEXT_WINDOW
import dev.ccpocket.protocol.contextWindowFor
import dev.ccpocket.protocol.BackgroundJob
import dev.ccpocket.protocol.DEFAULT_CONTEXT_WINDOW
import dev.ccpocket.protocol.JobKind
import dev.ccpocket.protocol.JobStatus
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.CLAUDE_PERMISSION_MODE_AUTO
import dev.ccpocket.protocol.CODEX_MODEL_IDS
import dev.ccpocket.protocol.MODEL_CATALOG_SOURCE_BUILTIN
import dev.ccpocket.protocol.MODEL_CATALOG_SOURCE_CLI_BUILTIN
import dev.ccpocket.protocol.MODEL_CATALOG_SOURCE_DYNAMIC
import dev.ccpocket.protocol.MODEL_CATALOG_SOURCE_FILE
import dev.ccpocket.protocol.MODEL_CATALOG_SOURCE_LAST_GOOD
import dev.ccpocket.protocol.ModelsList
import dev.ccpocket.protocol.isModelCompatibleWithAgent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

// ── model + effort option sets (what `--model` / `--effort` accept) ──
internal val CODEX_MODEL_OPTIONS = CODEX_MODEL_IDS // Codex sessions get Codex models; shared with the desktop ⋯ popover
// NO static OpenCode options on purpose: opencode's usable models are whatever PROVIDERS this
// user configured (free catalogs also rotate weekly) — a hardcoded list is someone else's setup
// and every wrong row is a launch failure. The picker shows the daemon's `opencode models` answer
// (FetchModels) or an explicit empty/error state, never a guess.
// Display name → what `--model` gets: always the bare alias, so each row follows whatever the installed
// CLI currently resolves it to (its catalog moved Opus 5 → 5.5 without any change here). Pinning a full id
// is the user's call alone — they type it in Custom, and that explicit id goes through verbatim. Aliases
// are also what gateways expect: compatible endpoints map opus/sonnet/haiku onto their own tiers (issue
// #167), whereas a native id sent there rots or 404s (#168).
internal val CLAUDE_MODEL_OPTIONS = listOf("Fable" to "fable", "Opus" to "opus", "Sonnet" to "sonnet", "Haiku" to "haiku") // shared by both shells' pickers

/** A daemon-wide gateway hint belongs exclusively to Claude's Anthropic-compatible transport.
 * Keeping this decision outside composition prevents a newly added backend from accidentally
 * inheriting Claude aliases or one-tap gateway ids. */
internal fun modelPickerGatewayUrl(agent: AgentKind, gatewayUrl: String?): String? =
    gatewayUrl?.takeIf { agent == AgentKind.CLAUDE }

/** Dynamic catalogs have no safe static fallback. In particular, [LOADING] means that no reply has
 * arrived yet; a completed empty reply is [EMPTY], not a perpetual pretend-loading state. */
internal enum class ModelCatalogNotice { LOADING, EMPTY, ERROR }

/** The backends whose model list exists ONLY as a daemon answer — no static table can stand in, so the
 *  picker must say which of the three states it is in rather than render a bare empty column. ZCode
 *  (#228) and dsh (#333) both read their catalogue off the live backend; Claude/Codex have fallbacks and
 *  OpenCode keeps its own older surface below. */
private val DYNAMIC_MODEL_CATALOG_AGENTS = setOf(AgentKind.ZCODE, AgentKind.DSH, AgentKind.ANTIGRAVITY)

/**
 * Whether typing an arbitrary model id can actually switch [agent] (issue #54's field, gated by #333).
 *
 * FALSE for dsh, and the reason is structural rather than a policy: dsh routes a model as a
 * `{provider, model}` PAIR that the daemon joins out of dsh's own catalogue. An id absent from that
 * catalogue has no provider, so `session.selectModel` is never sent and the session quietly stays on the
 * model it had. A text field that accepts anything and does nothing is worse than no field — the listed
 * rows are the entire vocabulary there. Antigravity similarly requires an ACP model option,
 * not a CLI model-and-effort variant.
 */
internal fun supportsCustomModelId(agent: AgentKind): Boolean = agent != AgentKind.DSH && agent != AgentKind.ANTIGRAVITY

internal fun modelCatalogNotice(agent: AgentKind, result: ModelsList?, hasSelectableModels: Boolean): ModelCatalogNotice? {
    if (agent !in DYNAMIC_MODEL_CATALOG_AGENTS) return null
    if (result == null) return ModelCatalogNotice.LOADING
    if (result.error != null) return ModelCatalogNotice.ERROR
    return ModelCatalogNotice.EMPTY.takeUnless { hasSelectableModels }
}

/** Why a Codex model list is only the built-in fallback (or why its last check failed), or null. Codex keeps
 *  its static fallback, so an error never empties the list — without this line the built-in trio is
 *  indistinguishable from the user's real catalog. ZCode/dsh surface their catalog errors through
 *  [modelCatalogNotice], OpenCode through its own line in [ModelPicker]. The daemon's sentence verbatim;
 *  [codexCatalogStatus] is the localized one-line state that sits above it. */
internal fun codexCatalogNote(agent: AgentKind, result: ModelsList?): String? =
    if (agent == AgentKind.CODEX) result?.error else null

/**
 * The one-line STATE of a Codex model list (Codex catalog cache). Rendered by every surface that lists Codex
 * models — phone picker, new-session sheet, Settings, and the desktop twins — so "which list am I looking at"
 * reads the same everywhere. Null = a confirmed catalog with nothing to explain.
 */
enum class CodexCatalogStatus {
    /** A check is running; the rows on screen are the cached ones. */
    REFRESHING,

    /** Rows restored from this device's cache for the bound computer; the daemon has not confirmed them on this link. */
    PREVIEW,

    /** The daemon answered, but the CLI reported no signed-in account: these are the CLI's built-in rows. */
    CLI_BUILTIN,

    /** The last check failed; the previous list (or the CLI's file) is being kept. */
    LAST_GOOD,

    /** Nothing could be read: Pairlet's own built-in ids. */
    BUILTIN,

    /** A confirmed catalog that lists no model at all — the honest empty state, not the built-in trio. */
    EMPTY,
}

internal fun codexCatalogStatus(agent: AgentKind, result: ModelsList?, refreshing: Boolean = false, preview: Boolean = false): CodexCatalogStatus? {
    if (agent != AgentKind.CODEX) return null
    if (refreshing) return CodexCatalogStatus.REFRESHING
    val meta = result?.catalog
    // A final failure or fallback is still only a preview for capability purposes, but the user
    // needs its actual outcome. Do not hide an error behind the generic restored-cache label.
    if (meta?.source == MODEL_CATALOG_SOURCE_BUILTIN) return CodexCatalogStatus.BUILTIN
    if (result?.error != null && meta != null) return CodexCatalogStatus.LAST_GOOD
    if (meta?.source == MODEL_CATALOG_SOURCE_CLI_BUILTIN) {
        return if (result.models.isEmpty()) CodexCatalogStatus.EMPTY else CodexCatalogStatus.CLI_BUILTIN
    }
    if (preview) return CodexCatalogStatus.PREVIEW
    if (meta == null) return null // an older daemon: the raw sentence (codexCatalogNote) is all there is
    return when (meta.source) {
        MODEL_CATALOG_SOURCE_BUILTIN -> CodexCatalogStatus.BUILTIN
        MODEL_CATALOG_SOURCE_LAST_GOOD -> CodexCatalogStatus.LAST_GOOD
        MODEL_CATALOG_SOURCE_CLI_BUILTIN -> if (result.models.isEmpty()) CodexCatalogStatus.EMPTY else CodexCatalogStatus.CLI_BUILTIN
        MODEL_CATALOG_SOURCE_FILE, MODEL_CATALOG_SOURCE_DYNAMIC -> when {
            result.error != null -> CodexCatalogStatus.LAST_GOOD
            result.models.isEmpty() -> CodexCatalogStatus.EMPTY
            else -> null
        }
        else -> null // a source only a newer daemon knows: rows render, no claim is made about them
    }
}

@Composable
internal fun codexCatalogStatusText(status: CodexCatalogStatus): String = when (status) {
    CodexCatalogStatus.REFRESHING -> stringResource(Res.string.model_catalog_refreshing)
    CodexCatalogStatus.PREVIEW -> stringResource(Res.string.model_catalog_preview)
    CodexCatalogStatus.CLI_BUILTIN -> stringResource(Res.string.model_catalog_cli_builtin)
    CodexCatalogStatus.LAST_GOOD -> stringResource(Res.string.model_catalog_last_good)
    CodexCatalogStatus.BUILTIN -> stringResource(Res.string.model_catalog_builtin)
    CodexCatalogStatus.EMPTY -> stringResource(Res.string.model_models_empty, agentName(AgentKind.CODEX))
}

/** [codexCatalogNote] as every phone model surface prints it: one muted line on its own, never inside a Row.
 *  [modifier] carries the surface's own spacing. */
@Composable
internal fun CodexCatalogNoteLine(note: String, modifier: Modifier = Modifier) {
    Text(note, color = Tok.muted, fontSize = 12.sp, lineHeight = 16.sp, modifier = modifier)
}

/**
 * The phone's Codex catalog footer: the localized state line, then the daemon's own sentence when the state is
 * a failure the user may want the reason for. While a check runs or a preview shows, a stale error is withheld
 * — it describes a previous check, not what is on screen.
 */
@Composable
internal fun CodexCatalogNotes(agent: AgentKind, result: ModelsList?, refreshing: Boolean, preview: Boolean, modifier: Modifier = Modifier) {
    val status = codexCatalogStatus(agent, result, refreshing, preview)
    val detail = if (status == CodexCatalogStatus.REFRESHING || status == CodexCatalogStatus.PREVIEW) null else codexCatalogNote(agent, result)
    if (status == null && detail == null) return
    Column(modifier) {
        status?.let { Text(codexCatalogStatusText(it), color = Tok.muted, fontSize = 12.sp, lineHeight = 16.sp) }
        detail?.let { CodexCatalogNoteLine(it, if (status != null) Modifier.padding(top = 4.dp) else Modifier) }
    }
}

/** The small refresh control beside a Codex model list's title: a spinner while a check runs. 32 dp target. */
@Composable
internal fun CodexCatalogRefreshButton(refreshing: Boolean, enabled: Boolean = true, onRefresh: () -> Unit) {
    val label = stringResource(Res.string.model_catalog_refresh)
    Box(
        Modifier.size(32.dp).clip(CircleShape).clickable(enabled = enabled && !refreshing, onClick = onRefresh)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (refreshing) CircularProgressIndicator(Modifier.size(14.dp), color = Tok.accent, strokeWidth = 2.dp)
        else Icon(Icons.Rounded.Refresh, null, tint = Tok.tx2, modifier = Modifier.size(17.dp))
    }
}

/**
 * Display copy for an agent-preset id (issue #333).
 *
 * The daemon forwards the backend's own `label` verbatim, so a preset this App build has never heard of
 * still reads properly. When the catalogue has not arrived (or no longer lists it — a preset the user
 * deleted after starting the session) the RAW ID is shown rather than a placeholder: the id is what the
 * backend is actually running, and "default" would be a claim this surface cannot make.
 */
internal fun agentPresetLabel(repo: PocketRepository, id: String): String =
    repo.agentPresetsFor(repo.sessionAgent.value ?: AgentKind.CLAUDE)
        .firstOrNull { it.id == id }?.label?.takeIf { it.isNotBlank() } ?: id

/** Short header alias for a model id: "claude-opus-4-8[1m]" -> "opus". */
fun modelAlias(model: String?): String {
    val m = model?.trim().orEmpty()
    if (m.isEmpty()) return ""
    return m.removePrefix("claude-").takeWhile { it != '-' && it != '[' && it != '_' }.ifBlank { m }
}

/** Agent-aware display label: Claude gets aliases, Codex/OpenCode keep their full model ids
 *  (an alias-shaped collapse of "zhipuai/glm-5" would misname it "zhipuai"). Shows the model the
 *  daemon REPORTS verbatim — no compat filtering on the display path. */
fun modelLabelForAgent(agent: AgentKind?, model: String?): String {
    val m = model?.trim().orEmpty()
    if (m.isEmpty()) return ""
    return when (agent ?: AgentKind.CLAUDE) {
        AgentKind.CLAUDE -> modelAlias(m)
        AgentKind.CODEX, AgentKind.OPENCODE, AgentKind.KIMI, AgentKind.ZCODE, AgentKind.DSH, AgentKind.ANTIGRAVITY -> m
    }
}

/** Middle-truncate a long model id for the composer chip ("deepseek-chat-v3.2" → "deepseek…v3.2"):
 *  head + tail keep both the vendor and the variant readable while the chip's width holds steady
 *  (issue #157, design model-chip.jsx). ≤ head+tail+1 chars pass through — swapping one character
 *  for '…' would save nothing. */
internal fun midTruncateModel(id: String, head: Int = 8, tail: Int = 4): String =
    if (id.length <= head + tail + 1) id else id.take(head) + "…" + id.takeLast(tail)

/** The composer chip's label (issue #157): Claude-family ids collapse to their short alias exactly
 *  like the header meta line; anything else (gateway/custom/Codex ids) keeps the REAL id, middle-
 *  truncated — [modelAlias] would misname "deepseek-chat" as "deepseek". Blank in = blank out
 *  (callers fall back to the "account default" placeholder, same as the header). */
internal fun modelChipLabel(model: String?): String {
    val m = model?.trim().orEmpty()
    if (m.isEmpty()) return ""
    val claudeFamily = m.startsWith("claude-", ignoreCase = true) ||
        CLAUDE_MODEL_OPTIONS.any { (_, alias) -> alias.equals(m, ignoreCase = true) }
    return if (claudeFamily) modelAlias(m) else midTruncateModel(m)
}

/** Compact human token count: 45200 -> "45k", 1000000 -> "1.0M" (one decimal, truncated). */
fun formatTokens(n: Long): String = when {
    // A billion tokens is an ordinary 30d figure on a busy machine, and without this tier it read as
    // "4388.8M" — four significant digits in front of a unit, which is exactly the number nobody parses.
    // Added with the cache-hit traceability line (issue #323), whose whole job is being read; it only ever
    // changes output that was already past the M tier's useful range.
    n >= 1_000_000_000 -> "${(n / 100_000_000) / 10.0}B"
    n >= 1_000_000 -> "${(n / 100_000) / 10.0}M" // integer /100k then /10.0 = one truncated decimal
    n >= 1_000 -> "${n / 1000}k"
    else -> n.toString()
}

/** Context-occupancy color ramp, shared by the session sheet's [ContextBar] and the chat statusline:
 *  [base] under 80%, warn to 95%, danger past it. One definition keeps the thresholds in lockstep;
 *  callers pick the calm base (the bar fills with accent, the corner text rests at muted). */
fun contextColor(frac: Float, base: Color = Tok.accent): Color = when {
    frac >= 0.95f -> Tok.danger
    frac >= 0.80f -> Tok.warn
    else -> base
}

// ════════════════════════════════════════════════════════════════════
//  Session info (read-only): model · effort · mode · dir · context bar
// ════════════════════════════════════════════════════════════════════
/**
 * Read-only observation (docs/design/DOTS-SESSION-OBSERVABILITY.md §4.2): what the open session is bound to, what its
 * record proves, and — for a managed member on a daemon that supports bindings — the one control Pairlet keeps for
 * itself: link / unlink the member as a Dot sub-session. The link is Pairlet metadata; nothing here touches the Dot.
 */
@Composable
private fun SessionObservationSection(repo: PocketRepository) {
    val sid = repo.sessionKey.value ?: return
    val workdir = repo.workdir.value ?: return
    val agent = repo.sessionAgent.value ?: AgentKind.CLAUDE
    val live = repo.sessionObservation.value
    val member = repo.managedList.value?.items?.firstOrNull { it.sessionId == sid && it.agent == agent }
    val binding = live?.binding ?: member?.observation?.binding
    val offered = repo.daemonSessionObservation.value && member != null
    if (binding == null && live?.readOnly != true && !offered) return
    Column(
        Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(Tok.surface).border(1.dp, Tok.hair, RoundedCornerShape(12.dp)),
    ) {
        AboutRow(
            stringResource(Res.string.session_observation_label),
            when {
                binding != null -> observationSourceText(binding)
                live?.readOnly == true -> stringResource(Res.string.observe_readonly_short)
                else -> stringResource(Res.string.value_off)
            },
        )
        if (binding != null) {
            Hairline()
            AboutRow(stringResource(Res.string.session_observation_task_ref), binding.parentTaskRef?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.obs_parent_not_linked))
            Hairline()
            Text(
                observedProgressText(live?.progress ?: member?.observation?.progress),
                color = Tok.tx2, fontSize = 12.5.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
        if (offered) {
            Hairline()
            val busy = repo.sessionObservationBusy.value
            AboutRow(
                stringResource(if (binding != null) Res.string.session_observation_unbind else Res.string.session_observation_bind),
                if (busy) stringResource(Res.string.session_observation_busy) else "›",
                onClick = {
                    if (!busy) repo.setSessionObservation(workdir, agent, sid, if (binding != null) null else dev.ccpocket.protocol.ObservationBinding())
                },
            )
            // only the failure that belongs to THIS session: the sheet is per row, the outcome is repository-wide
            repo.sessionObservationError.value?.takeIf { it.sessionId == sid }?.error?.let { err ->
                Text(
                    stringResource(Res.string.session_observation_failed) + " · " + stringResource(err.messageRes()),
                    color = Tok.danger, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
fun SessionInfoSheet(repo: PocketRepository, onDismiss: () -> Unit) {
    val modeLabel =
        if (repo.permissionMode.value == CLAUDE_PERMISSION_MODE_AUTO) stringResource(AUTO_MODE.short)
        else MODE_BY[repo.mode.value]?.tech ?: repo.mode.value.name
    PocketSheet(onDismiss) {
        // #419: keyboard insets shrink the sheet's viewport. Its contents must scroll within
        // that viewport, including the per-model editor and its save/cancel controls.
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp, top = 4.dp)) {
            Text(stringResource(Res.string.session_info_title), color = Tok.tx, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Column(
                Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(Tok.surface).border(1.dp, Tok.hair, RoundedCornerShape(12.dp)),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.label_agent), color = Tok.tx2, fontSize = 13.5.sp, style = tightCenter(13.5.sp), modifier = Modifier.weight(1f))
                    AgentTag(repo.sessionAgent.value ?: AgentKind.CLAUDE, small = false)
                }
                Hairline()
                // Same rule as the desktop header (issue #320): "default" is only true for Claude, whose
                // account HAS a default model. A dsh/OpenCode session whose backend never named its model
                // is unknown — and this row is a status readout, so it must not invent one.
                AboutRow(
                    stringResource(Res.string.label_model),
                    when (sessionModelFallback(repo.sessionAgent.value, repo.model.value)) {
                        null -> repo.model.value.orEmpty()
                        SessionModelFallback.ACCOUNT_DEFAULT -> stringResource(Res.string.value_default)
                        SessionModelFallback.UNKNOWN -> stringResource(Res.string.value_unknown)
                    },
                )
                Hairline()
                AboutRow(stringResource(Res.string.label_effort), repo.effort.value ?: stringResource(Res.string.value_default))
                if (repo.supportsThinkingToggle()) {
                    Hairline()
                    AboutRow(
                        stringResource(Res.string.label_thinking),
                        stringResource(
                            when (repo.thinking.value) {
                                true -> Res.string.value_on
                                false -> Res.string.value_off
                                null -> Res.string.value_default
                            },
                        ),
                    )
                }
                // #333: read-only on purpose. The preset is fixed when the session is created and the
                // backend locks it once output starts, so this row states a fact — it is never a control.
                // Absent (older daemon / a backend with no presets) shows nothing rather than "default":
                // this surface has no way to know what that backend's default would be.
                repo.sessionAgentPreset.value?.takeIf { it.isNotBlank() }?.let { preset ->
                    Hairline()
                    AboutRow(stringResource(Res.string.label_agent_preset), agentPresetLabel(repo, preset))
                }
                if (repo.serviceTier.value != null || advertisesFastTier(repo.serviceTierOptions())) {
                    Hairline()
                    AboutRow(stringResource(Res.string.fast_mode), fastModeLabel(repo.serviceTier.value))
                }
                Hairline()
                AboutRow(stringResource(Res.string.label_mode), modeLabel)
            }
            SessionObservationSection(repo)
            // #320-A: the context block names its evidence shape (both / used only / window only / none) and
            // marks a hand-typed window as the user's value — the gauge's tap lands here, so this is where a
            // blank has to be explained. The per-model write surface below stays the override's entry point.
            ContextStatusPanel(
                contextStatusUi(repo.contextUsed.value, repo.contextWindow.value, repo.contextWindowOverrideFor(repo.model.value)),
                Modifier.padding(top = 14.dp),
            )
            PerModelWindowRow(repo)
            Column(Modifier.padding(top = 10.dp)) {
                Text(stringResource(Res.string.label_workdir), color = Tok.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp)
                TailPathText(repo.workdir.value ?: "", fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/**
 * #171: the WRITE surface for a model's own context window — deliberately here rather than in Settings.
 *
 * This is the one place where a concrete model and the denominator that's wrong about it are both on screen
 * (the bar directly above), and it's where the composer gauge taps through to. Settings stays global: it owns
 * the catch-all and audits the table, but it has no "current model" to write against.
 *
 * Hidden when the session has no model id to key an entry on — an entry needs something to be keyed BY.
 */
@Composable
internal fun PerModelWindowRow(repo: PocketRepository) {
    val model = repo.model.value ?: return
    val key = repo.contextWindowKeyOf(model) ?: return
    val own = repo.contextWindowOverrides[key]
    val effective = repo.contextWindow.value
    var editing by remember(key) { mutableStateOf(false) }
    var draft by remember(key) { mutableStateOf(own?.toString() ?: "") }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val dismissKeyboard = { focus.clearFocus(); keyboard?.hide(); Unit }
    val editorInView = remember { BringIntoViewRequester() }
    var inputFocused by remember { mutableStateOf(false) }
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    // Bring the WHOLE editor (not just the text cursor) above the keyboard, including
    // when the IME changes the available height after focus has already been granted.
    LaunchedEffect(editing, inputFocused, imeBottom) {
        if (editing && inputFocused) editorInView.bringIntoView()
    }

    if (editing) {
        Column(
            Modifier.padding(top = 14.dp).bringIntoViewRequester(editorInView).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(Tok.base).border(1.dp, Tok.accent, RoundedCornerShape(12.dp))
                .padding(start = 13.dp, end = 13.dp, top = 13.dp, bottom = 14.dp),
        ) {
            Text(stringResource(Res.string.ctx_window_for, model), color = Tok.tx2, fontSize = 12.sp)
            OutlinedTextField(
                draft,
                { new -> draft = new.filter(Char::isDigit).take(9) },
                placeholder = { Text(stringResource(Res.string.context_window_tokens), color = Tok.muted, fontSize = 12.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { dismissKeyboard() }),
                trailingIcon = {
                    // iOS number pads have no return key, so Done alone is not an exit.
                    IconButton(onClick = dismissKeyboard) {
                        Icon(Icons.Rounded.KeyboardHide, stringResource(Res.string.hide_keyboard), tint = Tok.tx2)
                    }
                },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Tok.tx),
                modifier = Modifier.padding(top = 9.dp).fillMaxWidth().onFocusChanged { inputFocused = it.isFocused },
            )
            Row(Modifier.padding(top = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(10.dp)).background(Tok.accent)
                        .clickable {
                            // Blank clears the entry: the model falls back to the catch-all rather than pinning a 0.
                            repo.setContextWindowOverrideFor(model, draft.toLongOrNull()?.takeIf { it > 0 })
                            dismissKeyboard()
                            editing = false
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(Res.string.ctx_save_for_model), color = Tok.base, style = tightCenter(14.sp), fontWeight = FontWeight.SemiBold)
                }
                Box(
                    Modifier.padding(start = 8.dp).height(44.dp).clip(RoundedCornerShape(10.dp))
                        .border(1.dp, Tok.hair, RoundedCornerShape(10.dp))
                        .clickable { dismissKeyboard(); draft = own?.toString() ?: ""; editing = false }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(Res.string.cancel), color = Tok.tx2, style = tightCenter(14.sp))
                }
            }
        }
        return
    }

    Row(
        Modifier.padding(top = 14.dp).fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
            .background(Tok.base).border(1.dp, Tok.hair, RoundedCornerShape(12.dp))
            .clickable { draft = own?.toString() ?: ""; editing = true }
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (own == null) Icons.Rounded.SubdirectoryArrowRight else Icons.Rounded.Edit, null,
            tint = if (own == null) Tok.muted else Tok.tx2, modifier = Modifier.size(15.dp),
        )
        Column(Modifier.padding(start = 11.dp).weight(1f)) {
            Text(
                stringResource(if (own == null) Res.string.ctx_set_for_model else Res.string.ctx_edit_for_model),
                color = Tok.tx, fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
            )
            // Says WHERE the current denominator comes from — the inherit/own distinction is the whole point.
            val sizeText = (own ?: effective)?.let { groupDigits(it) } ?: "—"
            Text(
                stringResource(if (own == null) Res.string.ctx_using_catchall else Res.string.ctx_own_value, sizeText),
                color = if (own == null) Tok.muted else Tok.warn, fontSize = 11.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun Hairline() = Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.hair))

// ════════════════════════════════════════════════════════════════════
//  Quick actions: switch model / effort, compact, clear, simplify
// ════════════════════════════════════════════════════════════════════
private enum class QaSub { MAIN, MODEL, EFFORT, THINKING, FAST }

// Older daemons can request Fast or inherit the CLI, but cannot force standard speed.
internal fun fastModeChoices(tiers: List<ModelServiceTier>): List<String?> = buildList {
    if (!advertisesFastTier(tiers)) return@buildList
    add(null)
    add(FAST_SERVICE_TIER)
    if (tiers.any { it.id == STANDARD_SERVICE_TIER }) add(STANDARD_SERVICE_TIER)
}

@Composable
internal fun fastModeDetail(choices: List<String?>): String =
    stringResource(if (STANDARD_SERVICE_TIER in choices) Res.string.fast_mode_detail else Res.string.fast_mode_legacy)

@Composable
internal fun fastModeLabel(tier: String?): String = when (tier) {
    null -> stringResource(Res.string.settings_option_cli_default)
    FAST_SERVICE_TIER -> stringResource(Res.string.value_on)
    STANDARD_SERVICE_TIER -> stringResource(Res.string.value_off)
    else -> tier
}

@Composable
fun QuickActionsSheet(
    repo: PocketRepository,
    onTerminal: () -> Unit,
    onMode: () -> Unit,
    onFiles: () -> Unit,
    onGit: () -> Unit,
    onHelp: () -> Unit,
    onDismiss: () -> Unit,
) {
    var sub by remember { mutableStateOf(QaSub.MAIN) }
    var clearArmed by remember { mutableStateOf(false) }
    // 「文件」行的尾注要说得出「N 处改动」，就得先有 N：桌面端由 ChangesPill 常驻刷新，手机上这里
    // 是唯一入口，所以打开 ⋯ 顺手拉一次（无 workdir / 无 sessionId 时 fetchChangedFiles 自己会 no-op）
    LaunchedEffect(Unit) { repo.fetchChangedFiles() }
    LaunchedEffect(repo.sessionAgent.value, repo.workdir.value) {
        // A dismissed new-session picker can leave the catalog scoped to a different project.
        if (repo.sessionAgent.value == AgentKind.CODEX) repo.fetchModels(AgentKind.CODEX)
    }
    PocketSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp, top = 4.dp)) {
            when (sub) {
                // One low-container list, grouped by intent (design chat-quick-actions-ui-2.0): written group
                // labels over hairline-separated rows, a single vertical reading path, no per-row card.
                QaSub.MAIN -> BoxWithConstraints {
                    // The sheet is bottom-anchored and wraps its content, so an unbounded list grows straight
                    // off the top of the screen: the last rows go unreachable AND the scrim disappears — and
                    // the scrim is the only way out on iOS (no system Back). Cap the page against the height
                    // the sheet actually has and scroll inside it. weight()/the cap only bind under a bounded
                    // host — with infinite incoming height they'd measure at zero (QuestionCard #150).
                    val bounded = constraints.hasBoundedHeight
                    Column(if (bounded) Modifier.heightIn(max = maxHeight * 0.86f) else Modifier) {
                        Text(stringResource(Res.string.quick_actions_title), color = Tok.tx, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Column(
                            (if (bounded) Modifier.weight(1f, fill = false) else Modifier)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            QaGroup(stringResource(Res.string.qa_group_settings)) {
                                ActionRow(
                                    stringResource(Res.string.qa_model),
                                    // the daemon's own model id, shown verbatim — hence mono
                                    value = modelChipLabel(repo.model.value).ifBlank { stringResource(Res.string.value_default) },
                                    mono = true, chevron = true,
                                ) { sub = QaSub.MODEL }
                                if (repo.effortOptions().isNotEmpty()) {
                                    ActionRow(stringResource(Res.string.label_effort), value = repo.effort.value ?: stringResource(Res.string.value_default), chevron = true) { sub = QaSub.EFFORT }
                                }
                                // #345: the thinking tri-state is a peer of effort — shown only when the daemon
                                // advertises the toggle, because an old daemon silently ignores /thinking and the
                                // row would then claim "off" while the CLI keeps thinking for itself.
                                if (repo.supportsThinkingToggle()) {
                                    ActionRow(
                                        stringResource(Res.string.label_thinking),
                                        value = stringResource(
                                            when (repo.thinking.value) {
                                                true -> Res.string.value_on
                                                false -> Res.string.value_off
                                                null -> Res.string.value_default
                                            },
                                        ),
                                        chevron = true,
                                    ) { sub = QaSub.THINKING }
                                }
                                if (advertisesFastTier(repo.serviceTierOptions())) {
                                    ActionRow(
                                        stringResource(Res.string.fast_mode),
                                        value = fastModeLabel(repo.serviceTier.value), chevron = true,
                                    ) { sub = QaSub.FAST }
                                }
                                // the permission-mode switch lives here now (was a persistent header badge — one
                                // more thing crowding the top bar for a setting touched a few times per session)
                                ActionRow(
                                    stringResource(Res.string.label_mode),
                                    value = if (repo.sessionAgent.value == AgentKind.CODEX) {
                                        stringResource(sessionDefaultsLabel(AgentKind.CODEX, repo.mode.value))
                                    } else stringResource(
                                        if (repo.permissionMode.value == CLAUDE_PERMISSION_MODE_AUTO) AUTO_MODE.short
                                        else MODE_BY[repo.mode.value]?.short ?: MODES[0].short,
                                    ),
                                    chevron = true,
                                ) { onMode(); onDismiss() }
                            }
                            QaGroup(stringResource(Res.string.qa_group_tools)) {
                                if (repo.sessionAgent.value in setOf(AgentKind.CLAUDE, AgentKind.CODEX)) {
                                    ActionRow(stringResource(Res.string.quota_details)) { repo.sendPrompt("/usage"); onDismiss() }
                                }
                                ActionRow(stringResource(Res.string.terminal_open)) { onTerminal(); onDismiss() }
                                // 「文件」而不是「改动文件」：这一行现在通向双视角文件面（变更 / 全部），
                                // 尾注只在真有改动时出现——0 处改动写出来是噪音，入口本身已经在了
                                ActionRow(
                                    stringResource(Res.string.qa_files),
                                    value = repo.changedFiles.size.takeIf { it > 0 }
                                        ?.let { stringResource(Res.string.files_changes_note, it) },
                                ) { onFiles(); onDismiss() }
                                ActionRow(stringResource(Res.string.git_tab)) { onGit(); onDismiss() }
                                ActionRow(stringResource(Res.string.support_title)) { onHelp(); onDismiss() }
                            }
                            QaGroup(stringResource(Res.string.qa_group_context)) {
                                ActionRow(stringResource(Res.string.qa_compact)) { repo.sendPrompt("/compact"); onDismiss() }
                                if (repo.hasSimplify()) ActionRow(stringResource(Res.string.qa_simplify)) { repo.sendPrompt("/simplify"); onDismiss() }
                            }
                            // destructive, set apart by a wider gap and its own rule — never a filled primary.
                            // Two taps in the SAME row: the armed hint rides the row's value, so the state is
                            // written (and read out) rather than carried by the danger color alone.
                            Column(Modifier.padding(top = 26.dp)) {
                                Hairline()
                                Spacer(Modifier.height(16.dp))
                                ActionRow(
                                    stringResource(Res.string.qa_clear),
                                    value = if (clearArmed) stringResource(Res.string.qa_clear_hint) else null,
                                    danger = true, divider = false,
                                ) {
                                    if (clearArmed) { repo.clearConversation(); onDismiss() } else clearArmed = true
                                }
                            }
                        }
                    }
                }
                QaSub.FAST -> {
                    val tiers = fastModeChoices(repo.serviceTierOptions())
                    val labels = tiers.map { fastModeLabel(it) }
                    OptionPicker(
                        title = stringResource(Res.string.fast_mode),
                        options = labels,
                        selected = fastModeLabel(repo.serviceTier.value),
                        onBack = { sub = QaSub.MAIN },
                    ) { pick ->
                        repo.switchServiceTier(tiers[labels.indexOf(pick)])
                        onDismiss()
                    }
                    Text(
                        fastModeDetail(tiers), color = Tok.muted,
                        fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 10.dp),
                    )
                }
                QaSub.MODEL -> ModelPicker(repo, onBack = { sub = QaSub.MAIN }, onDone = onDismiss)
                QaSub.EFFORT -> OptionPicker(
                    title = stringResource(Res.string.label_effort),
                    options = listOf("default") + repo.effortOptions(),
                    selected = repo.effort.value ?: "default",
                    onBack = { sub = QaSub.MAIN },
                ) { repo.switchEffort(it.takeUnless { value -> value == "default" }); onDismiss() }
                // Labels stay positional against [states] so the pick maps back by index — never by
                // comparing localized strings.
                QaSub.THINKING -> {
                    val states = listOf<Boolean?>(null, true, false)
                    val labels = states.map {
                        stringResource(
                            when (it) {
                                true -> Res.string.value_on
                                false -> Res.string.value_off
                                null -> Res.string.value_default
                            },
                        )
                    }
                    OptionPicker(
                        title = stringResource(Res.string.label_thinking),
                        options = labels,
                        selected = labels.getOrNull(states.indexOf(repo.thinking.value)),
                        onBack = { sub = QaSub.MAIN },
                    ) { pick ->
                        repo.switchThinking(states.getOrNull(labels.indexOf(pick)))
                        onDismiss()
                    }
                }
            }
        }
    }
}

/**
 * The composer's quiet model chip (issue #157, design model-chip.jsx): hairline pill on the raised
 * surface, mono 11sp label (middle-truncated id), chevron-up that flips while its picker is open
 * (the border warms to accent). Dimmed + disabled while a turn streams — a switch would only land
 * on the NEXT turn anyway. Never accent-filled: send stays the loudest control. Shared by both
 * shells; [labelMax] defaults to the original 82dp cap (desktop's single-row composer) — the
 * mobile accessory row relaxes it to 120dp now that the chip has its own lane (mobile-composer.jsx).
 *
 * The pill stays 30dp tall; the TARGET around it is the [Metric.touch] minimum (Chat Master v2: 48pt
 * targets even where the visible chip is 30). `sizeIn` rather than `size`, so a host that pins the chip's
 * box — desktop's 34dp composer slot — measures exactly as it did before.
 */
@Composable
internal fun ModelChip(
    label: String,
    open: Boolean,
    enabled: Boolean,
    contentDescription: String,
    labelMax: Dp = 82.dp,
    // Chat Rhythm v1 phone: inside the one composer container the chip is a plain text control — no resting fill or
    // hairline. The press still ripples across its 48dp target, and an open picker still gets the raised pill with
    // its accent edge. Desktop keeps the pill.
    flat: Boolean = false,
    onClick: () -> Unit,
) {
    val chev by animateFloatAsState(if (open) 180f else 0f, label = "chipChevron")
    val cd = contentDescription
    Box(
        Modifier.sizeIn(minWidth = Metric.touch, minHeight = Metric.touch)
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { this.contentDescription = cd },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.height(30.dp).clip(RoundedCornerShape(999.dp))
                .then(if (!flat || open) Modifier.background(Tok.raised).border(1.dp, if (open) Tok.accent else Tok.hair, RoundedCornerShape(999.dp)) else Modifier)
                // flat (Chat Rhythm v1 phone): a constant layer, so the dim/undim flip changes only its alpha, not
                // the modifier chain's structure; the default path keeps Modifier.alpha as it always was
                .then(if (flat) Modifier.graphicsLayer { this.alpha = if (enabled) 1f else 0.42f } else Modifier.alpha(if (enabled) 1f else 0.42f))
                // flat: the 48dp target around it is the touch area, so the label needs no pill inset of its own
                .padding(start = if (flat) 4.dp else 10.dp, end = if (flat) 2.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                // tightCenter: mono ascent/descent are asymmetric, so a raw Text rides high inside the
                // pill even under CenterVertically — same line box the agent tags and mode chips use
                label, color = Tok.tx2, fontFamily = FontFamily.Monospace, fontSize = 11.sp, style = tightCenter(11.sp),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = labelMax),
            )
            Spacer(Modifier.width(5.dp))
            ChevronUpGlyph(Tok.muted, Modifier.size(12.dp).rotate(chev))
        }
    }
}

/** 12dp chevron-up stroke (design: M3 9l4-4 4 4 in a 14-box) — drawn, not a text glyph, so the
 *  open-state 180° flip stays optically centered. */
@Composable
private fun ChevronUpGlyph(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val p = Path().apply {
            moveTo(size.width * 0.21f, size.height * 0.64f)
            lineTo(size.width * 0.50f, size.height * 0.36f)
            lineTo(size.width * 0.79f, size.height * 0.64f)
        }
        drawPath(p, tint, style = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** The chip's direct model sheet (issue #157): the SAME [ModelPicker] the quick-actions page hosts,
 *  one level shallower — opens straight on the rows (no back affordance), closes on done/scrim. */
@Composable
fun ModelSheet(repo: PocketRepository, onDismiss: () -> Unit) {
    PocketSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp, top = 4.dp)) {
            ModelPicker(repo, onBack = null, onDone = onDismiss)
        }
    }
}

/** One written group of the quick-actions list: an uppercase label over hairline-separated [rows]. */
@Composable
private fun QaGroup(label: String, rows: @Composable ColumnScope.() -> Unit) {
    SectionLabel(label, Modifier.padding(top = 16.dp))
    Column(Modifier.padding(top = 10.dp)) {
        Hairline() // the group's own top rule; each row closes itself with a bottom one
        rows()
    }
}

/**
 * One quick-actions row: a named action, an optional right-aligned [value], an optional [chevron], and the
 * hairline that separates it from the next one ([divider] off for the last row of a group).
 *
 * Everything merges into ONE named target — the chevron is dropped from semantics, so a row reads as its
 * action plus its current value and never as a bare glyph. [mono] is for literals the daemon reports (model
 * ids); [danger] is written in the danger color AND in words by its caller, never color alone.
 */
@Composable
private fun ActionRow(
    label: String,
    value: String? = null,
    danger: Boolean = false,
    chevron: Boolean = false,
    mono: Boolean = false,
    divider: Boolean = true,
    onClick: () -> Unit,
) {
    val described = value?.let { "$label, $it" } ?: label
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = described }
            .heightIn(min = 52.dp).padding(vertical = 9.dp), // ≥48dp target, and it GROWS with the type
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, color = if (danger) Tok.danger else Tok.tx,
            fontSize = 15.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f),
        )
        value?.let {
            Spacer(Modifier.width(12.dp))
            Text(
                it, color = if (danger) Tok.danger else Tok.muted,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                fontSize = if (mono) 12.5.sp else 13.5.sp, lineHeight = 18.sp,
                fontWeight = if (danger) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = TextAlign.End,
            )
        }
        // supplementary: the row is already named and the group already says where it goes
        if (chevron) Text("›", color = Tok.muted, fontSize = 17.sp, modifier = Modifier.padding(start = 8.dp).clearAndSetSemantics { })
    }
    if (divider) Hairline()
}

@Composable
private fun OptionPicker(title: String, options: List<String>, selected: String?, onBack: () -> Unit, onPick: (String) -> Unit) {
    // the quick-actions sheet pads 16 dp; pulling the row back by 12 puts the target on the phone's shared 4 dp inset
    Row(Modifier.offset(x = (-12).dp), verticalAlignment = Alignment.CenterVertically) {
        BackTarget(onBack)
        Text(title, color = Tok.tx, fontSize = 20.sp, fontWeight = FontWeight.Bold, style = tightCenter(20.sp))
    }
    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { opt ->
            val isSel = opt.equals(selected, ignoreCase = true)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (isSel) Tok.accent.copy(alpha = 0.12f) else Tok.surface)
                    .clickable { onPick(opt) }.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(opt, color = if (isSel) Tok.accent else Tok.tx, fontFamily = FontFamily.Monospace, fontSize = 14.sp, fontWeight = FontWeight.Medium, style = tightCenter(14.sp), modifier = Modifier.weight(1f))
                if (isSel) Text("✓", color = Tok.accent, fontSize = 14.sp, style = tightCenter(14.sp))
            }
        }
    }
}

/** One row in the [ModelPicker]: a display [name], the `--model` value [pick] shown in mono as [id], and a
 *  context-window pill ([ctx], filled terracotta when [big]). Uses the app's real model aliases, not invented ids. */
data class ModelChoice(val name: String, val id: String, val pick: String, val ctx: String, val big: Boolean, val unavailable: Boolean = false)

/**
 * THE model-row list for an agent — one definition, shared by the live-session [ModelPicker] and the
 * new-session picker (issue #199), so "which models can I pick" never forks between the two moments.
 * [daemonModels] is the daemon's own list (`ModelsList.models`, null/empty = not answered yet). A gateway
 * (third-party ANTHROPIC_BASE_URL) changes nothing here: Claude's rows are bare aliases either way (#167/#168).
 *
 * Claude keeps its static alias table (the daemon's list for Claude is config-default + the same aliases);
 * Codex falls back to the static trio until the daemon answers; OpenCode has NO static fallback on purpose
 * — an invented catalog would offer models the user's providers can't run, so an empty list is the truth.
 */
internal fun modelChoicesFor(agent: AgentKind, daemonModels: List<String>?): List<ModelChoice> = when (agent) {
    // null = no answer yet → the static trio; an ANSWERED empty list stays empty (Codex catalog cache: a
    // confirmed empty catalog must not be dressed up as the built-in trio — [CodexCatalogStatus.EMPTY] says so)
    AgentKind.CODEX -> (daemonModels ?: CODEX_MODEL_OPTIONS).map { ModelChoice(it, it, it, "", false) }
    AgentKind.OPENCODE -> (daemonModels ?: emptyList()).map { ModelChoice(it, it, it, "", false) }
    // KIMI (issue #206): daemon-fed aliases from `kimi provider list --json` (FetchModels channel)
    AgentKind.KIMI -> (daemonModels ?: emptyList()).map { ModelChoice(it, it, it, "", false) }
    // ZCode (issue #228): app-server takes provider/model references. Do not create clickable rows
    // for a stale Claude alias or bare gateway id: PocketRepository would reject it, leaving a fake
    // switch spinner for a command that was never sent.
    AgentKind.ZCODE -> (daemonModels ?: emptyList())
        .filter { isModelCompatibleWithAgent(AgentKind.ZCODE, it) }
        .map { ModelChoice(it, it, it, "", false) }
    // DSH (issue #333, lifting #255's scope-out): daemon-fed ids from dsh's own `llm.models`. Same shape
    // as ZCode/Kimi — no static fallback, because a catalogue invented here would offer models the user's
    // dsh providers cannot route, and the switch would fail after the row was already tapped.
    AgentKind.DSH, AgentKind.ANTIGRAVITY -> (daemonModels ?: emptyList())
        .filter { isModelCompatibleWithAgent(agent, it) }
        .map { ModelChoice(it, it, it, "", false) }
    // window pill derives from the protocol table, so registering a new alias THERE is the only edit
    AgentKind.CLAUDE -> CLAUDE_MODEL_OPTIONS.map { (name, alias) ->
        val big = contextWindowFor(alias) == LARGE_CONTEXT_WINDOW
        ModelChoice(name, alias, alias, if (big) "1M" else "200K", big)
    }
}

/**
 * [modelChoicesFor] over the whole daemon answer ([modelChoicesFrom]): Codex rows take their upstream display name
 * (`GPT-6-Astra` over `gpt-6-astra`) while [ModelChoice.pick] stays the execution id verbatim — a display
 * name is never turned into an id. Other agents are unchanged.
 */
internal fun modelChoicesFrom(agent: AgentKind, list: ModelsList?): List<ModelChoice> {
    val base = modelChoicesFor(agent, list?.models)
    if (agent != AgentKind.CODEX || list == null) return base
    val names = list.modelCapabilities.associate { it.model to it.displayName }
    return base.map { c -> names[c.pick]?.takeIf { it.isNotBlank() && it != c.pick }?.let { c.copy(name = it) } ?: c }
}

/** The repo-fed form of [modelChoicesFor] for the NEW-session step (issue #199) — reads the daemon's
 *  cached list for [agent] (or, for Codex, the restored preview until the daemon answers — [PocketRepository.modelListFor]),
 *  exactly like the live-session picker does. Called from composition, so the snapshot read recomposes the
 *  sheet when the daemon's ModelsList lands. */
internal fun PocketRepository.newSessionModelChoices(agent: AgentKind): List<ModelChoice> =
    modelChoicesFrom(agent, modelListFor(agent))

/** Context-window pill — filled terracotta for a 1M window, muted outline otherwise. (internal: the
 *  new-session model rows in Permissions.kt wear the same pill, issue #199.) */
@Composable
internal fun CtxPill(ctx: String, big: Boolean) {
    Text(
        ctx, color = if (big) Tok.base else Tok.muted, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, style = tightCenter(10.5.sp),
        modifier = Modifier.clip(RoundedCornerShape(999.dp))
            .then(if (big) Modifier.background(Tok.accent) else Modifier.border(1.dp, Tok.hair, RoundedCornerShape(999.dp)))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/**
 * Model picker (design cc-pocket/Model Picker.html) — reached from Quick actions → Model AND, one level
 * shallower, straight from the composer's model chip via [ModelSheet] (issue #157; onBack = null there —
 * direct open, direct close). Rich rows: display name + mono `--model` value + a 1M/200K context pill +
 * a check. Tapping starts a switch: the row shows a spinner while the daemon relaunches; the sheet closes once
 * the model is re-announced (or after a short timeout, so it never hangs). Claude uses the real opus/sonnet/haiku
 * aliases; Codex sessions list Codex model ids.
 */
@Composable
internal fun ModelPicker(repo: PocketRepository, onBack: (() -> Unit)?, onDone: () -> Unit) { // internal (was private) so desktopTest's ShowcaseRender can compose it — SessionsScreen/ChatScreen precedent
    val agent = repo.sessionAgent.value ?: AgentKind.CLAUDE
    val claude = agent == AgentKind.CLAUDE
    // Fetch dynamic model list from the daemon when any agent picker opens (Codex: restores the on-device
    // preview first and reuses a fresh answer — see PocketRepository.fetchModels).
    LaunchedEffect(agent) { repo.fetchModels(agent) }
    val agentModels = repo.modelListFor(agent)
    val catalogRefreshing = repo.agentModelsRefreshing[agent] == true
    val catalogPreview = repo.isModelListPreview(agent)
    // Only Claude uses ANTHROPIC_BASE_URL. ZCode may share a GLM vendor with a configured Claude
    // gateway, but its app-server accepts provider/model references, never Claude gateway presets.
    val gatewayUrl = modelPickerGatewayUrl(agent, repo.gatewayBaseUrl.value)
    // daemon list first for codex (real cache: configured default leads, includes ids the static trio
    // lacks); a list may ride WITH an error (last-good + failed refresh). See [modelChoicesFor].
    val choices = modelChoicesFrom(agent, agentModels)
    val selected = if (claude) modelAlias(repo.model.value) else repo.model.value
    var switchingTo by remember { mutableStateOf<String?>(null) }
    // close once the daemon confirms the switch (model re-announced through SessionLive)…
    LaunchedEffect(switchingTo, repo.model.value) {
        val target = switchingTo ?: return@LaunchedEffect
        val now = if (claude) modelAlias(repo.model.value) else repo.model.value
        // raw compare too: a custom id ("kimi-k2…") never alias-matches, but the daemon echoes it verbatim
        if (now.equals(target, ignoreCase = true) || repo.model.value?.equals(target, ignoreCase = true) == true) onDone()
    }
    // …or after a short timeout, so a silent relaunch never leaves the sheet stuck spinning
    LaunchedEffect(switchingTo) { if (switchingTo != null) { delay(4000); onDone() } }

    // The sheet is bottom-anchored and wraps its content, so a long list (gateway catalogs run to 200
    // entries, #366) grows straight off the top of the screen: the last rows go unreachable AND the scrim
    // disappears — and the scrim is the only way out on iOS (no system Back). Same shape as the
    // quick-actions page: cap against the height the sheet actually has, scroll inside it, title outside
    // the scroll area. weight()/the cap only bind under a bounded host — with infinite incoming height
    // they'd measure at zero (QuestionCard #150).
    BoxWithConstraints {
        val bounded = constraints.hasBoundedHeight
        val scroll = rememberScrollState()
        Column(if (bounded) Modifier.heightIn(max = maxHeight * 0.86f) else Modifier) {
            // chip-direct opens (ModelSheet) have no quick-actions page to go back to — the title stands alone.
            // Under quick actions the row is pulled back like [OptionPicker]'s, onto the shared 4 dp inset.
            Row(if (onBack != null) Modifier.offset(x = (-12).dp).fillMaxWidth() else Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) BackTarget(onBack, enabled = switchingTo == null)
                Text(stringResource(Res.string.qa_model), color = Tok.tx, fontSize = 20.sp, fontWeight = FontWeight.Bold, style = tightCenter(20.sp))
                // Codex catalog cache: a light manual refresh — never a blocking state; the rows stay tappable
                if (agent == AgentKind.CODEX) {
                    Spacer(Modifier.weight(1f))
                    CodexCatalogRefreshButton(refreshing = catalogRefreshing, enabled = switchingTo == null) { repo.refreshModels(agent) }
                }
            }
            // the scroll rides WITH the cap: a scrollable container measured with infinite max height
            // throws outright (checkScrollableContainerConstraints), so an unbounded host gets the plain
            // uncapped column it had before — no cap to scroll inside of anyway.
            Column(if (bounded) Modifier.weight(1f, fill = false).verticalScroll(scroll) else Modifier) {
            // Gateway model presets (issue #139): one-tap vendor ids for third-party gateway users. When the
            // daemon reports a gateway ANTHROPIC_BASE_URL (DaemonInfo) the section LEADS the picker — those
            // users pick vendor ids, not Claude aliases. On the official endpoint it sits behind a collapsed
            // toggle below, so the sheet keeps today's size for everyone else. Claude sessions only: Codex
            // model routing doesn't go through ANTHROPIC_BASE_URL, and OpenCode has its own model format
            // (provider/name) — gateway presets would send bare ids like "deepseek-chat" that cause hangs.
            val pickPreset: (String) -> Unit = { switchingTo = it; repo.switchModel(it) }
            // Preserve OpenCode's existing surface; its provider catalog predates ZCode and is independent.
            if (agent == AgentKind.OPENCODE && (agentModels?.error != null || choices.isEmpty())) {
                Column(Modifier.padding(top = 10.dp)) {
                    agentModels?.error?.let { Text(it, color = Tok.danger, fontSize = 12.sp, lineHeight = 16.sp) }
                    if (choices.isEmpty() && agentModels?.error == null) {
                        Text(stringResource(Res.string.opencode_models_loading), color = Tok.muted, fontSize = 12.5.sp)
                    }
                }
            }
            // Codex keeps its static fallback, so an error never empties the list — without this line the
            // built-in trio is indistinguishable from the user's real catalog ("is the list trimmed?"). The
            // state line above it says whether these rows are cached, previewed, the CLI's built-ins or failed.
            CodexCatalogNotes(agent, agentModels, catalogRefreshing, catalogPreview, Modifier.padding(top = 10.dp))
            // ZCode has no static fallback: distinguish an in-flight fetch from a completed empty answer,
            // and preserve a refresh error even when last-good provider/model rows remain visible.
            modelCatalogNotice(agent, agentModels, choices.isNotEmpty())?.let { notice ->
                Column(Modifier.padding(top = 10.dp)) {
                    when (notice) {
                        ModelCatalogNotice.ERROR -> Text(agentModels?.error.orEmpty(), color = Tok.danger, fontSize = 12.sp, lineHeight = 16.sp)
                        ModelCatalogNotice.LOADING -> Text(
                            stringResource(Res.string.model_models_loading, agentName(agent)),
                            color = Tok.muted,
                            fontSize = 12.5.sp,
                        )
                        ModelCatalogNotice.EMPTY -> Text(
                            stringResource(Res.string.model_models_empty, agentName(agent)),
                            color = Tok.muted,
                            fontSize = 12.5.sp,
                        )
                    }
                }
            }
            if (gatewayUrl != null) {
                // Issue #167: on a gateway the Claude ALIASES lead. Anthropic-compatible endpoints map
                // opus/sonnet/haiku onto their own tiers, so an alias follows the vendor across generations
                // — while a hand-written native id rots silently (#168 was exactly that rot coming due).
                // The vendor rows keep their place one group below as cold-start seeds: aggregator gateways
                // that don't map aliases still need them, and so does anyone wanting a specific tier.
                Row(Modifier.padding(top = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel(stringResource(Res.string.model_section_anthropic))
                    Spacer(Modifier.weight(1f)) // pill sits flush right (0714 design)
                    gatewayHostLabel(gatewayUrl)?.let { host -> GatewayHostPill(host) }
                }
                Text(
                    stringResource(Res.string.model_gateway_alias_note),
                    color = Tok.muted, fontSize = 11.5.sp, lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Column(Modifier.padding(top = if (gatewayUrl != null) 8.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                choices.forEach { c ->
                    // raw compare too (desktop's isActive does the same): full-id rows like Opus 5 never
                    // alias-match `selected`, but the daemon echoes the id verbatim
                    val isSel = c.pick.equals(selected, ignoreCase = true) || c.pick.equals(repo.model.value, ignoreCase = true)
                    val isSwitching = switchingTo?.equals(c.pick, ignoreCase = true) == true
                    val raised = isSwitching || (isSel && switchingTo == null)
                    val dimmed = (switchingTo != null && !isSwitching) || c.unavailable
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (raised) Tok.raised else Color.Transparent)
                            .then(if (raised) Modifier.border(1.dp, Tok.hair, RoundedCornerShape(12.dp)) else Modifier)
                            .clickable(enabled = switchingTo == null && !c.unavailable) { switchingTo = c.pick; repo.switchModel(c.pick) }
                            .alpha(if (dimmed) 0.45f else 1f)
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(c.name, color = Tok.tx, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = tightCenter(15.sp))
                                if (c.unavailable) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        stringResource(Res.string.model_not_installed), color = Tok.muted, fontSize = 10.5.sp, style = tightCenter(10.5.sp),
                                        modifier = Modifier.clip(RoundedCornerShape(999.dp)).border(1.dp, Tok.hair, RoundedCornerShape(999.dp)).padding(horizontal = 8.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(c.id, color = Tok.tx2, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, style = tightCenter(11.5.sp), maxLines = 1)
                                if (c.ctx.isNotEmpty()) { Spacer(Modifier.width(8.dp)); CtxPill(c.ctx, c.big) }
                            }
                        }
                        Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                            when {
                                isSwitching -> CircularProgressIndicator(Modifier.size(17.dp), color = Tok.accent, strokeWidth = 2.dp)
                                isSel -> Text("✓", color = Tok.accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            // …then the vendor ids, demoted to the second group (issue #167). Ranking + "suggested" ticks
            // still read the host, but the pill has moved up to the recommended group's header.
            if (gatewayUrl != null) {
                Column(Modifier.padding(top = 14.dp)) { Hairline() }
                GatewayPresetSection(repo, gatewayUrl, switchingTo, pickPreset, showHostPill = false)
            }
            // Custom model id (issue #54): third-party gateways (cc-switch presets etc.) route ids a fixed list
            // can't know, and `--model` passes any string through — so hand that power to the user. Prefilled when
            // the session already runs an id outside the presets, with the same ✓/spinner the preset rows use.
            val presetActive = choices.any { it.pick.equals(selected, ignoreCase = true) || it.pick.equals(repo.model.value, ignoreCase = true) }
            val customActive = !presetActive && !repo.model.value.isNullOrBlank()
            // #333: dsh has no arbitrary-id path — see [supportsCustomModelId]. Hidden rather than disabled: a
            // greyed-out field invites the user to wonder what would unlock it.
            if (supportsCustomModelId(agent)) {
                // NOT keyed on the live model: an external switch (another device's /model, SessionLive echo)
                // must never wipe an id the user is mid-typing here
                var custom by remember { mutableStateOf(if (customActive) repo.model.value.orEmpty() else "") }
                Column(Modifier.padding(top = 12.dp)) {
                    Text(stringResource(Res.string.model_custom_label), color = Tok.muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            custom, { custom = it },
                            placeholder = { Text(stringResource(Res.string.model_custom_hint), color = Tok.muted, fontSize = 12.5.sp) },
                            singleLine = true, enabled = switchingTo == null,
                            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Tok.tx),
                            modifier = Modifier.weight(1f),
                        )
                        Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
                            val t = custom.trim()
                            val isSwitchingCustom = switchingTo != null && switchingTo.equals(t, ignoreCase = true) && !presetActive
                            // the arrow appears only for ids the backend can take at all (opencode: provider/model;
                            // codex: not a Claude alias) — the ONE surface where the compat guard gates a user action
                            val canSwitchCustom = t.isNotEmpty() && isModelCompatibleWithAgent(agent, t)
                            when {
                                isSwitchingCustom -> CircularProgressIndicator(Modifier.size(17.dp), color = Tok.accent, strokeWidth = 2.dp)
                                customActive && t.equals(repo.model.value, ignoreCase = true) && switchingTo == null ->
                                    Text("✓", color = Tok.accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                canSwitchCustom && switchingTo == null -> Text(
                                    "→", color = Tok.accent, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                        .clickable { switchingTo = t; repo.switchModel(t) }.padding(6.dp),
                                )
                            }
                        }
                    }
                }
            }
            // no gateway detected: the same preset rows wait behind ONE quiet disclosure row at the very end
            // (0714 design) — official-endpoint users keep today's picker, no gateway chrome above it.
            // Claude only: gateway presets are bare vendor ids, meaningless to codex and a hang for opencode.
            if (claude && gatewayUrl == null) {
                var showGateway by remember { mutableStateOf(false) }
                Column(Modifier.padding(top = 14.dp)) {
                    Hairline()
                    Row(
                        Modifier.padding(top = 2.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = switchingTo == null) { showGateway = !showGateway }
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(Res.string.model_gateway_show), color = Tok.tx2, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text(if (showGateway) "⌃" else "›", color = Tok.muted, fontSize = 14.sp)
                    }
                    // expanded: same rows, no host pill ([gatewayUrl] null keeps the header pill + ticks away)
                    if (showGateway) GatewayPresetSection(repo, gatewayUrl = null, switchingTo = switchingTo, onPick = pickPreset)
                }
            }
            Column(Modifier.padding(top = 14.dp)) {
                Hairline()
                Box(Modifier.padding(top = 12.dp)) {
                    if (switchingTo != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(13.dp), color = Tok.accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.model_switching), color = Tok.tx2, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, style = tightCenter(11.5.sp))
                    } else Column {
                        // mid-turn (issue #157): the running turn keeps its model — say the pick lands NEXT turn
                        if (repo.streaming.value) Text(stringResource(Res.string.model_next_turn_note), color = Tok.tx2, fontSize = 12.5.sp, modifier = Modifier.padding(bottom = 6.dp))
                        Text(stringResource(Res.string.model_switch_hint), color = Tok.muted, fontSize = 12.5.sp)
                    }
                }
            }
            }
        }
    }
}

/**
 * The gateway model preset rows (issue #139), fed by the shared [GATEWAY_MODEL_PRESETS] table.
 * [gatewayUrl] non-null = the daemon reported a third-party ANTHROPIC_BASE_URL: [recommendedGatewayPresets]
 * ranks that vendor's ids first and its rows wear the "suggested" tick. Ids route through whatever the
 * user's gateway maps them to — the note row says exactly that instead of promising.
 *
 * [showHostPill] is false when the caller already shows the "via host" pill above (issue #167 put it on
 * the recommended alias group's header), so the sheet never carries two.
 */
@Composable
private fun GatewayPresetSection(
    repo: PocketRepository,
    gatewayUrl: String?,
    switchingTo: String?,
    onPick: (String) -> Unit,
    showHostPill: Boolean = true,
) {
    Row(Modifier.padding(top = 12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SectionLabel(stringResource(Res.string.model_gateway_section))
        Spacer(Modifier.weight(1f)) // pill sits flush right (0714 design)
        if (showHostPill) gatewayHostLabel(gatewayUrl)?.let { host -> GatewayHostPill(host) }
    }
    // #167 ②: prefer what the gateway itself reported; the built-in table is now only a fallback seed
    // (and a lookup for how to draw a row). Empty list = no authoritative answer → previous behaviour.
    val authoritative = repo.agentModels[AgentKind.CLAUDE]?.gatewayModels.orEmpty()
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        gatewayRowsFrom(authoritative, gatewayUrl).forEach { p ->
            val isSel = p.id.equals(repo.model.value, ignoreCase = true)
            val isSwitching = switchingTo?.equals(p.id, ignoreCase = true) == true
            val raised = isSel || isSwitching
            val dimmed = switchingTo != null && !isSwitching
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (raised) Tok.raised else Color.Transparent)
                    .then(if (raised) Modifier.border(1.dp, Tok.hair, RoundedCornerShape(12.dp)) else Modifier)
                    .clickable(enabled = switchingTo == null) { onPick(p.id) }
                    .alpha(if (dimmed) 0.45f else 1f)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GatewayVendorMonogram(p, 32.dp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.vendor, color = Tok.tx, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, style = tightCenter(14.5.sp))
                        // host names this vendor → terracotta "suggested" tick (accent stays reserved
                        // for this + the selected check; the monograms never wear it)
                        if (p.matchesGatewayHost(gatewayUrl)) {
                            Spacer(Modifier.width(8.dp))
                            Text("✓", color = Tok.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, style = tightCenter(11.sp))
                            Spacer(Modifier.width(3.dp))
                            Text(stringResource(Res.string.model_gateway_suggested), color = Tok.accent, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, style = tightCenter(10.5.sp))
                        }
                    }
                    Text(p.id, color = Tok.tx2, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
                }
                Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                    when {
                        isSwitching -> CircularProgressIndicator(Modifier.size(15.dp), color = Tok.accent, strokeWidth = 2.dp)
                        isSel -> Text("✓", color = Tok.accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Text(stringResource(Res.string.model_gateway_note), color = Tok.muted, fontSize = 11.5.sp, lineHeight = 16.sp)
    }
}

/** Uppercase micro section header (0714 design: 10.5sp bold, wide tracking, muted). */
@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), color = Tok.muted, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = modifier)
}

/** Mono "via host" pill with a live-green dot, on the gateway section header's right edge (0714 design). */
@Composable
private fun GatewayHostPill(host: String) {
    Row(
        Modifier.clip(RoundedCornerShape(999.dp)).background(Tok.surface).border(1.dp, Tok.hair, RoundedCornerShape(999.dp))
            .padding(horizontal = 9.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(Tok.ok))
        Spacer(Modifier.width(5.dp))
        Text(stringResource(Res.string.model_gateway_via, host), color = Tok.tx2, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, style = tightCenter(10.5.sp), maxLines = 1)
    }
}

/** Two-letter vendor lettermark in its semantic tint (0714 design): low-alpha tint fill + tint border,
 *  mono bold letters — never a logo. Shared by both shells; 32dp on mobile rows, 24dp in the desktop popover. */
@Composable
internal fun GatewayVendorMonogram(preset: GatewayModelPreset, size: Dp) {
    val tint = preset.tint.color()
    val shape = RoundedCornerShape(size * 0.28f)
    Box(
        Modifier.size(size).clip(shape).background(tint.copy(alpha = 0.13f)).border(1.dp, tint.copy(alpha = 0.33f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(preset.monogram, color = tint, fontFamily = FontFamily.Monospace, fontSize = (size.value * 0.4f).sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp, style = tightCenter((size.value * 0.4f).sp))
    }
}

// ════════════════════════════════════════════════════════════════════
//  Background tasks: composer strip + expandable list
// ════════════════════════════════════════════════════════════════════
/** Compact strip above the composer; shown only while ≥1 job is RUNNING. Tap to expand. */
@Composable
fun BackgroundJobsStrip(jobs: List<BackgroundJob>, onClick: () -> Unit) {
    val running = jobs.count { it.status == JobStatus.RUNNING }
    if (running == 0) return
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircularProgressIndicator(Modifier.size(12.dp), color = Tok.accent, strokeWidth = 1.5.dp)
        Text(stringResource(Res.string.bg_running, running), color = Tok.tx2, fontSize = 12.sp, style = tightCenter(12.sp), modifier = Modifier.weight(1f))
        Text("⌃", color = Tok.muted, fontSize = 13.sp, style = tightCenter(13.sp))
    }
}

@Composable
fun BackgroundJobsSheet(jobs: List<BackgroundJob>, onStop: (BackgroundJob) -> Unit, onDismiss: () -> Unit) {
    PocketSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp, top = 4.dp)) {
            Text(stringResource(Res.string.bg_title), color = Tok.tx, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            // running first, then most-recently-updated. Sorted straight in composition — [jobs] is one
            // SnapshotStateList instance mutated in place, so an instance-keyed remember would compute once
            // per sheet-open and freeze the rows (a stopped job kept showing RUNNING until reopen).
            val sorted = jobs.sortedWith(compareByDescending<BackgroundJob> { it.status == JobStatus.RUNNING }.thenByDescending { it.lastUpdate })
            Column(Modifier.padding(top = 12.dp).heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                sorted.forEach { JobRow(it, onStop) }
            }
            // discoverability for the long-press stop (issue #80): a quiet hint, only while something can be
            // stopped — keeps the affordance off an always-visible per-row button as the issue asks
            if (jobs.any { it.status == JobStatus.RUNNING }) {
                Text(
                    stringResource(Res.string.job_stop_hint), color = Tok.muted, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class) // combinedClickable (long-press)
@Composable
private fun JobRow(job: BackgroundJob, onStop: (BackgroundJob) -> Unit) {
    val running = job.status == JobStatus.RUNNING
    var confirmStop by remember(job.id) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Tok.surface)
            .border(1.dp, Tok.hair, RoundedCornerShape(10.dp))
            // stop lives in a long-press (not an always-visible button, per issue #80) and only on a RUNNING
            // row — a settled job has nothing to stop. The confirm guards a costly real build.
            .then(if (running) Modifier.combinedClickable(onClick = {}, onLongClick = { confirmStop = true }) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (running) CircularProgressIndicator(Modifier.size(13.dp), color = Tok.accent, strokeWidth = 1.5.dp)
        else Box(Modifier.size(8.dp).clip(CircleShape).background(jobStatusColor(job.status)))
        Column(Modifier.weight(1f)) {
            Text(job.label, color = Tok.tx, fontSize = 13.sp, maxLines = 2)
            Text(jobKindLabel(job.kind), color = Tok.muted, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, modifier = Modifier.padding(top = 1.dp))
        }
        // Option (a): a RUNNING job's right-side label is its ticking elapsed time (a moving "3h12m" already
        // implies running), so the status word never fights the truncated command for width; past ~1h it
        // turns warn-coloured to flag a possibly-stuck task. A settled job keeps its status word.
        if (running) {
            val (elapsed, warn) = rememberJobElapsed(job.startedAt)
            Text(elapsed, color = if (warn) Tok.warn else Tok.accent, fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Medium, style = tightCenter(11.sp))
        } else {
            Text(jobStatusLabel(job.status), color = jobStatusColor(job.status), fontSize = 11.sp, fontWeight = FontWeight.Medium, style = tightCenter(11.sp))
        }
    }
    if (confirmStop) {
        JobStopConfirm(job, onConfirm = { confirmStop = false; onStop(job) }, onDismiss = { confirmStop = false })
    }
}

/** Confirm stopping a running task — costly to lose a real build, so guard it (issue #80). */
@Composable
private fun JobStopConfirm(job: BackgroundJob, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Tok.raised,
        titleContentColor = Tok.tx,
        textContentColor = Tok.tx2,
        title = { Text(stringResource(Res.string.job_stop_title)) },
        text = { Text(stringResource(Res.string.job_stop_confirm, job.label), color = Tok.tx2, fontSize = 14.sp, lineHeight = 21.sp) },
        confirmButton = { TextButton(onConfirm) { Text(stringResource(Res.string.job_stop_action), color = Tok.danger) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel), color = Tok.muted) } },
    )
}

/** Compact elapsed since [startedAt] ("42s" / "12m" / "3h12m"), ticking each second while composed, plus
 *  whether it has crossed the ~1h warn threshold. Reads the daemon's wall-clock [BackgroundJob.startedAt]
 *  (matches [epochMillis] on every platform), so it stays accurate even when the phone attaches mid-run. */
@Composable
private fun rememberJobElapsed(startedAt: Long): Pair<String, Boolean> {
    var now by remember(startedAt) { mutableStateOf(epochMillis()) }
    LaunchedEffect(startedAt) {
        while (true) { delay(1000); now = epochMillis() }
    }
    val elapsedMs = (now - startedAt).coerceAtLeast(0)
    return fmtJobDuration(elapsedMs) to (elapsedMs >= JOB_WARN_MS)
}

/** "42s" under a minute, "12m" under an hour, "3h12m" beyond — a compact "is it stuck?" readout. */
internal fun fmtJobDuration(ms: Long): String {
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return when {
        h > 0 -> "${h}h${m}m"
        m > 0 -> "${m}m"
        else -> "${s}s"
    }
}

/** Past ~1h a still-running task is likely stuck (the issue #80 gcloud-auth case) — its duration turns warn. */
private const val JOB_WARN_MS = 60 * 60 * 1000L

@Composable
private fun jobKindLabel(kind: JobKind): String = stringResource(
    when (kind) {
        JobKind.BASH_BACKGROUND -> Res.string.job_kind_bash
        JobKind.SUBAGENT -> Res.string.job_kind_subagent
        JobKind.MONITOR -> Res.string.job_kind_monitor
    },
)

@Composable
private fun jobStatusLabel(status: JobStatus): String = stringResource(
    when (status) {
        JobStatus.RUNNING -> Res.string.job_running
        JobStatus.DONE -> Res.string.job_done
        JobStatus.FAILED -> Res.string.job_failed
        JobStatus.KILLED -> Res.string.job_killed
    },
)

private fun jobStatusColor(status: JobStatus): Color = when (status) {
    JobStatus.RUNNING -> Tok.accent
    JobStatus.DONE -> Tok.ok
    JobStatus.FAILED -> Tok.danger
    JobStatus.KILLED -> Tok.muted
}
