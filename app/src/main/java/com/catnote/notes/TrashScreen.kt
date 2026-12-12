package com.catnote.notes

/**
 * 回收站页：列出被删除的笔记，点一下就恢复到原来的分类，
 * 长按可以「永久删除」，右上角能一键清空。
 */


import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.effect.mask.mochiScrollEdgeBlur
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun trashDate(ts: Long): String =
    SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(Date(ts))

/** 回收站：恢复删除的笔记，或永久删除。 */
@Composable
fun TrashScreen(
    nav: MochiNavigator,
    toast: MochiToastState,
    notesRefresh: MutableState<Int>,
) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val items = remember(refresh) { TrashRepository.list(context) }
    var pendingPurge by remember { mutableStateOf<TrashItem?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    // 列表铺满全屏、顶栏浮在上面：滚进栏下的内容透出渐变模糊
    Box(
        Modifier
            .fillMaxSize()
            .background(MochiDefaults.groupedBackground()),
    ) {
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MochiEmptyState(
                    title = "回收站是空的",
                    message = "删除的笔记会先放在这里，可以随时找回。",
                    icon = { MochiLucideIcon("trash", size = 48.dp) },
                )
            }
        } else {
            // 回收站多了要能滚动；滚进顶栏下方的内容做渐变模糊
            LazyColumn(
                Modifier
                    .fillMaxSize()
                    .mochiScrollEdgeBlur(titleBarBottom()),
                contentPadding = PaddingValues(top = titleBarBottom()),
            ) {
                item {
            MochiListSection(
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                items.forEach { item ->
                    key(item.id) {
                        val menuItems = remember(item.id) {
                            buildList {
                                add(
                                    MochiItem(
                                        "恢复",
                                        icon = { MochiLucideIcon("rotate-ccw", tint = it) },
                                        onClick = {
                                            if (TrashRepository.restore(context, item.id)) {
                                                refresh++
                                                notesRefresh.value++
                                                toast.show("已恢复到「${item.folder.ifBlank { "无分类" }}」")
                                            } else {
                                                toast.show("恢复失败")
                                            }
                                        },
                                    ),
                                )
                                add(
                                    MochiItem(
                                        "永久删除",
                                        destructive = true,
                                        divider = true,
                                        icon = { MochiLucideIcon("trash", tint = it) },
                                        onClick = { pendingPurge = item },
                                    ),
                                )
                            }.toPersistentList()
                        }
                        MochiContextMenu(items = menuItems) {
                            MochiListRow(
                                title = item.title,
                                subtitle = item.folder.ifBlank { "无分类" },
                                value = trashDate(item.deletedAt),
                                leading = { MochiLucideIcon("file-text") },
                                chevron = true,
                                onClick = {
                                    if (TrashRepository.restore(context, item.id)) {
                                        refresh++
                                        notesRefresh.value++
                                        toast.show("已恢复到「${item.folder.ifBlank { "无分类" }}」")
                                    } else {
                                        toast.show("恢复失败")
                                    }
                                },
                            )
                        }
                    }
                }
            }
                }
            }
        }

        // 顶栏最后画，浮在列表上面
        MochiTitleBar(
            title = "回收站",
            background = MochiDefaults.groupedBackground(),
            navigationIcon = { MochiBackButton(onClick = { nav.pop() }) },
            actions = {
                if (items.isNotEmpty()) {
                    MochiBarIconButton(onClick = { confirmClear = true }) {
                        MochiLucideIcon("trash", size = 20.dp, contentDescription = "清空回收站")
                    }
                }
            },
        )
    }

    val purging = pendingPurge
    if (purging != null) {
        MochiDialog(
            visible = true,
            onDismissRequest = { pendingPurge = null },
            title = "永久删除？",
            message = "「${purging.title}」将彻底删除，无法找回。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("永久删除", MochiDialogActionRole.Destructive) {
                    TrashRepository.remove(context, purging.id)
                    refresh++
                    toast.show("已永久删除")
                },
            ),
        )
    }

    if (confirmClear) {
        MochiDialog(
            visible = true,
            onDismissRequest = { confirmClear = false },
            title = "清空回收站？",
            message = "回收站里的笔记将全部彻底删除，无法找回。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("清空", MochiDialogActionRole.Destructive) {
                    TrashRepository.purgeAll(context)
                    refresh++
                    toast.show("已清空回收站")
                },
            ),
        )
    }
}
