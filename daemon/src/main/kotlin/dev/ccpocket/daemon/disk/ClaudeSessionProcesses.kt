package dev.ccpocket.daemon.disk

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Display evidence only. Never used to grant control, decide a takeover or infer a completed turn. */
internal object ClaudeSessionProcesses {
    data class Registration(val cwd: String, val id: String, val busy: Boolean)
    private val start = DateTimeFormatter.ofPattern("EEE MMM d HH:mm:ss yyyy", Locale.ENGLISH).withZone(ZoneOffset.UTC)
    private val idPattern = Regex("[a-zA-Z0-9_-]{1,80}")

    fun read(root: Path, started: (Long) -> Instant? = ::claudeStart): List<Registration> {
        if (!Files.isDirectory(root)) return emptyList()
        return runCatching {
            Files.newDirectoryStream(root, "*.json").use { files ->
                files.mapNotNull { file -> runCatching { registration(file, started) }.getOrNull() }
            }
        }.getOrDefault(emptyList())
    }

    fun claudeStart(pid: Long): Instant? {
        val process = ProcessHandle.of(pid).orElse(null)?.takeIf { it.isAlive } ?: return null
        val info = process.info()
        val command = info.command().orElse(null) ?: return null
        if (!LiveProcesses.isClaudeCommand(command) && command != "claude") return null
        return info.startInstant().orElse(null)
    }

    private fun registration(file: Path, started: (Long) -> Instant?): Registration? {
        val pid = file.fileName.toString().removeSuffix(".json").toLongOrNull()?.takeIf { it > 0 } ?: return null
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 16_384) return null
        val obj = Json.parseToJsonElement(Files.readString(file)) as? JsonObject ?: return null
        if (obj.value("pid") != pid.toString() || obj.value("pidDomain") != "darwin") return null
        val id = obj.value("sessionId")?.takeIf(idPattern::matches) ?: return null
        val cwd = obj.value("cwd")?.takeIf { it.isNotBlank() } ?: return null
        val actual = started(pid) ?: return null
        if (start.format(actual) != obj.value("procStart")?.replace("  ", " ")) return null
        return Registration(cwd, id, obj.value("status") == "busy")
    }

    /** Only consult a named asynchronous child of this transcript, never an output path from a tool.
     * A recent tool call is a hint. The next child end record or five minutes of silence clears it. */
    fun childActive(file: Path, ids: Set<String>, now: Long): Boolean {
        if (ids.isEmpty()) return false
        val parent = file.resolveSibling(file.fileName.toString().removeSuffix(".jsonl"))
        val dir = parent.resolve("subagents")
        if (Files.isSymbolicLink(parent) || Files.isSymbolicLink(dir)) return false
        return ids.any { id ->
            idPattern.matches(id) && runCatching { activeTail(dir.resolve("agent-$id.jsonl"), id, now) }.getOrDefault(false)
        }
    }

    private fun activeTail(file: Path, id: String, now: Long): Boolean {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || now - Files.getLastModifiedTime(file).toMillis() > 300_000) return false
        val bytes = RandomAccessFile(file.toFile(), "r").use { input ->
            val size = input.length()
            val tail = ByteArray(minOf(size, 65_536).toInt())
            input.seek(size - tail.size)
            input.readFully(tail)
            tail
        }
        for (line in bytes.decodeToString().lines().asReversed()) {
            val row = runCatching { Json.parseToJsonElement(line) as? JsonObject }.getOrNull() ?: continue
            if (row.value("agentId") != id || row.value("type") != "assistant") continue
            val at = Instant.parse(row.value("timestamp")).toEpochMilli()
            return now - at in 0..300_000 && (row["message"] as? JsonObject)?.value("stop_reason") == "tool_use"
        }
        return false
    }

    private fun JsonObject.value(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
}
