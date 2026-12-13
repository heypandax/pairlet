package dev.ccpocket.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ccpocket.app.data.PocketRepository
import dev.ccpocket.app.resources.*
import dev.ccpocket.app.share.exportBytesOf
import dev.ccpocket.app.share.previewFile
import dev.ccpocket.app.share.shareFile
import dev.ccpocket.app.telemetry.ProductResult
import dev.ccpocket.app.theme.Tok
import dev.ccpocket.app.theme.tightCenter
import dev.ccpocket.observability.ErrorCode
import dev.ccpocket.protocol.ChangedFile
import dev.ccpocket.protocol.FileContent
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

// ════════════════════════════════════════════════════════════════════
//  Changed files (issue #36 → v2): git-grade list + diff/file viewer,
//  per the design handoff in claude-design-handoff/changed-files-diff/.
//  The panes themselves (tab policy, diff body, file body) live in
//  DiffView.kt, shared with the desktop Changes browser.
// ════════════════════════════════════════════════════════════════════

/**
 * 文件面（文件浏览双视角）：一个入口、两个视角过滤。
 *
 * 变更（默认）= 本会话创建/改过的文件，形态与行为不变；全部 = workdir 的逐层下钻，被改过的文件
 * 带同一套状态点、含改动的目录带 terracotta 子树计数。任何行点开都进同一个 [FileViewerScreen]
 * （改过的落 Diff、没改过的落全文）。视角与所在层由这里持有，来回切不丢位置。
 */
@Composable
fun ChangedFilesSheet(repo: PocketRepository, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(repo) { repo.exposeFeature(dev.ccpocket.app.telemetry.ProductFeature.FILE_VIEW) }
    // 视角与所在层住在 repo：打开查看器时这张 sheet 会被整个移出 composition（App 的全屏路由早于它
    // 就 return 了），内部 remember 撑不到返回——那样每看一个文件都会掉回变更视角的根目录。
    val view = if (repo.filesAllView.value) FilesView.ALL else FilesView.CHANGES
    // 每次打开都按当前 workdir 读回隐藏项开关；缓存在真正关闭（而不是被查看器盖住）时才丢
    LaunchedEffect(Unit) { repo.loadFilesShowHidden() }
    val dismiss = { repo.clearFileTree(); onDismiss() }
    PocketSheet(dismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp, top = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.files_title), color = Tok.tx, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, style = tightCenter(22.sp))
                Box(Modifier.weight(1f))
                if (view == FilesView.CHANGES && repo.changedFiles.isNotEmpty()) {
                    FilesSummaryText(repo.changedFiles, fontSize = 12.sp)
                    Box(Modifier.size(10.dp))
                }
                HiddenFilesToggle(repo.filesShowHidden.value) { repo.toggleFilesShowHidden() }
            }
            Box(Modifier.padding(top = 10.dp, bottom = 2.dp)) {
                FilesViewSegmented(view, repo.changedFiles.size) { repo.filesAllView.value = it == FilesView.ALL }
            }
            when (view) {
                FilesView.CHANGES -> ChangedFilesBody(repo, onOpen)
                FilesView.ALL -> AllFilesList(
                    repo,
                    repo.fileTreeSubPath.value,
                    onSubPath = { repo.fileTreeSubPath.value = it },
                    onOpen = onOpen,
                )
            }
            // files the session only GENERATED (Bash/scripts — issue #79) aren't in this list. Offer the
            // approval-gated export lane (issue #67 v2): type a project path; the viewer takes it from
            // there (the refusal it shows carries the "request export" entry).
            if (view == FilesView.CHANGES && !repo.changedFilesLoading.value && !repo.changedFilesUnavailable.value) {
                ExportOtherFileRow(onOpen)
            }
        }
    }
}

