package dev.ccpocket.app.ui

import dev.ccpocket.app.data.hasQuestionEvidence

/**
 * An extract from the last visible reply, never an instruction to an agent or an actionable approval.
 * Preserve the original question (including numbers, units and negations). Only replace a long or
 * ambiguous heading when the reply supplies a bounded subject of its own.
 */
internal data class ProjectDecision(val subject: String?, val question: String, val request: String? = null)

private val decisionLead = Regex(
    """(?:需要你|等你)(?:决定|拍板|确认|选(?:择)?(?:方案)?|定(?:方案)?)(?:的(?:是)?)?|请你?(?:选择|确认|决定)|你来定|please (?:choose|confirm)\b""",
    RegexOption.IGNORE_CASE,
)
private val negated = Regex("""不需要你|无需你|不用等你|不用你|不必等你|无需等待|不需要再|已经确认|已解决|no longer|do not""", RegexOption.IGNORE_CASE)
private val optionPrefix = Regex("""^\s*(?:[：:]\s*)?(?:\d{1,2}(?:\.(?!\d)|[、)）])\s*)?""")
private val secondOption = Regex("""(?:^|[。？！；;\s])2(?:\.(?!\d)|[、)）])""")
private val sentenceEnd = Regex("""[。？！?!；;]|\.(?=\s|$)""")
private val changeSubject = Regex("""^(?:是否|要不要|能否|可否)(?:把|将)\s*([^，。？！：:；;、]{2,24}?)(?:从|改成|改为|调整为|切换到|替换为|扩大到|扩展到)""")
private val englishChange = Regex(
    """^(?:whether to |should we )?(?:change|move|switch) (.{2,36}?) (?:from|to) """, RegexOption.IGNORE_CASE,
)
private val branchSuffix = Regex("""\(Branch(?: \d+)?\)$""", RegexOption.IGNORE_CASE)

internal fun decisionExcerpt(text: String): ProjectDecision? {
    if (!hasQuestionEvidence(text)) return null
    val match = decisionLead.find(text) ?: return null
    val before = text.take(match.range.first)
    if (negated.containsMatchIn(text) || before.endsWith("如果") || before.endsWith("若")) return null
    val rest = text.substring(match.range.last + 1).trim()
    val body = rest.replaceFirst(optionPrefix, "")
    if (body.isBlank()) return null
    // A list of alternatives loses its meaning if the first one is presented on its own.
    if (secondOption.containsMatchIn(body)) return ProjectDecision(null, text)
    val end = sentenceEnd.find(body)
    val first = body.take(end?.range?.last?.plus(1) ?: body.length).trim()
    if (first.length < 2) return null
    val subject = (changeSubject.find(first) ?: englishChange.find(first))?.groupValues?.get(1)?.trim()
    val isQuestion = first.endsWith('？') || first.endsWith('?')
    // Retain "please confirm" for statements, especially when the message has no question mark.
    val question = if (isQuestion) first else text.trimEnd().removeSuffix(body) + first
    if (!subject.isNullOrBlank()) return ProjectDecision(timeoutTopic(subject, first) ?: subject, question)
    // "需要你选方案：单击闪屏、长按延迟。" The list names the problem. A yes/no question or
    // a numbered set of options, on the other hand, belongs in the question line, never the heading.
    val topic = first.trimEnd('。', '.', '；', ';')
    val hasTopic = rest.startsWith('：') || rest.startsWith(':')
    if (hasTopic && match.value.contains("选") && end != null && topic.length in 3..24 &&
        !isQuestion && body == rest.drop(1).trimStart() &&
        !topic.startsWith("是否") && !topic.startsWith("要不要")
    ) {
        val request = (before.takeIf { it.trimEnd().endsWith('，') }.orEmpty() + match.value).trim()
        return ProjectDecision(topic, question, request)
    }
    return ProjectDecision(null, question)
}

// Match only vocabulary present in the question. A duration alone is a poor task name, and
// a transport timeout and a handshake timeout can refer to different parts of the same connection.
private val networkPhase = Regex("""(?:DNS 解析|握手|连接建立|域名解析|TLS 协商|TCP 连接)""")
private fun timeoutTopic(subject: String, question: String): String? {
    if ("超时" !in subject || "超时" !in question) return null
    val phase = networkPhase.find(question)?.value ?: return null
    return phase + "超时" + if ("从" in question && "扩" in question) "范围" else ""
}

private val labeledTopic = Regex(
    """^(?:当前任务|当前目标|任务名称|任务|主题|正在处理|本轮目标|task|goal|working on)\s*[:：]\s*([^。！？；;\n]{3,38})(?:[。！？；;\n]|$)""",
    RegexOption.IGNORE_CASE,
)
private val handoff = Regex("""(?:转给|转交给|交给)\s*([A-Za-z0-9_-]{1,18})\s*会话""")
private val workPhrase = Regex("""^(?:我(?:已经?|正在)|正在|已完成|已开始|已)(修复|验证|测试|排查|实现|更新|检查|构建|整理|分析|对比|重构)了?\s*([^，。！？；：,;:\n]{2,20})(?:[，。！？；：,;:\n]|$)""")

/** Only shorten ambiguous names. No guess from project-wide activity or another branch. */
internal fun ProjectSession.suggestTitle(duplicate: Boolean): String? {
    val native = session.title?.trim()?.takeIf { it.isNotEmpty() }
    if (native != null && !duplicate && native.length <= 22 && !branchSuffix.containsMatchIn(native)) return native
    decision?.subject?.let { return it }
    val excerpt = session.progress?.takeIf { it.completed }?.text?.trim() ?: return native
    labeledTopic.find(excerpt)?.let { return it.groupValues[1].trim() }
    workPhrase.find(excerpt)?.let { return it.groupValues[1] + it.groupValues[2].trim() }
    handoff.find(excerpt)?.let { return it.value }
    return native
}
