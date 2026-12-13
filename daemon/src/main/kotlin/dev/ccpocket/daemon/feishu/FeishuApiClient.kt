package dev.ccpocket.daemon.feishu

import com.lark.oapi.Client
import com.lark.oapi.core.httpclient.OkHttpTransport
import com.lark.oapi.core.response.RawResponse
import com.lark.oapi.core.token.AccessTokenType
import com.lark.oapi.okhttp.OkHttpClient
import com.lark.oapi.service.im.v1.model.GetChatReq
import com.lark.oapi.service.im.v1.model.GetMessageReq
import com.lark.oapi.service.im.v1.model.ListMessageReq
import com.lark.oapi.service.im.v1.model.Message
import com.lark.oapi.service.im.v1.model.GetMessageResourceReq
import com.lark.oapi.service.im.v1.model.CreateMessageReactionReq
import com.lark.oapi.service.im.v1.model.CreateMessageReactionReqBody
import com.lark.oapi.service.im.v1.model.Emoji
import com.lark.oapi.service.im.v1.model.ReplyMessageReq
import com.lark.oapi.service.im.v1.model.ReplyMessageReqBody
import dev.ccpocket.daemon.util.logger
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.InterruptedIOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** A fetched Feishu message reduced to the two fields [FeishuMessageText] needs. */
internal data class FeishuFetchedMessage(val type: String?, val content: String?)

internal data class FeishuTopicTrigger(
    val messageId: String, val threadId: String?, val rootId: String?, val parentId: String?, val timeMs: Long?,
)

internal data class FeishuTopicHistory(val text: String, val media: List<FeishuMediaRef>)

internal class FeishuHistoryReadException(val code: Int) : RuntimeException("message.list code=$code")

/** A downloaded message resource (image / video / file bytes) plus what the response said about it. */
internal class FeishuResource(val bytes: ByteArray, val contentType: String?, val fileName: String?)

/** A message-resource download Feishu refused. [code] is Feishu's business code (0 when only HTTP failed). */
internal class FeishuResourceException(val code: Int, message: String) : RuntimeException(message)

/** Bounded, secret-free transport counters surfaced in the bridge log on stop/shutdown. */
internal data class FeishuApiSnapshot(
    val calls: Long,
    val failures: Long,
    val timeouts: Long,
    val active: Int,
    val peakActive: Int,
    val connections: Int,
    val idleConnections: Int,
    val closed: Boolean,
)

/**
 * The ONE HTTP path for Feishu REST calls.
 *
 * Issue #236: [FeishuEngine] used a second, unbounded JDK `HttpClient` next to the official SDK. After a
 * long-lived TLS connection hit the local fake-IP/TUN path, two `SSLFlowDelegate` workers spun forever,
 * consuming two cores and allocating fast enough to trigger 8-10 young GCs per second. The Lark SDK itself
 * already speaks through its shaded OkHttp; use that path for bot info, chat lookup, quoted messages and
 * replies as well, with one whole-call deadline and an explicitly owned lifecycle.
 *
 * The client is deliberately retained across a managed runner stop/start (credentials did not change), then
 * closed exactly once by [FeishuEngine.shutdown]. This avoids replacing an OkHttp connection pool on every
 * restart while still letting bridge removal/reconfigure cancel in-flight calls and release all sockets.
 */
