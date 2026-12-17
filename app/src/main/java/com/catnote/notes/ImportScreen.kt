package com.catnote.notes

/**
 * 导入页：从系统文件选择器多选 .md 文件（比如 Obsidian 库里的笔记），
 * 选目标分类后批量复制进当前笔记目录。
 */


import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator

@Composable
fun ImportScreen(
    nav: MochiNavigator,
    toast: MochiToastState,
    notesRefresh: MutableState<Int>,
) {
    val context = LocalContext.current
    var targetFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var showTargetPicker by remember { mutableStateOf(false) }
    var pendingUris by remember { mutableStateOf<List<Uri>?>(null) }

    val categories = remember { NoteRepository.listCategories(context) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNullOrEmpty()) return@rememberLauncherForActivityResult
        val md = uris.filter { ImportRepository.displayName(context, it).endsWith(".md", ignoreCase = true) }
        if (md.isEmpty()) {
            toast.show("没有选到 .md 文件")
        } else {
            pendingUris = md
            showTargetPicker = true
        }
    }

    fun finishImport(folder: String?) {
        targetFolder = folder
        showTargetPicker = false
        val uris = pendingUris ?: return
        pendingUris = null
        val n = ImportRepository.importFiles(context, uris, folder)
        if (n > 0) {
            notesRefresh.value++
            toast.show("已导入 $n 篇笔记")
        } else {
            toast.show("导入失败，请先新建项目并选择文件夹")
        }
    }

    MochiCompactTitleScaffold(
        title = "导入笔记",
        navigationIcon = { MochiBackButton(onClick = { nav.pop() }) },
    ) {
        MochiListSection(header = "导入位置") {
            MochiListRow(
                title = "目标分类",
                value = targetFolder ?: "无分类",
                leading = { MochiLucideIcon("folder") },
                chevron = true,
                onClick = { showTargetPicker = true },
            )
        }

        MochiEmptyState(
            title = "选择 Markdown 文件",
            message = "用系统自带的选择器搜索并勾选 .md 笔记，可一次多选；导完还能继续选，支持从不同文件夹、不同 Obsidian 库反复导入。",
            icon = { MochiLucideIcon("file-input", size = 48.dp) },
            action = {
                MochiButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("选择文件") }
            },
        )
    }

    if (showTargetPicker) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showTargetPicker = false },
            title = "导入到分类",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
            ),
        ) {
            MochiListSection {
                MochiListRow(
                    title = "无分类",
                    checked = targetFolder == null,
                    onClick = { finishImport(null) },
                )
                categories.forEach { c ->
                    MochiListRow(
                        title = c,
                        checked = targetFolder == c,
                        onClick = { finishImport(c) },
                    )
                }
            }
        }
    }
}
