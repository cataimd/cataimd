package com.catnote.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiCheckboxDefaults
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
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

/** 列表可视化编辑器：点「列表」分类里的任意类型后进入，创建 / 编辑列表项，完成写回 Markdown。 */
@Composable
internal fun ListComposer(
    kind: ListKind,
    onCancel: () -> Unit,
    onDone: (String) -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    var items by remember(kind) { mutableStateOf(listOf(ItemDraft(0, "", false))) }

    Column(
        Modifier
            .fillMaxSize()
            .background(MochiDefaults.groupedBackground()),
    ) {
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (items.isEmpty()) {
                Text(
                    "还没有列表项，点下方「添加列表项」开始创建",
                    style = ts.subhead,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            items.forEachIndexed { index, item ->
                key(index) {
                    ListItemRow(
                        kind = kind,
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
            MochiButton(
                onClick = { items = items + ItemDraft(0, "", false) },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                MochiLucideIcon("plus", size = 18.dp)
                Spacer(Modifier.width(6.dp))
                Text("添加列表项")
            }
        }
    }
}

@Composable
private fun ListItemRow(
    kind: ListKind,
    item: ItemDraft,
    onChange: (String) -> Unit,
    onToggle: () -> Unit,
    onAddChild: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val isTodo = kind == ListKind.Todo || kind == ListKind.OrderedTodo
    val taskColors = MochiCheckboxDefaults.colors(
        checked = cs.primary,
        checkmark = Color.Transparent,
        ring = cs.onSurfaceVariant,
    )
    Row(
        Modifier
            .fillMaxWidth()
            .background(cs.onSurface.copy(alpha = 0.04f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width((item.indent * 14).dp))
        if (isTodo) {
            MochiCheckbox(
                checked = item.checked,
                onCheckedChange = { onToggle() },
                modifier = Modifier.size(20.dp),
                colors = taskColors,
            )
        } else {
            Text(
                if (kind == ListKind.Ordered) "1." else "-",
                style = ts.body.copy(color = cs.onSurfaceVariant),
            )
        }
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = item.text,
            onValueChange = onChange,
            textStyle = ts.body.copy(color = if (item.checked) cs.onSurfaceVariant else cs.onSurface),
            cursorBrush = SolidColor(cs.primary),
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp),
        )
        MochiBarIconButton(onClick = onAddChild) {
            MochiLucideIcon("list-plus", size = 18.dp, contentDescription = "添加子项")
        }
        MochiBarIconButton(onClick = onDelete) {
            MochiLucideIcon("trash", size = 18.dp, contentDescription = "删除")
        }
    }
}