internal class FeishuApiClient(
    appId: String,
    appSecret: String,
    private val bridgeName: String,
    private val healthLog: (String) -> Unit = {},
    baseUrl: String? = null,
    callTimeoutMs: Long = CALL_TIMEOUT_MS,
    connectTimeoutMs: Long = CONNECT_TIMEOUT_MS,
) : AutoCloseable {
    private val log = logger("FeishuApiClient")
    private val closed = AtomicBoolean(false)
    private val calls = AtomicLong(0)
    private val failures = AtomicLong(0)
    private val timeouts = AtomicLong(0)
    private val active = AtomicInteger(0)
    private val peakActive = AtomicInteger(0)

    private val http = OkHttpClient.Builder()
        // callTimeout bounds DNS + connect + request + response as ONE operation; connectTimeout gives a
        // tighter failure for an unreachable proxy/fake-IP before that outer deadline expires.
        .callTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        .build()

    private val client: Client = Client.newBuilder(appId, appSecret)
        .httpTransport(OkHttpTransport(http))
        .let { builder -> baseUrl?.let(builder::openBaseUrl) ?: builder }
        .build()

    // Resource downloads (a video is up to 100 MB) cannot live inside the 15 s whole-call deadline that keeps
    // chat calls snappy. Same OkHttp dispatcher + pool (so [close] still cancels and releases them), longer
    // deadline, separate SDK client so its token cache never races the chat client's.
    private val downloadClient: Client = Client.newBuilder(appId, appSecret)
        .httpTransport(
            OkHttpTransport(
                http.newBuilder()
                    .callTimeout(DOWNLOAD_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    .readTimeout(DOWNLOAD_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    .build(),
            ),
        )
        .let { builder -> baseUrl?.let(builder::openBaseUrl) ?: builder }
        .build()

    /**
     * Download one resource carried by [messageId] — `type=image` for an image key, `type=file` for a
     * video/file key (Feishu's message-resource API; needs the `im:resource` scope, 100 MB limit on Feishu's
     * side). Throws [FeishuResourceException] with Feishu's code on a business refusal so the caller can name
     * the missing permission instead of a generic failure.
     */
    fun messageResource(messageId: String, key: String, type: String): FeishuResource = tracked("message.resource") {
        requireFeishuId(messageId, "message id")
        requireFeishuId(key, "resource key")
        require(type == "image" || type == "file") { "invalid resource type" }
        val response = downloadClient.im().v1().messageResource().get(
            GetMessageResourceReq.newBuilder().messageId(messageId).fileKey(key).type(type).build(),
        )
        if (!response.success()) throw FeishuResourceException(response.code, "message.resource code=${response.code}")
        val bytes = response.data?.toByteArray() ?: throw FeishuResourceException(0, "message.resource empty body")
        FeishuResource(bytes, response.rawResponse?.contentType, response.fileName?.takeIf { it.isNotBlank() })
    }

    fun botOpenId(): String = tracked("bot.info") {
        // bot/v3 predates the generated service surface in oapi-sdk 2.4.19. The generic SDK call still owns
        // tenant-token acquisition/cache and the same bounded OkHttp transport; no hand-rolled token request.
        val response = client.get(
            "/open-apis/bot/v3/info",
            null,
            AccessTokenType.Tenant,
        )
        val root = response.jsonBody("bot.info")
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: 0
        if (code != 0) throw FeishuApiException("bot.info code=$code")
        root["bot"]?.jsonObject?.get("open_id")?.jsonPrimitive?.contentOrNull
            ?: throw FeishuApiException("bot.info missing bot.open_id")
    }

    fun chatOwnerOpenId(chatId: String): String? = tracked("chat.get") {
        requireFeishuId(chatId, "chat id")
        val response = client.im().v1().chat().get(
            GetChatReq.newBuilder().chatId(chatId).userIdType("open_id").build(),
        )
        if (!response.success()) throw FeishuApiException("chat.get code=${response.code}")
        response.data?.ownerId
    }

    /** The chat's display name — the "where am I" half of the injected session header (#242). Null when
     *  Feishu reports no name; a separate call from [chatOwnerOpenId] because the two are needed under
     *  different conditions (the name in every group, the owner only without a configured admin). */
    fun chatName(chatId: String): String? = tracked("chat.get") {
        requireFeishuId(chatId, "chat id")
        val response = client.im().v1().chat().get(
            GetChatReq.newBuilder().chatId(chatId).userIdType("open_id").build(),
        )
        if (!response.success()) throw FeishuApiException("chat.get code=${response.code}")
        response.data?.name
    }

    fun message(messageId: String): FeishuFetchedMessage? = messageDetails(messageId)?.let {
        FeishuFetchedMessage(it.msgType, it.body?.content)
    }

    private fun messageDetails(messageId: String): Message? = tracked("message.get") {
        requireFeishuId(messageId, "message id")
        val response = client.im().v1().message().get(
            GetMessageReq.newBuilder().messageId(messageId).build(),
        )
        if (!response.success()) throw FeishuApiException("message.get code=${response.code}")
        response.data?.items?.firstOrNull()
    }

    /** Read only this event's topic, in creation order, stopping before the initiating message. */
    suspend fun topicHistory(chatId: String, trigger: FeishuTopicTrigger): FeishuTopicHistory {
        val media = mutableListOf<FeishuMediaRef>()
        // Keep speaker continuity within this history only. A participant may never have
        // addressed the bot, so don't include their open_id in the prompt or inbox file.
        val speakers = mutableMapOf<String, String>()
        fun line(message: Message): String {
            if (message.deleted != true) {
                media += FeishuMediaParser.refs(requireNotNull(message.messageId), message.msgType, message.body?.content)
            }
            val speaker = message.sender?.id?.takeIf { it.isNotBlank() }?.let { id ->
                speakers.getOrPut(id) { "成员${speakers.size + 1}" }
            } ?: "未知发送者"
            return historyLine(message, speaker)
        }
        val anchor = trigger.rootId ?: trigger.parentId
        val anchorMessage = if (trigger.threadId == null && anchor != null) messageDetails(anchor) else null
        if (anchorMessage != null) check(anchorMessage.chatId == chatId)
        val threadId = trigger.threadId ?: anchorMessage?.threadId
        if (threadId.isNullOrBlank()) {
            // Ordinary (non-topic) replies have a parent chain but no thread container.
            val chain = mutableListOf<String>()
            var chars = 0
            val seen = mutableSetOf<String>()
            var parent = trigger.parentId ?: trigger.rootId
            while (!parent.isNullOrBlank()) {
                currentCoroutineContext().ensureActive()
                check(seen.add(parent)) { "cyclic reply chain" }
                val message = anchorMessage?.takeIf { it.messageId == parent } ?: messageDetails(parent) ?: error("missing parent message")
                check(message.chatId == chatId)
                val line = line(message)
                chars += line.length + 1
                check(chars <= MAX_HISTORY_CHARS) { "reply chain exceeds inbox capacity" }
                chain += line
                parent = message.parentId
            }
            trigger.rootId?.takeUnless { it in seen || it == trigger.messageId }?.let { id ->
                val root = anchorMessage?.takeIf { it.messageId == id } ?: messageDetails(id) ?: error("missing reply root")
                check(root.chatId == chatId)
                chain += line(root)
            }
            return FeishuTopicHistory(chain.asReversed().joinToString("\n"), media)
        }

        requireFeishuId(threadId, "thread id")
        val history = StringBuilder()
        val seen = mutableSetOf<String>()
        val cursors = mutableSetOf<String>()
        var rootId = trigger.rootId
        var token: String? = null
        var finished = false
        while (!finished) {
            currentCoroutineContext().ensureActive()
            val page = tracked("message.list") {
                val req = ListMessageReq.newBuilder().containerIdType("thread").containerId(threadId)
                    .sortType("ByCreateTimeAsc").pageSize(50)
                token?.let(req::pageToken)
                val response = client.im().v1().message().list(req.build())
                if (!response.success()) throw FeishuHistoryReadException(response.code)
                response.data ?: error("missing message.list response")
            }
            for (msg in page.items.orEmpty()) {
                check(msg.chatId == chatId)
                if (rootId == null) rootId = msg.rootId?.takeIf(String::isNotBlank)
                if (msg.messageId == trigger.messageId ||
                    (trigger.timeMs != null && (msg.createTime?.toLongOrNull() ?: error("missing create_time")) > trigger.timeMs)
                ) {
                    finished = true
                    break
                }
                if (seen.add(requireNotNull(msg.messageId))) history.appendLine(line(msg))
                check(history.length <= MAX_HISTORY_CHARS) { "topic history exceeds inbox capacity" }
            }
            if (finished || page.hasMore != true) break
            token = page.pageToken
            check(!token.isNullOrBlank() && cursors.add(token)) { "invalid message.list cursor" }
        }
        // Some thread listings contain replies only. Prepend the root once when it was not listed.
        rootId?.takeUnless { it == trigger.messageId || it in seen }?.let { id ->
            val root = messageDetails(id) ?: error("missing thread root")
            check(root.chatId == chatId)
            history.insert(0, line(root) + "\n")
        }
        return FeishuTopicHistory(history.toString().trimEnd(), media)
    }

    private fun historyLine(message: Message, speaker: String): String {
        val text = if (message.deleted == true) "[已撤回]" else FeishuMessageText.plainText(message.msgType, message.body?.content)
        return "$speaker：$text"
    }

    /** Lightweight, best-effort receipt used by the group bridge before it starts any real work (#234). */
    fun reactTyping(messageId: String) = tracked("message.react_typing") {
        requireFeishuId(messageId, "message id")
        val response = client.im().v1().messageReaction().create(
            CreateMessageReactionReq.newBuilder().messageId(messageId)
                .createMessageReactionReqBody(
                    CreateMessageReactionReqBody.newBuilder()
                        .reactionType(Emoji.newBuilder().emojiType(TYPING_EMOJI).build())
                        .build(),
                )
                .build(),
        )
        if (!response.success()) throw FeishuApiException("message.react_typing code=${response.code}")
    }

    fun replyText(messageId: String, text: String, inThread: Boolean = false) {
        val content = buildJsonObject { put("text", text) }
        replyAs("text", "message.reply", messageId, content.toString(), inThread)
    }

    fun replyMarkdown(target: FeishuReplyTarget, markdown: String, atUser: String?) {
        val content = buildJsonObject {
            putJsonObject("zh_cn") {
                putJsonArray("content") {
                    // Feishu requires the md node to occupy its own paragraph. Keeping the mention
                    // separate also lets a leading heading, table or code fence start at column zero.
                    if (!atUser.isNullOrBlank()) {
                        addJsonArray {
                            addJsonObject {
                                put("tag", "at")
                                put("user_id", atUser)
                            }
                        }
                    }
                    addJsonArray {
                        addJsonObject {
                            put("tag", "md")
                            put("text", markdown)
                        }
                    }
                }
            }
        }
        try {
            replyAs("post", "message.reply_markdown", target.messageId, content.toString(), target.inThread)
        } catch (e: FeishuApiException) {
            // Rich posts have a lower size limit than text. Only retry an explicit size rejection:
            // after an ambiguous transport failure a second request could post the same answer twice.
            if (e.code != 230025) throw e
            replyText(target.messageId, FeishuMention.completionText(atUser, markdown), target.inThread)
        }
    }

    /** Reply an INTERACTIVE card (the `/menu` panel, #247) and return the posted message's own id — the
     *  anchor a later `card.action.trigger` callback is resolved against, since the callback names the CARD
     *  message and nothing else about where it lives. Null when Feishu reports no id. */
    fun replyCard(messageId: String, cardJson: String, inThread: Boolean = false): String? =
        replyAs("interactive", "message.reply_card", messageId, cardJson, inThread)

    /** The one reply path; [msgType] is the only thing text and card replies differ by. */
    private fun replyAs(
        msgType: String,
        operation: String,
        messageId: String,
        contentJson: String,
        inThread: Boolean,
    ): String? = tracked(operation) {
        requireFeishuId(messageId, "message id")
        val body = ReplyMessageReqBody.newBuilder().content(contentJson).msgType(msgType)
        // Preserve the direct-message request shape exactly; only group traffic opts into Feishu topics.
        if (inThread) body.replyInThread(true)
        val response = client.im().v1().message().reply(
            ReplyMessageReq.newBuilder().messageId(messageId)
                .replyMessageReqBody(body.build())
                .build(),
        )
        if (!response.success()) throw FeishuApiException("$operation code=${response.code}", response.code)
        response.data?.messageId
    }

    fun snapshot(): FeishuApiSnapshot = FeishuApiSnapshot(
        calls = calls.get(),
        failures = failures.get(),
        timeouts = timeouts.get(),
        active = active.get(),
        peakActive = peakActive.get(),
        connections = if (closed.get()) 0 else http.connectionPool().connectionCount(),
        idleConnections = if (closed.get()) 0 else http.connectionPool().idleConnectionCount(),
        closed = closed.get(),
    )

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        // Synchronous SDK calls execute on their caller, but cancelAll still aborts their sockets. The owned
        // dispatcher/pool must not outlive a removed or reconfigured bridge.
        http.dispatcher().cancelAll()
        http.connectionPool().evictAll()
        runCatching { http.cache()?.close() }
        http.dispatcher().executorService().shutdownNow()
    }

    private inline fun <T> tracked(operation: String, block: () -> T): T {
        check(!closed.get()) { "Feishu API client is closed" }
        calls.incrementAndGet()
        val nowActive = active.incrementAndGet()
        updatePeak(nowActive)
        val started = System.nanoTime()
        try {
            return block().also {
                val elapsedMs = elapsedMs(started)
                if (elapsedMs >= SLOW_CALL_MS) {
                    log.warn("feishu api {} for bridge {} took {}ms", operation, bridgeName, elapsedMs)
                    healthLog("[http] slow $operation (${elapsedMs}ms)")
                }
            }
        } catch (t: Throwable) {
            failures.incrementAndGet()
            val timeout = t.isTimeout()
            if (timeout) timeouts.incrementAndGet()
            // Operation names and exception classes are enough to diagnose transport health. Avoid response
            // bodies, URLs and exception messages here: SDK failures can echo request material.
            val detail = when {
                t is FeishuHistoryReadException -> ", code=${t.code}"
                timeout -> ", timeout"
                else -> ""
            }
            log.warn(
                "feishu api {} for bridge {} failed after {}ms ({}{})",
                operation,
                bridgeName,
                elapsedMs(started),
                t.javaClass.simpleName,
                detail,
            )
            healthLog(
                "[http] $operation failed after ${elapsedMs(started)}ms " +
                    "(${t.javaClass.simpleName}$detail)",
            )
            throw t
        } finally {
            active.decrementAndGet()
        }
    }

    private fun updatePeak(value: Int) {
        var seen = peakActive.get()
        while (value > seen && !peakActive.compareAndSet(seen, value)) seen = peakActive.get()
    }

    private fun RawResponse.jsonBody(operation: String) = (body ?: ByteArray(0)).let { bytes ->
        if (statusCode !in 200..299) throw FeishuApiException("$operation http=$statusCode")
        if (bytes.size > MAX_RESPONSE_BYTES) throw FeishuApiException("$operation response too large")
        Json.parseToJsonElement(String(bytes, StandardCharsets.UTF_8)).jsonObject
    }

    private fun requireFeishuId(value: String, label: String) {
        require(value.matches(FEISHU_ID)) { "invalid $label" }
    }

    private fun Throwable.isTimeout(): Boolean = generateSequence(this as Throwable?) { it.cause }
        .any { it is InterruptedIOException || it.javaClass.simpleName.contains("Timeout", ignoreCase = true) }

    private fun elapsedMs(started: Long): Long = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)

    private class FeishuApiException(message: String, val code: Int? = null) : RuntimeException(message)

    private companion object {
        private const val MAX_HISTORY_CHARS = 16 * 1024 * 1024
        const val CALL_TIMEOUT_MS = 15_000L
        const val DOWNLOAD_TIMEOUT_MS = 300_000L      // a 100 MB video over a slow egress
        const val DOWNLOAD_READ_TIMEOUT_MS = 60_000L  // ...but a stalled socket still fails within a minute
        const val CONNECT_TIMEOUT_MS = 8_000L
        const val SLOW_CALL_MS = 5_000L
        const val MAX_RESPONSE_BYTES = 1_048_576
        const val TYPING_EMOJI = "Typing"
        val FEISHU_ID = Regex("^[A-Za-z0-9_-]+$")
    }
}
