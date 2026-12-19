package com.catnote.notes

/**
 * 设定校对面板：阅读模式点「更多 → 设定校对」从底部弹出。
 * 先本地规则查一遍（不联网、秒出），右上角「AI 检查」把当前笔记和关联笔记一起发给 AI 精查。
 * 每条不一致都能一键修改，并可选择以哪一篇为准。
 */

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiSheetState
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/** 比对的另一篇笔记：带 uri，方便一键修改时写回。 */
internal data class ProofDoc(val uri: String, val title: String, val folder: String, val content: String)

/** 一处说法不一致：两篇里的原文片段 + 一句修改建议。 */
internal data class ProofIssue(
    val localQuote: String,
    val otherTitle: String,
    val otherUri: String?,
    val otherQuote: String,
    val reason: String,
    val severity: Int,
    /** AI 建议以哪篇为准：current / other / both（both 表示两篇都要统一成 suggestion）。 */
    val prefer: String = "",
    /** prefer=both 时，AI 建议统一成的最终文本。 */
    val suggestion: String = "",
    /** prefer=delete 时，删哪一篇：current（删本篇 local_quote）或 other（删另一篇 other_quote）。 */
    val deleteTarget: String = "",
    /** 是否已经把冲突收敛成了「短语+数字」这类可直接替换的最小片段。文本类冲突只能手动改。 */
    val editable: Boolean = true,
)

/** 一条「短语 + 数字」及其原文片段（精确子串，用于一键替换）。 */
private data class NumSpan(val phrase: String, val num: String, val exact: String)

/**
 * 提取「名词短语 + 数字」对，例如「税率 10.5%」「共 29 篇」。
 * 只认带百分比或常见量词的数字，避免把年份、编号等无关数字全部拉进来造成误报。
 */
private fun extractNumSpans(md: String): List<NumSpan> {
    val out = mutableListOf<NumSpan>()
    val re = Regex("([\\u4e00-\\u9fa5A-Za-z]{2,10})\\s*([0-9]+(?:\\.[0-9]+)?\\s*(?:%|元|人|篇|条|章|节|个|名|位|年|月|日|公里|千米|米|岁|级|等))")
    for (m in re.findAll(md)) {
        val phrase = m.groupValues[1].trim()
        val num = m.groupValues[2].replace(Regex("\\s+"), "")
        if (phrase.length >= 2) out.add(NumSpan(phrase, num, m.value))
    }
    return out
}

/** 清洗 AI 给的 suggestion：只能是短纯文本，不能是带说明词的一大段。 */
private fun cleanSuggestion(s: String): String {
    val t = s.trim()
    if (t.isBlank() || t.length > 40) return ""
    val banned = listOf("建议", "应", "统一为", "修改", "删除", "作废", "改为", "补列", "不一致", "冲突", "原文", "摘抄")
    if (banned.any { t.contains(it) }) return ""
    return t
}

/**
 * 本地规则校对：同一句话（短语）在当前笔记和另一篇里出现了不同的数字，就报不一致。
 * 这是确定性规则，不联网、不调 AI；宁肯漏报，也不做语义猜测。
 * 返回的 localQuote / otherQuote 都是原文里的精确片段，可以直接拿来替换。
 */
internal fun localProofCheck(curMd: String, others: List<ProofDoc>): List<ProofIssue> {
    val cur = extractNumSpans(curMd)
    if (cur.isEmpty()) return emptyList()
    val out = mutableListOf<ProofIssue>()
    for (o in others) {
        val om = extractNumSpans(o.content)
        for (cs in cur) {
            val os = om.firstOrNull { it.phrase == cs.phrase && it.num != cs.num } ?: continue
            out.add(
                ProofIssue(
                    localQuote = cs.exact,
                    otherTitle = o.title,
                    otherUri = o.uri,
                    otherQuote = os.exact,
                    reason = "两篇里同一说法的数字不一致：${cs.num} ↔ ${os.num}，建议统一。",
                    severity = 2,
                ),
            )
        }
    }
    return out.take(30)
}

