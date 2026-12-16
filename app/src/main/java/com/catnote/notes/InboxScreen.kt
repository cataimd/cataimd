package com.catnote.notes

/**
 * 中转站页面（push 二级路由，独立全屏界面）：存放还没成型的草稿。条目不进笔记列表和分类层级，
 * 也不进「全部笔记」、全局搜索、图谱、设定校对、相关笔记和 AI 的「全部笔记」范围。
 *
 * 点一条草稿进入编辑页（进入即编辑）；点顶栏「问 AI」直接打开中转站多选框，
 * 选好范围后回到 AI 页。列表条目左滑删除不弹确认；长按菜单里的删除才弹确认。
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogScrollContent
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/** 中转站页面。notesRefresh 用于转成笔记后联动刷新主页列表；onOpenAi 用于「问 AI」跳回 AI 标签。 */
@Composable
fun InboxScreen(
    nav: MochiNavigator,
    toast: MochiToastState,
    notesRefresh: MutableState<Int>,
    inboxEditId: MutableState<String?>,
    aiScope: AiScopeDraft,
    onOpenAi: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val items by produceState(emptyList<InboxItem>(), refresh, notesRefresh.value) {
        value = withContext(Dispatchers.IO) { InboxStore.list(context) }
    }
    // 点「…」里的「问 AI」后打开的中转站多选框
    var showScopePicker by remember { mutableStateOf(false) }
    // 已转成笔记的草稿不再混在待整理里
    val pendingItems = items.filter { it.status == INBOX_PENDING }
    // 长按菜单里的删除：先弹确认
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }

    GlassPage {
        MochiLazyCompactTitleScaffold(
            title = "",
            navigationIcon = { MochiBackButton(onClick = { nav.pop() }) },
            actions = {
                MochiBarButton("问 AI", onClick = { showScopePicker = true })
                MochiBarIconButton(onClick = {
                    val draft = InboxStore.newItem("", "", null)
                    scope.launch {
                        withContext(Dispatchers.IO) { InboxStore.save(context, draft) }
                        refresh++
                        inboxEditId.value = draft.id
                        nav.push("inbox-editor")
                    }
                }) {
                    MochiLucideIcon("plus", size = 22.dp, contentDescription = "新建草稿")
                }
            },
        ) {
            if (pendingItems.isEmpty()) {
                item {
                    MochiEmptyState(
                        title = "中转站是空的",
                        message = "还没成型的想法先存在这里，之后再整理成正式笔记。",
                        icon = { MochiLucideIcon("inbox", size = 48.dp) },
                    )
                }
            } else {
                item {
                    MochiListSection {
                        pendingItems.forEach { item ->
                            key(item.id) {
                                // 长按菜单：置顶 + 删除（删除先弹确认）
                                val menuItems = remember(item.id, item.pinned) {
                                    persistentListOf(
                                        MochiItem(
                                            if (item.pinned) "取消置顶" else "置顶",
                                            icon = { MochiLucideIcon("pin", tint = it) },
                                            onClick = {
                                                InboxStore.togglePinned(context, item.id)
                                                refresh++
                                            },
                                        ),
                                        MochiItem(
                                            "删除",
                                            destructive = true,
                                            divider = true,
                                            icon = { MochiLucideIcon("trash", tint = it) },
                                            onClick = { confirmDeleteId = item.id },
                                        ),
                                    )
                                }
                                MochiSwipeRow(
                                    actions = listOf(
                                        MochiSwipeAction(
                                            label = "删除",
                                            color = MochiTheme.colorScheme.error,
                                            removesRow = true,
                                            onClick = {
                                                val backup = item.copy()
                                                InboxStore.delete(context, item.id)
                                                refresh++
                                                toast.show(
                                                    "已删除 · 撤销",
                                                    durationMillis = 5000,
                                                    onClick = {
                                                        InboxStore.save(context, backup)
                                                        refresh++
                                                    },
                                                )
                                            },
                                        ),
                                    ),
                                ) {
                                    MochiContextMenu(items = menuItems, blurBackdrop = false) {
                                        MochiListRow(
                                            title = item.title.ifBlank { "无标题" },
                                            subtitle = inboxPreview(item.body),
                                            value = buildString {
                                                if (item.pinned) append("置顶 · ")
                                                append("待整理 · ")
                                                append(item.body.count { !it.isWhitespace() })
                                                append(" 字")
                                            },
                                            leading = { MochiLucideIcon("inbox") },
                                            chevron = true,
                                            onClick = {
                                                inboxEditId.value = item.id
                                                nav.push("inbox-editor")
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showScopePicker) {
        InboxScopePickerDialog(
            items = pendingItems,
            preselected = aiScope.inboxIds,
            onDismiss = { showScopePicker = false },
            onConfirm = { ids ->
                showScopePicker = false
                if (ids.isEmpty()) {
                    toast.show("请至少选一条")
                    return@InboxScopePickerDialog
                }
                aiScope.setInbox(ids)
                onOpenAi()
                nav.pop()
            },
        )
    }

    val deleting = confirmDeleteId
    if (deleting != null) {
        MochiDialog(
            visible = true,
            onDismissRequest = { confirmDeleteId = null },
            title = "删除这条草稿？",
            message = "删除后无法恢复。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirmDeleteId = null },
                MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                    val backup = items.firstOrNull { it.id == deleting }?.copy()
                    InboxStore.delete(context, deleting)
                    refresh++
                    confirmDeleteId = null
                    if (backup != null) {
                        toast.show(
                            "已删除 · 撤销",
                            durationMillis = 5000,
                            onClick = {
                                InboxStore.save(context, backup)
                                refresh++
                            },
                        )
                    } else {
                        toast.show("已删除")
                    }
                },
            ),
        )
    }
}

private fun inboxPreview(body: String): String {
    val text = body
        .replace(Regex("(?s)```.*?```"), " ")
        .replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), " ")
        .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
        .replace(Regex("(?m)^\\s{0,3}#{1,6}\\s*"), "")
        .replace(Regex("(?m)^\\s*[-*+]\\s+\\[[ xX]]\\s+"), "")
        .replace(Regex("(?m)^\\s*[-*+]\\s+"), "")
        .replace(Regex("(?m)^\\s*\\d+[.)]\\s+"), "")
        .replace(Regex("(?m)^\\s{0,3}>\\s*"), "")
        .replace(Regex("[*_~`]"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
    return if (text.isEmpty()) "无正文" else if (text.length <= 80) text else text.take(80) + "…"
}

/**
 * 中转站多选对话框：列表页「问 AI」和 AI 页提问范围共用。
 * 支持多选、全选 / 清空，显示「已选 N 条」，确定后把选中的条目 id 交出去。
 */
@Composable
fun InboxScopePickerDialog(
    items: List<InboxItem>,
    preselected: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
) {
    var selected by remember { mutableStateOf(preselected) }
    val allSelected = items.isNotEmpty() && selected.size == items.size
    MochiDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = "选择中转站笔记",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) { onDismiss() },
            MochiDialogAction("确定", MochiDialogActionRole.Primary) { onConfirm(selected) },
        ),
    ) {
        Column {
            // 全选 / 清空一行，紧跟「已选 N 条」
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MochiBarButton(if (allSelected) "清空" else "全选", onClick = {
                    selected = if (allSelected) emptySet() else items.map { it.id }.toSet()
                })
                Text(
                    "已选 ${selected.size} 条",
                    style = MochiTheme.textStyles.subhead,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (items.isEmpty()) {
                Text(
                    "中转站还没有内容。",
                    style = MochiTheme.textStyles.subhead,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                MochiDialogScrollContent {
                    MochiListSection {
                        items.forEach { item ->
                            MochiListRow(
                                title = item.title.ifBlank { "无标题" },
                                subtitle = inboxPreview(item.body),
                                leading = { MochiLucideIcon("inbox") },
                                checked = item.id in selected,
                                onClick = {
                                    selected = if (item.id in selected) selected - item.id else selected + item.id
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
