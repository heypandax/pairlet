package dev.ccpocket.daemon.antigravity

import dev.ccpocket.daemon.disk.ProjectPaths
import dev.ccpocket.daemon.util.logger
import dev.ccpocket.protocol.ANTIGRAVITY_APP_PREFIX
import dev.ccpocket.protocol.AgentKind
import dev.ccpocket.protocol.SessionObservation
import dev.ccpocket.protocol.SessionSummary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.sqlite.SQLiteConfig
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.sql.DriverManager
import java.util.UUID

/** The CLI index also contains App summaries. A record must belong to this surface AND this workspace. */
internal class AntigravityStore(private val root: Path = Path.of(System.getProperty("user.home"), ".gemini")) {
    private val log = logger("AntigravityStore")
    private data class Record(val summary: SessionSummary, val file: Path)

    fun sessions(workdir: String) = records(workdir).map { it.summary }.sortedByDescending { it.lastModified }

    fun title(workdir: String, id: String) = records(workdir, id).firstOrNull()?.summary?.title

    fun cwds(): Map<String, Long> = records().groupingBy { it.summary.cwd }
        .fold(0L) { latest, record -> maxOf(latest, record.summary.lastModified) }

    fun transcript(workdir: String, id: String): Path? =
        records(workdir, id).firstOrNull()?.file

    private fun records(workdir: String? = null, id: String? = null): List<Record> {
        val nativeId = id?.removePrefix(ANTIGRAVITY_APP_PREFIX)
        if (nativeId != null && !validId(nativeId)) return emptyList()
        val target = workdir?.let(ProjectPaths::canonicalKey)
        return listOf("antigravity-cli", "antigravity").flatMap { surface ->
            val desktop = surface == "antigravity"
            if (id != null && id.startsWith(ANTIGRAVITY_APP_PREFIX) != desktop) return@flatMap emptyList()
            val base = root.resolve(surface)
            val db = base.resolve("conversation_summaries.db")
            if (!Files.isRegularFile(db, NOFOLLOW_LINKS)) return@flatMap emptyList()
            runCatching {
                val cfg = SQLiteConfig().apply { setReadOnly(true); busyTimeout = 500 }
                DriverManager.getConnection("jdbc:sqlite:${db.toAbsolutePath()}", cfg.toProperties()).use { connection ->
                    val sql = """
                        SELECT conversation_id, title, step_count, workspace_uris
                        FROM conversation_summaries
                        WHERE app_data_dir = ? AND parent_conversation_id = '' AND step_count > 0
                    """.trimIndent() + if (nativeId == null) "" else " AND conversation_id = ?"
                    connection.prepareStatement(sql).use { query ->
                        query.setString(1, surface)
                        if (nativeId != null) query.setString(2, nativeId)
                        query.executeQuery().use { rows ->
                            buildList {
                                while (rows.next()) {
                                    val uuid = rows.getString(1) ?: continue
                                    if (!validId(uuid)) continue
                                    // agy may list both /var and /private/var, or multiple unrelated roots.
                                    // Only expose an unambiguous project, never infer one from prompt text.
                                    val cwd = workspace(rows.getString(4) ?: continue) ?: continue
                                    if (target != null && target != cwd) continue
                                    val path = base.resolve("brain/$uuid/.system_generated/logs/transcript.jsonl")
                                    if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) continue
                                    val modified = runCatching stat@{
                                        if (!path.toRealPath().startsWith(base.toRealPath())) return@stat null
                                        Files.getLastModifiedTime(path).toMillis()
                                    }.getOrNull() ?: continue
                                    val title = rows.getString(2).orEmpty().trim().take(180).ifBlank { "Antigravity" }
                                    val summary = SessionSummary(
                                        sessionId = if (desktop) ANTIGRAVITY_APP_PREFIX + uuid else uuid,
                                        title = if (desktop) "Antigravity App · $title" else title,
                                        firstPrompt = "", messageCount = rows.getInt(3),
                                        cwd = workdir ?: cwd, lastModified = modified, agent = AgentKind.ANTIGRAVITY,
                                        observation = if (desktop) SessionObservation(readOnly = true) else null,
                                    )
                                    add(Record(summary, path))
                                }
                            }
                        }
                    }
                }
            }.onFailure { log.warn("Could not read $surface index: ${it.javaClass.simpleName}") }.getOrDefault(emptyList())
        }
    }

    private fun workspace(raw: String): String? = runCatching {
        (Json.parseToJsonElement(raw) as JsonArray).map {
            val path = Path.of(URI((it as JsonPrimitive).content))
            require(path.isAbsolute)
            ProjectPaths.canonicalKey(path.toString())
        }.distinct().singleOrNull()
    }.getOrNull()

    companion object {
        fun validId(id: String) = id.length == 36 && runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
    }
}
