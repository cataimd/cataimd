package com.catnote.notes

/**
 * 中转站草稿编辑页：进入即编辑，没有阅读模式。复用主编辑器的格式工具栏、附件菜单、
 * 思维导图、表格、字数统计和撤回 / 重做。自动保存：输入停顿 1 秒、切页或退出时写盘，
 * 并提示「已自动保存」。顶栏：返回 / 问 AI / 转笔记 / 更多（删除、置顶）。
 */

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogScrollContent
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiIconDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiStepper
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

@Composable
fun InboxEditorScreen(
    nav: MochiNavigator,
    toast: MochiToastState,
    itemId: String?,
    notesRefresh: MutableState<Int>,
    aiScope: AiScopeDraft,
    onOpenAi: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    if (itemId == null) {
        LaunchedEffect(Unit) { nav.pop() }
        return
    }

    val item = remember(itemId) { InboxStore.get(context, itemId) }
    if (item == null) {
        LaunchedEffect(Unit) { nav.pop() }
        return
    }

    var title by remember(itemId) { mutableStateOf(item.title) }
    val bodyState = remember(itemId) { TextFieldUndoRedo(TextFieldValue(item.body)) }
    // 自动保存的基准：和上一次写盘的内容比较，变了才存
    var savedTitle by remember(itemId) { mutableStateOf(item.title) }
    var savedBody by remember(itemId) { mutableStateOf(item.body) }
    var preview by remember(itemId) { mutableStateOf(false) }
    var taskDialog by remember { mutableStateOf<TaskDialogState?>(null) }
    val bodyFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    // 新建的空白草稿打开后直接聚焦正文、弹出键盘；已有内容的草稿不强制跳键盘。
    LaunchedEffect(itemId) {
        if (item.title.isBlank() && item.body.isBlank()) {
            delay(200)
            runCatching { bodyFocusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    var attachOpen by remember { mutableStateOf(false) }
    var mindMapComposer by remember { mutableStateOf(false) }
    var mindMapDraft by remember { mutableStateOf("# 主题\n- 分支一\n- 分支二") }
    var tableComposer by remember { mutableStateOf(false) }
    var tableDraft by remember { mutableStateOf(defaultTableMarkdown()) }
    var showTableSizePicker by remember { mutableStateOf(false) }
    // 列表可视化编辑器：点「列表」里的任意类型进入，完成把 Markdown 列表写回正文
    var listComposerKind by remember { mutableStateOf<ListKind?>(null) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }

    val editScroll = rememberScrollState()

    fun saveNow() {
        val t = title
        val b = bodyState.value.text
        if (t == savedTitle && b == savedBody) return
        scope.launch {
            withContext(Dispatchers.IO) { InboxStore.update(context, item.id, t, b) }
            savedTitle = t
            savedBody = b
            toast.show("已自动保存")
        }
    }

    fun applyTaskMarkdown(newMd: String?, message: String, ai: Boolean, cursorOffset: Int? = null) {
        if (newMd == null) {
            toast.show("找不到这条待办，可能已经被修改")
            return
        }
        val before = bodyState.value.text
        val cursor = cursorOffset?.coerceIn(0, newMd.length) ?: newMd.length
        bodyState.record(TextFieldValue(newMd, TextRange(cursor)))
        val currentTitle = title
        savedTitle = currentTitle
        savedBody = newMd
        scope.launch {
            withContext(Dispatchers.IO) {
                InboxStore.update(context, item.id, currentTitle, newMd)
            }
        }
        if (ai) {
            AiChangeStore.recordInboxEdit(
                context,
                "AI 拆解子待办",
                item.copy(body = before),
            )
        }
        toast.show(message, subtitle = if (ai) "可在 AI 改动记录里撤销" else null)
    }

    fun handleVoiceAction(action: VoiceNoteAction, relPath: String) {
        val meta = VoiceNoteStore.read(context, relPath)
        when (action) {
            VoiceNoteAction.ORGANIZE_NOTES,
            VoiceNoteAction.EXTRACT_TODOS,
            VoiceNoteAction.GENERATE_SUMMARY -> {
                if (meta == null || meta.transcript.isBlank()) {
                    toast.show("找不到这段录音的字幕")
                    return
                }
                val transcript = meta.transcript
                val kind = when (action) {
                    VoiceNoteAction.ORGANIZE_NOTES -> VoiceOrganizeKind.NOTES
                    VoiceNoteAction.EXTRACT_TODOS -> VoiceOrganizeKind.TODOS
                    else -> VoiceOrganizeKind.SUMMARY
                }
                toast.show("AI 整理中…")
                scope.launch {
                    VoiceOrganizer.organize(context, transcript, kind).fold(
                        onSuccess = { aiText ->
                            val updated = VoiceNoteMarkdown.insertAfterAudio(
                                bodyState.value.text,
                                relPath,
                                VoiceNoteStore.aiBlock(aiText),
                            )
                            if (updated == null) {
                                toast.show("找不到这段录音")
                            } else {
                                val before = bodyState.value.text
                                bodyState.record(TextFieldValue(updated, TextRange(updated.length)))
                                val currentTitle = title
                                withContext(Dispatchers.IO) {
                                    InboxStore.update(context, item.id, currentTitle, updated)
                                }
                                AiChangeStore.recordInboxEdit(
                                    context,
                                    "AI 整理语音笔记",
                                    item.copy(body = before),
                                )
                                savedTitle = currentTitle
                                savedBody = updated
                                toast.show("已插入 AI 整理", subtitle = "可在 AI 改动记录里撤销")
                            }
                        },
                        onFailure = { e ->
                            toast.show(e.message?.takeIf { it.isNotBlank() } ?: "AI 整理失败")
                        },
                    )
                }
            }

            VoiceNoteAction.DELETE_KEEP_CAPTIONS -> {
                val captions = meta?.let { VoiceNoteStore.captionsText(it) }.orEmpty()
                if (captions.isBlank()) {
                    toast.show("找不到这段录音的字幕，未删除")
                    return
                }
                val updated = VoiceNoteMarkdown.replaceAudioWithCaptions(
                    bodyState.value.text,
                    relPath,
                    captions,
                )
                if (updated == null) {
                    toast.show("找不到这段录音")
                    return
                }
                bodyState.record(TextFieldValue(updated, TextRange(updated.length)))
                val currentTitle = title
                scope.launch {
                    withContext(Dispatchers.IO) {
                        InboxStore.update(context, item.id, currentTitle, updated)
                    }
                    savedTitle = currentTitle
                    savedBody = updated
                    VoiceNoteStore.deleteFiles(context, relPath)
                    toast.show("音频已删除，字幕已保留")
                }
            }

            VoiceNoteAction.DELETE_ALL -> {
                val updated = VoiceNoteMarkdown.removeAudio(bodyState.value.text, relPath)
                if (updated == null) {
                    toast.show("找不到这段录音")
                    return
                }
                bodyState.record(TextFieldValue(updated, TextRange(updated.length)))
                val currentTitle = title
                scope.launch {
                    withContext(Dispatchers.IO) {
                        InboxStore.update(context, item.id, currentTitle, updated)
                    }
                    savedTitle = currentTitle
                    savedBody = updated
                    VoiceNoteStore.deleteFiles(context, relPath)
                    toast.show("音频和字幕已删除")
                }
            }
        }
    }

    // 输入停顿 1 秒自动保存：每次标题 / 正文变化都重启这个协程，只有最后一次「停住」才真正写盘
    LaunchedEffect(title, bodyState.value.text) {
        if (title == savedTitle && bodyState.value.text == savedBody) return@LaunchedEffect
        delay(1000)
        val t = title
        val b = bodyState.value.text
        if (t == savedTitle && b == savedBody) return@LaunchedEffect
        withContext(Dispatchers.IO) { InboxStore.update(context, item.id, t, b) }
        savedTitle = t
        savedBody = b
        toast.show("已自动保存")
    }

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
                NoteRepository.saveAttachment(context, item.category, uri, name)?.let { it to name }
            }
            if (result != null) {
                val (rel, name) = result
                val snippet = if (isImage) "![图片]($rel)" else "[📎 $name]($rel)"
                bodyState.record(insertSnippet(bodyState.value, snippet))
            } else {
                toast.show("附件添加失败，请先新建项目并选择文件夹")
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
                "相册",
                icon = { MochiLucideIcon("image-plus", tint = it) },
                onClick = {
                    pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
            ),
            MochiItem(
                "文件",
                icon = { MochiLucideIcon("paperclip", tint = it) },
                onClick = { pickFile.launch(arrayOf("*/*")) },
            ),
        )
    }

    val categories by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) { NoteRepository.listCategories(context) }
    }

    // 转笔记：选分类 → 存成正式笔记 → 条目标「已转」，不删原条目
    fun convertToNote(folder: String?) {
        scope.launch {
            val note = withContext(Dispatchers.IO) {
                NoteRepository.create(context, folder, title.ifBlank { "未命名" }, bodyState.value.text)
            }
            if (note == null) {
                toast.show("保存失败，请先新建项目并选择文件夹")
            } else {
                withContext(Dispatchers.IO) { InboxStore.markConverted(context, item.id, note.uri) }
                notesRefresh.value++
                toast.show("已转成笔记「${note.title}」")
                showCategoryPicker = false
                nav.pop()
            }
        }
    }

    // 更多菜单：问 AI / 转笔记 / 预览（编辑）/ 删除
    val moreItems = remember(preview) {
        persistentListOf(
            MochiItem(
                "问 AI",
                icon = { MochiLucideIcon("bot", tint = it) },
                onClick = {
                    saveNow()
                    aiScope.setInbox(setOf(item.id))
                    onOpenAi()
                    nav.popTo(0)
                },
            ),
            MochiItem(
                "转笔记",
                icon = { MochiLucideIcon("file-check-2", tint = it) },
                onClick = { showCategoryPicker = true },
            ),
            MochiItem(
                if (preview) "编辑" else "预览",
                icon = { MochiLucideIcon(if (preview) "pencil" else "eye", tint = it) },
                onClick = { preview = !preview },
            ),
            MochiItem(
                "删除",
                destructive = true,
                divider = true,
                icon = { MochiLucideIcon("trash", tint = it) },
                onClick = { confirmDelete = true },
            ),
        )
    }

    GlassPage {
        Box(Modifier.fillMaxSize()) {
            EditorGlassHost(
                content = {
            MochiCompactTitleScaffold(
                title = "${bodyState.value.text.count { !it.isWhitespace() }} 字",
                scrollState = editScroll,
                contentSpacing = 0.dp,
                navigationIcon = {
                    MochiBackButton(onClick = {
                        saveNow()
                        nav.pop()
                    })
                },
                actions = {
                    // 字数在顶栏正中；右侧只放撤销/重做和更多
                    if (!preview) UndoRedoButton(bodyState)
                    MochiIconDropdown(
                        expanded = moreOpen,
                        onExpandedChange = { moreOpen = it },
                        items = moreItems,
                        onItemClick = {},
                        size = MochiButtonDefaults.BarItemSize,
                        barGlass = true,
                        colors = MochiDropdownDefaults.dropdownColors(
                            buttonColor = MochiButtonDefaults.barColors().container,
                            buttonContentColor = MochiButtonDefaults.barColors().content,
                            panelColor = if (MochiTheme.colorScheme.isDark) {
                                MochiTheme.colorScheme.surfaceContainerHighest
                            } else {
                                Color.White
                            },
                        ),
                    ) {
                        MochiLucideIcon("ellipsis", size = 22.dp, contentDescription = "更多")
                    }
                },
            ) {
                if (preview) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            title.ifBlank { "无标题" },
                            style = MochiTheme.textStyles.headlineMedium,
                            color = MochiTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(12.dp))
                        if (bodyState.value.text.isBlank()) {
                            Text(
                                "（这还是一张空草稿）",
                                style = MochiTheme.textStyles.subhead,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            MarkdownView(
                                markdown = bodyState.value.text,
                                modifier = Modifier.fillMaxWidth(),
                                selectable = true,
                                onVoiceAction = { action, relPath ->
                                    handleVoiceAction(action, relPath)
                                },
                                onTaskToggle = { line ->
                                    val nextText = SubtaskMarkdown.toggleTask(bodyState.value.text, line)
                                    if (nextText != null) {
                                        bodyState.record(TextFieldValue(nextText, TextRange(nextText.length)))
                                        saveNow()
                                    }
                                },
                                onTaskMenu = { line ->
                                    buildTaskMenuItems(
                                        markdown = bodyState.value.text,
                                        sourceLine = line,
                                        onAddChild = { taskDialog = TaskDialogState.AddChild(it) },
                                        onMove = { source, target ->
                                            applyTaskMarkdown(
                                                SubtaskMarkdown.moveTask(bodyState.value.text, source, target),
                                                if (target == null) "已提升为顶层待办" else "已移动待办",
                                                false,
                                            )
                                        },
                                        onAi = { taskDialog = TaskDialogState.AiBreakdown(it) },
                                        onDelete = { taskDialog = TaskDialogState.Delete(it) },
                                    )
                                },
                            )
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                } else {
                    BasicTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        textStyle = MochiTheme.textStyles.headlineMedium.copy(
                            color = MochiTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MochiTheme.colorScheme.onSurface),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            Box {
                                if (title.isEmpty()) {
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

                    EditorBodyField(
                        bodyState = bodyState,
                        bodyStyle = MochiTheme.textStyles.body.copy(color = MochiTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MochiTheme.colorScheme.onSurface),
                        placeholder = "开始输入…",
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(bodyFocusRequester),
                    )

                    // 底部让位给悬浮工具栏
                    Spacer(Modifier.height(120.dp))
                }
            }
                },
                toolbar = {
            if (!preview) EditorBottomToolbar(
                state = bodyState,
                attachItems = attachItems,
                attachOpen = attachOpen,
                onAttachOpenChange = { attachOpen = it },
                onInsertTable = {
                    showTableSizePicker = true
                },
                onInsertMindMap = {
                    mindMapDraft = "# 主题\n- 分支一\n- 分支二"
                    mindMapComposer = true
                },
                onOpenList = { kind -> listComposerKind = kind },
                voiceFolder = item.category,
                onVoiceMarkdown = { markdown ->
                    val before = bodyState.value.text
                    bodyState.record(insertSnippet(bodyState.value, markdown))
                    if (markdown.contains("**AI 整理**")) {
                        AiChangeStore.recordInboxEdit(
                            context,
                            "AI 整理语音笔记",
                            item.copy(body = before),
                        )
                        toast.show("已插入 AI 整理", subtitle = "可在 AI 改动记录里撤销")
                    }
                    if (markdown.lineSequence().any { VOICE_LINK_LINE.matchEntire(it.trim()) != null }) {
                        preview = true
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
                },
            )

        }

        // 思维导图可视化编辑器：完成插回正文
        if (mindMapComposer) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(MochiDefaults.groupedBackground()),
            ) {
                MochiTitleBar(
                    title = "思维导图",
                    navigationIcon = { MochiBackButton(onClick = { mindMapComposer = false }) },
                    actions = {
                        MochiBarIconButton(
                            onClick = {
                                val snippet = "```mindmap\n${mindMapDraft.trimEnd()}\n```"
                                bodyState.record(insertSnippet(bodyState.value, snippet))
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

        // 表格可视化编辑器：完成插回标准 Markdown
        if (tableComposer) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(MochiDefaults.groupedBackground()),
            ) {
                MochiTitleBar(
                    title = "表格",
                    navigationIcon = { MochiBackButton(onClick = { tableComposer = false }) },
                    actions = {
                        MochiBarIconButton(
                            onClick = {
                                bodyState.record(insertSnippet(bodyState.value, tableDraft.trimEnd()))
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

        // 列表可视化编辑器：在这里创建 / 编辑列表项，完成把 Markdown 列表写回正文
        listComposerKind?.let { kind ->
            ListComposer(
                kind = kind,
                onCancel = { listComposerKind = null },
                onDone = { markdown ->
                    val snippet = markdown.trim()
                    if (snippet.isNotBlank()) {
                        bodyState.record(insertSnippet(bodyState.value, snippet))
                    }
                    listComposerKind = null
                },
            )
        }
    }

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
            title = "转到分类",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
            ),
        ) {
            MochiDialogScrollContent {
                MochiListSection {
                    MochiListRow(
                        title = "全部笔记",
                        leading = { MochiLucideIcon("notebook-text") },
                        onClick = { convertToNote(null) },
                    )
                    categories.forEach { c ->
                        MochiListRow(
                            title = c,
                            leading = { MochiLucideIcon("folder") },
                            onClick = { convertToNote(c) },
                        )
                    }
                }
            }
        }
    }

    TaskMenuDialogs(
        dialog = taskDialog,
        markdown = { bodyState.value.text },
        noteTitle = title,
        toast = toast,
        onDismiss = { taskDialog = null },
        onChange = { newMd, message, ai, cursor -> applyTaskMarkdown(newMd, message, ai, cursor) },
    )

    if (confirmDelete) {
        MochiDialog(
            visible = true,
            onDismissRequest = { confirmDelete = false },
            title = "删除这条草稿？",
            message = "删除后无法恢复。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { confirmDelete = false },
                MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                    InboxStore.delete(context, item.id)
                    confirmDelete = false
                    toast.show("已删除")
                    nav.pop()
                },
            ),
        )
    }
}
