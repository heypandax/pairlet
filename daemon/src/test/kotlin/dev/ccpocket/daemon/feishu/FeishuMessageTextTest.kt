package dev.ccpocket.daemon.feishu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The quoted-message text extractor (requirement 2). Best-effort by contract: text/post yield the words;
 *  other kinds yield a bracketed placeholder; a malformed body never throws. */
class FeishuMessageTextTest {
    @Test
    fun text_message_yields_its_text() {
        assertEquals("修一下登录崩溃", FeishuMessageText.plainText("text", """{"text":"修一下登录崩溃"}"""))
    }

    @Test
    fun post_message_harvests_title_and_all_text_runs_in_order() {
        val content = """
            {"title":"标题","content":[
              [{"tag":"text","text":"第一段"},{"tag":"a","text":"链接","href":"https://x"}],
              [{"tag":"text","text":"第二段"}]
            ]}
        """.trimIndent()
        val out = FeishuMessageText.plainText("post", content)
        assertTrue("标题" in out && "第一段" in out && "链接" in out && "第二段" in out, "got: $out")
    }

    @Test
    fun post_message_handles_the_locale_wrapped_shape() {
        val content = """{"zh_cn":{"title":"T","content":[[{"tag":"text","text":"正文"}]]}}"""
        val out = FeishuMessageText.plainText("post", content)
        assertTrue("T" in out && "正文" in out, "got: $out")
    }

    @Test
    fun non_text_kinds_become_placeholders() {
        assertEquals("[图片]", FeishuMessageText.plainText("image", """{"image_key":"img_x"}"""))
        assertEquals("[文件]", FeishuMessageText.plainText("file", """{"file_key":"f"}"""))
        assertEquals("[视频]", FeishuMessageText.plainText("media", "{}"))
        assertEquals("[audit_log]", FeishuMessageText.plainText("audit_log", "{}"))
    }

    /** A quoted card (CI / alert bots) must reach the model as its words, not a bare `[卡片]`. */
    @Test
    fun quoted_card_degraded_form_is_read_line_by_line() {
        val content = """{"title":"iOS 构建失败","elements":[[{"tag":"text","text":"错误："},{"tag":"text","text":"No space left on device"}],[{"tag":"a","text":"查看日志","href":"https://ci.example/job/1?token=abc"}],[{"tag":"at","user_id":"ou_x","user_name":"ExampleUser"},{"tag":"text","text":" 请处理"}],[{"tag":"button","text":"重试"}]]}"""
        val out = FeishuMessageText.plainText("interactive", content)
        assertEquals("[卡片]\niOS 构建失败\n错误：No space left on device\n查看日志\n@ExampleUser  请处理\n重试", out)
        assertTrue("token=abc" !in out, "link URLs must not leak into the prompt: $out")
    }

    @Test
    fun quoted_card_raw_json_reads_header_and_text_nodes() {
        val content = """{"schema":"2.0","header":{"title":{"tag":"plain_text","content":"构建 #42"}},"body":{"elements":[{"tag":"markdown","content":"**状态**：失败"},{"tag":"column_set","columns":[{"tag":"column","elements":[{"tag":"div","text":{"tag":"lark_md","content":"磁盘剩余 0B"}}]}]},{"tag":"button","text":{"tag":"plain_text","content":"重试"},"url":"https://x","value":{"text":"hidden callback data"}}]}}"""
        assertEquals("[卡片]\n构建 #42\n**状态**：失败\n磁盘剩余 0B\n重试", FeishuMessageText.plainText("interactive", content))
    }

    @Test
    fun quoted_card_unknown_or_broken_falls_back_and_is_capped() {
        assertEquals("[卡片]", FeishuMessageText.plainText("interactive", "{}"))
        assertEquals("[卡片]", FeishuMessageText.plainText("interactive", "not json{"))
        assertEquals("[卡片]", FeishuMessageText.plainText("interactive", null))
        val huge = """{"elements":[[{"tag":"text","text":"${"x".repeat(10_000)}"}]]}"""
        val out = FeishuMessageText.plainText("interactive", huge)
        assertTrue(out.length < 4_100 && out.endsWith("已截断）"), "len=${out.length}")
        // a card is quote context only — never an instruction
        assertEquals(null, FeishuMessageText.inboundText("interactive", huge))
    }

    /** inboundText is the INSTRUCTION reader — the regression that made a bullet-list @mention vanish. */
    @Test
    fun inbound_reads_text_and_post_alike() {
        assertEquals("修一下登录崩溃", FeishuMessageText.inboundText("text", """{"text":"修一下登录崩溃"}"""))
        val post = """{"title":"","content":[
              [{"tag":"at","user_id":"@_user_1","user_name":"bot"},{"tag":"text","text":" 我已经："}],
              [{"tag":"text","text":"取消排队的旧 job"}]
            ]}"""
        val out = FeishuMessageText.inboundText("post", post)
        assertTrue(out != null && "我已经" in out && "取消排队的旧 job" in out, "got: $out")
    }

    @Test
    fun mention_placeholders_are_token_boundaries_not_confirmation_token_splices() {
        assertEquals(
            "/full-auto con firm",
            FeishuMessageText.withoutMentionPlaceholders(
                "@_bot /full-auto con@_alicefirm",
                listOf("@_bot", "@_alice"),
            ),
        )
    }

    @Test
    fun rich_post_mentions_cannot_splice_a_full_auto_confirmation_token() {
        val post =
            """{"content":[[{"tag":"text","text":"/full-auto con"},{"tag":"at","user_id":"ou_alice"},{"tag":"text","text":"firm"}]]}"""
        assertEquals("/full-auto con  firm", FeishuMessageText.inboundText("post", post))
    }

    /** …and unlike plainText it must NOT invent a placeholder: a turn driven by the literal "[图片]" is
     *  worse than no turn, so a kind with no instruction in it reads as null and the message is ignored. */
    @Test
    fun inbound_has_no_instruction_in_non_text_kinds_or_a_bad_body() {
        assertEquals(null, FeishuMessageText.inboundText("image", """{"image_key":"img_x"}"""))
        assertEquals(null, FeishuMessageText.inboundText("interactive", "{}"))
        assertEquals(null, FeishuMessageText.inboundText("text", "not json{"))
        assertEquals(null, FeishuMessageText.inboundText("text", """{"text":"   "}"""))
        assertEquals(null, FeishuMessageText.inboundText("post", """{"content":[[{"tag":"at","user_id":"@_user_1"}]]}"""))
        assertEquals(null, FeishuMessageText.inboundText(null, null))
    }

    @Test
    fun malformed_or_empty_body_degrades_never_throws() {
        assertEquals("[非文本消息]", FeishuMessageText.plainText("text", "not json{"))
        assertEquals("[非文本消息]", FeishuMessageText.plainText("text", null))
        assertEquals("[非文本消息]", FeishuMessageText.plainText(null, null))
    }
}
