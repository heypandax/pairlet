package dev.ccpocket.daemon.disk

import dev.ccpocket.protocol.SessionProgress
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant

/** Fold into the existing scan. Retain only visible text from this turn, never reasoning or tool payloads. */
internal class SessionProgressReader {
    private var text = ""
    private var timestamp: String? = null
    private var completed = false
    private var userAt: Long? = null

    fun user(obj: JsonObject) {
        reset(obj)
        userAt = timestamp?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    }

    fun reset(obj: JsonObject? = null) {
        text = ""
        timestamp = obj?.value("timestamp")
        completed = false
    }

    private fun discardReply() {
        reset()
        timestamp = userAt?.let { Instant.ofEpochMilli(it).toString() }
    }

    fun claudeAssistant(obj: JsonObject) {
        val msg = obj["message"] as? JsonObject ?: return
        if (msg.value("model") == "<synthetic>" || obj.value("isApiErrorMessage") == "true") {
            // The placeholder is not an assistant reply. Keep only the real user send
            // that preceded it, even if the provider immediately rejected the turn.
            discardReply()
            return
        }
        val content = msg["content"]
        val visible = when (content) {
            is JsonPrimitive -> content.contentOrNull
            is JsonArray -> content.filterIsInstance<JsonObject>().lastOrNull { it.value("type") == "text" }?.value("text")
            else -> null
        }
        val stop = msg.value("stop_reason")
        if (completed && visible == null && stop != "end_turn") reset()
        update(obj, visible, stop == "end_turn" || stop == "stop_sequence")
    }

    fun codex(obj: JsonObject) {
        val event = obj["payload"] as? JsonObject ?: return
        if (obj.value("type") == "response_item" && event.value("type") == "message" &&
            event.value("role") == "assistant" && event.value("phase") in VISIBLE_PHASES) {
            val parts = event["content"] as? JsonArray ?: return
            val visible = parts.filterIsInstance<JsonObject>().lastOrNull { it.value("type") == "output_text" }
            if (visible != null) update(obj, visible.value("text"), false)
            return
        }
        if (obj.value("type") != "event_msg") return
        when (event.value("type")) {
            "task_started", "turn_started" -> reset(obj)
            "user_message" -> user(obj)
            "turn_aborted", "task_failed", "error" -> discardReply()
            "agent_message" -> update(obj, event.value("message"), false)
            "task_complete", "turn_complete" -> update(obj, event.value("last_agent_message"), true)
        }
    }

    private fun update(obj: JsonObject, visible: String?, done: Boolean) {
        if (!visible.isNullOrBlank()) text = visible.take(16_384)
        timestamp = obj.value("timestamp")
        completed = done
    }

    fun snapshot(): SessionProgress? {
        val at = timestamp?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return null
        var fence = false
        val lines = text.lineSequence().map { it.trim() }.filter { line ->
            if (line.startsWith("```") || line.startsWith("~~~")) {
                fence = !fence
                false
            } else !fence && line.isNotEmpty() && !line.startsWith('>') && !line.startsWith('<')
        }.map { it.trimStart('#', ' ', '-', '*').replace("**", "").replace("`", "") }
            .filter { it.isNotBlank() }.toList()
        val question = if (completed) lines.indexOfFirst { ASK.containsMatchIn(it) && !NEGATED.containsMatchIn(it) } else -1
        val preview = if (question >= 0) {
            val line = lines[question]
            val start = (ASK.find(line)!!.range.first - 16).coerceAtLeast(0)
            (listOf(line.drop(start)) + lines.drop(question + 1).take(3)).joinToString(" ")
        } else lines.take(2).joinToString(" ")
        return SessionProgress(preview.take(120).trimEnd { it.isHighSurrogate() }, at, completed, question >= 0, userAt)
    }

    private fun JsonObject.value(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    private companion object {
        val VISIBLE_PHASES = setOf(null, "commentary", "final_answer")
        val ASK = Regex("需要你(?:选|定|确认|决定|拍板)|等你(?:选|定|确认|决定|拍板)|请你?(?:选择|确认|决定)|你来定|是否认可|要不要我|would you like me to|please (?:confirm|choose)|which .*?do you prefer", RegexOption.IGNORE_CASE)
        val NEGATED = Regex("不需要你|无需你|不用等你|不用你|不必等你|无需等待")
    }
}