/** 按数字短语重合度挑出与当前笔记最相关的几篇，供 AI 精查用。 */
private fun pickCandidates(curMd: String, others: List<ProofDoc>, n: Int = 5): List<ProofDoc> {
    val cur = extractNumSpans(curMd).map { it.phrase }.toSet()
    return others.sortedByDescending { o ->
        extractNumSpans(o.content).count { it.phrase in cur }
    }.take(n)
}

/** 解析 AI 返回的 JSON 数组（容错代码块包裹 / 前后废话）。空数组表示「没有冲突」，是合法结果。 */
internal fun parseProofJson(text: String): List<ProofIssue>? = try {
    val t = text.trim()
    val start = t.indexOf('[')
    val end = t.lastIndexOf(']')
    if (start < 0 || end <= start) {
        null
    } else {
        val arr = JSONArray(t.substring(start, end + 1))
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val lq = o.optString("local_quote").trim()
                val ot = o.optString("other_title").trim()
                val oq = o.optString("other_quote").trim()
                val reason = o.optString("reason").trim()
                if (lq.isEmpty() && oq.isEmpty()) continue
                add(
                    ProofIssue(
                        localQuote = lq,
                        otherTitle = ot,
                        otherUri = null,
                        otherQuote = oq,
                        reason = reason,
                        severity = o.optInt("severity", 2).coerceIn(1, 3),
                        prefer = o.optString("prefer").trim(),
                        suggestion = o.optString("suggestion").trim(),
                        deleteTarget = o.optString("delete_target").trim(),
                    ),
                )
            }
        }.take(30)
    }
} catch (e: Exception) {
    null
}

