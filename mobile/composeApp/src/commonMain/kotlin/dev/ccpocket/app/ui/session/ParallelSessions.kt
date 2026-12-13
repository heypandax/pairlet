package dev.ccpocket.app.ui.session

import androidx.compose.runtime.Composable
import dev.ccpocket.app.data.FocusSection
import dev.ccpocket.app.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun focusLabel(section: FocusSection): String = stringResource(
    when (section) {
        FocusSection.PENDING -> Res.string.ses_pending
        FocusSection.POSSIBLE -> Res.string.ses_possible
        FocusSection.WORKING -> Res.string.st_running
        FocusSection.RESULT -> Res.string.st_new_result
        FocusSection.LATER -> Res.string.ses_later
        FocusSection.OPEN -> Res.string.ses_other_open
    },
)

/** A display-only, stable short reference for titles that look alike at narrow sidebar widths.
 * Keep original titles in navigation, renames, pins and history. UUIDv7s often share a long prefix. */
fun duplicateTags(rows: List<Pair<String, String>>): Map<String, String> = buildMap {
    rows.groupBy { it.second.trim().take(16).lowercase() }.values.forEach { group ->
        if (group.size < 2) return@forEach
        val keys = group.map { it.first }.distinct()
        val length = (4..8).firstOrNull { n -> keys.distinctBy { it.takeLast(n) }.size == keys.size }
        for ((index, key) in keys.sorted().withIndex()) {
            put(key, if (length != null) key.takeLast(length) else (index + 1).toString())
        }
    }
}
