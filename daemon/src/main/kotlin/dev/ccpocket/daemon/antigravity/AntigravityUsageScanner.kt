package dev.ccpocket.daemon.antigravity

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Instant
import kotlin.io.path.bufferedReader
import kotlin.io.path.isDirectory

/**
 * Reads Google Antigravity token spend off each conversation's `transcript.jsonl` under
 * `~/.gemini/antigravity-cli/brain/<uuid>/.system_generated/logs/transcript.jsonl` (CLI) and
 * `~/.gemini/antigravity/brain/<uuid>/.system_generated/logs/transcript.jsonl` (Desktop App)
 * for [dev.ccpocket.daemon.disk.UsageService].
 *
 * Confirmed on local transcripts from both surfaces:
 * - `PLANNER_RESPONSE` rows carry `step_index`, `created_at` (ISO-8601 UTC), `model`,
 *   `input_tokens`, `cache_read_tokens`, and `output_tokens`.
 * - `CHECKPOINT` compaction rows also carry `input_tokens`, `cache_read_tokens`, and
 *   `output_tokens` without a `model` field; those inherit the file's last seen model (or fall
 *   back to `"antigravity"`).
 * - `input_tokens` and `cache_read_tokens` are DISJOINT (on consecutive turns, the next turn's
 *   `cache_read_tokens` matches the previous turn's `input_tokens + cache_read_tokens`, and
 *   `cache_read_tokens` routinely exceeds `input_tokens`). They map directly to `UsageService.add()`'s
 *   disjoint columns with no subtraction.
 *
 * Walks `brain/` directly rather than `conversation_summaries.db` so sub-agent conversations and
 * multi-workspace sessions still have their token spend counted, matching Claude and dsh.
 */
object AntigravityUsageScanner {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val SURFACES = listOf("antigravity-cli", "antigravity")
    private const val MIN_PLAUSIBLE_EPOCH_MS = 1_000_000_000_000L
    private const val UNKNOWN_MODEL = "antigravity"

    data class UsageRecord(
        val id: String,
        val whenEpochMs: Long,
        val model: String,
        val input: Long,
        val output: Long,
        val cacheCreation: Long,
        val cacheRead: Long,
    )

    /** Every Antigravity usage record at or after [sinceEpochMs]. [root] is a test seam; defaults to `~/.gemini`. */
    fun usageRecords(
        sinceEpochMs: Long,
        root: Path = Path.of(System.getProperty("user.home"), ".gemini"),
    ): List<UsageRecord> = runCatching {
        val out = mutableListOf<UsageRecord>()
        for (surface in SURFACES) {
            val base = root.resolve(surface)
            val brain = base.resolve("brain")
            if (!brain.isDirectory()) continue
            val baseReal = runCatching { base.toRealPath() }.getOrNull() ?: continue
            runCatching {
                Files.newDirectoryStream(brain).use { entries ->
                    for (convDir in entries) {
                        if (!convDir.isDirectory()) continue
                        val uuid = convDir.fileName?.toString() ?: continue
                        if (!AntigravityStore.validId(uuid)) continue
                        val file = convDir.resolve(".system_generated/logs/transcript.jsonl")
                        if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) continue
                        val real = runCatching { file.toRealPath() }.getOrNull() ?: continue
                        if (!real.startsWith(baseReal)) continue
                        runCatching { out += readTranscript(file, uuid, sinceEpochMs) }
                    }
                }
            }
        }
        out
    }.getOrDefault(emptyList())

    private fun readTranscript(file: Path, uuid: String, sinceEpochMs: Long): List<UsageRecord> {
        val mtime = runCatching { Files.getLastModifiedTime(file).toMillis() }.getOrDefault(0L)
        if (mtime > 0L && mtime < sinceEpochMs) return emptyList()
        val out = mutableListOf<UsageRecord>()
        var lastModel = UNKNOWN_MODEL
        var lineNo = 0L
        file.bufferedReader().useLines { lines ->
            for (raw in lines) {
                lineNo += 1
                if ("_tokens" !in raw && "Tokens" !in raw) continue
                val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: continue
                val rowModel = obj.str("model")?.takeIf { it.isNotBlank() }
                if (rowModel != null) lastModel = rowModel
                val input = obj.firstLong("input_tokens", "inputTokens").coerceAtLeast(0L)
                val output = obj.firstLong("output_tokens", "outputTokens").coerceAtLeast(0L)
                val cacheRead = obj.firstLong("cache_read_tokens", "cacheReadTokens").coerceAtLeast(0L)
                if (input + output + cacheRead <= 0L) continue
                val createdAt = obj.str("created_at")?.takeIf { it.isNotBlank() }
                val whenEpochMs = createdAt
                    ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
                    ?.takeIf { it >= MIN_PLAUSIBLE_EPOCH_MS }
                    ?: mtime
                if (whenEpochMs <= 0L) continue
                val stepIndex = obj.str("step_index")?.takeIf { it.isNotBlank() }
                // A retried/rewound step can reuse step_index with a different timestamp and token counts,
                // so include createdAt + counts in the dedup key while still collapsing an identical copy
                // across surfaces (no surface prefix).
                val dedupId = if (stepIndex != null && createdAt != null) {
                    "$uuid:$stepIndex:$createdAt:$input:$output:$cacheRead"
                } else {
                    "$file#$lineNo"
                }
                out += UsageRecord(
                    id = dedupId,
                    whenEpochMs = whenEpochMs,
                    model = rowModel ?: lastModel,
                    input = input,
                    output = output,
                    cacheCreation = 0L,
                    cacheRead = cacheRead,
                )
            }
        }
        return out
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.firstLong(vararg keys: String): Long =
        keys.firstNotNullOfOrNull { (this[it] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() } ?: 0L
}
