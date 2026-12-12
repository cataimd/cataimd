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
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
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
import ui.feice.mochi.effect.glass.mochiTopBandBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.effect.scroll.MochiScrollIndicatorSpec
import ui.feice.mochi.effect.scroll.mochiScrollIndicator
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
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
internal fun NewNoteTab(draft: NewNoteDraft, onDone: () -> Unit) {
    val context = LocalContext.current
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

    // 整页背景来源：顶栏 ＋ 菜单和编辑器、笔记页用同一套液态玻璃面板；
    // 顶栏按钮的液态玻璃只录「顶栏条带」，和笔记列表页同一套机制，不闪退
    GlassPage {
        val bandDensity = LocalDensity.current
        val barBackdrop = rememberMochiBarBackdrop(MochiDefaults.groupedBackground())
        Column(
            Modifier
                .fillMaxSize()
                .imePadding(),
        ) {
        MochiTitleBar(
            title = "",
            backdrop = barBackdrop,
            // 撤回 / 重做放在顶栏正中，和编辑器一致；工具栏只留格式
            titleContent = {
                MochiBarGroup {
                    MochiBarGroupItem(
                        onClick = { draft.bodyState.undo() },
                        enabled = draft.bodyState.canUndo,
                    ) {
                        MochiLucideIcon("undo-2", size = 20.dp, contentDescription = "撤回")
                    }
                    MochiBarGroupItem(
                        onClick = { draft.bodyState.redo() },
                        enabled = draft.bodyState.canRedo,
                    ) {
                        MochiLucideIcon("redo-2", size = 20.dp, contentDescription = "重做")
                    }
                }
            },
            actions = {
                MochiBarIconButton(onClick = onDone) {
                    MochiLucideIcon("check", size = 22.dp, contentDescription = "完成")
                }
            },
        )
        Box(
            Modifier
                .weight(1f)
                // 顶栏按钮的液态玻璃取样：只录内容顶部一条带，不整页录制
                .mochiTopBandBackdropSource(barBackdrop) { with(bandDensity) { 56.dp.roundToPx() } },
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // 正文至少撑满剩余空间：短内容时点空白处也能聚焦输入（扣除标题、分类行和留白）
                val minBodyHeight = (maxHeight - 128.dp).coerceAtLeast(0.dp)
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(newNoteScroll)
                        // 和编辑器同款进度条：常驻、按住变粗、上下让开顶栏和工具栏
                        .mochiScrollIndicator(
                            newNoteScroll as ScrollableState,
                            spec = MochiScrollIndicatorSpec.Default.copy(
                                autoHideMillis = Long.MAX_VALUE,
                                longPressMillis = 1L,
                                thickness = 4.dp,
                                expandedThickness = 12.dp,
                                startPadding = 8.dp,
                                endPadding = 8.dp,
                            ),
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp),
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

                    MochiListSection {
                        MochiListRow(
                            title = "分类",
                            value = draft.category ?: "全部笔记",
                            leading = { MochiLucideIcon("folder") },
                            chevron = true,
                            onClick = { showCategoryPicker = true },
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    BasicTextField(
                        value = draft.bodyState.value,
                        onValueChange = { draft.bodyState.record(it) },
                        textStyle = MochiTheme.textStyles.body.copy(color = MochiTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MochiTheme.colorScheme.onSurface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = minBodyHeight),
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
                }
            }
        }

        FormatToolbar(
            draft.bodyState,
            trailing = { EditWordCount(draft.bodyState) },
            leading = {
                MochiIconDropdown(
                    expanded = attachOpen,
                    onExpandedChange = { attachOpen = it },
                    items = attachItems,
                    onItemClick = {},
                    size = 40.dp,
                    behavior = MochiDropdownDefaults.iconBehavior(upward = true),
                    colors = MochiDropdownDefaults.dropdownColors(
                        buttonColor = Color.Transparent,
                        buttonContentColor = MochiTheme.colorScheme.onSurface,
                        panelColor = if (MochiTheme.colorScheme.isDark) {
                            MochiTheme.colorScheme.surfaceContainerHighest
                        } else {
                            Color.White
                        },
                    ),
                ) {
                    MochiLucideIcon("plus", size = 22.dp, contentDescription = "添加附件")
                }
            },
        )
        // 键盘弹出时不再给 Dock 栏留空距，格式栏正好贴住输入法上沿
        val density = LocalDensity.current
        if (WindowInsets.ime.getBottom(density) <= 0) {
            Spacer(Modifier.height(MochiTabScaffoldDefaults.contentBottomPadding()))
        }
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
                            },
                        )
                    }
                }
            }
        }
    }
}
