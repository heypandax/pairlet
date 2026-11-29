package dev.ccpocket.daemon.feishu

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Turn a Feishu message's `msg_type` + `body.content` into plain text for the QUOTED-CONTEXT feature
 * (requirement 2): when a group message replies to an earlier one, the earlier message's text is carried
 * into the Claude session so the model sees the original the user is pointing at.
 *
 * Pure + IO-free so it's unit-testable without Feishu. Best-effort by design — it extracts human-readable
 * text where the shape is known (text / rich-text post), and returns a short bracketed placeholder for
 * non-text kinds (image / file / audio / …) rather than dumping raw JSON into the prompt. A parse failure
 * degrades to a placeholder, never throws — a malformed quote must not break the turn it rides on.
 */
internal object FeishuMessageText {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * The INSTRUCTION text of an inbound message, or null when the kind carries none.
     *
     * Deliberately NOT [plainText]: a quote degrades to `[图片]` because a placeholder is better context than
     * nothing, but driving a whole Claude turn on the literal string "[图片]" is worse than ignoring the
     * message. So text and rich-text `post` yield their words and every other kind yields null.
     *
     * `post` matters more than it looks: Feishu sends `post`, not `text`, the moment someone uses a bullet
     * list, a heading or a link — so reading only `content.text` (what onMessage did before) silently
     * swallowed a large share of real requests, with no reply and no log.
     */
    fun inboundText(msgType: String?, content: String?): String? = when (msgType) {
        "text" -> textField(content)
        "post" -> richPostText(content).takeIf { it.isNotEmpty() }
        else -> null
    }

    /** Remove Feishu's inline mention placeholders without joining the text on either side. A mention is
     *  a token boundary, not an empty string: deleting it could turn `con@alicefirm` into the privileged
     *  `/full-auto confirm` confirmation token. Keep a space in its place and trim only the outer edge. */
    fun withoutMentionPlaceholders(text: String, keys: Iterable<String?>): String {
        var out = text
        for (key in keys) key?.takeIf { it.isNotEmpty() }?.let { out = out.replace(it, " ") }
        return out.trim()
    }

    /** [msgType] is the message's `msg_type`; [content] is the raw `body.content` JSON string. */
    fun plainText(msgType: String?, content: String?): String = when (msgType) {
        "text" -> textField(content) ?: PLACEHOLDER_OTHER
        "post" -> richPostText(content).ifBlank { placeholderFor("post") }
        "interactive" -> cardText(content).let { if (it.isBlank()) placeholderFor(msgType) else "${placeholderFor(msgType)}\n$it" }
        else -> placeholderFor(msgType)
    }

    /**
     * Readable text of an `interactive` card, so a quoted CI/alert card reaches the model as its words rather
     * than a bare `[卡片]`. Two shapes arrive here and both are handled by the same walk:
     *  - the DEGRADED form `im/v1/messages/{id}` returns by default — `{"title":"…","elements":[[{"tag":"text",
     *    "text":"…"},{"tag":"a","text":"…","href":"…"}],…]}`, one inner array per line;
     *  - the RAW card JSON (v1 / v2) — `header.title.content`, `{"tag":"markdown"|"lark_md"|"plain_text",
     *    "content":"…"}` text nodes nested anywhere under `elements` / `body` / `columns`.
     * Links keep their label only (URLs are noise and may carry tokens); output is capped so one giant card
     * cannot flood the prompt. Unknown shapes degrade to "" → the caller falls back to `[卡片]`.
     */
    private fun cardText(content: String?): String = runCatching {
        val root = json.parseToJsonElement(content ?: return "")
        val out = StringBuilder()
        collectCard(root, out)
        val text = out.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        if (text.length <= MAX_CARD_CHARS) text else text.take(MAX_CARD_CHARS) + "\n…（卡片内容过长，已截断）"
    }.getOrDefault("")

    private fun collectCard(el: JsonElement, out: StringBuilder) {
        when (el) {
            is JsonObject -> {
                val tag = (el["tag"] as? JsonPrimitive)?.contentOrNull
                when (tag) {
                    "at" -> out.append('@').append((el["user_name"] as? JsonPrimitive)?.contentOrNull.orEmpty()).append(' ')
                    "img" -> out.append("[图片]")
                    "hr" -> out.append('\n')
                }
                (el["title"] as? JsonPrimitive)?.contentOrNull?.let { if (it.isNotBlank()) out.append(it).append('\n') }
                // degraded-form inline run: runs of one line are concatenated as-is (Feishu splits on styling)
                (el["text"] as? JsonPrimitive)?.contentOrNull?.let { if (tag != "at") out.append(it) }
                // raw-card text node: each is its own block
                (el["content"] as? JsonPrimitive)?.contentOrNull?.let { if (it.isNotBlank()) out.append('\n').append(it).append('\n') }
                for (key in CARD_CHILD_FIELDS) {
                    val child = el[key]
                    if (child is JsonObject || child is JsonArray) collectCard(child, out)
                }
            }
            is JsonArray -> {
                el.forEach { collectCard(it, out) }
                // an array of inline runs is one line in the degraded form
                if (el.isNotEmpty() && el.all { it is JsonObject } && !out.endsWith('\n')) out.append('\n')
            }
            else -> {}
        }
    }

    private fun textField(content: String?): String? = runCatching {
        json.parseToJsonElement(content ?: return null).let { it as? JsonObject }
            ?.get("text")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()

    /** A rich-text `post` nests text across locale wrappers and paragraph arrays. Recursively harvest every
     *  `title` / `text` primitive in document order and join — robust to the locale-wrapped and bare shapes
     *  both, without needing to model the whole schema. */
    private fun richPostText(content: String?): String = runCatching {
        val root = json.parseToJsonElement(content ?: return "")
        val out = StringBuilder()
        collect(root, out)
        out.toString().trim()
    }.getOrDefault("")

    private fun collect(el: JsonElement, out: StringBuilder) {
        when (el) {
            is JsonObject -> {
                // A rich-post mention is a structural node rather than text. Preserve it as a boundary:
                // otherwise adjacent text nodes `con`, <at>, `firm` collapse into the privileged word
                // `confirm` when harvested below.
                if ((el["tag"] as? JsonPrimitive)?.contentOrNull == "at") out.append(' ')
                // a title/text primitive on THIS node contributes once; recursion below skips primitives,
                // so nothing is double-counted
                (el["title"] as? JsonPrimitive)?.contentOrNull?.let { if (it.isNotBlank()) out.appendLine(it) }
                (el["text"] as? JsonPrimitive)?.contentOrNull?.let { if (it.isNotBlank()) out.append(it).append(' ') }
                el.values.forEach { if (it is JsonObject || it is JsonArray) collect(it, out) }
            }
            is JsonArray -> el.forEach { collect(it, out) }
            else -> {} // bare primitive — captured by its parent object above
        }
    }

    private fun placeholderFor(msgType: String?): String = when (msgType) {
        "image" -> "[图片]"
        "file" -> "[文件]"
        "audio" -> "[语音]"
        "media" -> "[视频]"
        "sticker" -> "[表情]"
        "post" -> "[富文本]"
        "share_chat" -> "[群名片]"
        "share_user" -> "[个人名片]"
        "interactive" -> "[卡片]"
        null, "" -> PLACEHOLDER_OTHER
        else -> "[$msgType]"
    }

    private const val PLACEHOLDER_OTHER = "[非文本消息]"
    private val CARD_CHILD_FIELDS = listOf("header", "title", "body", "elements", "columns", "fields", "text", "actions", "footer")
    private const val MAX_CARD_CHARS = 4_000
}
