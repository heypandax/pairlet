@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.ccpocket.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ccpocket.app.data.FocusSection
import dev.ccpocket.app.data.PocketRepository
import dev.ccpocket.app.resources.*
import dev.ccpocket.app.theme.Tok
import dev.ccpocket.app.theme.tightCenter
import dev.ccpocket.protocol.SessionGroup
import dev.ccpocket.protocol.SessionSummary
import org.jetbrains.compose.resources.stringResource

/** Collapse-map key for the trailing "ungrouped" bucket (real group ids are daemon-minted, never blank). */
internal const val UNGROUPED_KEY = "__ungrouped__"

/** One rendered stripe of the grouped session list: a defined [group] (header + its rows) or the trailing
 *  ungrouped bucket ([group] == null). */
internal data class SessionSection(val group: SessionGroup?, val sessions: List<SessionSummary>)

/**
 * Fold [sessions] into ordered group sections plus a trailing "ungrouped" bucket (issue #119).
 *
 * - [groups] empty (older daemon / no groups yet) → a single ungrouped section holding everything;
 *   the caller renders it flat, with no header.
 * - Otherwise every defined group yields a section in `order` (kept even when empty, so a freshly created
 *   group stays visible and manageable), followed by the ungrouped bucket — emitted only when it has rows.
 * - A row whose [SessionSummary.group] names no live group (a stale id after a delete race) falls into the
 *   ungrouped bucket rather than vanishing.
 *
 * Membership order within a section is preserved from [sessions] (the daemon already sorts by recency).
 */
internal fun sessionSections(sessions: List<SessionSummary>, groups: List<SessionGroup>): List<SessionSection> {
    if (groups.isEmpty()) return listOf(SessionSection(null, sessions))
    val ids = groups.mapTo(HashSet()) { it.id }
    val byGroup = sessions.groupBy { it.group?.takeIf { g -> g in ids } }
    val sections = groups.sortedBy { it.order }.map { g -> SessionSection(g, byGroup[g.id].orEmpty()) }
    val ungrouped = byGroup[null].orEmpty()
    return if (ungrouped.isEmpty()) sections else sections + SessionSection(null, ungrouped)
}

// The session row itself now lives in `ui/session/SessionsSurface.kt` (Mobile UI 2.0): it renders a
// SessionRowUi the pure state mapper decided on, so the emoji metadata + ad-hoc "running" chip this file
// used to own are gone. Group folding, headers and the move/archive sheets below are unchanged.

/** A collapsible group header: chevron + name + count. Tap toggles [collapsed]; the ⋯ (and a long-press
 *  when [onManage] is set) opens rename/delete. The ungrouped bucket passes [onManage] == null (nothing to
 *  rename or delete). */
@Composable
internal fun GroupHeader(name: String, count: Int, collapsed: Boolean, onToggle: () -> Unit, onManage: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onToggle, onLongClick = onManage)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (collapsed) Icons.Rounded.KeyboardArrowRight else Icons.Rounded.KeyboardArrowDown,
            null, tint = Tok.tx2, modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(name, color = Tok.tx2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = tightCenter(12.sp), modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(6.dp))
        Text(count.toString(), color = Tok.muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp, style = tightCenter(11.sp))
        Spacer(Modifier.weight(1f))
        if (onManage != null) {
            Icon(
                Icons.Rounded.MoreHoriz, null, tint = Tok.muted,
                modifier = Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).clickable(onClick = onManage).padding(2.dp),
            )
        }
    }
}

/** The "+ New group" affordance riding the Recent section header — the bootstrap path for the very first
 *  group. Hugs its content (it shares the header line with the section label), never a full-width row. */
@Composable
internal fun NewGroupRow(onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(9.dp)).clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Add, null, tint = Tok.tx2, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(stringResource(Res.string.group_new), color = Tok.tx2, fontSize = 12.sp, fontWeight = FontWeight.Medium, style = tightCenter(12.sp))
    }
}

