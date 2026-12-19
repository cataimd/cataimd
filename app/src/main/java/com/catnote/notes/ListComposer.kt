package com.catnote.notes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

internal enum class ListKind(val label: String) {
    Bullet("无序列表"),
    Ordered("有序列表"),
    Todo("待办"),
}

internal data class ItemDraft(
    val indent: Int,
    val text: String,
    val checked: Boolean = false,
)

/**
 * 列表编辑器：一条白色卡片装下全部列表项，输入框不再铺灰底，操作图标缩到行尾。
 * 结构仍然是 Markdown 列表，返回的 onDone 字符串由 serializeList 生成。
 */
@Composable
internal fun ListComposer(
    kind: ListKind,
    onCancel: () -> Unit,
    onDone: (String) -> Unit,
) {
    var items by remember { mutableStateOf(listOf(ItemDraft(0, "", false))) }
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles

    BackHandler(onBack = onCancel)

    Column(
        Modifier
            .fillMaxSize()
            .background(MochiDefaults.groupedBackground())
            .imePadding(),
    ) {
        MochiTitleBar(
            title = kind.label,
            navigationIcon = {
                MochiBarIconButton(onClick = onCancel) {
                    MochiLucideIcon("chevron-left", size = 22.dp, contentDescription = "取消")
                }
            },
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
                .padding(top = 10.dp, bottom = 24.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(cs.surface),
            ) {
                if (items.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "还没有列表项，点下方「添加列表项」开始创建",
                            style = ts.subhead,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    RowDivider()
                }

                items.forEachIndexed { index, item ->
                    ListItemRow(
                        kind = kind,
                        index = index,
                        item = item,
                        onChange = { newText ->
                            items = items.toMutableList().also {
                                it[index] = item.copy(text = newText)
                            }
                        },
                        onToggle = {
                            items = items.toMutableList().also {
                                it[index] = item.copy(checked = !item.checked)
                            }
                        },
                        onAddChild = {
                            val next = items.toMutableList()
                            next.add(index + 1, ItemDraft(item.indent + 1, "", false))
                            items = next
                        },
                        onDelete = {
                            items = items.toMutableList().also { it.removeAt(index) }
                        },
                    )
                    RowDivider()
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            items = items + ItemDraft(0, "", false)
                        }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MochiLucideIcon("plus", size = 18.dp, tint = cs.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("添加列表项", style = ts.body, color = cs.primary)
                }
            }
        }
    }
}

@Composable
private fun RowDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(1.dp)
            .background(MochiTheme.colorScheme.onSurface.copy(alpha = 0.06f)),
    )
}

@Composable
internal fun ListItemRow(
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
    val indent = item.indent.coerceAtLeast(0).coerceAtMost(8)

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(start = 14.dp + (indent * 18).dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (kind == ListKind.Todo) {
                MochiCheckbox(
                    checked = item.checked,
                    onCheckedChange = { onToggle() },
                    modifier = Modifier.size(20.dp),
                )
            } else {
                MarkerText(if (kind == ListKind.Ordered) "${index + 1}." else "•")
            }
        }
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = item.text,
            onValueChange = onChange,
            textStyle = ts.body.copy(color = cs.onSurface),
            cursorBrush = SolidColor(cs.onSurface),
            modifier = Modifier.weight(1f).padding(vertical = 10.dp),
            decorationBox = { inner ->
                Box {
                    if (item.text.isEmpty()) {
                        Text(
                            "输入内容…",
                            style = ts.body,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    inner()
                }
            },
        )
        MochiIconButton(
            onClick = onAddChild,
            style = MochiButtonStyle.Text,
            size = 34.dp,
        ) {
            MochiLucideIcon(
                "list-plus",
                size = 18.dp,
                tint = cs.onSurfaceVariant,
                contentDescription = "添加子项",
            )
        }
        MochiIconButton(
            onClick = onDelete,
            style = MochiButtonStyle.Text,
            size = 34.dp,
        ) {
            MochiLucideIcon(
                "trash",
                size = 18.dp,
                tint = cs.error,
                contentDescription = "删除",
            )
        }
    }
}

@Composable
internal fun MarkerText(text: String) {
    Text(
        text = text,
        style = MochiTheme.textStyles.subhead,
        color = MochiTheme.colorScheme.onSurfaceVariant,
    )
}

/** 写回 Markdown：无序用 "- "，有序沿用连续 "1. "，待办用 "- [ ] / - [x] "。 */
internal fun serializeList(kind: ListKind, items: List<ItemDraft>): String =
    items.filter { it.text.isNotBlank() }
        .mapIndexed { index, item ->
            val indent = "  ".repeat(item.indent.coerceAtLeast(0))
            val marker = when (kind) {
                ListKind.Bullet -> "- "
                ListKind.Ordered -> "1. "
                ListKind.Todo -> if (item.checked) "- [x] " else "- [ ] "
            }
            indent + marker + item.text.trim()
        }
        .joinToString("\n")
