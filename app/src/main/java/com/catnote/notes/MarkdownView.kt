package com.catnote.notes

/**
 * Markdown 渲染器：手写的块级 + 行内解析，把笔记正文渲染成排版好的阅读视图。
 * 支持标题、加粗、斜体、删除线、行内代码、代码块、引用、列表、待办、分割线、链接，
 * 以及搜索关键词高亮（从搜索结果点进来时标记匹配位置）。
 */


import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiCheckboxDefaults
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

/* ---------- 块级结构 ---------- */

internal data class MdListItem(val indent: Int, val marker: String, val text: String, val checked: Boolean? = null, val line: Int = -1)

internal sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Para(val text: String) : MdBlock
    data class Code(val code: String) : MdBlock
    data class MindMap(val outline: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class ListBlock(val items: List<MdListItem>) : MdBlock
    data class Table(val header: List<String>, val rows: List<List<String>>, val aligns: List<TableAlign> = emptyList(), val source: String = "") : MdBlock
    data object Hr : MdBlock
}

private val HEADING_RE = Regex("^(#{1,6})\\s+(.*)$")
private val HR_RE = Regex("^([-*_])(\\s*\\1){2,}\\s*$")
private val BULLET_RE = Regex("^(\\s*)[-*+]\\s+(.*)$")
private val ORDERED_RE = Regex("^(\\s*)(\\d+)\\.\\s+(.*)$")
private val TABLE_SEP_RE = Regex("^\\|?[\\s:|-]+\\|?$")
// 独占一行的图片 / 文件附件（编辑器 + 菜单插入的就是这种格式）
private val IMAGE_LINE = Regex("^!\\[[^]]*]\\(([^)]+)\\)\\s*$")
private val FILE_LINE = Regex("^\\[📎\\s*([^]]+)]\\(([^)]+)\\)\\s*$")

private fun isTableSep(line: String): Boolean =
    line.contains('-') && TABLE_SEP_RE.matches(line)

private fun splitTableRow(line: String): List<String> {
    var s = line.trim()
    if (s.startsWith("|")) s = s.drop(1)
    if (s.endsWith("|")) s = s.dropLast(1)
    return s.split('|').map { it.trim() }
}

/** 块 + 它在原文里的起始行号（目录面板用来把 AI 生成的目录映射回正文位置）。 */
internal data class LocatedBlock(val block: MdBlock, val startLine: Int)

internal fun parseBlocks(md: String): List<MdBlock> = parseBlocksLocated(md).map { it.block }

