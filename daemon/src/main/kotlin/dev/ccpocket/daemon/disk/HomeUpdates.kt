package dev.ccpocket.daemon.disk

import dev.ccpocket.daemon.codex.CodexTranscriptScanner
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.DirectoryEntry
import dev.ccpocket.protocol.HOME_THREAD_BATCH
import dev.ccpocket.protocol.HomeThread
import dev.ccpocket.protocol.HomeUpdate
import dev.ccpocket.protocol.SessionSummary
import java.nio.file.Files

private val threadId = Regex("[A-Za-z0-9_-]{1,128}")

/** Bounded follow-up for the owner's known conversations. Only use a project returned to this
 * client, and verify the transcript's own identity. A missing/relocated file is not a deletion. */
internal fun homeUpdates(
    entries: List<DirectoryEntry>,
    follow: List<HomeThread>,
    read: (HomeThread) -> SessionSummary? = ::readHomeThread,
): List<HomeUpdate> {
    val projects = entries.associateBy { it.path }
    return follow.take(HOME_THREAD_BATCH).distinct().mapNotNull { ref ->
        val dir = projects[ref.workdir] ?: return@mapNotNull null
        if (!threadId.matches(ref.sessionId) || ref.agent != AgentKind.CLAUDE && ref.agent != AgentKind.CODEX ||
            dir.activeSessions.any { it.sessionId == ref.sessionId && it.agent == ref.agent && it.progress != null }
        ) return@mapNotNull null
        runCatching {
            val row = read(ref) ?: return@runCatching null
            if ((row.agent ?: AgentKind.CLAUDE) != ref.agent || row.sessionId != ref.sessionId || row.cwd.isBlank() ||
                ProjectPaths.canonicalKey(row.cwd) != ProjectPaths.canonicalKey(dir.path)
            ) return@runCatching null
            row.progress?.takeIf { it.completed || it.userAt != null }?.let { HomeUpdate(ref, it) }
        }.getOrNull()
    }
}

private fun readHomeThread(ref: HomeThread): SessionSummary? = when (ref.agent) {
    AgentKind.CODEX -> CodexTranscriptScanner.activeSibling(ref.sessionId, ProjectPaths.canonicalKey(ref.workdir))
    AgentKind.CLAUDE -> {
        val file = ProjectPaths.dirFor(ref.workdir).resolve("${ref.sessionId}.jsonl")
        if (Files.isRegularFile(file) && !Files.isSymbolicLink(file)) TranscriptScanner.summarizeActive(file) else null
    }
    else -> null
}
