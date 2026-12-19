package com.catnote.notes

/**
 * 文章目录面板：阅读模式点「目录」从底部弹出（iOS 式底部面板，顶部小把手可以一路拖到全屏）。
 * 默认按 # 标题层级解析（不联网、秒出），点条目直接跳到正文对应位置；
 * 右上角「AI 优化」把全文发给 AI，让它理解文章后重新组织目录，生成失败随时退回标题目录。
 */

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiSheetState
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

/** 目录条目：level 1 最大；blockIndex 是阅读列表里的块序号，null 表示 AI 生成但定位不回原文（置灰不可点）。 */
internal data class TocEntry(
    val level: Int,
    val text: String,
    val blockIndex: Int?,
)

/** 标题解析：直接从 Markdown 块里提取目录，blockIndex 指向阅读 LazyColumn 的块。 */
internal fun headingToc(md: String): List<TocEntry> =
    parseBlocksLocated(md).mapIndexedNotNull { i, lb ->
        (lb.block as? MdBlock.Heading)?.let { TocEntry(it.level.coerceIn(1, 6), it.text, i) }
    }

/** 解析 AI 返回的 JSON 数组（容错代码块包裹 / 前后废话）：[{"level":1,"title":"..."}]。 */
internal fun parseAiTocJson(text: String): List<Pair<Int, String>>? = try {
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
                val title = o.optString("title").trim()
                if (title.isEmpty()) continue
                add(o.optInt("level", 1).coerceIn(1, 3) to title.take(60))
            }
        }.take(30).takeIf { it.isNotEmpty() }
    }
} catch (e: Exception) {
    null
}

/**
 * 把 AI 生成的目录映射回原文位置：
 * ① 先和原文 # 标题文字精确匹配；② 再模糊包含匹配；③ 在正文里搜这句话，按行号定位到块；
 * ④ 还找不到就按目录顺序对齐到最近的下一个标题（AI 通常按文章顺序输出，至少能跳到相近位置）。
 * 只有完全没有标题、正文里也搜不到时才置灰不可点。
 */
internal fun mapAiToc(md: String, aiItems: List<Pair<Int, String>>): List<TocEntry> {
    val located = parseBlocksLocated(md)
    val headings = located.mapIndexedNotNull { i, lb ->
        (lb.block as? MdBlock.Heading)?.let { i to it.text.trim() }
    }
    var lastBlock = -1
    val used = mutableSetOf<Int>()
    return aiItems.map { (level, title) ->
        val clean = title.trim()
        var idx: Int? = headings.firstOrNull { it.second == clean && it.first > lastBlock && it.first !in used }?.first
        if (idx == null && clean.length >= 4) {
            idx = headings.firstOrNull {
                it.first > lastBlock && it.first !in used &&
                    (it.second.contains(clean) || clean.contains(it.second))
            }?.first
        }
        if (idx == null && clean.length >= 4) {
            val charPos = md.indexOf(clean)
            if (charPos >= 0) {
                val line = md.substring(0, charPos).count { it == '\n' }
                val candidate = located.indexOfLast { it.startLine <= line }
                if (candidate > lastBlock && candidate !in used) idx = candidate
            }
        }
        if (idx == null) {
            idx = headings.firstOrNull { it.first > lastBlock && it.first !in used }?.first
        }
        if (idx != null) {
            used.add(idx)
            lastBlock = idx
        }
        TocEntry(level, clean, idx)
    }
}

/** 目录存在笔记文件里：文件开头一行 `<!--catnote:toc:[{...}]-->`，正文渲染时会被跳过。 */
private const val TOC_MARKER_PREFIX = "<!--catnote:toc:"

/** 从笔记原文里读出已保存的目录（含跳转用的块序号）；没有保存过返回 null。 */
internal fun extractSavedToc(md: String): List<TocEntry>? {
    val line = md.lineSequence().firstOrNull { it.trimStart().startsWith(TOC_MARKER_PREFIX) } ?: return null
    val trimmed = line.trim()
    val start = trimmed.indexOf(TOC_MARKER_PREFIX) + TOC_MARKER_PREFIX.length
    val end = trimmed.lastIndexOf("-->")
    if (end <= start) return null
    return try {
        val t = trimmed.substring(start, end)
        val arrStart = t.indexOf('[')
        val arrEnd = t.lastIndexOf(']')
        if (arrStart < 0 || arrEnd <= arrStart) null
        else {
            val arr = JSONArray(t.substring(arrStart, arrEnd + 1))
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    if (title.isEmpty()) continue
                    val block = o.optInt("block", -1).takeIf { it >= 0 }
                    add(TocEntry(o.optInt("level", 1).coerceIn(1, 3), title.take(60), block))
                }
            }.take(30).takeIf { it.isNotEmpty() } ?: return null
            // 旧版本保存的目录只有 level/title，没有块序号：重新匹配一次尽量恢复跳转
            if (list.all { it.blockIndex == null }) mapAiToc(md, list.map { it.level to it.text }) else list
        }
    } catch (e: Exception) {
        null
    }
}