internal fun parseBlocksLocated(md: String): List<LocatedBlock> {
    val lines = md.replace("\r\n", "\n").replace('\r', '\n').split("\n")
    val blocks = mutableListOf<LocatedBlock>()
    val para = StringBuilder()
    var paraStart = -1

    fun flushPara() {
        val t = para.toString().trim()
        if (t.isNotEmpty()) blocks += LocatedBlock(MdBlock.Para(t), paraStart.coerceAtLeast(0))
        para.clear()
        paraStart = -1
    }

    var i = 0
    while (i < lines.size) {
        val raw = lines[i]
        val t = raw.trim()

        // AI 生成的目录标记：存在文件开头，阅读时跳过不渲染
        if (t.startsWith("<!--catnote:toc:")) {
            i++
            continue
        }

        // 旧版思维导图笔记：整篇以 <!--catnote:mindmap--> 开头，剩余内容都是思维导图大纲
        if (t.startsWith(MINDMAP_MARKER.removeSuffix("-->"))) {
            flushPara()
            val rest = lines.drop(i + 1).joinToString("\n").trim()
            if (rest.isNotEmpty()) blocks += LocatedBlock(MdBlock.MindMap(rest), i)
            break
        }

        // 代码块（```mindmap 是思维导图块）
        if (t.startsWith("```")) {
            flushPara()
            val start = i
            val lang = t.removePrefix("```").trim()
            val sb = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                sb.appendLine(lines[i])
                i++
            }
            if (i < lines.size) i++ // 跳过收尾的 ```
            val code = sb.toString().trimEnd('\n')
            blocks += LocatedBlock(if (lang.equals("mindmap", ignoreCase = true)) MdBlock.MindMap(code) else MdBlock.Code(code), start)
            continue
        }

        if (t.isEmpty()) {
            flushPara()
            i++
            continue
        }

        // 标题
        val heading = HEADING_RE.find(t)
        if (heading != null) {
            flushPara()
            val text = heading.groupValues[2].replace(Regex("\\s+#+$"), "").trim()
            blocks += LocatedBlock(MdBlock.Heading(heading.groupValues[1].length, text), i)
            i++
            continue
        }

        // 分隔线
        if (HR_RE.matches(t)) {
            flushPara()
            blocks += LocatedBlock(MdBlock.Hr, i)
            i++
            continue
        }

        // 表格（当前行 + 下一行是分隔行）
        if (t.contains("|") && i + 1 < lines.size && isTableSep(lines[i + 1].trim())) {
            flushPara()
            val start = i
            val header = splitTableRow(t)
            val aligns = parseTableAlignment(lines[i + 1].trim())
            val rawLines = mutableListOf(lines[i], lines[i + 1])
            i += 2
            val rows = mutableListOf<List<String>>()
            while (i < lines.size) {
                val rowLine = lines[i].trim()
                if (rowLine.isEmpty() || !rowLine.contains("|")) break
                rows += splitTableRow(rowLine)
                rawLines += lines[i]
                i++
            }
            blocks += LocatedBlock(MdBlock.Table(header, rows, aligns, rawLines.joinToString("\n")), start)
            continue
        }

        // 引用
        if (t.startsWith(">")) {
            flushPara()
            val start = i
            val sb = StringBuilder()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                sb.appendLine(lines[i].trim().removePrefix(">").trim())
                i++
            }
            blocks += LocatedBlock(MdBlock.Quote(sb.toString().trim()), start)
            continue
        }

        // 无序列表（含任务框 - [ ] / - [x]）
        if (BULLET_RE.find(raw) != null) {
            flushPara()
            val start = i
            val items = mutableListOf<MdListItem>()
            while (i < lines.size) {
                val m = BULLET_RE.find(lines[i]) ?: break
                var content = m.groupValues[2]
                var checked: Boolean? = null
                val taskMatch = Regex("^\\[([ xX])]\\s+(.*)$").find(content)
                if (taskMatch != null) {
                    checked = taskMatch.groupValues[1].lowercase() == "x"
                    content = taskMatch.groupValues[2]
                }
                items += MdListItem(m.groupValues[1].length / 2, "•", content, checked, i)
                i++
            }
            blocks += LocatedBlock(MdBlock.ListBlock(items), start)
            continue
        }

        // 有序列表
        if (ORDERED_RE.find(raw) != null) {
            flushPara()
            val start = i
            val items = mutableListOf<MdListItem>()
            while (i < lines.size) {
                val m = ORDERED_RE.find(lines[i]) ?: break
                items += MdListItem(m.groupValues[1].length / 2, "${m.groupValues[2]}.", m.groupValues[3], line = i)
                i++
            }
            blocks += LocatedBlock(MdBlock.ListBlock(items), start)
            continue
        }

        // 图片 / 文件附件：独占一行，独立成块（不和正文段落合并，这样阅读模式才能渲染成图 / 可点附件卡）
        if (IMAGE_LINE.matches(t) || FILE_LINE.matches(t)) {
            flushPara()
            blocks += LocatedBlock(MdBlock.Para(t), i)
            i++
            continue
        }

        // 普通段落（保留软换行）
        if (para.isEmpty()) paraStart = i
        para.appendLine(t)
        i++
    }
    flushPara()
    return blocks
}

/* ---------- 行内样式 ---------- */

private fun inlineSpan(
    bold: Boolean,
    italic: Boolean,
    strike: Boolean,
    underline: Boolean = false,
): SpanStyle = SpanStyle(
    fontWeight = if (bold) FontWeight.Bold else null,
    fontStyle = if (italic) FontStyle.Italic else null,
    textDecoration = when {
        strike && underline -> TextDecoration.combine(
            listOf(TextDecoration.LineThrough, TextDecoration.Underline),
        )
        strike -> TextDecoration.LineThrough
        underline -> TextDecoration.Underline
        else -> null
    },
)

/** 高亮颜色：语法是 `==文字==`（默认）或 `=={yellow}文字==`。 */
internal object MarkdownHighlights {
    /** 空字符串代表默认（跟随主题的浅底）。 */
    val options: List<Pair<String, String>> = listOf(
        "" to "默认",
        "yellow" to "黄色",
        "green" to "绿色",
        "blue" to "蓝色",
        "pink" to "粉色",
        "purple" to "紫色",
    )

