package com.catnote.notes

/** 一行 Markdown 待办。indent 是行首空白字符数；只有 [-*+] 加 [ ]/[x] 的行才算。 */
internal data class MarkdownTask(
    val line: Int,
    val indent: Int,
    val marker: String,
    val checked: Boolean,
    val text: String,
)

/**
 * 子待办仍然写回 Markdown 本身：父项下插入 "  - [ ]" 这样的缩进行，不新增数据库。
 * 第一版限制为两层：只有顶层待办能添加子项 / 被 AI 拆解；移动目标也限制在顶层待办。
 * 移动和删除会带走整棵子树；时间线、缩进、旁边的普通文字原样保留。
 */
internal object SubtaskMarkdown {
    private val TASK_RE = Regex("""^([ \t]*)([-*+])\s+\[([ xX])]\s*(.*)$""")

    fun tasks(markdown: String): List<MarkdownTask> {
        val out = mutableListOf<MarkdownTask>()
        var fence = false
        markdown.split('\n').forEachIndexed { i, line ->
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```")) {
                fence = !fence
                return@forEachIndexed
            }
            if (fence) return@forEachIndexed
            val m = TASK_RE.find(line) ?: return@forEachIndexed
            out += MarkdownTask(
                line = i,
                indent = m.groupValues[1].length,
                marker = m.groupValues[2],
                checked = m.groupValues[3].equals("x", ignoreCase = true),
                text = m.groupValues[4].trim(),
            )
        }
        return out
    }

    fun find(markdown: String, line: Int): MarkdownTask? = tasks(markdown).firstOrNull { it.line == line }

    private fun leading(line: String): Int = line.takeWhile { it == ' ' || it == '\t' }.length

    private fun reindent(line: String, delta: Int): String {
        if (line.isBlank()) return ""
        val newIndent = (leading(line) + delta).coerceAtLeast(0)
        return " ".repeat(newIndent) + line.trimStart()
    }

    /** 从 task 的下一行开始，一直吃到第一个缩进不大于 parent 的非空行（不含）。 */
    private fun subtreeEnd(lines: List<String>, startLine: Int, indent: Int): Int {
        var i = startLine + 1
        while (i < lines.size) {
            val line = lines[i]
            if (line.isBlank()) break
            if (leading(line) <= indent) break
            i++
        }
        return i
    }

    private fun addChildren(markdown: String, parentLine: Int, children: List<String>): String? {
        val parent = find(markdown, parentLine) ?: return null
        if (parent.indent > 0) return null
        val clean = children.map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) return null
        val lines = markdown.split('\n').toMutableList()
        val end = subtreeEnd(lines, parentLine, parent.indent)
        val indent = " ".repeat(parent.indent + 2)
        lines.addAll(end, clean.map { "$indent- [ ] $it" })
        return lines.joinToString("\n")
    }

    fun insertChildren(markdown: String, parentLine: Int, children: List<String>): String? =
        addChildren(markdown, parentLine, children)

    /** 弹窗添加子待办用：返回新 Markdown 和「新子待办文字末尾」的光标位置。 */
    fun addChildWithCursor(markdown: String, parentLine: Int, childText: String): Pair<String, Int>? {
        val parent = find(markdown, parentLine) ?: return null
        if (parent.indent > 0) return null
        val clean = childText.trim()
        if (clean.isEmpty()) return null
        val lines = markdown.split('\n').toMutableList()
        val end = subtreeEnd(lines, parentLine, parent.indent)
        val indent = " ".repeat(parent.indent + 2)
        val childLine = "$indent- [ ] $clean"
        lines.add(end, childLine)
        val newMd = lines.joinToString("\n")
        val prefix = if (end == 0) "" else lines.subList(0, end).joinToString("\n") + "\n"
        val cursor = prefix.length + childLine.length
        return newMd to cursor
    }

    /** 点勾选圈：只翻转该行的 [ ] / [x]，不改其他内容。 */
    fun toggleTask(markdown: String, line: Int): String? {
        val lines = markdown.split('\n').toMutableList()
        if (line !in lines.indices) return null
        val m = TASK_RE.find(lines[line]) ?: return null
        val next = if (m.groupValues[3].equals("x", ignoreCase = true)) " " else "x"
        lines[line] = m.groupValues[1] + m.groupValues[2] + " [" + next + "] " + m.groupValues[4]
        return lines.joinToString("\n")
    }

    fun removeTask(markdown: String, line: Int): String? {
        val task = find(markdown, line) ?: return null
        val lines = markdown.split('\n').toMutableList()
        val end = subtreeEnd(lines, line, task.indent)
        if (line !in 0 until end) return null
        repeat(end - line) { lines.removeAt(line) }
        return lines.joinToString("\n")
    }

    /** 可移动目标：只列顶层待办（不能移到自己的子树里，也不会生成第三层）。 */
    fun moveTargets(markdown: String, sourceLine: Int): List<MarkdownTask> {
        val source = find(markdown, sourceLine) ?: return emptyList()
        val lines = markdown.split('\n')
        val end = subtreeEnd(lines, sourceLine, source.indent)
        return tasks(markdown).filter {
            it.indent == 0 && it.line != sourceLine && it.line !in (sourceLine + 1 until end)
        }
    }

    /** 移动到另一个顶层待办下面。targetLine 为 null 表示提升为顶层。 */
    fun moveTask(markdown: String, sourceLine: Int, targetLine: Int?): String? {
        val tasks = tasks(markdown)
        val source = tasks.firstOrNull { it.line == sourceLine } ?: return null
        val lines = markdown.split('\n').toMutableList()
        val end = subtreeEnd(lines, sourceLine, source.indent)
        if (end <= sourceLine) return null
        val block = lines.subList(sourceLine, end).toList()

        if (targetLine == null) {
            // 提升为顶层：先找到原来的父待办，把子树放到父待办整棵子树之后。
            if (source.indent == 0) return null
            val parent = tasks.lastOrNull { it.line < sourceLine && it.indent < source.indent } ?: return null
            lines.subList(sourceLine, end).clear()
            val parentEnd = subtreeEnd(lines, parent.line, parent.indent).coerceAtMost(lines.size)
            lines.addAll(parentEnd, block.map { reindent(it, -source.indent) })
            return lines.joinToString("\n")
        }

        val target = tasks.firstOrNull { it.line == targetLine } ?: return null
        if (target.line in sourceLine until end) return null
        if (target.indent != 0) return null
        val targetAfterRemoval = if (target.line >= end) target.line - (end - sourceLine) else target.line
        lines.subList(sourceLine, end).clear()
        val targetEnd = subtreeEnd(lines, targetAfterRemoval, 0).coerceAtMost(lines.size)
        val delta = 2 - source.indent
        lines.addAll(targetEnd, block.map { reindent(it, delta) })
        return lines.joinToString("\n")
    }
}
