package com.catnote.notes

/**
 * 新建页（底部第二个标签）：打开就能写，标题 + 正文 + 分类，
 * 底部格式工具栏可左右滑动。切走标签页时，有内容就自动保存成一篇笔记。
 * 思维导图通过「添加」菜单插入为 ```mindmap 代码块。
 */


import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogScrollContent
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiIconDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiStepper
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.navigation.MochiTabScaffoldDefaults
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 新建页的草稿：提到 RootTabs 持有。
 * 每次点进「新建」标签时清空；切去别的标签时，有内容就自动存成一篇笔记。
 */
internal class NewNoteDraft {
    var title by mutableStateOf("")
    val bodyState = TextFieldUndoRedo(TextFieldValue(""))
    var category by mutableStateOf<String?>(null)

    val bodyText: String get() = bodyState.value.text
    val hasContent: Boolean get() = title.isNotBlank() || bodyText.isNotBlank()

    fun reset() {
        title = ""
        bodyState.reset(TextFieldValue(""))
        category = null
    }
}

@Composable
internal fun NewNoteTab(
    draft: NewNoteDraft,
    onDone: () -> Unit,
    onSaveInbox: (String, String, String?) -> Unit,
) {
    val context = LocalContext.current
    // 点「完成」时有内容就先问去向：存为笔记，还是先丢进中转站
    var showSaveTarget by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    var attachOpen by remember { mutableStateOf(false) }
    // 添加思维导图：打开可视化编辑器，完成后再插回正文
    var mindMapComposer by remember { mutableStateOf(false) }
    var mindMapDraft by remember { mutableStateOf("# 主题\n- 分支一\n- 分支二") }
    // 插入表格：先选行列数，再进可视化编辑器，完成插回标准 Markdown 表格
    var tableComposer by remember { mutableStateOf(false) }
    var tableDraft by remember { mutableStateOf(defaultTableMarkdown()) }
    var showTableSizePicker by remember { mutableStateOf(false) }
    val categories by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) { NoteRepository.listCategories(context) }
    }
    val scope = rememberCoroutineScope()
    // 编辑正文的滚动：进度条靠它，正文超出一屏后右侧显示
    val newNoteScroll = rememberScrollState()

    fun insertAttachment(uri: android.net.Uri, isImage: Boolean) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val name = runCatching {
                    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
                    }
                }.getOrNull()?.substringAfterLast('/')?.ifBlank { null }
                    ?: if (isImage) "图片.jpg" else "附件"
                NoteRepository.saveAttachment(context, draft.category, uri, name)?.let { it to name }
            }
            if (result != null) {
                val (rel, name) = result
                val snippet = if (isImage) "![图片]($rel)" else "[📎 $name]($rel)"
                draft.bodyState.record(insertSnippet(draft.bodyState.value, snippet))
            }
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) insertAttachment(uri, true)
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) insertAttachment(uri, false)
    }
    val attachItems = remember {
        persistentListOf(
            MochiItem(
                "图片",
                icon = { MochiLucideIcon("image-plus", tint = it) },
                onClick = {
                    attachOpen = false
                    pickImage.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
            ),
            MochiItem(
                "文件",
                icon = { MochiLucideIcon("paperclip", tint = it) },
                onClick = {
                    attachOpen = false
                    pickFile.launch(arrayOf("*/*"))
                },
            ),
            MochiItem(
                "思维导图",
                icon = { MochiLucideIcon("diagram-flow-horizontal", tint = it) },
                onClick = {
                    attachOpen = false
                    mindMapDraft = "# 主题\n- 分支一\n- 分支二"
                    mindMapComposer = true
                },
            ),
            MochiItem(
                "表格",
                icon = { MochiLucideIcon("table", tint = it) },
                onClick = {
                    attachOpen = false
                    showTableSizePicker = true
                },
            ),
        )
    }

    // 整页背景来源：顶栏、菜单和编辑器、笔记页用同一套液态玻璃面板；
    // 顶栏渐变模糊由 Mochi 标题脚手架提供滚动内容，不再自绘顶栏
    GlassPage {
        Box(Modifier.fillMaxSize()) {
            val wordCount = draft.bodyState.value.text.count { !it.isWhitespace() }
            MochiCompactTitleScaffold(
                title = "$wordCount 字",
                scrollState = newNoteScroll,
                actions = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        UndoRedoButton(draft.bodyState)
                        MochiBarIconButton(onClick = { if (draft.hasContent) showSaveTarget = true else onDone() }) {
                            MochiLucideIcon("check", size = 22.dp, contentDescription = "完成")
                        }
                    }
                },
            ) {
                // 最上面写标题，和编辑器一样
                BasicTextField(
                    value = draft.title,
                    onValueChange = { draft.title = it },
                    singleLine = true,
                    textStyle = MochiTheme.textStyles.headlineMedium.copy(
                        color = MochiTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MochiTheme.colorScheme.onSurface),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        Box {
                            if (draft.title.isEmpty()) {
                                Text(
                                    "标题",
                                    style = MochiTheme.textStyles.headlineMedium,
                                    color = MochiTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            inner()
                        }
                    },
                )

                Spacer(Modifier.height(10.dp))

                BasicTextField(
                    value = draft.bodyState.value,
                    onValueChange = { draft.bodyState.record(it) },
                    textStyle = MochiTheme.textStyles.body.copy(color = MochiTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MochiTheme.colorScheme.onSurface),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        Box {
                            if (draft.bodyState.value.text.isEmpty()) {
                                Text(
                                    "开始输入…",
                                    style = MochiTheme.textStyles.body,
                                    color = MochiTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            inner()
                        }
                    },
                )

                // 底部让位给悬浮工具栏
                Spacer(Modifier.height(120.dp))
            }

            EditorBottomToolbar(
                state = draft.bodyState,
                attachItems = attachItems,
                attachOpen = attachOpen,
                onAttachOpenChange = { attachOpen = it },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // 思维导图可视化编辑器：点添加后直接在这里点节点编辑，完成后再插回正文
        if (mindMapComposer) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(MochiDefaults.groupedBackground()),
            ) {
                MochiTitleBar(
                    title = "思维导图",
                    navigationIcon = {
                        MochiBackButton(onClick = { mindMapComposer = false })
                    },
                    actions = {
                        MochiBarIconButton(
                            onClick = {
                                val snippet = "```mindmap\n${mindMapDraft.trimEnd()}\n```"
                                draft.bodyState.record(insertSnippet(draft.bodyState.value, snippet))
                                mindMapComposer = false
                            },
                        ) {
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
                ) {
                    MindMapView(
                        text = mindMapDraft,
                        modifier = Modifier.fillMaxWidth(),
                        editable = true,
                        onChange = { mindMapDraft = it },
                    )
                }
            }
        }

        // 表格可视化编辑器：完成插回标准 Markdown 表格
        if (tableComposer) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(MochiDefaults.groupedBackground()),
            ) {
                MochiTitleBar(
                    title = "表格",
                    navigationIcon = {
                        MochiBackButton(onClick = { tableComposer = false })
                    },
                    actions = {
                        MochiBarIconButton(
                            onClick = {
                                draft.bodyState.record(insertSnippet(draft.bodyState.value, tableDraft.trimEnd()))
                                tableComposer = false
                            },
                        ) {
                            MochiLucideIcon("check", size = 22.dp, contentDescription = "完成")
                        }
                    },
                )
                TableEditor(
                    text = tableDraft,
                    modifier = Modifier.fillMaxSize(),
                    onChange = { tableDraft = it },
                )
            }
        }
    }

    // 点「完成」后有内容：先问这页存到哪里
    if (showSaveTarget) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showSaveTarget = false },
            title = "这页存到哪里？",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { showSaveTarget = false },
                MochiDialogAction("存到中转站", MochiDialogActionRole.Default) {
                    showSaveTarget = false
                    onSaveInbox(draft.title, draft.bodyText, draft.category)
                },
                MochiDialogAction("存为笔记", MochiDialogActionRole.Primary) {
                    showSaveTarget = false
                    showCategoryPicker = true
                },
            ),
        ) {
            MochiDialogScrollContent {
                Text(
                    text = "还没成型就先放中转站，之后在「笔记」页点顶部「笔记」两个字进去整理成正式笔记。",
                    style = MochiTheme.textStyles.subhead,
                )
            }
        }
    }

    // 插入表格前先选行数和列数
    if (showTableSizePicker) {
        var rows by remember { mutableStateOf(2) }
        var cols by remember { mutableStateOf(2) }
        MochiDialog(
            visible = true,
            onDismissRequest = { showTableSizePicker = false },
            title = "插入表格",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("创建", MochiDialogActionRole.Primary) {
                    tableDraft = newTableMarkdown(rows, cols)
                    showTableSizePicker = false
                    tableComposer = true
                },
            ),
        ) {
            Column {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("列数", style = MochiTheme.textStyles.body, color = MochiTheme.colorScheme.onSurface)
                    MochiStepper(value = cols, onValueChange = { cols = it }, range = 1..10)
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("数据行数", style = MochiTheme.textStyles.body, color = MochiTheme.colorScheme.onSurface)
                    MochiStepper(value = rows, onValueChange = { rows = it }, range = 1..20)
                }
            }
        }
    }

    if (showCategoryPicker) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showCategoryPicker = false },
            title = "存到分类",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
            ),
        ) {
            // 分类多的时候用可滚动内容，不会超出屏幕
            MochiDialogScrollContent {
                MochiListSection {
                    MochiListRow(
                        title = "全部笔记",
                        checked = draft.category == null,
                        onClick = {
                            draft.category = null
                            showCategoryPicker = false
                            onDone()
                        },
                    )
                    categories.forEach { c ->
                        MochiListRow(
                            title = c,
                            checked = draft.category == c,
                            leading = { MochiLucideIcon("folder") },
                            onClick = {
                                draft.category = c
                                showCategoryPicker = false
                                onDone()
                            },
                        )
                    }
                }
            }
        }
    }
}