    private val known: Set<String> = options.map { it.first }.filter { it.isNotEmpty() }.toSet()

    fun isKnown(token: String): Boolean = token in known

    fun background(token: String, isDark: Boolean): Color = when (token) {
        "yellow" -> if (isDark) Color(0xFF5C4B16) else Color(0xFFFFF3B0)
        "green" -> if (isDark) Color(0xFF2F5138) else Color(0xFFC8E6C9)
        "blue" -> if (isDark) Color(0xFF2F4563) else Color(0xFFBBDEFB)
        "pink" -> if (isDark) Color(0xFF5A3247) else Color(0xFFF8BBD0)
        "purple" -> if (isDark) Color(0xFF44325F) else Color(0xFFD1C4E9)
        else -> if (isDark) Color(0xFF3A3A3A) else Color(0xFFDEDEDE)
    }

    /** 高亮颜色菜单里的小色点，比浅底背景更饱和一些。 */
    fun swatch(token: String, isDark: Boolean): Color = when (token) {
        "yellow" -> if (isDark) Color(0xFFFFE08A) else Color(0xFFD9A400)
        "green" -> if (isDark) Color(0xFF86D9A1) else Color(0xFF2E9B4F)
        "blue" -> if (isDark) Color(0xFF94C7FF) else Color(0xFF2F7FE0)
        "pink" -> if (isDark) Color(0xFFFFA6CB) else Color(0xFFD94A8C)
        "purple" -> if (isDark) Color(0xFFC2A6FF) else Color(0xFF7A4FD6)
        else -> if (isDark) Color(0xFFE6E6E6) else Color(0xFF101010)
    }
}

