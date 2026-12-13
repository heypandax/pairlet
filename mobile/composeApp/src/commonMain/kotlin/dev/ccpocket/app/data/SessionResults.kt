package dev.ccpocket.app.data

import androidx.compose.runtime.mutableStateMapOf
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.HOME_THREAD_BATCH
import dev.ccpocket.protocol.HomeThread
import dev.ccpocket.protocol.SessionProgress
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One computer's bounded read positions and separately persisted navigation preferences.
 * The first sight of a historical result establishes a baseline. A later explicit end (even if
 * the entire turn ran while disconnected) is new until an actual open or an on-screen TurnDone. */
internal class SessionResults(raw: String? = null, preferences: String? = null, timeline: String? = null) {
    val home = mutableStateMapOf<String, HomeSession>().apply {
        if (!timeline.isNullOrBlank()) runCatching {
            Json.decodeFromString<List<HomeSession>>(timeline).forEach { put(it.key, it) }
        }
    }
    val history = androidx.compose.runtime.mutableStateOf<HomeHistory?>(null)
    private var homeDirty = false
    private var followOffset = 0
    val pendingSends = mutableMapOf<String, Long>()

    fun remember(row: HomeSession) {
        val old = home[row.key]
        if (old == row) return
        home[row.key] = row
        if (old == null || old.copy(preview = null) != row.copy(preview = null)) homeDirty = true
    }

    fun track(
        path: String, agent: AgentKind, id: String, title: String?,
        progress: SessionProgress? = null, sentAt: Long = 0, allowNew: Boolean = true,
    ) {
        if (path.isBlank() || id.isBlank()) return
        val old = home[managedRowKeyOf(agent, id)]
        if (!allowNew && old == null) return
        val label = title?.trim()?.takeIf { it.isNotBlank() }?.take(160)?.trimEnd { it.isHighSurrogate() }
        val entry = old?.copy(path = path, title = label ?: old.title) ?: HomeSession(path, agent, id, label.orEmpty())
        remember(entry.update(progress, sentAt))
    }

    // Only ever import the old switcher's small set, never a project history or its visit times.
    fun migrate(recent: List<WorkingSetEntry>) {
        for (row in recent) {
            val agent = row.agent ?: AgentKind.CLAUDE
            val key = managedRowKeyOf(agent, row.sessionId)
            if (key !in home) track(row.dirKey, agent, row.sessionId, row.title)
        }
        for (link in choices.values.mapNotNull { it.later }) {
            if (managedRowKeyOf(link.agent, link.id) !in home)
                track(link.path, link.agent, link.id, link.title, sentAt = link.at)
        }
    }

    /** Recheck the most recent threads on each poll and rotate the rest. Include removed rows:
     * a newer real message restores the shortcut without requiring another terminal launch. */
    fun follow(): List<HomeThread> {
        val rows = home.values.filter { it.agent == AgentKind.CLAUDE || it.agent == AgentKind.CODEX }
            .sortedWith(compareByDescending<HomeSession> { it.at }.thenBy { it.key })
        if (rows.size <= HOME_THREAD_BATCH) return rows.map { it.thread }
        val head = HOME_THREAD_BATCH / 2
        val rest = rows.size - head
        val batch = rows.take(head).map { it.thread } + List(HOME_THREAD_BATCH - head) {
            rows[head + (followOffset + it) % rest].thread
        }
        followOffset = (followOffset + HOME_THREAD_BATCH - head) % rest
        return batch
    }

    fun homeChanges(): String? {
        if (!homeDirty) return null
        homeDirty = false
        return Json.encodeToString(home.values.toList())
    }

    val choices = mutableStateMapOf<String, SessionChoice>().apply { putAll(decodeChoices(preferences)) }

    fun edit(key: String, change: (SessionChoice) -> SessionChoice): Boolean {
        val old = choices[key] ?: SessionChoice()
        val next = change(old)
        if (old == next) return false
        if (next == SessionChoice()) choices.remove(key) else choices[key] = next
        return true
    }

    fun clearSuperseded(key: String, progress: SessionProgress): Boolean {
        val dismissedAt = choices[key]?.dismissedAt ?: return false
        return progress.completed && progress.at > dismissedAt && edit(key) { it.copy(dismissedAt = null) }
    }

    @Serializable
    private data class Position(val at: Long, val seen: Long = 0, val unread: Boolean = false)

    private val entries = runCatching { Json.decodeFromString<Map<String, Position>>(raw.orEmpty()) }
        .getOrDefault(emptyMap()).toMutableMap()
    private var dirty = false

    fun observe(key: String, progress: SessionProgress, visible: Boolean): Boolean {
        val old = entries[key]
        val at = progress.at
        if (old == null || at > old.at && (progress.completed || visible && old.unread)) {
            update(key, Position(at, old?.seen ?: 0, progress.completed && old != null && !visible))
        }
        if (visible) seen(key, at)
        return entries[key]?.unread == true
    }

    fun seen(key: String, through: Long? = null) {
        val old = entries[key]
        val at = through ?: old?.at ?: return
        if (old != null && at < old.at) return
        update(key, Position(at, at))
    }

    fun hasSeen(key: String, at: Long) = (entries[key]?.seen ?: 0) >= at

    private fun update(key: String, position: Position) {
        if (entries[key] == position) return
        entries.remove(key)
        entries[key] = position
        if (entries.size > 256) entries.remove(entries.keys.first())
        dirty = true
    }

    fun changes(): String? {
        if (!dirty) return null
        dirty = false
        return Json.encodeToString(entries.toMap())
    }
}
