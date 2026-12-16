package com.catnote.notes

/**
 * 标准 Markdown 表格的可视化编辑。
 *
 * 底层永远是标准 Markdown 表格（`| a | b |` + `| :--- | ---: |` 对齐分隔行），
 * 不引入任何私有语法。编辑器里像 Excel 一样点格子输入、增删行列、设置对齐，
 * 完成后再把标准 Markdown 写回正文；阅读视图把 Markdown 表格原样渲染出来，
 * 两边来回切换内容保持一致。
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogTextField
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.theme.MochiTheme

/** 一列的横向对齐，序列化成标准 Markdown 分隔行里的冒号位置。 */
enum class TableAlign {
    Left, Center, Right
}

internal fun TableAlign.textAlign(): TextAlign = when (this) {
    TableAlign.Left -> TextAlign.Left
    TableAlign.Center -> TextAlign.Center
    TableAlign.Right -> TextAlign.Right
}

internal fun TableAlign.separator(): String = when (this) {
    TableAlign.Left -> ":---"
    TableAlign.Center -> ":---:"
    TableAlign.Right -> "---:"
}

/** 一个单元格：文字用普通字段保存，单元格组件内部再挂一份可观察状态，保证增删行列后不丢字。 */
private class TableCell(var text: String)

/** 表格模型：rows[0] 是表头，其余是数据行；aligns 按列存对齐。 */
private class TableModel {
    val rows = mutableListOf<MutableList<TableCell>>()
    val aligns = mutableListOf<TableAlign>()

    val colCount: Int
        get() = maxOf(aligns.size, rows.maxOfOrNull { it.size } ?: 0, 1)

    val rowCount: Int get() = rows.size
}

/** 把标准 Markdown 表格解析成模型；不是表格时返回 null。 */
private fun parseTableMarkdown(md: String): TableModel? {
    val lines = md.trim().split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.size < 2) return null
    val headerLine = lines[0]
    val sepLine = lines[1]
    if (!headerLine.contains('|') || !isTableSeparator(sepLine)) return null

    val header = splitTableCells(headerLine)
    if (header.isEmpty()) return null
    val aligns = parseTableAligns(sepLine)
    while (aligns.size < header.size) aligns.add(TableAlign.Left)

    val model = TableModel()
    model.aligns.addAll(aligns)
    model.rows.add(header.map { TableCell(it) }.toMutableList())
    for (i in 2 until lines.size) {
        val line = lines[i]
        if (!line.contains('|')) break
        val cells = splitTableCells(line)
        while (cells.size < model.colCount) cells.add("")
        model.rows.add(cells.map { TableCell(it) }.toMutableList())
    }
    // 对齐数组长度与列数一致
    while (model.aligns.size < model.colCount) model.aligns.add(TableAlign.Left)
    return model
}

private fun isTableSeparator(line: String): Boolean {
    val s = line.replace("|", "").replace(" ", "").replace("\t", "").trim()
    return s.isNotEmpty() && s.all { it == '-' || it == ':' }
}

private fun splitTableCells(line: String): MutableList<String> {
    var s = line.trim()
    if (s.startsWith("|")) s = s.drop(1)
    if (s.endsWith("|")) s = s.dropLast(1)
    return s.split('|').map { it.trim() }.toMutableList()
}

private fun parseTableAligns(sepLine: String): MutableList<TableAlign> {
    val cells = splitTableCells(sepLine)
    return cells.map { c ->
        val left = c.startsWith(":")
        val right = c.endsWith(":")
        when {
            left && right -> TableAlign.Center
            right -> TableAlign.Right
            else -> TableAlign.Left
        }
    }.toMutableList()
}

/** 从标准 Markdown 分隔行解析每列对齐（阅读视图渲染表格时复用）。 */
internal fun parseTableAlignment(sepLine: String): List<TableAlign> = parseTableAligns(sepLine)

/** 新建一个 rows 行、cols 列的空白表格。 */
internal fun newTableMarkdown(rows: Int, cols: Int): String {
    val r = rows.coerceIn(1, 20)
    val c = cols.coerceIn(1, 12)
    val header = List(c) { " " }.joinToString(" | ")
    val sep = List(c) { ":---" }.joinToString(" | ")
    val data = List(r) { List(c) { " " }.joinToString(" | ") }
    return (listOf(header, sep) + data).joinToString("\n") { "| $it |" }
}

