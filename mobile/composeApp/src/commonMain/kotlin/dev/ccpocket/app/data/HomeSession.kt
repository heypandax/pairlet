package dev.ccpocket.app.data

import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.HomeThread
import dev.ccpocket.protocol.SessionProgress
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * One device's navigation metadata for one computer. The preview is memory-only. No terminal
 * state is saved, so restoring a shortcut cannot resurrect a running indicator or an approval.
 */
@Serializable
internal data class HomeSession(
    val path: String,
    val agent: AgentKind,
    val id: String,
    val title: String,
    val at: Long = 0,
    val pin: Long = 0,
    val removedThrough: Long? = null,
    @Transient val preview: SessionProgress? = null,
) {
    val key get() = managedRowKeyOf(agent, id)
    val thread get() = HomeThread(path, agent, id)

    /** A replay, tool write, idle transition or rename can never advance this clock. */
    fun update(progress: SessionProgress?, sentAt: Long = 0): HomeSession {
        val clock = maxOf(at, sentAt, progress?.messageTime() ?: 0)
        val result = when {
            progress != null && progress.completed && progress.at >= clock -> progress
            clock > at -> null
            else -> preview
        }
        return copy(at = clock, removedThrough = removedThrough?.takeIf { it >= clock }, preview = result)
    }
}

internal fun SessionProgress.messageTime() = maxOf(userAt ?: 0L, if (completed) at else 0L)
