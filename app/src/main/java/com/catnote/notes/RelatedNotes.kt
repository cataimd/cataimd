package com.catnote.notes

/**
 * 笔记之间的关系：打开一篇笔记时，在正文末尾列出「相关笔记」。
 * 先本地规则找关联（不联网、秒出）：提取这篇里的书名号、专有名词等关键词，
 * 再看这些关键词还出现在哪些笔记里，重合越多越相关。
 * AI 关联分析可作为下一步，把候选笔记交给 AI 生成一句「为什么相关」。
 */

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiSheetState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

/** 一篇相关笔记：命中哪些共同关键词。 */
internal data class RelatedNote(
    val uri: String,
    val title: String,
    val folder: String,
    val matchedTerms: List<String>,
)

/** 提取关键词：《书名号》内容 + 4～12 个连续汉字（多为专有名词）。 */
internal fun extractKeywords(md: String): List<String> {
    val set = linkedSetOf<String>()
    Regex("《([^》]{2,30})》").findAll(md).forEach { set.add(it.groupValues[1].trim()) }
    Regex("[\\u4e00-\\u9fa5]{4,12}").findAll(md).forEach { set.add(it.value) }
    return set.filter { it.isNotBlank() }.take(200)
}

/** 本地关联：按共同关键词重合数打分，返回最相关的几篇。 */
internal fun localRelatedNotes(curMd: String, others: List<ProofDoc>, topN: Int = 5): List<RelatedNote> {
    val cur = extractKeywords(curMd)
    if (cur.isEmpty()) return emptyList()
    val scored = mutableListOf<Pair<ProofDoc, List<String>>>()
    for (o in others) {
        val matched = cur.filter { o.content.contains(it) }
        if (matched.isNotEmpty()) scored.add(o to matched)
    }
    return scored
        .sortedByDescending { it.second.size }
        .take(topN)
        .map { (o, terms) -> RelatedNote(o.uri, o.title, o.folder, terms.take(3)) }
}

/** 阅读模式正文末尾的「相关笔记」区块。 */
@Composable
internal fun RelatedNotesSection(
    related: List<RelatedNote>,
    onOpen: (RelatedNote) -> Unit,
) {
    if (related.isEmpty()) return
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)) {
        Text("相关笔记", style = ts.titleMedium, color = cs.onSurface)
        Spacer(Modifier.height(6.dp))
        MochiListSection {
            related.forEach { r ->
                MochiListRow(
                    title = r.title,
                    subtitle = if (r.matchedTerms.isNotEmpty()) {
                        "共同提到：${r.matchedTerms.joinToString("、")}"
                    } else {
                        null
                    },
                    leading = { MochiLucideIcon("link") },
                    chevron = true,
                    onClick = { onOpen(r) },
                )
            }
        }
    }
}

/** 「更多 → 相关笔记」的底部弹层：列表形式展示当前笔记的相关笔记。 */
@Composable
internal fun RelatedNotesSheet(
    state: MochiSheetState,
    related: List<RelatedNote>,
    onOpen: (RelatedNote) -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    MochiSheet(state = state) {
        MochiSheetScaffold(
            header = { MochiSheetHeader(title = "相关笔记") },
        ) {
            if (related.isEmpty()) {
                Text(
                    "还没找到跟这篇相关的笔记。\n多写几篇提到同一件事的笔记，这里会自动连起来。",
                    style = ts.subhead,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                RelatedNotesSection(related, onOpen)
            }
        }
    }
}