/** 把模型序列化回标准 Markdown 表格。 */
private fun serializeTableMarkdown(model: TableModel): String {
    val colCount = model.colCount
    val sb = StringBuilder()
    fun rowOf(cells: List<String>): String {
        val padded = (cells + List(colCount - cells.size) { "" }).take(colCount)
        return "| " + padded.joinToString(" | ") + " |"
    }
    sb.appendLine(rowOf(model.rows.firstOrNull()?.map { it.text } ?: emptyList()))
    sb.appendLine(
        "| " + (0 until colCount).joinToString(" | ") {
            (model.aligns.getOrElse(it) { TableAlign.Left }).separator()
        } + " |",
    )
    for (i in 1 until model.rows.size) {
        sb.appendLine(rowOf(model.rows[i].map { it.text }))
    }
    return sb.toString().trimEnd()
}

/** 新建一个默认 2 行 2 列的空白表格 Markdown。 */
internal fun defaultTableMarkdown(): String = newTableMarkdown(2, 2)

/** 解析兜底：任何情况下都给出一个可用的 2x2 空表模型，绝不返回空。 */
private fun blankTableModel(): TableModel = TableModel().apply {
    aligns += listOf(TableAlign.Left, TableAlign.Left)
    rows += mutableListOf(TableCell(""), TableCell(""))
    rows += mutableListOf(TableCell(""), TableCell(""))
}

/**
 * 表格可视化编辑器：点格子输入文字，长按列头设置对齐 / 增删列，长按行首图标增删行。
 * 每次改动通过 [onChange] 把最新标准 Markdown 回传，外部只保存这份 Markdown。
 */