/** 把目录写进原文开头（覆盖旧的目录标记），同时把块序号存下来，保证重新打开还能跳转；返回新的正文。 */
internal fun saveTocToMarkdown(md: String, entries: List<TocEntry>): String {
    val arr = JSONArray()
    entries.forEach { e ->
        val o = JSONObject().put("level", e.level.coerceIn(1, 3)).put("title", e.text)
        e.blockIndex?.let { o.put("block", it) }
        arr.put(o)
    }
    val marker = TOC_MARKER_PREFIX + arr.toString() + "-->"
    val rest = md.lineSequence().filter { !it.trimStart().startsWith(TOC_MARKER_PREFIX) }.joinToString("\n")
    return marker + "\n" + rest.trimStart('\n')
}

@Composable
internal fun TocSheet(
    state: MochiSheetState,
    markdown: () -> String,
    toast: MochiToastState,
    onSaveToc: (List<TocEntry>) -> Boolean,
    onJump: (blockIndex: Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<TocEntry>>(emptyList()) }
    var aiLoading by remember { mutableStateOf(false) }
    var aiUsed by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }

    // 每次打开：优先读已保存的目录（带块序号，可直接跳转），没有就用标题解析
    LaunchedEffect(state.isVisible) {
        if (state.isVisible) {
            val md = markdown()
            val savedItems = extractSavedToc(md)
            if (savedItems != null) {
                entries = savedItems
                saved = true
                aiUsed = false
            } else {
                entries = headingToc(md)
                saved = false
                aiUsed = false
            }
            aiError = null
        }
    }

    fun aiOptimize() {
        if (!Prefs.isAiConfigured(context)) {
            toast.show("请先在设置里配置 AI 服务")
            return
        }
        if (aiLoading) return
        aiLoading = true
        aiError = null
        scope.launch {
            val article = markdown().take(20000)
            val system = "你是文档结构分析助手。请阅读用户给出的 Markdown 文章，生成文章目录。" +
                "只输出一个 JSON 数组，不要输出解释、Markdown 代码块或多余文字，" +
                "格式为：[{\"level\":1,\"title\":\"章节标题\"}]。level 取 1 到 3，" +
                "title 用简体中文、精简到 20 字以内，最多 30 条。" +
                "文章里已有的 # 标题优先保留原文措辞并优化层级；" +
                "没有标题的部分根据内容归纳章节，title 尽量取自原文中的原句，方便回原文定位。"
            val result = AiClient.chat(AiClient.currentConfig(context), system, "以下是文章全文：\n\n$article")
            result.onSuccess { text ->
                val parsed = parseAiTocJson(text)
                if (parsed != null) {
                    entries = mapAiToc(markdown(), parsed)
                    aiUsed = true
                    saved = false
                } else {
                    aiError = "AI 返回的内容没法识别成目录，再点一次试试"
                }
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
            }
            aiLoading = false
        }
    }

    fun saveCurrent() {
        if (!aiUsed || entries.isEmpty()) return
        if (onSaveToc(entries)) {
            saved = true
            aiUsed = false
            toast.show("目录已保存", subtitle = "可在 AI 改动记录里撤销")
        } else {
            toast.show("目录保存失败")
        }
    }

    MochiSheet(state = state) {
        MochiSheetScaffold(
            header = {
                MochiSheetHeader(
                    title = when {
                        saved -> "目录 · 已保存"
                        aiUsed -> "目录 · AI 生成"
                        else -> "目录"
                    },
                    actions = {
                        MochiBarButton(
                            text = when {
                                aiLoading -> "生成中…"
                                aiUsed && !saved -> "保存"
                                saved || aiUsed -> "重新生成"
                                else -> "AI 优化"
                            },
                            enabled = !aiLoading,
                            onClick = { if (aiUsed && !saved) saveCurrent() else aiOptimize() },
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
            if (entries.isEmpty() && !aiLoading) {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                    Text("这篇文章还没有目录", style = ts.titleMedium, color = cs.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "正文里用 # 标题就能自动生成目录；也可以点右上角「AI 优化」，让 AI 读完全文帮你整理一份。",
                        style = ts.subhead,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            entries.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MochiRoundedRectangle(10.dp))
                        .then(
                            if (entry.blockIndex != null) {
                                Modifier.clickable { onJump(entry.blockIndex) }
                            } else {
                                Modifier
                            },
                        )
                        .padding(
                            start = ((entry.level - 1).coerceAtMost(4) * 16 + 8).dp,
                            top = 9.dp,
                            bottom = 9.dp,
                            end = 8.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = entry.text,
                        style = (if (entry.level <= 1) ts.titleMedium else ts.body).copy(
                            fontWeight = if (entry.level <= 1) FontWeight.Bold else null,
                        ),
                        color = if (entry.blockIndex != null) cs.onSurface else cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