private fun appendInline(
    out: AnnotatedString.Builder,
    text: String,
    codeBg: Color,
    codeColor: Color,
    linkColor: Color,
    highlight: String?,
    highlightBg: Color,
    highlightColor: Color,
    markBg: Color,
    markColors: Map<String, Color>,
    bold: Boolean = false,
    italic: Boolean = false,
    strike: Boolean = false,
    underline: Boolean = false,
) {
    val plain = StringBuilder()

    fun flush() {
        if (plain.isNotEmpty()) {
            val s = plain.toString()
            val base = inlineSpan(bold, italic, strike, underline)
            val hl = highlight?.trim()
            if (hl.isNullOrEmpty()) {
                out.withStyle(base) { append(s) }
            } else {
                val lower = s.lowercase()
                val hlLower = hl.lowercase()
                var idx = 0
                while (idx < s.length) {
                    val found = lower.indexOf(hlLower, idx)
                    if (found < 0) {
                        out.withStyle(base) { append(s.substring(idx)) }
                        break
                    }
                    if (found > idx) {
                        out.withStyle(base) { append(s.substring(idx, found)) }
                    }
                    out.withStyle(
                        base.copy(
                            background = highlightBg,
                            color = highlightColor,
                        ),
                    ) { append(s.substring(found, found + hlLower.length)) }
                    idx = found + hlLower.length
                }
            }
            plain.clear()
        }
    }

    var i = 0
    val n = text.length
    while (i < n) {
        when {
            // 图片 ![说明](路径)
            text.startsWith("![", i) -> {
                val mid = text.indexOf("](", i + 2)
                val end = if (mid > i + 2) text.indexOf(')', mid + 2) else -1
                if (mid > i + 2 && end > mid + 2) {
                    flush()
                    i = end + 1
                } else {
                    plain.append(text[i])
                    i++
                }
            }
            // 行内代码
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    flush()
                    out.withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBg,
                            color = codeColor,
                            fontSize = 0.9.em,
                        ),
                    ) { append(text.substring(i + 1, end)) }
                    i = end + 1
                } else {
                    plain.append(text[i])
                    i++
                }
            }
            // 加粗
            text.startsWith("**", i) || text.startsWith("__", i) -> {
                val tok = text.substring(i, i + 2)
                val end = text.indexOf(tok, i + 2)
                if (end > i + 2) {
                    flush()
                    appendInline(out, text.substring(i + 2, end), codeBg, codeColor, linkColor, highlight, highlightBg, highlightColor, markBg, markColors, bold = true, italic = italic, strike = strike, underline = underline)
                    i = end + 2
                } else {
                    plain.append(text[i])
                    i++
                }
            }
            // 高亮 ==文字== / =={yellow}文字==
            text.startsWith("==", i) -> {
                val end = text.indexOf("==", i + 2)
                if (end > i + 2) {
                    flush()
                    var contentStart = i + 2
                    var background = markBg
                    val inner = text.substring(i + 2, end)
                    if (inner.startsWith("{")) {
                        val closeBrace = inner.indexOf('}')
                        if (closeBrace > 1) {
                            val token = inner.substring(1, closeBrace)
                            val color = markColors[token]
                            if (color != null) {
                                contentStart = i + 2 + closeBrace + 1
                                background = color
                            }
                        }
                    }
                    out.withStyle(SpanStyle(background = background)) {
                        appendInline(
                            out, text.substring(contentStart, end), codeBg, codeColor, linkColor,
                            highlight, highlightBg, highlightColor, markBg, markColors,
                            bold = bold, italic = italic, strike = strike, underline = underline,
                        )
                    }
                    i = end + 2
                } else {
                    plain.append(text[i])
                    i++
                }
            }
            // 删除线
            text.startsWith("~~", i) -> {
                val end = text.indexOf("~~", i + 2)
                if (end > i + 2) {
                    flush()
                    appendInline(out, text.substring(i + 2, end), codeBg, codeColor, linkColor, highlight, highlightBg, highlightColor, markBg, markColors, bold = bold, italic = italic, strike = true, underline = underline)
                    i = end + 2
                } else {
                    plain.append(text[i])
                    i++
                }
            }
            // 下划线 ++文字++
            text.startsWith("++", i) -> {
                val end = text.indexOf("++", i + 2)
                if (end > i + 2) {
                    flush()
                    appendInline(out, text.substring(i + 2, end), codeBg, codeColor, linkColor, highlight, highlightBg, highlightColor, markBg, markColors, bold = bold, italic = italic, strike = strike, underline = true)
                    i = end + 2
                } else {
                    plain.append(text[i])
                    i++
                }
            }
            // 斜体
            text[i] == '*' || text[i] == '_' -> {
                val end = text.indexOf(text[i], i + 1)
                if (end > i + 1) {
                    flush()
                    appendInline(out, text.substring(i + 1, end), codeBg, codeColor, linkColor, highlight, highlightBg, highlightColor, markBg, markColors, bold = bold, italic = true, strike = strike, underline = underline)
                    i = end + 1
                } else {
                    plain.append(text[i])
                    i++
                }
            }
            // 链接 [文字](地址)
            text[i] == '[' -> {
                val mid = text.indexOf("](", i)
                val end = if (mid > i + 1) text.indexOf(')', mid + 2) else -1
                if (mid > i + 1 && end > mid + 2) {
                    flush()
                    out.withStyle(
                        SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = if (bold) FontWeight.Bold else null,
                            fontStyle = if (italic) FontStyle.Italic else null,
                        ),
                    ) { append(text.substring(i + 1, mid)) }
                    i = end + 1
                } else {
                    plain.append(text[i])
                    i++
                }
            }

            else -> {
                plain.append(text[i])
                i++
            }
        }
    }
    flush()
}

/* ---------- 渲染 ---------- */

@Composable
private fun MdInlineText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    forceBold: Boolean = false,
    highlight: String? = null,
    selectable: Boolean = false,
) {
    val cs = MochiTheme.colorScheme
    val codeBg = cs.onSurface.copy(alpha = 0.08f)
    val highlightBg = cs.primary
    val highlightColor = cs.onPrimary
    val markBg = cs.primaryContainer
    val markColors = remember(cs.isDark) {
        MarkdownHighlights.options.mapNotNull { (token, _) ->
            if (token.isEmpty()) null else token to MarkdownHighlights.background(token, cs.isDark)
        }.toMap()
    }
    val annotated = remember(text, codeBg, color, highlight, highlightBg, highlightColor, markBg, markColors) {
        buildAnnotatedString {
            appendInline(
                out = this,
                text = text,
                codeBg = codeBg,
                codeColor = color,
                linkColor = cs.primary,
                highlight = highlight,
                highlightBg = highlightBg,
                highlightColor = highlightColor,
                markBg = markBg,
                markColors = markColors,
                bold = forceBold,
            )
        }
    }
    if (selectable) {
        SelectionContainer(modifier = modifier) {
            BasicText(
                text = annotated,
                style = style.copy(color = color),
            )
        }
    } else {
        BasicText(
            text = annotated,
            modifier = modifier,
            style = style.copy(color = color),
        )
    }
}