@Composable
internal fun ProofSheet(
    state: MochiSheetState,
    currentTitle: String,
    markdown: () -> String,
    allOthers: List<ProofDoc>,
    toast: MochiToastState,
    onApplyCurrent: (String) -> Boolean,
    onNoteChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var issues by remember { mutableStateOf<List<ProofIssue>>(emptyList()) }
    var aiLoading by remember { mutableStateOf(false) }
    var aiUsed by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var aiHint by remember { mutableStateOf<String?>(null) }

    // 每次打开先跑本地规则，秒出结果；AI 结果只是在此基础上补充
    LaunchedEffect(state.isVisible) {
        if (state.isVisible) {
            issues = localProofCheck(markdown(), allOthers)
            aiUsed = false
            aiError = null
            aiHint = null
        }
    }

    fun removeIssue(issue: ProofIssue) {
        issues = issues.filterNot {
            it.localQuote == issue.localQuote &&
                it.otherTitle == issue.otherTitle &&
                it.otherQuote == issue.otherQuote
        }
    }

    // mode：0 = 以此篇为准（改另一篇）；1 = 以另一篇为准（改本篇）；2 = 以建议为准（两边统一成 suggestion / 删除）
    fun applyFix(issue: ProofIssue, mode: Int) {
        // 「以建议为准」且 AI 判断应删除：直接把误插入的那段删掉（替换成空）
        if (mode == 2 && issue.prefer == "delete") {
            scope.launch {
                val deleteCurrent = issue.deleteTarget != "other"
                var ok = false
                if (deleteCurrent) {
                    val cur = markdown()
                    if (issue.localQuote.isNotBlank() && cur.contains(issue.localQuote)) {
                        ok = onApplyCurrent(cur.replace(issue.localQuote, ""))
                    }
                } else {
                    val uri = issue.otherUri
                    if (uri != null && issue.otherQuote.isNotBlank()) {
                        ok = withContext(Dispatchers.IO) {
                            val before = NoteRepository.read(context, uri)
                            if (before.contains(issue.otherQuote)) {
                                val changed = NoteRepository.write(context, uri, before.replace(issue.otherQuote, ""))
                                if (changed) {
                                    AiChangeStore.recordNoteEdit(
                                        context,
                                        "设定校对",
                                        uri,
                                        issue.otherTitle.ifBlank { "另一篇笔记" },
                                        allOthers.firstOrNull { it.uri == uri }?.folder.orEmpty(),
                                        before,
                                    )
                                }
                                changed
                            } else {
                                false
                            }
                        }
                    }
                }
                if (ok) {
                    removeIssue(issue)
                    onNoteChanged()
                    toast.show("已删除", subtitle = "可在 AI 改动记录里撤销")
                } else {
                    toast.show("没能在原文里定位到这一处，请手动删除")
                }
            }
            return
        }
        // 「以建议为准」但 AI 没给具体统一文本时，退化成按它建议的方向改
        if (mode == 2 && issue.suggestion.isBlank()) {
            applyFix(issue, if (issue.prefer == "other") 1 else 0)
            return
        }
        scope.launch {
            var anyChanged = false

            // 改本篇
            if (mode == 1 || mode == 2) {
                val cur = markdown()
                val replacement = if (mode == 1) issue.otherQuote else issue.suggestion
                if (replacement.isNotBlank() && issue.localQuote.isNotBlank() && cur.contains(issue.localQuote)) {
                    if (onApplyCurrent(cur.replace(issue.localQuote, replacement))) anyChanged = true
                }
            }

            // 改另一篇
            if (mode == 0 || mode == 2) {
                val uri = issue.otherUri
                val replacement = if (mode == 0) issue.localQuote else issue.suggestion
                if (uri != null && replacement.isNotBlank() && issue.otherQuote.isNotBlank()) {
                    val ok = withContext(Dispatchers.IO) {
                        val before = NoteRepository.read(context, uri)
                        if (before.contains(issue.otherQuote)) {
                            val changed = NoteRepository.write(context, uri, before.replace(issue.otherQuote, replacement))
                            if (changed) {
                                AiChangeStore.recordNoteEdit(
                                    context,
                                    "设定校对",
                                    uri,
                                    issue.otherTitle.ifBlank { "另一篇笔记" },
                                    allOthers.firstOrNull { it.uri == uri }?.folder.orEmpty(),
                                    before,
                                )
                            }
                            changed
                        } else {
                            false
                        }
                    }
                    if (ok) anyChanged = true
                }
            }

            if (anyChanged) {
                removeIssue(issue)
                onNoteChanged()
                toast.show("已修改", subtitle = "可在 AI 改动记录里撤销")
            } else {
                toast.show("没能在原文里定位到这一处，请手动修改")
            }
        }
    }

    fun aiCheck() {
        if (!Prefs.isAiConfigured(context)) {
            toast.show("请先在设置里配置 AI 服务")
            return
        }
        if (aiLoading) return
        aiLoading = true
        aiError = null
        aiHint = null
        scope.launch {
            val cur = markdown().take(20000)
            val candidates = pickCandidates(cur, allOthers, 5)
            val system = "你是设定一致性校对助手。请阅读「当前笔记」和「其他笔记」，找出两边说法相互冲突的地方。" +
                "对每一处冲突，都要把两边原文原样摘抄出来，再给一条修改建议。" +
                "只输出一个 JSON 数组，不要输出解释、Markdown 代码块或多余文字，格式为：" +
                "[{\"local_quote\":\"本篇原句\",\"other_title\":\"另一篇笔记名\",\"other_quote\":\"另一篇原句\",\"reason\":\"一句话说明冲突和怎么统一\",\"prefer\":\"current\",\"suggestion\":\"\",\"delete_target\":\"\",\"severity\":1}]。" +
                "prefer 表示建议怎么改：current=以本篇为准，other=以另一篇为准，both=两篇都不是标准、需要统一成新说法（此时 suggestion 必填，写建议统一后的最终文本），" +
                "delete=某段被误插入应删除（此时 delete_target 必填：current=删本篇，other=删另一篇）。" +
                "摘抄要求（最重要）：local_quote 和 other_quote 只能摘「冲突的那一小段」原文——通常是一个词、一个域名、一个短语或一个短句，控制在 30 字以内，" +
                "绝不要整句整段；并且必须从原文逐字复制，一个字、一个标点都不能改，不能改写、概括、补全、翻译或纠错，原文里有错别字也要原样照抄，保证在文件里能一字不差地搜到。" +
                "suggestion 只在 prefer=both 时填写，只能是最终要写进正文的纯文本（一个词或短语），绝不能出现「建议」「应」「统一为」「删除」「修改」「作废」这类说明词，也不能是整句。" +
                "reason 用一句话写清楚：本篇写了什么、另一篇写了什么、建议以哪篇为准或怎么统一。" +
                "severity 取 1 到 3，1 轻微、2 一般、3 严重。" +
                "没有冲突就输出 []，禁止为了凑数编造；两种说法在不同语境下都能成立时不算冲突。"
            val otherText = if (candidates.isEmpty()) {
                "（没有其他笔记可比对）"
            } else {
                candidates.joinToString("\n\n") { o ->
                    "## ${o.title}\n${o.content.take(3000)}"
                }
            }
            val user = "当前笔记《$currentTitle》全文：\n\n$cur\n\n=== 其他笔记 ===\n\n$otherText"
            val result = AiClient.chat(AiClient.currentConfig(context), system, user)
            result.onSuccess { text ->
                val parsed = parseProofJson(text)
                // 空数组（没有冲突）是合法结果；只有真的解析不出来才回退本地结果
                if (parsed != null) {
                    // 只保留能在原文里一字不差找到的摘抄：AI 有时会把原文改写/补全，
                    // 这种绝不能拿来展示或替换，否则等于「AI 改了你的原文」。
                    val curText = markdown()
                    issues = parsed.mapNotNull { issue ->
                        // AI 给的标题可能差几个字，先精确匹配，再按包含关系兜底，尽量找回对应文件
                        val other = allOthers.firstOrNull { it.title == issue.otherTitle }
                            ?: allOthers.firstOrNull {
                                issue.otherTitle.isNotBlank() &&
                                    (it.title.contains(issue.otherTitle) || issue.otherTitle.contains(it.title))
                            }
                        val okLocal = issue.localQuote.isNotBlank() && curText.contains(issue.localQuote)
                        val okOther = other != null && issue.otherQuote.isNotBlank() && other.content.contains(issue.otherQuote)
                        if (!okLocal && !okOther) {
                            null
                        } else {
                            val localQ = if (okLocal) issue.localQuote else ""
                            val otherQ = if (okOther) issue.otherQuote else ""
                            // 把冲突收敛成「短语+数字」这类最小片段，一键修改只动这一小处，绝不把整段塞进正文
                            val ls = extractNumSpans(localQ)
                            val os = extractNumSpans(otherQ)
                            val pair = ls.firstNotNullOfOrNull { l ->
                                os.firstOrNull { o -> o.phrase == l.phrase && o.num != l.num }?.let { o -> l to o }
                            }
                            if (pair != null) {
                                issue.copy(
                                    otherUri = other?.uri,
                                    localQuote = pair.first.exact,
                                    otherQuote = pair.second.exact,
                                    suggestion = cleanSuggestion(issue.suggestion),
                                    editable = true,
                                )
                            } else if (issue.prefer == "delete") {
                                // 应删除：只要要删的那段能精确定位到，就允许一键删除
                                val targetQuote = if (issue.deleteTarget != "other") localQ else otherQ
                                val targetOk = if (issue.deleteTarget != "other") okLocal else okOther
                                issue.copy(
                                    otherUri = other?.uri,
                                    localQuote = localQ,
                                    otherQuote = otherQ,
                                    suggestion = "",
                                    editable = targetOk && targetQuote.isNotBlank(),
                                )
                            } else {
                                // 文字表述类冲突：只要两边摘的是短片段，也允许一键替换原文；太长则只给建议
                                val shortEnough = localQ.length <= 80 && otherQ.length <= 80 &&
                                    (localQ.isNotBlank() || otherQ.isNotBlank())
                                issue.copy(
                                    otherUri = other?.uri,
                                    localQuote = localQ,
                                    otherQuote = otherQ,
                                    suggestion = cleanSuggestion(issue.suggestion),
                                    editable = shortEnough,
                                )
                            }
                        }
                    }
                    aiError = null
                    aiHint = if (issues.size < parsed.size) {
                        "有 ${parsed.size - issues.size} 处 AI 摘抄和原文对不上，已跳过，避免改错。"
                    } else {
                        null
                    }
                } else {
                    issues = localProofCheck(markdown(), allOthers)
                    aiHint = "AI 这次没有按标准格式返回，已保留本地检查结果。"
                }
                aiUsed = true
            }.onFailure { e ->
                val msg = e.message ?: e.javaClass.simpleName
                aiError = when {
                    msg.contains("401") -> "鉴权失败：API Key 不对或已过期，请到设置检查。"
                    msg.contains("Invalid host") || msg.contains("Unable to resolve host") ->
                        "接口地址不对：请到「设置 → AI 服务」重新选一次服务商。"
                    msg.contains("timeout", ignoreCase = true) || msg.contains("connect", ignoreCase = true) ->
                        "连不上服务器，请检查网络后重试。"
                    else -> "请求失败：$msg"
                }
                aiHint = null
            }
            aiLoading = false
        }
    }

    MochiSheet(state = state) {
        MochiSheetScaffold(
            header = {
                MochiSheetHeader(
                    title = if (aiUsed) "设定校对 · AI 检查" else "设定校对",
                    actions = {
                        MochiBarButton(
                            text = when {
                                aiLoading -> "检查中…"
                                aiUsed -> "重新检查"
                                else -> "AI 检查"
                            },
                            enabled = !aiLoading,
                            onClick = { aiCheck() },
                        )
                    },
                )
            },
        ) {
            val cs = MochiTheme.colorScheme
            val ts = MochiTheme.textStyles
            if (aiError != null) {
                Text(aiError!!, style = ts.subhead, color = cs.error)
            }
            if (aiHint != null) {
                Text(aiHint!!, style = ts.subhead, color = cs.onSurfaceVariant)
            }
            if (issues.isEmpty() && !aiLoading) {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                    Text("没有发现不一致", style = ts.titleMedium, color = cs.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "本地规则先扫了一遍数字类说法；想再深入检查语义冲突，可以点右上角「AI 检查」。",
                        style = ts.subhead,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            issues.forEach { issue ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 9.dp, horizontal = 4.dp),
                ) {
                    if (issue.localQuote.isNotBlank()) {
                        Text("本篇：" + issue.localQuote, style = ts.body, color = cs.onSurface, maxLines = 3)
                    }
                    if (issue.otherQuote.isNotBlank() || issue.otherTitle.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            buildString {
                                append("另一篇")
                                if (issue.otherTitle.isNotBlank()) append("（《").append(issue.otherTitle).append("》）")
                                if (issue.otherQuote.isNotBlank()) append("：").append(issue.otherQuote)
                            },
                            style = ts.body,
                            color = cs.onSurfaceVariant,
                            maxLines = 3,
                        )
                    }
                    if (issue.reason.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "建议：" + issue.reason,
                            style = ts.subhead,
                            color = if (issue.severity >= 3) cs.error else cs.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        // 只有收敛成「短语+数字」这类最小片段，才给一键改；文字表述类只能手动
                        if (issue.editable && issue.prefer != "delete" &&
                            issue.localQuote.isNotBlank() && issue.otherQuote.isNotBlank()
                        ) {
                            if (issue.otherUri != null) {
                                Text(
                                    "以此篇为准",
                                    style = ts.subhead,
                                    color = cs.primary,
                                    modifier = Modifier.clickable { applyFix(issue, 0) },
                                )
                            }
                            Text(
                                "以另一篇为准",
                                style = ts.subhead,
                                color = cs.primary,
                                modifier = Modifier.clickable { applyFix(issue, 1) },
                            )
                        }
                        if (issue.editable && (issue.suggestion.isNotBlank() || issue.prefer == "delete")) {
                            Text(
                                "以建议为准",
                                style = ts.subhead,
                                color = cs.primary,
                                modifier = Modifier.clickable { applyFix(issue, 2) },
                            )
                        }
                        if (!issue.editable) {
                            Text(
                                "这处是文字表述不同，请手动修改",
                                style = ts.footnote,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
