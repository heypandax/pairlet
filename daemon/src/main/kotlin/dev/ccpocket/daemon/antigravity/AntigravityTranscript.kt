package dev.ccpocket.daemon.antigravity

import dev.ccpocket.daemon.acp.arr
import dev.ccpocket.daemon.acp.obj
import dev.ccpocket.daemon.acp.str
import dev.ccpocket.daemon.disk.ReplayBudget
import dev.ccpocket.daemon.disk.ReplaySlice
import dev.ccpocket.daemon.disk.ReplaySlicer
import dev.ccpocket.protocol.ChatRole
import dev.ccpocket.protocol.HistoryMessage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.nio.file.Path
import kotlin.io.path.bufferedReader

/** Only public chat rows. GENERIC includes system context as well as tool output. Never replay it verbatim. */
internal object AntigravityTranscript {
    fun slice(file: Path, since: Long?) = read(file, 100) { rows, cursor ->
        ReplaySlicer.slice(rows, cursor, since, 100, ReplayBudget.MAX_FRAME_TEXT_BYTES)
    }

    fun page(file: Path, before: Long, limit: Int) = read(file, limit, before) { rows, _ ->
        ReplaySlicer.page(rows, before, limit, ReplayBudget.MAX_FRAME_TEXT_BYTES)
    }

    private fun read(
        file: Path,
        limit: Int,
        before: Long = Long.MAX_VALUE,
        project: (List<ReplaySlicer.Row>, Long) -> ReplaySlice,
    ): ReplaySlice {
        // Keep one extra row so ReplaySlicer can distinguish a full window from the whole file.
        val rows = ArrayDeque<ReplaySlicer.Row>()
        fun keep(message: HistoryMessage, seq: Long) {
            if (seq >= before) return
            if (rows.size > limit) rows.removeFirst()
            rows.addLast(ReplaySlicer.Row(message, seq))
        }
        var cursor = 0L
        var malformed = 0L
        var truncated = false
        var lines = 0L
        try {
            file.bufferedReader().useLines { input ->
                for (raw in input) {
                    if (cursor >= before) break
                    lines++
                    val record = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
                    if (record == null) {
                        malformed++
                        continue // do not acknowledge a partial last line
                    }
                    // A response and its tools share one JSON line. Give each a unique cursor so
                    // paging with a boundary inside that line cannot skip the earlier messages.
                    cursor++
                    val text = record.str("content").orEmpty()
                    if (record.arr("truncated_fields")?.isNotEmpty() == true) truncated = true
                    when (record.str("type")) {
                        "USER_INPUT" -> {
                            if (record.str("source") != "USER_EXPLICIT") continue
                            val prompt = text.substringAfter("<USER_REQUEST>", "").substringBefore("</USER_REQUEST>")
                                .substringBefore("<ADDITIONAL_METADATA>").trim()
                            if (prompt.isNotEmpty()) keep(HistoryMessage(ChatRole.USER, prompt), cursor)
                        }
                        "PLANNER_RESPONSE" -> {
                            if (text.isNotBlank()) keep(HistoryMessage(ChatRole.ASSISTANT, text), cursor)
                            record.arr("tool_calls")?.forEach { item ->
                                val call = item as? JsonObject ?: return@forEach
                                val name = call.str("name") ?: return@forEach
                                val detail = call.obj("args")?.toString().orEmpty().take(2000)
                                keep(HistoryMessage(ChatRole.TOOL, detail, tool = name), ++cursor)
                            }
                        }
                    }
                }
            }
        } catch (_: java.io.IOException) {
            return ReplaySlice(emptyList(), delta = true, quality = "unavailable", readError = "Cannot read Antigravity history")
        }
        return project(rows, cursor).copy(quality = if (malformed > 0 || truncated) "partial" else "complete", failedRows = malformed, sourceRows = lines)
    }
}
