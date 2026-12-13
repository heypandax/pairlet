package dev.ccpocket.daemon.feishu

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FeishuApiClientTest {
    @Test
    fun `opening context spans thread pages up to the trigger including unmentioned members and the root`() = runBlocking {
        FakeFeishuServer().use { server ->
            FeishuApiClient("cli_${UUID.randomUUID()}", "secret", "test", baseUrl = server.baseUrl).use { client ->
                val trigger = FeishuTopicTrigger("om_now", "omt_test", "om_root", null, 100)
                val history = client.topicHistory("oc_test", trigger)
                assertEquals("成员1：root\n成员1：first\n成员2：[图片]", history.text)
                assertEquals(listOf(FeishuMediaRef("om_b", FeishuMediaKind.IMAGE, "img_b", null, "image")), history.media)
                assertEquals(2, server.requests.count { it.path == "/open-apis/im/v1/messages" })
                assertFails { client.topicHistory("oc_other", trigger) }
                assertEquals("成员1：root", client.topicHistory("oc_test", trigger.copy(threadId = null)).text)
                assertEquals("", client.topicHistory("oc_test", FeishuTopicTrigger("om_top", null, null, null, 200)).text)
                val failure = assertFailsWith<FeishuHistoryReadException> {
                    client.topicHistory("oc_test", trigger.copy(threadId = "omt_denied"))
                }
                assertEquals(230027, failure.code)
            }
        }
    }

    @Test
    fun `bot chat quote and reply share one bounded SDK transport`() {
        FakeFeishuServer().use { server ->
            val health = CopyOnWriteArrayList<String>()
            val client = FeishuApiClient(
                appId = "cli_${UUID.randomUUID()}",
                appSecret = "test-secret",
                bridgeName = "test-bridge",
                healthLog = health::add,
                baseUrl = server.baseUrl,
                callTimeoutMs = 2_000,
                connectTimeoutMs = 500,
            )
            try {
                assertEquals("ou_bot", client.botOpenId())
                assertEquals("ou_owner", client.chatOwnerOpenId("oc_test"))
                assertEquals(
                    FeishuFetchedMessage("text", "{\"text\":\"quoted\"}"),
                    client.message("om_quote"),
                )
                client.reactTyping("om_reply")
                client.replyText("om_reply", "done", inThread = true)

                val snapshot = client.snapshot()
                assertEquals(5, snapshot.calls)
                assertEquals(0, snapshot.failures)
                assertEquals(0, snapshot.timeouts)
                assertEquals(0, snapshot.active)
                assertEquals(1, snapshot.peakActive)
                assertTrue(health.isEmpty(), "healthy fast calls should not spam the bridge log: $health")

                // The generated APIs and the legacy bot-info endpoint both acquired auth through the same SDK
                // transport. The token cache should fetch once, not once per operation.
                assertEquals(
                    1,
                    server.requests.count { it.path == "/open-apis/auth/v3/tenant_access_token/internal" },
                )
                assertTrue(
                    server.requests.filterNot { it.path.contains("tenant_access_token") }
                        .all { it.authorization?.startsWith("Bearer ") == true },
                )
                val reaction = server.requests.single { it.path == "/open-apis/im/v1/messages/om_reply/reactions" }
                assertTrue(reaction.body.contains("\"emoji_type\":\"Typing\""), reaction.body)
                val reply = server.requests.single { it.path == "/open-apis/im/v1/messages/om_reply/reply" }
                assertTrue(reply.body.contains("\"reply_in_thread\":true"), reply.body)
            } finally {
                client.close()
            }

            val closed = client.snapshot()
            assertTrue(closed.closed)
            assertEquals(0, closed.connections)
            assertEquals(0, closed.idleConnections)
            client.close() // idempotent shutdown: bridge stop/remove can converge here more than once
            assertFails { client.botOpenId() }
        }
    }

    @Test
    fun `completion replies preserve markdown and mention only the group requester`() {
        val markdown = "## 支付结果\n\n**验证失败**，返回 `VERIFY_FAILED`。\n\n[查看详情](https://example.com)"
        FakeFeishuServer().use { server ->
            FeishuApiClient("cli_${UUID.randomUUID()}", "secret", "test", baseUrl = server.baseUrl).use { client ->
                for (group in listOf(true, false)) {
                    client.replyMarkdown(FeishuReplyTarget("om_reply", group), markdown, "ou_user".takeIf { group })
                    val body = Json.parseToJsonElement(server.requests.last().body).jsonObject
                    assertEquals("post", body["msg_type"]?.jsonPrimitive?.content)
                    assertEquals(group, body["reply_in_thread"]?.jsonPrimitive?.content == "true")
                    val post = Json.parseToJsonElement(body.getValue("content").jsonPrimitive.content).jsonObject
                    val rows = post.getValue("zh_cn").jsonObject.getValue("content").jsonArray
                    assertEquals(if (group) 2 else 1, rows.size)
                    if (group) {
                        val mention = rows.first().jsonArray.single().jsonObject
                        assertEquals("at", mention["tag"]?.jsonPrimitive?.content)
                        assertEquals("ou_user", mention["user_id"]?.jsonPrimitive?.content)
                    }
                    val md = rows.last().jsonArray.single().jsonObject
                    assertEquals("md", md["tag"]?.jsonPrimitive?.content)
                    assertEquals(markdown, md["text"]?.jsonPrimitive?.content)
                }
            }
        }
    }

    @Test
    fun `explicit oversized post refusal delivers the text in the same thread`() {
        FakeFeishuServer().use { server ->
            FeishuApiClient("cli_${UUID.randomUUID()}", "secret", "test", baseUrl = server.baseUrl).use { client ->
                val target = FeishuReplyTarget("om_large", inThread = true)
                client.replyMarkdown(target, "完整报告", "ou_user")
                val attempts = server.requests.filter { it.path.endsWith("/om_large/reply") }
                    .map { Json.parseToJsonElement(it.body).jsonObject }
                assertEquals(listOf("post", "text"), attempts.map { it.getValue("msg_type").jsonPrimitive.content })
                val fallback = attempts.last()
                assertEquals("true", fallback["reply_in_thread"]?.jsonPrimitive?.content)
                val content = Json.parseToJsonElement(fallback.getValue("content").jsonPrimitive.content).jsonObject
                assertEquals(FeishuMention.completionText("ou_user", "完整报告"), content["text"]?.jsonPrimitive?.content)
            }
        }
    }

    @Test
    fun `a menu card is sent as an interactive message and reports its own id`() {
        FakeFeishuServer().use { server ->
            val client = FeishuApiClient(
                appId = "cli_${UUID.randomUUID()}",
                appSecret = "test-secret",
                bridgeName = "card-bridge",
                baseUrl = server.baseUrl,
                callTimeoutMs = 2_000,
                connectTimeoutMs = 500,
            )
            try {
                // the posted card's id is the anchor a later card.action.trigger callback resolves against,
                // so losing it would make every button press unresolvable
                assertEquals("om_done", client.replyCard("om_reply", FeishuCards.menuCard(), inThread = true))

                val request = server.requests.single { it.path == "/open-apis/im/v1/messages/om_reply/reply" }
                assertTrue(request.body.contains("\"msg_type\":\"interactive\""), request.body)
                assertTrue(request.body.contains("\"reply_in_thread\":true"), request.body)
            } finally {
                client.close()
            }
        }
    }

    @Test
    fun `whole-call deadline aborts a stalled response and records timeout`() {
        FakeFeishuServer(botDelayMs = 2_000).use { server ->
            val health = CopyOnWriteArrayList<String>()
            val client = FeishuApiClient(
                appId = "cli_${UUID.randomUUID()}",
                appSecret = "test-secret",
                bridgeName = "timeout-bridge",
                healthLog = health::add,
                baseUrl = server.baseUrl,
                callTimeoutMs = 250,
                connectTimeoutMs = 200,
            )
            try {
                val elapsed = measureTimeMillis { assertFails { client.botOpenId() } }
                assertTrue(elapsed < 1_500, "stalled Feishu response was not bounded: ${elapsed}ms")

                val snapshot = client.snapshot()
                assertEquals(1, snapshot.calls)
                assertEquals(1, snapshot.failures)
                assertEquals(1, snapshot.timeouts)
                assertEquals(0, snapshot.active)
                assertEquals(1, snapshot.peakActive)
                assertTrue(health.single().contains("timeout"), "timeout must be visible without request data")
            } finally {
                client.close()
            }
        }
    }

    private data class SeenRequest(val path: String, val authorization: String?, val body: String)

    private class FakeFeishuServer(private val botDelayMs: Long = 0) : AutoCloseable {
        private val executor: ExecutorService = Executors.newCachedThreadPool()
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            this.executor = this@FakeFeishuServer.executor
            createContext("/", ::handle)
            start()
        }
        val requests = CopyOnWriteArrayList<SeenRequest>()
        val baseUrl: String get() = "http://127.0.0.1:${server.address.port}"

        private fun handle(exchange: HttpExchange) {
            requests += SeenRequest(
                exchange.requestURI.path,
                exchange.requestHeaders.getFirst("Authorization"),
                String(exchange.requestBody.readAllBytes(), StandardCharsets.UTF_8),
            )
            val body = when (exchange.requestURI.path) {
                "/open-apis/auth/v3/tenant_access_token/internal" ->
                    """{"code":0,"msg":"ok","tenant_access_token":"tenant-test","expire":7200}"""
                "/open-apis/bot/v3/info" -> {
                    if (!delayBot(exchange)) return
                    """{"code":0,"msg":"ok","bot":{"open_id":"ou_bot"}}"""
                }
                "/open-apis/im/v1/chats/oc_test" ->
                    """{"code":0,"msg":"ok","data":{"owner_id":"ou_owner","owner_id_type":"open_id"}}"""
                "/open-apis/im/v1/messages/om_root" -> {
                    val root = message("om_root", "root")
                    """{"code":0,"data":{"items":[$root]}}"""
                }
                "/open-apis/im/v1/messages" -> {
                    val query = exchange.requestURI.query
                    if ("container_id=omt_denied" in query) {
                        """{"code":230027,"msg":"lack of necessary permissions"}"""
                    } else if ("container_id_type=thread" !in query || "container_id=omt_test" !in query) {
                        """{"code":400}"""
                    } else if ("page_token=next" in query) {
                        val items = listOf(message("om_a", "first"), message("om_b", "img_b", "image", sender = "ou_b"),
                            message("om_now", "current"), message("om_after", "later"))
                        """{"code":0,"data":{"has_more":false,"items":[${items.joinToString(",")}]}}"""
                    } else {
                        """{"code":0,"data":{"has_more":true,"page_token":"next","items":[${message("om_a", "first")}]}}"""
                    }
                }
                "/open-apis/im/v1/messages/om_quote" ->
                    """{"code":0,"msg":"ok","data":{"items":[{"message_id":"om_quote","msg_type":"text","body":{"content":"{\"text\":\"quoted\"}"}}]}}"""
                "/open-apis/im/v1/messages/om_reply/reactions" ->
                    """{"code":0,"msg":"ok","data":{"reaction_id":"reaction-test","reaction_type":{"emoji_type":"Typing"}}}"""
                "/open-apis/im/v1/messages/om_large/reply" -> {
                    if (Json.parseToJsonElement(requests.last().body).jsonObject["msg_type"]?.jsonPrimitive?.content == "post") {
                        """{"code":230025,"msg":"content too long"}"""
                    } else {
                        """{"code":0,"data":{"message_id":"om_done"}}"""
                    }
                }
                "/open-apis/im/v1/messages/om_reply/reply" ->
                    """{"code":0,"msg":"ok","data":{"message_id":"om_done"}}"""
                else -> """{"code":404,"msg":"unexpected ${exchange.requestURI.path}"}"""
            }
            respond(exchange, if (body.contains("\"code\":404")) 404 else 200, body)
        }

        private fun message(id: String, text: String, type: String = "text", sender: String = "ou_a") =
            """{"message_id":"$id","chat_id":"oc_test","create_time":"99","sender":{"id":"$sender"},"msg_type":"$type","body":{"content":"{\"${if (type == "image") "image_key" else "text"}\":\"$text\"}"}}"""

        private fun delayBot(exchange: HttpExchange): Boolean {
            if (botDelayMs <= 0) return true
            return try {
                Thread.sleep(botDelayMs)
                true
            } catch (_: InterruptedException) {
                exchange.close()
                false
            }
        }

        private fun respond(exchange: HttpExchange, status: Int, body: String) {
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            runCatching {
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }.onFailure { exchange.close() }
        }

        override fun close() {
            server.stop(0)
            executor.shutdownNow()
            executor.awaitTermination(2, TimeUnit.SECONDS)
        }
    }
}