/** 变更视角的列表体（原 [ChangedFilesSheet] 的主体，逐字搬过来 + 行升级为两行式）。 */
@Composable
private fun ChangedFilesBody(repo: PocketRepository, onOpen: (String) -> Unit) {
    when {
        repo.changedFilesLoading.value -> Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.padding(4.dp), color = Tok.tx2, strokeWidth = 2.dp)
        }
        repo.changedFilesUnavailable.value -> Text(
            stringResource(Res.string.files_unavailable), color = Tok.muted, fontSize = 13.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
        )
        repo.changedFiles.isEmpty() -> Text(
            stringResource(Res.string.files_empty), color = Tok.muted, fontSize = 13.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
        )
        else -> {
            // rows without stats across the board = the daemon predates line-level diffs
            val noStats = repo.changedFiles.none { it.adds != null || it.dels != null }
            LazyColumn(
                Modifier.padding(top = 6.dp).heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (noStats) item(key = "__stale") { StaleDaemonBanner() }
                items(repo.changedFiles, key = { it.path }) { f ->
                    // Deliberately NOT dismissing: the viewer replaces the whole screen while it's up,
                    // and keeping the sheet's state alive means the viewer's back lands here again —
                    // browse the next file without re-digging through ⋯ → changed files (issue #53).
                    ChangedFileRow(f) { onOpen(f.path) }
                }
            }
        }
    }
}

/** The typed-path entry to the export lane: one subdued line, expanding to a path field. Submitting
 *  hands the path to the normal viewer flow — no new request kind here. */
