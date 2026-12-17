package com.catnote.notes

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogTextField
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiIconDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.theme.MochiTheme

private fun projectFolderName(context: Context, treeUri: String): String =
    runCatching {
        DocumentFile.fromTreeUri(context, Uri.parse(treeUri))?.name
    }.getOrNull().orEmpty().ifBlank { "本地文件夹" }

/**
 * 项目列表：点按切换；右侧 ⋯ 可以重命名、换文件夹或删除项目。
 * 删除项目会同时删除项目内的本地文件夹和项目私有数据（中转站/回收站/聊天记录等）。
 */
@Composable
fun ProjectsScreen(
    nav: MochiNavigator,
    toast: MochiToastState,
    onProjectsChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var projects by remember { mutableStateOf(ProjectStore.list(context)) }
    var activeId by remember { mutableStateOf(ProjectStore.activeId(context)) }
    var pendingNewUri by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<Project?>(null) }
    var moveTarget by remember { mutableStateOf<Project?>(null) }
    var deleteTarget by remember { mutableStateOf<Project?>(null) }
    var deleting by remember { mutableStateOf(false) }

    fun takePermission(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    val newFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val used = ProjectStore.folderUsedByOther(context, uri.toString(), null)
            if (used != null) {
                toast.show("这个文件夹与项目「${used.name}」的文件夹重叠，请选独立文件夹")
            } else {
                takePermission(uri)
                pendingNewUri = uri.toString()
                newName = projectFolderName(context, uri.toString())
            }
        }
    }

    val moveFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val target = moveTarget
        if (uri != null && target != null) {
            val used = ProjectStore.folderUsedByOther(context, uri.toString(), target.id)
            if (used != null) {
                toast.show("这个文件夹与项目「${used.name}」的文件夹重叠，请选独立文件夹")
            } else {
                takePermission(uri)
                if (ProjectStore.updateTreeUri(context, target.id, uri.toString())) {
                    projects = ProjectStore.list(context)
                    if (target.id == activeId) onProjectsChanged()
                    toast.show("项目文件夹已更新")
                } else {
                    toast.show("更新失败")
                }
            }
        }
        moveTarget = null
    }

    GlassPageHost {
        MochiLazyCompactTitleScaffold(
            title = "项目",
            navigationIcon = { MochiBackButton(onClick = { nav.pop() }) },
            actions = {
                MochiBarButton("新建项目", onClick = { newFolderPicker.launch(null) })
            },
        ) {
            item {
                if (projects.isEmpty()) {
                    MochiEmptyState(
                        title = "还没有项目",
                        message = "创建项目时选择一个本地文件夹，笔记、分类、中转站和回收站都会按项目独立保存。",
                        icon = { MochiLucideIcon("folders", size = 48.dp) },
                        action = { MochiButton(onClick = { newFolderPicker.launch(null) }) { Text("新建项目") } },
                    )
                } else {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            "点按项目切换；右侧 ⋯ 可重命名、换文件夹或删除。每个项目请使用独立的本地文件夹。",
                            style = MochiTheme.textStyles.subhead,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(
                                horizontal = MochiListDefaults.TextRowPadding,
                                vertical = 10.dp,
                            ),
                        )
                        MochiListSection {
                            projects.forEach { project ->
                                key(project.id) {
                                    var menuOpen by remember(project.id) { mutableStateOf(false) }
                                    val isActive = project.id == activeId
                                    val menuItems = persistentListOf(
                                        MochiItem(
                                            "重命名",
                                            icon = { MochiLucideIcon("square-pen", tint = it) },
                                            onClick = { renameTarget = project },
                                        ),
                                        MochiItem(
                                            "更改文件夹",
                                            icon = { MochiLucideIcon("folder-open", tint = it) },
                                            onClick = {
                                                moveTarget = project
                                                moveFolderPicker.launch(null)
                                            },
                                        ),
                                        MochiItem(
                                            "删除项目",
                                            destructive = true,
                                            divider = true,
                                            icon = { MochiLucideIcon("trash", tint = it) },
                                            onClick = { deleteTarget = project },
                                        ),
                                    )
                                    MochiListRow(
                                        title = project.name,
                                        subtitle = projectFolderName(context, project.treeUri),
                                        checked = isActive,
                                        leading = {
                                            MochiLucideIcon(
                                                if (isActive) "folder-open" else "folder",
                                                style = if (isActive) MochiIconStyle.Filled else MochiIconStyle.Outline,
                                            )
                                        },
                                        onClick = {
                                            if (ProjectStore.setActive(context, project.id)) {
                                                activeId = project.id
                                                onProjectsChanged()
                                                nav.pop()
                                            } else {
                                                toast.show("切换失败")
                                            }
                                        },
                                        trailing = {
                                            MochiIconDropdown(
                                                expanded = menuOpen,
                                                onExpandedChange = { menuOpen = it },
                                                items = menuItems,
                                                onItemClick = {},
                                                size = 30.dp,
                                            ) {
                                                MochiLucideIcon(
                                                    "ellipsis-vertical",
                                                    size = 16.dp,
                                                    contentDescription = "管理项目",
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }

    val pendingUri = pendingNewUri
    if (pendingUri != null) {
        MochiDialog(
            visible = true,
            onDismissRequest = { pendingNewUri = null },
            title = "新建项目",
            message = "文件夹：${projectFolderName(context, pendingUri)}",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction(
                    "创建",
                    MochiDialogActionRole.Primary,
                    enabled = newName.isNotBlank(),
                ) {
                    val p = ProjectStore.create(context, newName, pendingUri)
                    pendingNewUri = null
                    projects = ProjectStore.list(context)
                    activeId = activeIdOrFirst(context)
                    onProjectsChanged()
                    toast.show("已创建项目「${p.name}」")
                    nav.pop()
                },
            ),
        ) {
            MochiDialogTextField(value = newName, onValueChange = { newName = it }, placeholder = "项目名称")
        }
    }

    val renaming = renameTarget
    if (renaming != null) {
        var name by remember(renaming.id) { mutableStateOf(renaming.name) }
        MochiDialog(
            visible = true,
            onDismissRequest = { renameTarget = null },
            title = "重命名项目",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction(
                    "保存",
                    MochiDialogActionRole.Primary,
                    enabled = name.isNotBlank(),
                ) {
                    if (ProjectStore.rename(context, renaming.id, name)) {
                        projects = ProjectStore.list(context)
                        renameTarget = null
                        if (renaming.id == activeId) onProjectsChanged()
                        toast.show("已重命名")
                    } else {
                        toast.show("重命名失败")
                    }
                },
            ),
        ) {
            MochiDialogTextField(value = name, onValueChange = { name = it }, placeholder = "项目名称")
        }
    }

    val deletingProject = deleteTarget
    if (deletingProject != null) {
        MochiDialog(
            visible = true,
            onDismissRequest = { if (!deleting) deleteTarget = null },
            title = "删除项目？",
            message = "将删除项目「${deletingProject.name}」的本地文件夹及其中全部笔记/附件，同时清除这个项目的中转站、回收站和聊天记录。系统「最近删除」不一定收录这个文件夹，请确认后再删除。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel, enabled = !deleting),
                MochiDialogAction(
                    "删除",
                    MochiDialogActionRole.Destructive,
                    enabled = !deleting,
                ) {
                    val target = deletingProject
                    deleting = true
                    scope.launch {
                        val wasActive = target.id == activeId
                        val filesDeleted = withContext(Dispatchers.IO) {
                            ProjectStore.deleteProject(context, target)
                        }
                        deleting = false
                        deleteTarget = null
                        projects = ProjectStore.list(context)
                        activeId = ProjectStore.activeId(context)
                        onProjectsChanged()
                        toast.show(
                            if (filesDeleted) "项目已删除" else "项目已移除，但部分本地文件未能删除",
                        )
                        if (wasActive) nav.pop()
                    }
                },
            ),
        )
    }
}

private fun activeIdOrFirst(context: Context): String? =
    ProjectStore.activeId(context) ?: ProjectStore.list(context).firstOrNull()?.id

@Composable
private fun GlassPageHost(content: @Composable () -> Unit) {
    GlassPage { content() }
}
