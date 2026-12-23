package com.catnote.notes

/**
 * AI 对话历史独立页面（push 二级路由）。
 * 顶部：返回 | 标题「对话历史」| 清空全部；紧贴一个全宽搜索框（搜标题和消息内容）。
 * 列表用 MochiListSection + MochiListRow，支持重命名、左滑删除（带撤销）、长按删除。
 * 点一行回到 AI 页并打开这条对话继续聊。
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogTextField
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiSearchBar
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

@Composable
fun ChatHistoryScreen(
    nav: MochiNavigator,
    toast: MochiToastState,
    openChatSessionId: MutableState<String?>,
) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val sessions by produceState(emptyList<ChatSession>(), refresh) {
        value = withContext(Dispatchers.IO) { ChatStore.list(context) }
    }
    val fileCount by produceState(-1, refresh) {
        value = withContext(Dispatchers.IO) { ChatStore.fileCount(context) }
    }
    var query by remember { mutableStateOf("") }
    // 从 AI 页再次进入历史页时重新读盘并清空搜索条件，别让缓存/旧搜索词把对话全过滤掉
    LaunchedEffect(nav.current) {
        if (nav.current == "chat-history") {
            query = ""
            refresh++
        }
    }
    val projectName = ProjectStore.active(context)?.name ?: "默认项目"
    var renameTarget by remember { mutableStateOf<ChatSession?>(null) }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }

    // 搜索标题 + 消息内容
    val filtered = remember(sessions, query) {
        if (query.isBlank()) sessions
        else sessions.filter { s ->
            s.title.contains(query, ignoreCase = true) ||
                s.messages.any { it.text.contains(query, ignoreCase = true) }
        }
    }

    // 页面纯色 backdrop：对话长按菜单走液态玻璃，不再白底
    GlassPage {
        MochiLazyCompactTitleScaffold(
            title = "对话历史",
            navigationIcon = { MochiBackButton(onClick = { nav.pop() }) },
            actions = {
                MochiBarIconButton(
                    onClick = { confirmClearAll = true },
                    enabled = sessions.isNotEmpty(),
                ) {
                    MochiLucideIcon("trash", size = 20.dp, contentDescription = "清空全部")
                }
            },
            searchBar = {
                MochiSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "搜索对话",
                )
            },
        ) {
            if (sessions.isEmpty()) {
                item {
                    MochiEmptyState(
                        title = "还没有对话",
                        message = "在 AI 页提问后，对话会出现在这里。" +
                            "\n当前项目：$projectName · " +
                            (if (fileCount < 0) "正在读取本地文件…" else "本地会话文件 $fileCount 个"),
                        icon = { MochiLucideIcon("messages-square", size = 48.dp) },
                    )
                }
            } else if (filtered.isEmpty()) {
                item(key = "empty") {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "没有匹配的对话",
                            style = MochiTheme.textStyles.subhead,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                item(key = "list") {
                    MochiListSection {
                        filtered.forEach { s ->
                            key(s.id) {
                                val preview = s.messages.lastOrNull()?.text
                                    ?.replace('\n', ' ')
                                    ?.trim()
                                    ?.take(40)
                                    ?: ""
                                val menuItems = remember(s.id) {
                                    persistentListOf(
                                        MochiItem(
                                            "重命名",
                                            icon = { MochiLucideIcon("pencil", tint = it) },
                                            onClick = { renameTarget = s },
                                        ),
                                        MochiItem(
                                            "删除",
                                            destructive = true,
                                            divider = true,
                                            icon = { MochiLucideIcon("trash", tint = it) },
                                            onClick = { confirmDeleteId = s.id },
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
                                                val backup = ChatSession(
                                                    s.id, s.title, s.updatedAt,
                                                    s.messages.toMutableList(),
                                                )
                                                ChatStore.delete(context, s.id)
                                                refresh++
                                                toast.show(
                                                    "已删除 · 撤销",
                                                    durationMillis = 4000,
                                                    onClick = {
                                                        ChatStore.save(context, backup)
                                                        refresh++
                                                    },
                                                )
                                            },
                                        ),
                                    ),
                                ) {
                                    MochiContextMenu(items = menuItems, blurBackdrop = false) {
                                        MochiListRow(
                                            title = s.title,
                                            subtitle = preview,
                                            value = formatSessionDate(s.updatedAt),
                                            leading = { MochiLucideIcon("message-square") },
                                            chevron = true,
                                            onClick = {
                                                openChatSessionId.value = s.id
                                                nav.pop()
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

    renameTarget?.let { s ->
        var name by remember(s.id) { mutableStateOf(s.title) }
        MochiDialog(
            visible = true,
            onDismissRequest = { renameTarget = null },
            title = "重命名对话",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { renameTarget = null },
                MochiDialogAction("保存", MochiDialogActionRole.Primary, enabled = name.isNotBlank()) {
                    val copy = ChatSession(s.id, name.trim(), s.updatedAt, s.messages.toMutableList())
                    ChatStore.save(context, copy)
                    refresh++
                    renameTarget = null
                    toast.show("已重命名")
                },
            ),
        ) {
            MochiDialogTextField(value = name, onValueChange = { name = it }, placeholder = "对话标题")
        }
    }

    confirmDeleteId?.let { id ->
        val s = sessions.firstOrNull { it.id == id }
        MochiDialog(
            visible = true,
            onDismissRequest = { confirmDeleteId = null },
            title = "删除这段对话？",
            message = s?.let { "将删除「${it.title}」，删除后无法恢复。" } ?: "删除后无法恢复。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirmDeleteId = null },
                MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                    ChatStore.delete(context, id)
                    refresh++
                    confirmDeleteId = null
                    toast.show("已删除")
                },
            ),
        )
    }

    if (confirmClearAll) {
        MochiDialog(
            visible = true,
            onDismissRequest = { confirmClearAll = false },
            title = "清空全部对话历史？",
            message = "无法恢复。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirmClearAll = false },
                MochiDialogAction("清空", MochiDialogActionRole.Destructive) {
                    ChatStore.clearAll(context)
                    refresh++
                    confirmClearAll = false
                    toast.show("已清空")
                },
            ),
        )
    }
}