@Composable
fun MarkdownView(
    markdown: String,
    modifier: Modifier = Modifier,
    highlight: String? = null,
    fontSize: Float = NoteFontSizes.DEFAULT_SP.toFloat(),
    onVoiceAction: ((VoiceNoteAction, String) -> Unit)? = null,
    onTaskToggle: ((Int) -> Unit)? = null,
    onTaskMenu: ((Int) -> List<MochiItem>)? = null,
    selectable: Boolean = false,
) {
    val blocks = remember(markdown) { parseBlocks(markdown) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        blocks.forEach { block ->
            MdBlockContent(
                block = block,
                highlight = highlight,
                fontSize = fontSize,
                onTaskToggle = onTaskToggle,
                onTaskMenu = onTaskMenu,
                onVoiceAction = onVoiceAction,
                selectable = selectable,
            )
        }
    }
}

/** 单个 Markdown 块的内容（标题 / 段落 / 代码 / 引用 / 列表 / 表格 / 分割线），阅读视图整页懒加载复用它。 */
@Composable
internal fun MdBlockContent(
    block: MdBlock,
    highlight: String?,
    onMindMapChange: ((oldOutline: String, newOutline: String) -> Unit)? = null,
    onTableEdit: ((tableSource: String) -> Unit)? = null,
    fontSize: Float = NoteFontSizes.DEFAULT_SP.toFloat(),
    onTaskToggle: ((line: Int) -> Unit)? = null,
    onTaskMenu: ((line: Int) -> List<MochiItem>)? = null,
    onVoiceAction: ((VoiceNoteAction, String) -> Unit)? = null,
    selectable: Boolean = false,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val codeBg = cs.onSurface.copy(alpha = 0.07f)
    val dividerColor = cs.onSurfaceVariant.copy(alpha = 0.3f)
    // 待办用 Mochi 勾选圈的动画/触感/无障碍语义，但把对勾设成透明：
    // 未完成是空心圈，完成后就是一颗实心点；深浅色都跟主题前景对比。
    val taskColors = MochiCheckboxDefaults.colors(
        checked = cs.primary,
        checkmark = Color.Transparent,
        ring = cs.onSurfaceVariant,
    )

            when (block) {
                is MdBlock.Heading -> MdInlineText(
                    text = block.text,
                    style = when (block.level) {
                        1 -> ts.headlineLarge
                        2 -> ts.headlineMedium
                        3 -> ts.headlineSmall
                        4 -> ts.titleLarge
                        5 -> ts.titleMedium
                        else -> ts.titleSmall
                    },
                    color = cs.onSurface,
                    forceBold = block.level >= 3,
                    highlight = highlight,
                    modifier = Modifier.padding(top = if (block.level <= 2) 10.dp else 6.dp),
                    selectable = selectable,
                )

                is MdBlock.Para -> {
                    val img = IMAGE_LINE.matchEntire(block.text.trim())
                    val file = if (img == null) FILE_LINE.matchEntire(block.text.trim()) else null
                    val voice = if (img == null && file == null) {
                        VOICE_LINK_LINE.matchEntire(block.text.trim())
                    } else {
                        null
                    }
                    when {
                        img != null -> AttachmentImage(img.groupValues[1])
                        file != null -> AttachmentFileRow(file.groupValues[1], file.groupValues[2])
                        voice != null -> VoiceNoteCard(
                            relPath = voice.groupValues[1],
                            onAction = onVoiceAction,
                        )
                        else -> MdInlineText(
                            text = block.text,
                            style = ts.body.copy(lineHeight = 24.sp, fontSize = fontSize.sp),
                            color = cs.onSurface,
                            highlight = highlight,
                            selectable = selectable,
                        )
                    }
                }

                is MdBlock.Code -> Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(codeBg)
                        .padding(12.dp),
                ) {
                    val codeContent: @Composable () -> Unit = {
                        BasicText(
                            text = block.code,
                            style = ts.body.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = cs.onSurface),
                        )
                    }
                    if (selectable) SelectionContainer { codeContent() } else codeContent()
                }

                is MdBlock.MindMap -> MindMapView(
                    text = block.outline,
                    modifier = Modifier.fillMaxWidth(),
                    editable = onMindMapChange != null,
                    onChange = { new -> onMindMapChange?.invoke(block.outline, new) },
                )

                is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(
                        Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(cs.onSurfaceVariant.copy(alpha = 0.5f)),
                    )
                    Spacer(Modifier.width(10.dp))
                    MdInlineText(
                        text = block.text,
                        style = ts.body.copy(fontSize = fontSize.sp),
                        color = cs.onSurfaceVariant,
                        highlight = highlight,
                        modifier = Modifier.weight(1f),
                        selectable = selectable,
                    )
                }

                is MdBlock.ListBlock -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val guideColor = cs.onSurfaceVariant.copy(alpha = 0.22f)
                    val progressByLine = buildMap {
                        block.items.forEachIndexed { index, parent ->
                            if (parent.checked == null || parent.line < 0) return@forEachIndexed
                            var total = 0
                            var done = 0
                            for (j in index + 1 until block.items.size) {
                                val child = block.items[j]
                                if (child.indent <= parent.indent) break
                                val childChecked = child.checked
                                if (childChecked != null && child.indent == parent.indent + 2) {
                                    total++
                                    if (childChecked) done++
                                }
                            }
                            if (total > 0) put(parent.line, done to total)
                        }
                    }
                    block.items.forEach { item ->
                        val child = item.indent > 0
                        val checked = item.checked
                        val rowContent: @Composable () -> Unit = {
                            Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (child) {
                                        Modifier.drawBehind {
                                            val x = ((item.indent - 1) * 14 + 7).dp.toPx()
                                            drawLine(
                                                color = guideColor,
                                                start = Offset(x, -2.dp.toPx()),
                                                end = Offset(x, size.height + 2.dp.toPx()),
                                                strokeWidth = 1.dp.toPx(),
                                            )
                                        }
                                    } else {
                                        Modifier
                                    },
                                ),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Spacer(Modifier.width((item.indent * 14).dp))
                            if (checked != null) {
                                val canToggle = onTaskToggle != null && item.line >= 0
                                val onCheckedChange: ((Boolean) -> Unit)? = if (canToggle) {
                                    { onTaskToggle?.invoke(item.line) }
                                } else {
                                    null
                                }
                                MochiCheckbox(
                                    checked = checked,
                                    onCheckedChange = onCheckedChange,
                                    modifier = Modifier
                                        .padding(top = if (child) 3.dp else 2.dp)
                                        .size(if (child) 16.dp else 20.dp),
                                    colors = taskColors,
                                )
                            } else {
                                BasicText(
                                    text = item.marker,
                                    style = ts.body.copy(color = cs.onSurfaceVariant),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            MdInlineText(
                                text = item.text,
                                style = ts.body.copy(fontSize = fontSize.sp),
                                color = if (item.checked == true) cs.onSurfaceVariant else cs.onSurface,
                                highlight = highlight,
                                modifier = Modifier.weight(1f),
                                selectable = selectable && checked == null,
                            )
                            val progress = progressByLine[item.line]
                            if (progress != null) {
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "${progress.first}/${progress.second}",
                                    style = ts.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                        }
                        val menuItems = if (checked != null && onTaskMenu != null && item.line >= 0) {
                            onTaskMenu(item.line)
                        } else {
                            null
                        }
                        if (menuItems != null && menuItems.isNotEmpty()) {
                            MochiContextMenu(items = menuItems, blurBackdrop = false) {
                                rowContent()
                            }
                        } else {
                            rowContent()
                        }
                    }
                }

                is MdBlock.Table -> Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(codeBg)
                        .then(
                            if (onTableEdit != null) {
                                Modifier.clickable { onTableEdit(block.source) }
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    val colCount = maxOf(block.header.size, block.rows.maxOfOrNull { it.size } ?: 0, 1)
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        for (c in 0 until colCount) {
                            MdInlineText(
                                text = block.header.getOrElse(c) { "" },
                                style = ts.subhead.copy(
                                    textAlign = block.aligns.getOrElse(c) { TableAlign.Left }.textAlign(),
                                ),
                                color = cs.onSurface,
                                forceBold = true,
                                highlight = highlight,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(dividerColor))
                    block.rows.forEach { row ->
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            for (c in 0 until colCount) {
                                MdInlineText(
                                    text = row.getOrElse(c) { "" },
                                    style = ts.subhead.copy(
                                        textAlign = block.aligns.getOrElse(c) { TableAlign.Left }.textAlign(),
                                    ),
                                    color = cs.onSurface,
                                    highlight = highlight,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                MdBlock.Hr -> Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .height(1.dp)
                        .background(dividerColor),
                )
            }
}

/**
 * 阅读模式的懒加载列表内容（放进 Mochi 标题脚手架的 LazyListScope）：
 * 标题 + 正文分块 + 底部扩展，滚动与顶栏渐变模糊由脚手架统一提供。
 */
internal fun LazyListScope.MarkdownReaderItems(
    blocks: List<MdBlock>,
    highlight: String?,
    topTitle: (@Composable () -> Unit)? = null,
    bottomContent: (@Composable () -> Unit)? = null,
    onMindMapChange: ((oldOutline: String, newOutline: String) -> Unit)? = null,
    onTableEdit: ((tableSource: String) -> Unit)? = null,
    fontSize: Float = NoteFontSizes.DEFAULT_SP.toFloat(),
    onTaskToggle: ((line: Int) -> Unit)? = null,
    onTaskMenu: ((line: Int) -> List<MochiItem>)? = null,
    onVoiceAction: ((VoiceNoteAction, String) -> Unit)? = null,
    selectable: Boolean = false,
) {
    if (topTitle != null) {
        item(key = "title", contentType = "title") {
            topTitle()
        }
    }
    items(
        count = blocks.size,
        key = { it },
        contentType = { blocks[it]::class },
    ) { index ->
        MdBlockContent(
            block = blocks[index],
            highlight = highlight,
            onMindMapChange = onMindMapChange,
            onTableEdit = onTableEdit,
            fontSize = fontSize,
            onTaskToggle = onTaskToggle,
            onTaskMenu = onTaskMenu,
            onVoiceAction = onVoiceAction,
            selectable = selectable,
        )
    }
    if (bottomContent != null) {
        item(key = "bottom-content", contentType = "content") {
            bottomContent()
        }
    }
}

/** 普通文本带关键词高亮（用于标题等非 Markdown 场景），高亮背景用主题反色。 */
@Composable
fun HighlightedText(
    text: String,
    style: TextStyle,
    color: Color,
    highlight: String?,
    modifier: Modifier = Modifier,
) {
    MdInlineText(
        text = text,
        style = style,
        color = color,
        modifier = modifier,
        highlight = highlight,
    )
}

/** 阅读模式里的图片附件：按相对路径在笔记目录找文件，解码后按宽度撑满显示，点一下用系统看图打开。 */
@Composable
private fun AttachmentImage(relPath: String) {
    val context = LocalContext.current
    val resolvedUri = remember(relPath) { NoteRepository.resolvePath(context, relPath) }
    val bmp = remember(resolvedUri) {
        if (resolvedUri == null) {
            null
        } else {
            runCatching {
                context.contentResolver.openInputStream(android.net.Uri.parse(resolvedUri))?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
    }
    val open: () -> Unit = {
        val uri = resolvedUri
        if (uri != null) {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW).apply {
                        data = android.net.Uri.parse(uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    },
                )
            }
        }
    }
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "图片",
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxWidth()
                .clip(MochiRoundedRectangle(12.dp))
                .clickable(onClick = open),
        )
    } else {
        // 找不到 / 解码失败：退化成可点开的附件卡，至少还能打开原文件
        AttachmentFileRow(relPath.substringAfterLast('/'), relPath)
    }
}

/** 阅读模式里的文件附件：图标 + 文件名，点一下调系统应用打开。 */
@Composable
private fun AttachmentFileRow(name: String, relPath: String) {
    val context = LocalContext.current
    val cs = MochiTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MochiRoundedRectangle(10.dp))
            .background(cs.onSurface.copy(alpha = 0.06f))
            .clickable {
                val uri = NoteRepository.resolvePath(context, relPath) ?: return@clickable
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW).apply {
                            data = android.net.Uri.parse(uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        },
                    )
                }
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MochiLucideIcon("file-text", size = 18.dp, tint = cs.onSurfaceVariant)
        MdInlineText(
            text = name,
            style = MochiTheme.textStyles.body,
            color = cs.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