@Composable
fun TableEditor(
    text: String,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    // 模型只在编辑器打开时解析一次：之后每次文字 / 结构改动都通过 onChange 回传最新 Markdown，
    // 外部用那份 Markdown 驱动本组件的 text 参数，这里不能再用 text 作 key 重建模型，否则会清掉正在编辑的状态。
    val model = remember {
        parseTableMarkdown(text)
            ?: parseTableMarkdown(defaultTableMarkdown())
            ?: blankTableModel()
    }
    // 结构变化（增删行列）要重排；单元格文字由各自的状态驱动，不整表重组
    var layoutVersion by remember { mutableIntStateOf(0) }

    fun commit() {
        onChange(serializeTableMarkdown(model))
    }

    fun rebuild() {
        layoutVersion++
        commit()
    }

    // 编辑表头文字的对话框请求
    var editHeader by remember { mutableStateOf<Pair<Int, String>?>(null) }

    fun addColumn(at: Int) {
        val cols = model.colCount
        val idx = at.coerceIn(0, cols)
        model.rows.forEach { row ->
            while (row.size < cols) row.add(TableCell(""))
            row.add(idx, TableCell(""))
        }
        model.aligns.add(idx, TableAlign.Left)
        rebuild()
    }

    fun removeColumn(at: Int) {
        if (model.colCount <= 1) return
        model.rows.forEach { row ->
            if (at in row.indices) row.removeAt(at)
        }
        if (at in model.aligns.indices) model.aligns.removeAt(at)
        rebuild()
    }

    fun addRow(at: Int) {
        val cols = model.colCount
        val row = MutableList(cols) { TableCell("") }
        // 表头固定在第一行，数据行只能插到表头之后
        model.rows.add(at.coerceIn(1, model.rowCount), row)
        rebuild()
    }

    fun removeRow(at: Int) {
        // 至少留表头，且表头行不可删
        if (model.rowCount <= 1 || at <= 0 || at !in model.rows.indices) return
        model.rows.removeAt(at)
        rebuild()
    }

    fun setAlign(col: Int, align: TableAlign) {
        if (col !in model.aligns.indices) return
        model.aligns[col] = align
        rebuild()
    }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            "点格子直接输入；长按列头设置对齐或增删列；长按行首增删行",
            style = ts.footnote,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp),
        )

        val hScroll = rememberScrollState()
        Column(Modifier.horizontalScroll(hScroll)) {
            // 表头行：列头可点击改文字、长按弹列菜单
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 表头行左侧留一个和行首图标同宽的空位，保证列头对齐
                Spacer(Modifier.width(34.dp))
                for (c in 0 until model.colCount) {
                    val cell = model.rows[0].getOrElse(c) { TableCell("") }
                    val col = c
                    val menuItems = remember(col, layoutVersion) {
                        persistentListOf(
                            MochiItem(
                                "左对齐",
                                checked = model.aligns.getOrElse(col) { TableAlign.Left } == TableAlign.Left,
                                icon = { MochiLucideIcon("text-align-start", tint = it) },
                                onClick = { setAlign(col, TableAlign.Left) },
                            ),
                            MochiItem(
                                "居中",
                                checked = model.aligns.getOrElse(col) { TableAlign.Left } == TableAlign.Center,
                                icon = { MochiLucideIcon("text-align-center", tint = it) },
                                onClick = { setAlign(col, TableAlign.Center) },
                            ),
                            MochiItem(
                                "右对齐",
                                checked = model.aligns.getOrElse(col) { TableAlign.Left } == TableAlign.Right,
                                icon = { MochiLucideIcon("text-align-end", tint = it) },
                                onClick = { setAlign(col, TableAlign.Right) },
                            ),
                            MochiItem(
                                "左侧插入列",
                                divider = true,
                                icon = { MochiLucideIcon("columns-2", tint = it) },
                                onClick = { addColumn(col) },
                            ),
                            MochiItem(
                                "右侧插入列",
                                icon = { MochiLucideIcon("columns-2", tint = it) },
                                onClick = { addColumn(col + 1) },
                            ),
                            MochiItem(
                                "删除此列",
                                destructive = true,
                                divider = true,
                                icon = { MochiLucideIcon("trash", tint = it) },
                                onClick = { removeColumn(col) },
                            ),
                        )
                    }
                    MochiContextMenu(items = menuItems, blurBackdrop = false) {
                        Box(
                            Modifier
                                .width(104.dp)
                                .clickable { editHeader = col to cell.text }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(
                                cell.text.ifBlank { "列 ${col + 1}" },
                                style = ts.subhead.copy(fontWeight = FontWeight.Bold),
                                color = cs.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(cs.onSurface.copy(alpha = 0.15f)))

            // 数据行：行首图标长按弹行菜单，其余格子内联输入
            for (r in 1 until model.rows.size) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val row = r
                    val rowMenu = remember(row, layoutVersion) {
                        persistentListOf(
                            MochiItem(
                                "上方插入行",
                                icon = { MochiLucideIcon("rows-2", tint = it) },
                                onClick = { addRow(row) },
                            ),
                            MochiItem(
                                "下方插入行",
                                icon = { MochiLucideIcon("rows-2", tint = it) },
                                onClick = { addRow(row + 1) },
                            ),
                            MochiItem(
                                "删除此行",
                                destructive = true,
                                divider = true,
                                icon = { MochiLucideIcon("trash", tint = it) },
                                onClick = { removeRow(row) },
                            ),
                        )
                    }
                    MochiContextMenu(items = rowMenu, blurBackdrop = false) {
                        Box(
                            Modifier
                                .size(34.dp, 40.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            MochiLucideIcon("grip-vertical", size = 14.dp, tint = cs.onSurfaceVariant)
                        }
                    }
                    for (c in 0 until model.colCount) {
                        val cell = model.rows[r].getOrElse(c) { TableCell("") }
                        CellField(cell, model, c, ::commit)
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(cs.onSurface.copy(alpha = 0.08f)))
            }

            // 底部添加行
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { addRow(model.rowCount) }
                    .padding(horizontal = 44.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                MochiLucideIcon("plus", size = 16.dp, tint = cs.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text("添加一行", style = ts.subhead, color = cs.onSurfaceVariant)
            }
        }
    }

    if (editHeader != null) {
        val (col, original) = editHeader!!
        var input by remember(col, original) { mutableStateOf(original) }
        MochiDialog(
            visible = true,
            onDismissRequest = { editHeader = null },
            title = "编辑列标题",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("确定", MochiDialogActionRole.Primary) {
                    model.rows[0].getOrNull(col)?.text = input.trim()
                    editHeader = null
                    commit()
                },
            ),
        ) {
            MochiDialogTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = "列标题",
            )
        }
    }
}

/** 数据单元格：内部挂一份可观察文字状态，输入时只更新这一格，同时写回模型。 */
@Composable
private fun CellField(
    cell: TableCell,
    model: TableModel,
    col: Int,
    onCommit: () -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    var text by remember(cell) { mutableStateOf(cell.text) }
    val align = model.aligns.getOrElse(col) { TableAlign.Left }
    val style = remember(align) {
        ts.body.copy(color = cs.onSurface, textAlign = align.textAlign())
    }
    BasicTextField(
        value = text,
        onValueChange = {
            text = it
            cell.text = it
            onCommit()
        },
        textStyle = style,
        cursorBrush = SolidColor(cs.onSurface),
        singleLine = true,
        modifier = Modifier
            .width(104.dp)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    )
}
