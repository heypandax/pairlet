package dev.ccpocket.app.ui.mermaid

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.ccpocket.app.resources.*
import dev.ccpocket.app.theme.LocalFontScale
import dev.ccpocket.app.theme.Tok
import dev.ccpocket.app.theme.tightCenter
import dev.ccpocket.app.ui.CodeBody
import dev.ccpocket.app.ui.FenceFrame
import dev.ccpocket.app.ui.FileImagePreview
import org.jetbrains.compose.resources.stringResource

internal const val MERMAID_IMAGE_TAG = "mermaid-image"
internal const val MERMAID_VIEWER_TAG = "mermaid-viewer"

internal fun isMermaidLang(lang: String?): Boolean = lang.equals("mermaid", ignoreCase = true) || lang.equals("mmd", ignoreCase = true)

/** A ```mermaid fence: the drawn diagram, or its source while drawing, on request, and whenever drawing fails. */
@Composable
internal fun MermaidBlock(code: String) {
    val renderer = LocalMermaidRenderer.current
    val theme = mermaidTheme()
    val request = remember(code, theme) { MermaidRequest(code, theme) }
    var result by remember(request) { mutableStateOf(renderer.cached(request)) }
    LaunchedEffect(request) { if (result == null) result = renderer.render(request) }
    var showSource by remember(code) { mutableStateOf(false) }
    var enlarged by remember(code) { mutableStateOf(false) }
    val ready = result as? MermaidResult.Ready

    FenceFrame(
        "mermaid", code,
        actions = {
            if (ready != null) HeaderChip(stringResource(if (showSource) Res.string.mermaid_diagram else Res.string.mermaid_source)) { showSource = !showSource }
        },
    ) {
        if (ready != null && !showSource) {
            Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                Image(
                    ready.bitmap, contentDescription = stringResource(Res.string.mermaid_open),
                    // the bitmap is denser than the screen: plain bilinear sampling breaks its hairlines
                    filterQuality = FilterQuality.Medium, contentScale = ContentScale.Fit,
                    modifier = Modifier.testTag(MERMAID_IMAGE_TAG)
                        .widthIn(max = (ready.width * LocalFontScale.current).dp).heightIn(max = MAX_INLINE_HEIGHT)
                        .clickable(role = Role.Button) { enlarged = true },
                )
            }
        } else {
            val note = when (result) {
                MermaidResult.Invalid -> Res.string.mermaid_invalid
                MermaidResult.Unavailable -> Res.string.mermaid_unavailable
                else -> null
            }
            if (note != null) DisableSelection {
                Text(
                    stringResource(note), color = Tok.muted, fontSize = 11.sp * LocalFontScale.current,
                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp),
                )
            }
            CodeBody(code, "mermaid")
        }
    }
    if (enlarged && ready != null) MermaidViewer(ready.bitmap) { enlarged = false }
}

/** Same form as the copy chip beside it. */
@Composable
private fun HeaderChip(label: String, onClick: () -> Unit) {
    Text(
        label, color = Tok.muted, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp * LocalFontScale.current,
        style = tightCenter(10.5.sp * LocalFontScale.current),
        modifier = Modifier.clip(RoundedCornerShape(5.dp)).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

/** Full window, with the file viewer's zoom and pan. A dialog, because a message can be composed anywhere:
 *  the chat, a sheet, a side panel. */
@Composable
private fun MermaidViewer(bitmap: ImageBitmap, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Tok.base).safeDrawingPadding().testTag(MERMAID_VIEWER_TAG)) {
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, stringResource(Res.string.close), tint = Tok.tx2, modifier = Modifier.size(20.dp))
                }
            }
            FileImagePreview(bitmap, "mermaid", Modifier.weight(1f))
        }
    }
}

private val MAX_INLINE_HEIGHT = 420.dp