/** Text-input dialog reused for creating and renaming a group. [initial] seeds the field (rename). */
@Composable
internal fun RenameSessionDialog(initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) =
    GroupNameDialog(stringResource(Res.string.session_rename), initial, onConfirm, onDismiss, session = true)

@Composable
private fun GroupNameDialog(
    title: String,
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    session: Boolean = false,
    localAlias: Boolean = false,
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Tok.raised,
        titleContentColor = Tok.tx,
        textContentColor = Tok.tx2,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { if (!localAlias || it.length <= 64) name = it },
                singleLine = true,
                placeholder = { if (!localAlias) Text(stringResource(if (session) Res.string.session_rename_hint else Res.string.group_name_hint)) },
                supportingText = if (localAlias) ({ Text(stringResource(Res.string.ses_alias_hint)) }) else null,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { if (localAlias || name.isNotBlank()) { onConfirm(name.trim()); onDismiss() } }) {
                Text(stringResource(Res.string.done), color = Tok.accent)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel), color = Tok.muted) } },
    )
}

/** New-group name prompt. */
@Composable
internal fun NewGroupDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) =
    GroupNameDialog(stringResource(Res.string.group_new), "", onConfirm, onDismiss)

/** Rename an existing [group], field seeded with its current name. */
@Composable
internal fun RenameGroupDialog(group: SessionGroup, onConfirm: (String) -> Unit, onDismiss: () -> Unit) =
    GroupNameDialog(stringResource(Res.string.group_rename), group.name, onConfirm, onDismiss)

/** Delete confirmation — deleting a group frees its sessions back to "ungrouped" (never deletes sessions). */
@Composable
internal fun DeleteGroupConfirm(group: SessionGroup, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Tok.raised,
        titleContentColor = Tok.tx,
        textContentColor = Tok.tx2,
        title = { Text(group.name) },
        text = { Text(stringResource(Res.string.group_delete_confirm), color = Tok.tx2, fontSize = 14.sp, lineHeight = 21.sp) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(stringResource(Res.string.group_delete), color = Tok.danger) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel), color = Tok.muted) } },
    )
}

/** Group-header ⋯ / long-press menu: rename or delete. */
@Composable
internal fun GroupActionsSheet(group: SessionGroup, onRename: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    PocketSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp, top = 4.dp)) {
            Text(group.name, color = Tok.tx, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SheetActionRow(stringResource(Res.string.group_rename), Tok.tx) { onRename(); onDismiss() }
            SheetActionRow(stringResource(Res.string.group_delete), Tok.danger) { onDelete(); onDismiss() }
        }
    }
}

/**
 * Session-row long-press menu: file this session under a group, or archive it (issue #202).
 *
 * Two sections, ordered by the design's "组织 → 隐藏" rule: MOVE TO GROUP first (the frequent, reversible,
 * in-project action), then SESSION. DEGRADED FORM — when the project has no groups, the whole group section
 * AND BOTH section labels disappear and the sheet collapses to the bare action rows: a lone "SESSION" label
 * with one row under it labels nothing (a section header needs siblings to mean anything). The session title
 * carries the heading job in both states, which is also why the group rows only ever grow downward — an
 * existing row never shifts under the user's thumb.
 */
