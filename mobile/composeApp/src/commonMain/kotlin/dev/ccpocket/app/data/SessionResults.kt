package dev.ccpocket.app.data

import dev.ccpocket.protocol.SessionProgress
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One computer's bounded read positions. No transcript text, paths or titles are persisted here.
 * The first sight of a historical result establishes a baseline. A later explicit end (even if
 * the entire turn ran while disconnected) is new until an actual open or an on-screen TurnDone. */
internal class SessionResults(raw: String? = null) {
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
