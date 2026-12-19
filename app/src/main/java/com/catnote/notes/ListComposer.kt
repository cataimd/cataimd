package com.catnote.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiCheckboxDefaults
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/** 列表编辑器支持的四种类型。 */
internal enum class ListKind(val label: String) {
    Bullet("无序列表"),
    Ordered("有序列表"),
    Todo("待办"),
    OrderedTodo("有序待办"),
}

private data class ItemDraft(val indent: Int, val text: String, val checked: Boolean)

private fun serializeList(kind: ListKind, items: List<ItemDraft>): String {
    return items.filter { it.text.isNotBlank() }.joinToString("\n") { item ->
        val indent = "  ".repeat(item.indent)
        when (kind) {
            ListKind.Bullet -> "$indent- ${item.text}"
            ListKind.Ordered -> "${indent}1. ${item.text}"
            ListKind.Todo -> "$indent- ${if (item.checked) "[x]" else "[ ]"} ${item.text}"
            ListKind.OrderedTodo -> "${indent}1. ${if (item.checked) "[x]" else "[ ]"} ${item.text}"
        }
    }
}

/**
 * 列表可视化编辑器：点「列表」分类里的任意类型后进入，创建 / 编辑列表项，完成写回 Markdown。
 * 界面全部使用 Mochi 组件：分组背景、Mochi 标题栏、Mochi 输入框、Mochi 复选框、Mochi 图标按钮与 Mochi 列表行。
 */
@Composable
internal fun ListComposer(
    kind: ListKind,
    onCancel: () -> Unit,
    onDone: (String) -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    var items by remember(kind) { mutableStateOf(listOf(ItemDraft(0, "", false))) }

    Box(
        Modifier
            .fillMaxSize()
            .background(MochiDefaults.groupedBackground()),
    ) {
        Column(Modifier.fillMaxSize()) {
            MochiTitleBar(
                title = kind.label,
                navigationIcon = { MochiBackButton(onClick = onCancel) },
                actions = {
                    MochiBarIconButton(onClick = { onDone(serializeList(kind, items)) }) {
                        MochiLucideIcon("check", size = 22.dp, contentDescription = "完成")
                    }
                },
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (items.isEmpty()) {
                    Text(
                        "还没有列表项，点下方「添加列表项」开始创建",
                        style = ts.subhead,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                    )
                }
                items.forEachIndexed { index, item ->
                    key(index) {
                        ListItemRow(
                            kind = kind,
                            index = index,
                            item = item,
                            onChange = { new ->
                                items = items.toMutableList().also { list -> list[index] = item.copy(text = new) }
                            },
                            onToggle = {
                                items = items.toMutableList().also { list -> list[index] = item.copy(checked = !item.checked) }
                            },
                            onAddChild = {
                                items = items.toMutableList().also { list ->
                                    list.add(index + 1, ItemDraft(item.indent + 1, "", false))
                                }
                            },
                            onDelete = {
                                items = items.toMutableList().also { list -> list.removeAt(index) }
                            },
                        )
                    }
                }
                MochiListSection(modifier = Modifier.padding(top = 6.dp)) {
                    MochiListRow(
                        title = "添加列表项",
                        leading = { MochiLucideIcon("plus") },
                        onClick = { items = items + ItemDraft(0, "", false) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ListItemRow(
    kind: ListKind,
    index: Int,
    item: ItemDraft,
    onChange: (String) -> Unit,
    onToggle: () -> Unit,
    onAddChild: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val taskColors = MochiCheckboxDefaults.colors(
        checked = cs.primary,
        checkmark = Color.Transparent,
        ring = cs.onSurfaceVariant,
    )
    val deleteColors = MochiButtonDefaults.colors(MochiButtonStyle.Tonal).let {
        it.copy(content = cs.error)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = (item.indent * 22).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 行首标记：无序是圆点，有序是编号，待办是 Mochi 勾选圈，有序待办是编号 + 勾选圈
        when (kind) {
            ListKind.Bullet -> MarkerText("•")
            ListKind.Ordered -> MarkerText("${index + 1}.")
            ListKind.Todo -> Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                MochiCheckbox(
                    checked = item.checked,
                    onCheckedChange = { onToggle() },
                    modifier = Modifier.size(22.dp),
                    colors = taskColors,
                )
            }
            ListKind.OrderedTodo -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${index + 1}.",
                    style = ts.footnote.copy(textAlign = TextAlign.Center),
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.width(20.dp),
                )
                Spacer(Modifier.width(4.dp))
                MochiCheckbox(
                    checked = item.checked,
                    onCheckedChange = { onToggle() },
                    modifier = Modifier.size(22.dp),
                    colors = taskColors,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        MochiTextField(
            value = item.text,
            onValueChange = onChange,
            modifier = Modifier.weight(1f),
            placeholder = "输入内容…",
            singleLine = true,
            clearButton = true,
            textStyle = ts.body.copy(
                color = if (item.checked) cs.onSurfaceVariant else cs.onSurface,
                textDecoration = if (item.checked) TextDecoration.LineThrough else null,
            ),
        )
        Spacer(Modifier.width(4.dp))
        MochiIconButton(
            onClick = onAddChild,
            size = MochiButtonDefaults.IconSizeSmall,
            style = MochiButtonStyle.Tonal,
        ) {
            MochiLucideIcon("list-plus", size = MochiButtonDefaults.IconGlyphSmall, contentDescription = "添加子项")
        }
        Spacer(Modifier.width(2.dp))
        MochiIconButton(
            onClick = onDelete,
            size = MochiButtonDefaults.IconSizeSmall,
            style = MochiButtonStyle.Tonal,
            colors = deleteColors,
        ) {
            MochiLucideIcon("trash", size = MochiButtonDefaults.IconGlyphSmall, contentDescription = "删除")
        }
    }
}

@Composable
private fun MarkerText(text: String) {
    Text(
        text,
        style = MochiTheme.textStyles.subhead.copy(textAlign = TextAlign.Center),
        color = MochiTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.width(24.dp),
    )
}