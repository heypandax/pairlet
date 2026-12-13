package dev.ccpocket.app.data

import dev.ccpocket.protocol.HOME_HISTORY_KNOWN
import dev.ccpocket.protocol.HomeHistoryPage
import dev.ccpocket.protocol.HomeThread
import dev.ccpocket.protocol.ListHomeHistory

/** Per computer, memory only. Never add a downloaded page to the persistent shortcut list,
 * its polling rotation or unread positions. A local action can promote an individual row. */
internal data class HomeHistory(
    val rows: Map<String, HomeSession> = emptyMap(),
    val hidden: Set<HomeThread> = emptySet(),
    val cursor: String? = null,
    val pending: String? = null,
    val more: Boolean = true,
    val failed: Boolean = false,
    val awaitingDirectories: Boolean = false,
    // Older shortcuts outside the bounded visibility check must wait for a matching
    // history row. A new message after this snapshot still surfaces immediately.
    val deferredThrough: Map<String, Long> = emptyMap(),
) {
    val canLoad get() = more && pending == null && !awaitingDirectories

    fun restart(wait: Boolean = false) = HomeHistory(rows, hidden, awaitingDirectories = wait, deferredThrough = deferredThrough)

    fun receive(page: HomeHistoryPage): HomeHistory {
        if (pending != page.requestId) return this
        if (page.failed || page.nextCursor != null && page.nextCursor == cursor)
            return restart().copy(failed = true)
        val next = if (cursor == null) linkedMapOf() else rows.toMutableMap()
        for ((thread, title, progress) in page.rows) {
            if (thread.sessionId.isBlank() || thread.workdir.isBlank()) continue
            val row = HomeSession(thread.workdir, thread.agent, thread.sessionId, title).update(progress)
            next[row.key] = row
        }
        return copy(rows = next, hidden = if (cursor == null) page.hidden.toSet() else hidden,
            cursor = page.nextCursor, more = page.nextCursor != null, pending = null)
    }

    fun merge(local: Map<String, HomeSession>): Map<String, HomeSession> {
        if (rows.isEmpty() && hidden.isEmpty() && deferredThrough.isEmpty()) return local
        val merged = rows.toMutableMap()
        if (hidden.isNotEmpty()) merged.entries.removeAll { it.value.thread in hidden }
        for ((key, saved) in local) {
            if (saved.thread in hidden) continue
            val row = rows[key]
            if (row == null && deferredThrough[key]?.let { saved.at <= it } == true) continue
            merged[key] = if (row == null) saved else saved.copy(
                path = row.path, title = row.title.ifBlank { saved.title },
            ).update(row.preview, row.at)
        }
        return merged
    }
}

internal fun SessionResults.requestHistory(id: String): ListHomeHistory? {
    val page = history.value?.takeIf { it.canLoad } ?: return null
    val loading = page.copy(pending = id, failed = false)
    if (page.cursor != null) {
        history.value = loading
        return ListHomeHistory(id, page.cursor)
    }
    val local = home.values.sortedWith(compareByDescending<HomeSession> { it.pin }
        .thenByDescending { it.at }.thenBy { it.key })
    history.value = loading.copy(deferredThrough = local.drop(HOME_HISTORY_KNOWN).associate { it.key to it.at })
    return ListHomeHistory(id, known = local.take(HOME_HISTORY_KNOWN).map { it.thread })
}