@Composable
internal fun MoveSessionSheet(
    session: SessionSummary,
    groups: List<SessionGroup>,
    onAssign: (String?) -> Unit,
    onArchive: (() -> Unit)? = null,
    onRename: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val sectioned = groups.isNotEmpty() && onArchive != null
    PocketSheet(onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 14.dp, top = 4.dp)) {
            // With groups the sheet is still "move to…"; without them the title is just the session's own.
            if (groups.isNotEmpty()) {
                Text(stringResource(Res.string.group_move_to), color = Tok.tx, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(session.title, color = Tok.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            } else {
                Text(session.title, color = Tok.tx, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (sectioned) SheetSectionLabel(stringResource(Res.string.group_move_to_section), top = 12.dp)
            groups.sortedBy { it.order }.forEach { g ->
                val current = session.group == g.id
                Row(
                    Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tok.surface)
                        .clickable(enabled = !current) { onAssign(g.id); onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(g.name, color = Tok.tx, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, style = tightCenter(14.5.sp), modifier = Modifier.weight(1f))
                    if (current) Icon(Icons.Rounded.Check, null, tint = Tok.accent, modifier = Modifier.size(18.dp))
                }
            }
            // "Remove from group" only when this session is actually filed under one.
            if (session.group != null) {
                SheetActionRow(stringResource(Res.string.group_move_out), Tok.tx2) { onAssign(null); onDismiss() }
            }
            if (sectioned) SheetSectionLabel(stringResource(Res.string.session_section), top = 16.dp)
            onRename?.let { rename ->
                SheetActionRow(stringResource(Res.string.session_rename), Tok.tx) { rename(); onDismiss() }
            }
            onArchive?.let { archive ->
                SheetActionRow(
                    stringResource(Res.string.archive_session), Tok.tx,
                    // the sub-line is what separates this from the desktop's local hover-✕: archiving is
                    // shared and persistent, and the row has to say so before it's tapped
                    sub = stringResource(Res.string.archive_session_sub),
                ) { archive(); onDismiss() }
                // no groups yet: point at the other half of this sheet instead of leaving a bare action
                if (groups.isEmpty()) {
                    Text(
                        stringResource(Res.string.archive_no_groups_hint), color = Tok.muted, fontSize = 11.5.sp,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
        }
    }
}

/** A small caps section label inside an action sheet. */
@Composable
private fun SheetSectionLabel(label: String, top: androidx.compose.ui.unit.Dp) {
    Text(
        label, color = Tok.muted, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp, modifier = Modifier.padding(top = top, bottom = 2.dp),
    )
}

/** A tappable, full-width label row for the group action sheets (matches the ProjectActionsSheet look).
 *  [sub] adds a muted second line — used where a row's consequence isn't obvious from its verb. */
@Composable
private fun SheetActionRow(label: String, color: Color, sub: String? = null, onClick: () -> Unit) {
    Column(
        Modifier.padding(top = 9.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Tok.surface)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Text(label, color = color, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
        sub?.let { Text(it, color = Tok.muted, fontSize = 11.5.sp, modifier = Modifier.padding(top = 2.dp)) }
    }
}

/** Home-only actions. The agent's session name, permissions and input are never modified. */
@Composable
internal fun HomeSessionActions(repo: PocketRepository, row: ProjectSession, onDismiss: () -> Unit) {
    val s = row.session
    val alias = row.choice?.alias
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        GroupNameDialog(
            stringResource(Res.string.ses_home_alias), alias.orEmpty(),
            { repo.setSessionAlias(s.agent, s.sessionId, it) }, onDismiss, localAlias = true,
        )
        return
    }
    PocketSheet(onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 14.dp, top = 4.dp)) {
            Text(
                row.title ?: stringResource(Res.string.session_fallback),
                color = Tok.tx, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            SheetActionRow(stringResource(if (row.pin > 0) Res.string.menu_unpin_session else Res.string.menu_pin_session), Tok.accent) {
                repo.toggleHomePin(row.key)
                onDismiss()
            }
            SheetActionRow(stringResource(Res.string.home_local_name), Tok.tx, stringResource(Res.string.ses_alias_hint)) {
                naming = true
            }
            // Keep the previous release's explicit reminders until their owner clears them.
            if (row.choice?.later != null) {
                SheetActionRow(stringResource(Res.string.ses_cancel_later), Tok.tx) {
                    repo.markReply(s.agent, s.sessionId, null) { it.copy(later = null) }
                    onDismiss()
                }
            }
            if (row.section != FocusSection.PENDING) {
                SheetActionRow(stringResource(Res.string.home_remove), Tok.tx, stringResource(Res.string.home_remove_hint)) {
                    repo.removeFromHome(row.key)
                    onDismiss()
                }
            }
        }
    }
}
