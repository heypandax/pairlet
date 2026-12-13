package dev.ccpocket.app.data

import dev.ccpocket.protocol.AgentKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Explicit on-device preferences, keyed by computer and backend/native id. Never store a reply body.
 * A bookmark keeps the same navigation metadata as MRU so a closed session can still be found. */
@Serializable
internal data class LaterBookmark(val path: String, val agent: AgentKind, val id: String, val title: String, val at: Long)

@Serializable
internal data class SessionChoice(
    val alias: String? = null,
    val dismissedAt: Long? = null,
    val later: LaterBookmark? = null,
) {
    fun marked(at: Long) = dismissedAt == at || later?.at == at
}

internal fun decodeChoices(raw: String?): Map<String, SessionChoice> =
    if (raw.isNullOrBlank()) emptyMap() else runCatching {
        Json.decodeFromString<Map<String, SessionChoice>>(raw)
    }.getOrDefault(emptyMap())

internal fun encodeChoices(choices: Map<String, SessionChoice>): String = Json.encodeToString(choices)

/** The daemon flags candidate replies, including on older peers that used substring matches.
 * Require a direct question or request. A feature description mentioning decisions is not a request. */
private val indirect = Regex(
    """(?:如果|假如|若|不再|不|无须|无需|不用|不必|并非|是否)(?:再)?(?:需要你|等你|请)|""" +
        """(?:显示|展示|标记|识别|列出|整理|汇总|提示|筛选|提取|例如|比如|示例|包含|描述|提到|解释|名为)[^。！？?]{0,12}(?:需要你|等你|请确认)|""" +
        """(?:需要你|等你)(?:决定|确认|选择|处理|拍板)的(?:事项|事情|内容|问题|任务|地方|条目|会话)(?![：:])|""" +
        """[「“‘"](?:需要你|请确认|等你|please confirm|please choose)|\b(?:if you need|no need to|do not|example:|shows? you)\b""",
    RegexOption.IGNORE_CASE,
)
private val directRequest = Regex(
    """(?:^|[，,。！!？?：:；;\s])(?:请你?(?:确认|决定|选择)|需要你(?:决定|确认|选择|选方案|选|拍板|定方案|定)|等你(?:决定|确认|选|拍板|定)|你来定)""" +
        """(?:的是|的)?(?:[：:]\s*\S|是否|要不要|\s*[^，。！？?：:\s的]{2,})|""" +
        """\bplease (?:choose|confirm)\s+\S""", RegexOption.IGNORE_CASE,
)
private val directQuestion = Regex(
    """(?:要不要我|是否认可|要不要|确认吗|怎么选|would you like me to|which .{1,50}do you prefer|\bconfirm\b)[^。！？?]*[？?]""",
    RegexOption.IGNORE_CASE,
)

internal fun hasQuestionEvidence(text: String): Boolean {
    val line = text.trim()
    return !indirect.containsMatchIn(line) && (directRequest.containsMatchIn(line) || directQuestion.containsMatchIn(line))
}