@Composable
private fun ExportOtherFileRow(onOpen: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var path by remember { mutableStateOf("") }
    if (!open) {
        Text(
            stringResource(Res.string.file_export_other),
            color = Tok.muted, fontSize = 12.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = true }.padding(top = 12.dp, bottom = 2.dp),
        )
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(10.dp)).background(Tok.surface)
            .padding(start = 12.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(vertical = 11.dp)) {
            if (path.isEmpty()) Text(stringResource(Res.string.file_export_other_hint), color = Tok.muted, fontSize = 13.sp)
            BasicTextField(
                path, { path = it }, singleLine = true,
                textStyle = TextStyle(color = Tok.tx, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                cursorBrush = SolidColor(Tok.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        TextButton({ path.trim().takeIf { it.isNotEmpty() }?.let(onOpen) }) {
            Text(stringResource(Res.string.file_open), color = Tok.accent, fontSize = 13.sp)
        }
    }
}

/** Slim info banner: the daemon replied, but its rows carry no line stats (design: .banner.info). */
@Composable
private fun StaleDaemonBanner() {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(Tok.info.copy(alpha = 0.09f))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("ⓘ", color = Tok.info, fontSize = 13.sp)
        Text(stringResource(Res.string.files_stale_banner), color = Tok.tx2, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

/** 变更视角的一行（设计稿 changed row h56 两行式）：mono 文件名 + 目录尾巴 / 增删数 / 状态点 / ›。
 *  状态点与「全部」视角里的那一颗是同一个 [StatusDot]——两个视角靠它贯通。 */
@Composable
private fun ChangedFileRow(f: ChangedFile, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                fileNameOf(f.path), color = Tok.tx, fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val dir = parentDirOf(f.path)
                if (dir.isNotEmpty()) Box(Modifier.weight(1f, fill = false)) { TailPathText(dir, fontSize = 11.sp, color = Tok.muted) }
                // 同排异字号 → 两边都要 tightCenter（铁律：只加一个照样错位）
                if (f.edits > 1) Text(
                    "×${f.edits}", color = Tok.muted, fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp, style = tightCenter(10.sp),
                )
            }
        }
        if (isImagePath(f.path)) {
            Text("img", color = Tok.tx2, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, style = tightCenter(11.5.sp))
        } else {
            DiffStatText(f.adds, f.dels, fontSize = 11.5.sp)
        }
        StatusDot(f.op, size = 18.dp, fontSize = 10.5.sp)
        Text("›", color = Tok.muted, fontFamily = FontFamily.Monospace, fontSize = 12.sp, style = tightCenter(12.sp))
    }
}

// ── full-screen viewer: [ Diff | File ] ─────────────────────────────

/**
 * Full-screen viewer for one changed file (replaces the chat screen like [TerminalScreen] does).
 * HTML, images and documents open on File; other changed files default to the line-level Diff. The
 * File tab renders HTML in an embedded browser. A document the platform previews normally never shows
 * here: [DocumentOpener] takes it from the tap to the native preview, and this screen only surfaces for
 * what that can't take (errors, refusals, formats nothing renders). The panes and tab policy are shared
 * in DiffView.kt; content state lives in the repo ([PocketRepository.viewedFile] +
 * [PocketRepository.viewedFileDiff]), so a reply landing after a reconnect still finds its way here.
 */
@Composable
fun FileViewerScreen(repo: PocketRepository, onExit: (() -> Unit)? = null, onBack: () -> Unit) {
    dev.ccpocket.app.SystemBackHandler(enabled = true) { onBack() }
    val path = repo.viewedFilePath.value ?: return
    val diff = repo.viewedFileDiff.value
    val ext = path.substringAfterLast('.', "").lowercase()
    val content = repo.viewedFile.value
    val exportable = remember(content) { exportBytesOf(content) }

    // Match the daemon's absolute changed paths and show the same address we copy. Keep the original
    // relative path on the wire so the daemon resolves it against the real (possibly symlinked) root.
    val resolvedPath = normalizePath(path, repo.workdir.value)
    val fileInfo = repo.changedFiles.firstOrNull { it.path == path || it.path == resolvedPath }
    val isImage = isImagePath(path)
    val deleted = fileInfo?.op == "delete"
    var diffTab by rememberDiffTab(path, isImage, deleted, diff)
    val wrap = rememberWrapState()

    Column(Modifier.fillMaxSize().background(Tok.base)) {
        Column(Modifier.fillMaxWidth().background(Tok.surface)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackTarget(onBack)
                Column(Modifier.weight(1f)) {
                    Text(fileNameOf(path), color = Tok.tx, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TailPathText(parentDirOf(resolvedPath), fontSize = 11.sp)
                }
                CopyPathIconButton(resolvedPath)
                // share/save whatever the viewer holds (issue #67) — text files ride the sheet too
                if (exportable != null) TextButton({ shareFile(fileNameOf(path), exportable, content?.mediaType) }) {
                    Icon(Icons.Rounded.IosShare, stringResource(Res.string.file_share), tint = Tok.tx2, modifier = Modifier.size(18.dp))
                }
                // ‹ goes back UP one level (the changed-files list when that's where we came from);
                // ✕ skips the list and drops straight to the chat (issue #53's "一键返回").
                onExit?.let { TextButton(it) { Text("✕", color = Tok.tx2, fontSize = 16.sp) } }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DiffFileToggle(
                    diffSelected = diffTab,
                    isImage = isImage,
                    deleted = deleted,
                    // 「全部」视角点开的未改文件：daemon 答了「没有 diff」，Diff 段随之置灰
                    noDiff = diffUnavailable(diff),
                    onPick = { diffTab = it },
                )
                if (wrapApplies(diffTab, diff, repo.viewedFile.value, ext, isImage)) {
                    val active = if (diffTab) wrap.diff else wrap.file
                    Box(Modifier.size(8.dp))
                    WrapToggle(on = active.value) { active.value = !active.value }
                }
                Box(Modifier.weight(1f))
                val (adds, dels) = shownStats(fileInfo, diff)
                if (!isImage && (adds != null || dels != null)) {
                    DiffStatText(adds, dels, fontSize = 12.sp)
                    Box(Modifier.size(9.dp))
                }
                fileInfo?.let { StatusChip(it.op) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().observeHistoryLayout(
            token = { repo.fileViewToken?.takeIf { diffTab && diff?.ok == true } },
            onPlaced = { repo.onFileDisplayed(it, dev.ccpocket.app.telemetry.ProductResult.SUCCESS, partial = true) },
        )) {
            if (diffTab) DiffPaneBody(diff, ext = ext.ifEmpty { null }, dense = false, wrap = wrap.diff.value)
            else FileTabBody(
                repo.viewedFile.value, ext, path = path, wrap = wrap.file.value,
                diagnosticToken = repo.fileViewToken,
                onRendered = { result, code, partial ->
                    // a document bound for the native previewer is settled by that hand-off (DocumentOpener), not its card
                    if (!(result == ProductResult.UNKNOWN && opensNatively(content, ext))) {
                        repo.fileViewToken?.let { repo.onFileDisplayed(it, result, code, partial) }
                    }
                },
                // chunked-read progress (issue #134): drives the loading card's determinate bar
                progress = repo.viewedFileProgress.value,
                // a path the changed-set refused can still leave through the owner's approval gate
                // (issue #67 v2 / #79) — dock the request entry / waiting row under the refusal text
                exportSlot = when {
                    repo.exportWaiting.value -> ({ ExportWaitingRow() })
                    exportRequestable(repo.viewedFile.value) -> ({ ExportRequestButton { repo.requestExport() } })
                    content?.isMissingFile == true -> ({
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton({ repo.openTappedFile(path) }, Modifier.padding(top = 6.dp)) {
                                Text(stringResource(Res.string.file_retry), color = Tok.accent, fontSize = 13.sp, style = tightCenter(13.sp))
                            }
                            CopyPathButton(resolvedPath)
                        }
                    })
                    // read-doc-inline handoff (Component 3 error state): an optimistic path tap that can't be
                    // reached — a typo, or a Bash file outside the synced workspace the containment gate won't
                    // serve — lands here. Give it the design's graceful "Copy path instead" escape so a failed
                    // tap is never a dead end (the path is still exactly what you'd paste back to the computer).
                    repo.viewedFile.value?.ok == false -> ({ CopyPathButton(resolvedPath) })
                    else -> null
                },
            )
        }
    }
}

/** How every phone entry point opens a file: a document the platform previews skips the viewer screen —
 *  [DocumentOpener] takes it from the tap straight to the native preview. */
fun PocketRepository.openTappedFile(path: String) = openChangedFile(path, deferViewer = isNativePreviewPath(path))

/** A fetch quicker than this shows nothing between the tap and the preview. */
private const val OPENING_HUD_GRACE_MS = 300L

/**
 * Tap a document, see the document — mounted once at the phone's app root, under the approval sheet and
 * App Lock. When the viewed file's bytes land and the platform renders the format, they go straight to
 * [open] (QuickLook / ACTION_VIEW); once that is up the viewer state closes, so dismissing the preview
 * lands exactly where the file was tapped. While a tapped document is still loading
 * ([PocketRepository.viewerDeferred]) the only thing on screen is [DocumentOpeningHud], after a short
 * grace; anything the previewer can't take (a failure, a refusal, undecodable bytes) reveals the viewer,
 * which explains it. One attempt per load. Held while backgrounded — Android blocks background activity
 * starts, and a transfer that finished while away should open on return — and while App Lock covers the
 * app: its gate is a Compose layer, and a UIKit-presented preview would sit on top of it.
 */
@Composable
fun DocumentOpener(
    repo: PocketRepository,
    open: (name: String, bytes: ByteArray, mediaType: String?, onShown: () -> Unit) -> Boolean = ::previewFile,
) {
    val path = repo.viewedFilePath.value ?: return
    val content = repo.viewedFile.value
    val bytes = remember(path, content) {
        content?.takeIf { opensNatively(it, path.substringAfterLast('.', "")) }?.let(::exportBytesOf)
    }
    val unlocked = !repo.appLock.locked.value && !repo.appLock.covered.value
    var foreground by remember { mutableStateOf(true) }
    dev.ccpocket.app.OnAppForeground { foreground = true }
    dev.ccpocket.app.OnAppBackground { foreground = false }
    // such a document's view outcome is settled here, not by its card (FileViewerScreen skips the card's)
    fun settle(result: ProductResult, code: ErrorCode = ErrorCode.OK, partial: Boolean = false) {
        repo.fileViewToken?.let { repo.onFileDisplayed(it, result, code, partial) }
    }
    var attempted by remember(path, content) { mutableStateOf(false) }
    LaunchedEffect(path, content, foreground, unlocked) {
        if (content == null || attempted) return@LaunchedEffect
        if (bytes == null) { repo.viewerDeferred.value = false; return@LaunchedEffect } // not the previewer's to take
        if (!foreground || !unlocked) return@LaunchedEffect
        attempted = true
        val handedOff = open(fileNameOf(path), bytes, content.mediaType) {
            // the preview answers from a UIKit callback — only close if that same file is still the open one
            if (repo.viewedFilePath.value == path) { settle(ProductResult.SUCCESS); repo.closeFileViewer() }
        }
        if (!handedOff) { settle(ProductResult.UNKNOWN, ErrorCode.FALLBACK_USED, partial = true); repo.viewerDeferred.value = false }
    }
    if (repo.viewerDeferred.value) {
        dev.ccpocket.app.SystemBackHandler(enabled = true) { repo.closeFileViewer() }
        var graceOver by remember(path) { mutableStateOf(false) }
        LaunchedEffect(path) { delay(OPENING_HUD_GRACE_MS); graceOver = true }
        if (graceOver) Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.Center) {
            DocumentOpeningHud(path, repo.viewedFileProgress.value, onCancel = { repo.closeFileViewer() })
        }
    }
}

/** FileContent failures the approval-gated export can still answer (issue #67 v2 / #79): the changed-set
 *  refusal (the #79 gap itself) and a not-approved outcome (retryable). Matched on the daemon's own error
 *  strings — the same in-band signal the too-large card already keys on. */
private fun exportRequestable(content: FileContent?): Boolean {
    val err = content?.takeIf { !it.ok }?.error ?: return false
    return "not a file this session changed" in err || "not approved" in err
}

@Composable
private fun ExportRequestButton(onClick: () -> Unit) {
    TextButton(onClick, Modifier.padding(top = 6.dp)) {
        Text(stringResource(Res.string.file_export_request), color = Tok.accent, fontSize = 13.sp)
    }
}

/** The header's copy-path action, present whatever state the file is in. The glyph turns into a check for
 *  the confirmation beat, like every other copy in the app. */
@Composable
private fun CopyPathIconButton(path: String) {
    val (copied, copy) = rememberCopied()
    TextButton({ copy(path) }, Modifier.testTag(FILE_VIEWER_COPY_PATH_TAG)) {
        Icon(
            if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
            stringResource(if (copied) Res.string.path_copied else Res.string.copy_path),
            tint = if (copied) Tok.ok else Tok.tx2, modifier = Modifier.size(18.dp),
        )
    }
}

internal const val FILE_VIEWER_COPY_PATH_TAG = "file-viewer-copy-path"

/** read-doc-inline handoff: the graceful escape under a failed read — copies the file's path so a tap that
 *  couldn't open the file still hands you exactly the address to paste back to the computer. */
@Composable
private fun CopyPathButton(path: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    TextButton({ clipboard.setText(AnnotatedString(path)); copied = true }, Modifier.padding(top = 6.dp)) {
        Text(
            if (copied) stringResource(Res.string.path_copied) else stringResource(Res.string.file_copy_path),
            color = Tok.muted, fontSize = 13.sp, style = tightCenter(13.sp),
        )
    }
}

@Composable
private fun ExportWaitingRow() {
    Row(
        Modifier.padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircularProgressIndicator(Modifier.size(14.dp), color = Tok.tx2, strokeWidth = 2.dp)
        Text(stringResource(Res.string.file_export_waiting), color = Tok.muted, fontSize = 12.sp, style = tightCenter(12.sp))
    }
}
