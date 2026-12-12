package com.catnote.notes

/**
 * AI 页：基于授权范围内的笔记做问答。顶部标题栏左边是「提问范围」，
 * 底部是跟随键盘的输入条（可展开全屏输入），支持历史对话、长按复制 / 存为笔记。
 */


import android.content.Context
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiComposerBar
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogScrollContent
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiIconDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiRemovableChip
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.MochiToolbarScaffold
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.mochiTopBandBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.effect.mask.mochiScrollEdgeBlur
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.LocalMochiBottomBarInset
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun authorizedNotes(context: Context, scope: AiScopeDraft): List<AiNote> {
    val all = NoteRepository.listNotes(context)
    val noteUri = scope.noteUri
    val category = scope.category
    val selected = when {
        noteUri != null -> all.filter { it.uri == noteUri }
        category.isNullOrBlank() -> all
        else -> all.filter { n -> n.folder == category || n.folder.startsWith("$category/") }
    }
    return selected.map { AiNote(it.title, it.folder, NoteRepository.read(context, it.uri)) }
}

private fun formatSessionDate(ts: Long): String =
    SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(Date(ts))

@Composable
fun AiTab(
    nav: MochiNavigator,
    toast: MochiToastState,
    editorTarget: MutableState<EditorTarget?>,
    aiScope: AiScopeDraft,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by rememberSaveable { mutableStateOf("") }
    var showScopePicker by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var fullscreenInput by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    // 当前对话：sessionId 为 null 表示还没落盘的新对话
    var sessionId by rememberSaveable { mutableStateOf<String?>(null) }
    val messages = remember { mutableStateListOf<ChatMessage>() }
    val listState = rememberLazyListState()
    // 待发送的附件（图片 / 文件，都是复制进应用私有目录后的本地文件）
    val pendingAttachments = remember { mutableStateListOf<ChatAttachment>() }
    var attachOpen by remember { mutableStateOf(false) }

    // 从系统相册选图：选完在后台压缩存盘，再挂到输入坞上
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val path = withContext(Dispatchers.IO) { ChatImages.save(context, uri) }
                if (path == null) {
                    toast.show("图片读取失败，换一张试试")
                } else {
                    pendingAttachments.add(ChatAttachment("image", path, "图片"))
                    val model = Prefs.getAiModel(context)
                    if (model.isNotBlank() && !modelSupportsVision(model)) {
                        toast.show("当前模型可能看不了图，可在设置里换成支持看图的模型")
                    }
                }
            }
        }
    }

    // 从系统文件选择器选文件：复制进私有目录，发送时读取里面的文字
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val saved = withContext(Dispatchers.IO) { ChatFiles.save(context, uri) }
                if (saved == null) {
                    toast.show("文件读取失败，换一个试试")
                } else {
                    pendingAttachments.add(ChatAttachment("file", saved.first, saved.second))
                }
            }
        }
    }

    val categories = remember { NoteRepository.listCategories(context) }
    val configured = Prefs.isAiConfigured(context)

    // 对话有内容就自动存盘（标题取首条提问；纯图片提问就叫「图片提问」）
    LaunchedEffect(messages.size) {
        if (messages.isEmpty()) return@LaunchedEffect
        val id = sessionId ?: ChatStore.newId().also { sessionId = it }
        val firstUser = messages.firstOrNull { it.role == "user" }
        val title = firstUser?.text?.replace('\n', ' ')?.trim()?.take(20)?.takeIf { it.isNotBlank() }
            ?: if (firstUser != null) "图片提问" else "新对话"
        ChatStore.save(
            context,
            ChatSession(id, title, System.currentTimeMillis(), messages.toMutableList()),
        )
    }

    // 新消息到来时滚到最新一条（reverseLayout 下 index 0 在底部）
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(0)
    }

    fun newChat() {
        messages.clear()
        sessionId = null
        input = ""
        pendingAttachments.clear()
    }

    fun send() {
        val q = input.trim()
        val atts = pendingAttachments.toList()
        if ((q.isBlank() && atts.isEmpty()) || loading || !configured) return
        input = ""
        pendingAttachments.clear()
        attachOpen = false
        messages.add(ChatMessage("user", q, attachments = atts))
        loading = true
        scope.launch {
            val notes = authorizedNotes(context, aiScope)
            val ctx = AiClient.buildContext(notes)
            // 检测到「联网搜索 / 上网搜 / 搜一下」这类话就先去网上找，再把结果给 AI
            val webQuery = extractWebQuery(q)
            val webResults = if (webQuery != null) WebSearch.search(webQuery) else emptyList()
            val system = "你是 CatNote 的笔记助手，也是一个知识丰富的大模型。回答规则：\n" +
                "1. 用户的问题如果在「笔记（文档）」里能找到答案，优先按文档回答，不要与文档冲突，并说明这是笔记里的内容。\n" +
                "2. 【硬性要求】文档里没有的内容，你必须直接用你自己训练时学到的知识来回答，就像正常的大模型助手一样。禁止因为「文档里没有」就说「不知道」「无法回答」「不要编造」；只有当你对这个知识点确实完全不了解时，才可以说不知道。\n" +
                "3. 本次消息里如果提供了「网络搜索结果」，涉及现实世界、最新信息或需要核实的事实，优先基于这些结果回答；如果没有提供网络搜索结果，就照常按第 2 条用自身知识回答，不要反复说「联网失败」或「没有搜索结果」。\n" +
                "4. 回答末尾分段落标注来源，只写你实际用到的来源：\n" +
                "   「根据我的笔记：」写来自文档的结论；\n" +
                "   「来自联网搜索：」写来自网络搜索的结论；\n" +
                "   「来自我的知识：」写来自你自身知识的结论（这部分未经联网核实，可能过时或不准确）。\n" +
                "笔记的名称和分类都在上下文的「笔记目录」里，提到某篇笔记时请写出它的名称。"
            val ask = q.ifBlank { "请看看这些附件，说明里面有什么、要点是什么。" }

            // 附件准备放 IO 线程：图片转 base64，文件读文本内容
            val imgs = atts.filter { it.kind == "image" }
            val files = atts.filter { it.kind == "file" }
            val (encoded, fileTexts) = withContext(Dispatchers.IO) {
                val enc = imgs.mapNotNull { ChatImages.encode(it.path) }
                val ft = files.map { it to ChatFiles.text(it.path) }
                enc to ft
            }

            val user = buildString {
                if (ctx.isNotBlank()) {
                    append("以下是授权范围内的笔记（「笔记目录」列出了全部笔记的名称，正文可能按篇截取）：\n\n")
                    append(ctx)
                    append("\n\n")
                }
                if (fileTexts.isNotEmpty()) {
                    append("用户还上传了以下文件：\n")
                    fileTexts.forEach { (f, content) ->
                        append("【文件：${f.name}】\n")
                        if (content.isBlank()) {
                            append("（该文件是二进制或无法读取文字，只提供了文件名，没有正文内容）\n\n")
                        } else {
                            append("```\n").append(content).append("\n```\n\n")
                        }
                    }
                }
                if (webQuery != null) {
                    if (webResults.isNotEmpty()) {
                        append("用户要求联网搜索，搜索词是「").append(webQuery).append("」，以下是网络上找到的内容：\n")
                        webResults.forEachIndexed { i, r ->
                            append(i + 1).append(". ").append(r.title).append("\n")
                            if (r.url.isNotBlank()) append("   链接：").append(r.url).append("\n")
                            if (r.snippet.isNotBlank()) append("   摘要：").append(r.snippet).append("\n")
                        }
                        append("\n")
                        append("回答时请严格区分：哪些结论来自上面的笔记、哪些来自网络搜索，并按规则分别标注来源。\n\n")
                    } else {
                        append("（说明：这次联网搜索没有取到内容，但这不影响你回答。你仍然必须用你自己学过的知识，把用户问的这个问题认真、完整地回答出来，不要再说「联网失败」「没有搜索结果」「无法回答」「不知道」这类话，除非你对这个知识点确实完全没有印象。回答后请标注「来自我的知识」。）\n\n")
                    }
                }
                append("请回答：").append(ask)
            }
            val result = AiClient.chat(AiClient.currentConfig(context), system, user, encoded)
            val text = result.getOrElse { e ->
                val msg = e.message ?: e.javaClass.simpleName
                when {
                    msg.contains("401") ->
                        "请求失败：$msg\n\n提示：401 说明鉴权没通过，一般是 API Key 填错、Key 已过期/欠费，或者 Key 和所选的服务商不是同一家。请到设置里检查 API Key。"
                    msg.contains("Invalid host") || msg.contains("Unable to resolve host") ->
                        "请求失败：$msg\n\n提示：接口地址不对。请到「设置 → AI 服务」重新选择一次服务商（地址会自动填好），只要再确认 API Key 就行。"
                    msg.contains("image", ignoreCase = true) || msg.contains("vision", ignoreCase = true) ||
                        msg.contains("multimodal", ignoreCase = true) ->
                        "请求失败：$msg\n\n提示：当前模型不接受图片。请到「设置 → AI 服务」换一个能看图的模型（如 glm-4v-flash、gpt-4o、qwen-vl-max）。"
                    msg.contains("timeout", ignoreCase = true) || msg.contains("connect", ignoreCase = true) ->
                        "请求失败：$msg\n\n提示：连不上服务器，请检查手机网络后重试。"
                    else -> "请求失败：$msg"
                }
            }
            messages.add(ChatMessage("assistant", text))
            loading = false
        }
    }

    // ComposerBar 自带 ime + navigationBars 避让，会跟随键盘；键盘弹出时不额外留 Dock 空距，让输入框贴住键盘
    val density = LocalDensity.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val navBottom = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    val dockContent = if (imeVisible) 0.dp else (LocalMochiBottomBarInset.current - navBottom).coerceAtLeast(0.dp)

    // 输入坞里的两个插槽：待发送附件芯片行 + 展开面板（相册 / 文件 / 全屏输入）
    val attachmentsSlot: (@Composable () -> Unit)? =
        if (pendingAttachments.isEmpty()) {
            null
        } else {
            {
                AttachmentChips(
                    attachments = pendingAttachments,
                    onRemove = { a ->
                        pendingAttachments.remove(a)
                        if (a.kind == "image") ChatImages.delete(a.path) else ChatFiles.delete(a.path)
                    },
                )
            }
        }
    // 顶栏「提问范围」的菜单项：和附件菜单同款悬浮菜单，不用弹窗
    val scopeItems = remember(categories, aiScope.noteUri, aiScope.noteTitle, aiScope.category) {
        buildList {
            if (aiScope.noteUri != null) {
                add(
                    MochiItem(
                        aiScope.noteTitle ?: "当前笔记",
                        icon = { MochiLucideIcon("file-text", tint = it) },
                        checked = true,
                        onClick = { showScopePicker = false },
                    ),
                )
            }
            add(
                MochiItem(
                    "全部笔记",
                    icon = { MochiLucideIcon("notebook-text", tint = it) },
                    checked = aiScope.noteUri == null && aiScope.category == null,
                    onClick = {
                        aiScope.noteUri = null
                        aiScope.noteTitle = null
                        aiScope.category = null
                        showScopePicker = false
                    },
                ),
            )
            categories.forEach { c ->
                add(
                    MochiItem(
                        c,
                        icon = { MochiLucideIcon("folder", tint = it) },
                        checked = aiScope.noteUri == null && aiScope.category == c,
                        onClick = {
                            aiScope.noteUri = null
                            aiScope.noteTitle = null
                            aiScope.category = c
                            showScopePicker = false
                        },
                    ),
                )
            }
        }.toPersistentList()
    }
    // 输入条左边 + 的展开菜单：点加号在按钮旁弹出（常见 AI 软件的交互），不再从底部展开托盘
    val attachItems = remember {
        persistentListOf(
            MochiItem(
                "相册",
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
                icon = { MochiLucideIcon("file-text", tint = it) },
                onClick = {
                    attachOpen = false
                    pickFile.launch(arrayOf("*/*"))
                },
            ),
            MochiItem(
                "全屏写",
                icon = { MochiLucideIcon("maximize-2", tint = it) },
                onClick = {
                    attachOpen = false
                    fullscreenInput = true
                },
            ),
        )
    }

    if (fullscreenInput) {
        // 全屏输入：像新建笔记那样整页都能写，顶部一个发送键
        Column(
            Modifier
                .fillMaxSize()
                .background(MochiDefaults.groupedBackground())
                .imePadding(),
        ) {
            MochiTitleBar(
                title = "输入",
                background = MochiDefaults.groupedBackground(),
                navigationIcon = {
                    MochiBarButton(text = "取消", onClick = { fullscreenInput = false })
                },
                actions = {
                    MochiBarButton(text = "发送", onClick = { send(); fullscreenInput = false })
                },
            )
            AttachmentChips(
                attachments = pendingAttachments,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                onRemove = { a ->
                    pendingAttachments.remove(a)
                    if (a.kind == "image") ChatImages.delete(a.path) else ChatFiles.delete(a.path)
                },
            )
            BasicTextField(
                value = input,
                onValueChange = { input = it },
                textStyle = MochiTheme.textStyles.body.copy(color = MochiTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MochiTheme.colorScheme.onSurface),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                decorationBox = { inner ->
                    Box {
                        if (input.isEmpty()) {
                            Text(
                                "基于我的笔记提问…",
                                style = MochiTheme.textStyles.body,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        inner()
                    }
                },
            )
        }
    } else {
    // 用 GlassPage（纯色玻璃来源）替代 MochiToolbarScaffold：菜单仍是液态玻璃观感，但不会整页录制导致闪退
    GlassPage {
        // 消息列表铺满全屏、顶栏浮在上面：滚进栏下的消息透出渐变模糊
        Box(Modifier.fillMaxSize()) {
            if (!configured) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    MochiEmptyState(
                        title = "还没有配置 AI",
                        message = "在设置里选好服务商和模型，填入 API Key 后，就能基于你的笔记提问。",
                        icon = { MochiLucideIcon("key", size = 48.dp) },
                        action = {
                            MochiButton(onClick = onOpenSettings) { Text("去配置") }
                        },
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        // 键盘弹出时消息列表跟着上抬，别让最新消息被键盘挡住
                        .imePadding()
                        // 消息滚进顶栏下方时做渐变模糊
                        .mochiScrollEdgeBlur(titleBarBottom()),
                    reverseLayout = true,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = titleBarBottom() + 8.dp,
                        bottom = dockContent + 88.dp,
                    ),
                ) {
                    if (loading) {
                        item(key = "loading") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(vertical = 6.dp),
                            ) {
                                MochiActivityIndicator()
                                Text(
                                    "正在思考…",
                                    style = MochiTheme.textStyles.subhead,
                                    color = MochiTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    items(messages.size) { i ->
                        val m = messages.getOrNull(messages.size - 1 - i) ?: return@items
                        ChatBubble(context, m, toast)
                    }
                }
            }

            // 顶栏最后画，浮在消息列表上面
            MochiTitleBar(
                title = "",
                background = MochiDefaults.groupedBackground(),
                // 历史对话在最左、新建对话在最右，提问范围居中，两边对称
                navigationIcon = {
                    MochiBarIconButton(onClick = { showHistory = true }) {
                        MochiLucideIcon("messages-square", size = 22.dp, contentDescription = "历史对话")
                    }
                },
                // 提问范围放在顶栏正中：液态玻璃胶囊按钮，点开在按钮下方弹悬浮菜单
                titleContent = {
                    MochiDropdown(
                        expanded = showScopePicker,
                        onExpandedChange = { showScopePicker = it },
                        items = scopeItems,
                        onItemClick = {},
                        behavior = MochiDropdownDefaults.behavior(upward = false),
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
                        Text(
                            text = aiScope.noteTitle ?: aiScope.category ?: "全部笔记",
                            style = MochiTheme.textStyles.navTitle,
                            color = MochiTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.width(4.dp))
                        MochiLucideIcon(
                            "chevron-down",
                            size = 14.dp,
                            tint = MochiTheme.colorScheme.onSurface,
                            contentDescription = null,
                        )
                    }
                },
                actions = {
                    MochiBarIconButton(onClick = { newChat() }) {
                        MochiLucideIcon("plus", size = 22.dp, contentDescription = "新建对话")
                    }
                },
            )
        }

        // 底部输入坞（原 toolbar 槽）：直接叠在外层 Box 底部
        if (configured) {
            MochiComposerBar(
                value = input,
                onValueChange = { input = it },
                onSend = { send() },
                placeholder = "基于我的笔记提问…",
                canSend = input.isNotBlank() || pendingAttachments.isNotEmpty(),
                attachmentsRow = attachmentsSlot,
                leadingButton = {
                    MochiIconDropdown(
                        expanded = attachOpen,
                        onExpandedChange = { attachOpen = it },
                        items = attachItems,
                        onItemClick = {},
                        size = 38.dp,
                        behavior = MochiDropdownDefaults.iconBehavior(upward = true),
                    ) {
                        MochiLucideIcon("plus", size = 22.dp, contentDescription = "添加附件")
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = dockContent),
            )
        }
    }
    }

    if (showHistory) {
        var sessions by remember { mutableStateOf(ChatStore.list(context)) }
        MochiDialog(
            visible = true,
            onDismissRequest = { showHistory = false },
            title = "历史对话",
            actions = persistentListOf(
                MochiDialogAction("关闭", MochiDialogActionRole.Cancel),
            ),
        ) {
            MochiDialogScrollContent {
                if (sessions.isEmpty()) {
                    Text(
                        "还没有历史对话。",
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    MochiListSection {
                        sessions.forEach { s ->
                            MochiListRow(
                                title = s.title,
                                value = formatSessionDate(s.updatedAt),
                                leading = { MochiLucideIcon("message-square") },
                                trailing = {
                                    MochiIconButton(
                                        onClick = {
                                            ChatStore.delete(context, s.id)
                                            if (sessionId == s.id) newChat()
                                            sessions = ChatStore.list(context)
                                            toast.show("已删除对话")
                                        },
                                        size = 36.dp,
                                    ) {
                                        MochiLucideIcon(
                                            "trash",
                                            size = 16.dp,
                                            tint = MochiTheme.colorScheme.error,
                                            contentDescription = "删除对话",
                                        )
                                    }
                                },
                                onClick = {
                                    sessionId = s.id
                                    messages.clear()
                                    messages.addAll(s.messages)
                                    showHistory = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }

}

@Composable
private fun ChatBubble(context: Context, m: ChatMessage, toast: MochiToastState) {
    val isUser = m.role == "user"
    val clipboard = LocalClipboardManager.current
    // 长按 AI 回复：复制全文 / 存成一篇笔记（存笔记时先选分类）
    val menuItems = remember(m.text) {
        val title = m.text.lineSequence().firstOrNull { it.isNotBlank() }
            ?.removePrefix("#")?.trim()?.take(24) ?: "AI 回复"
        val categories = NoteRepository.listCategories(context)
        fun saveTo(folder: String?) {
            val note = NoteRepository.create(context, folder, title, m.text)
            toast.show(if (note != null) "已存为笔记" else "保存失败，请先在设置里选择存储位置")
        }
        buildList {
            add(
                MochiItem(
                    "复制",
                    icon = { MochiLucideIcon("copy", tint = it) },
                    onClick = {
                        clipboard.setText(AnnotatedString(m.text))
                        toast.show("已复制")
                    },
                ),
            )
            add(
                MochiItem(
                    "存为笔记",
                    icon = { MochiLucideIcon("notebook-pen", tint = it) },
                    submenu = persistentListOf(
                        *(
                            listOf(
                                MochiItem(
                                    "无分类",
                                    icon = { MochiLucideIcon("folder", tint = it) },
                                    onClick = { saveTo(null) },
                                ),
                            ) + categories.map { c ->
                                MochiItem(
                                    c,
                                    icon = { MochiLucideIcon("folder", tint = it) },
                                    onClick = { saveTo(c) },
                                )
                            }
                        ).toTypedArray(),
                    ),
                ),
            )
        }.toPersistentList()
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        val bubble: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        // 组件库标准配色：用户气泡主色、AI 气泡分组卡片色
                        color = if (isUser) MochiTheme.colorScheme.primary
                        else MochiDefaults.groupedContainer(),
                        shape = MochiRoundedRectangle(18.dp),
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 用户发的图 / 文件显示在气泡上方
                m.attachments.forEach { a ->
                    if (a.kind == "image") {
                        ChatImage(a.path)
                    } else {
                        ChatFileRow(a.name, isUser)
                    }
                }
                if (m.text.isNotBlank()) {
                    if (isUser) {
                        Text(
                            text = m.text,
                            style = MochiTheme.textStyles.body,
                            color = MochiTheme.colorScheme.onPrimary,
                        )
                    } else {
                        MarkdownView(m.text, Modifier.fillMaxWidth())
                    }
                }
            }
        }
        if (isUser) {
            bubble()
        } else {
            MochiContextMenu(items = menuItems) { bubble() }
        }
    }
}

/** 对话气泡里的一张图片（本地文件，按宽度撑满、圆角裁切）。 */
@Composable
private fun ChatImage(path: String) {
    val bmp = remember(path) { runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
    if (bmp == null) return
    Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = "图片",
        contentScale = ContentScale.FillWidth,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MochiRoundedRectangle(12.dp)),
    )
}

/** 对话气泡里的一个文件附件：文件图标 + 文件名。 */
@Composable
private fun ChatFileRow(name: String, onPrimary: Boolean) {
    val contentColor = if (onPrimary) MochiTheme.colorScheme.onPrimary else MochiTheme.colorScheme.onSurface
    val containerColor = if (onPrimary) {
        MochiTheme.colorScheme.onPrimary.copy(alpha = 0.14f)
    } else {
        MochiTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MochiRoundedRectangle(10.dp))
            .background(containerColor)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MochiLucideIcon("file-text", size = 18.dp, tint = contentColor)
        Text(
            name,
            style = MochiTheme.textStyles.body,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 输入坞上的待发送附件：用组件库的芯片组，点整块芯片就能去掉。 */
@Composable
private fun AttachmentChips(
    attachments: List<ChatAttachment>,
    modifier: Modifier = Modifier,
    onRemove: (ChatAttachment) -> Unit,
) {
    if (attachments.isEmpty()) return
    MochiChipGroup(
        modifier = modifier.fillMaxWidth(),
        wrap = true,
        contentPadding = PaddingValues(0.dp),
    ) {
        attachments.forEach { a ->
            MochiRemovableChip(
                label = if (a.kind == "image") "图片" else a.name,
                onRemove = { onRemove(a) },
            )
        }
    }
}

/** 输入条左边 + 的展开菜单用的是 [MochiIconDropdown]，见上方 AiTab。 */
