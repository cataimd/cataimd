package com.catnote.notes

/**
 * AI 页：基于授权范围内的笔记 / 中转站做问答。顶部标题栏左边是历史对话、右边是新建对话，
 * 中间是提问范围（液态玻璃按钮，点开弹范围选择）。底部是跟随键盘的输入条（可展开全屏输入）。
 * AI 回复可复制 / 转笔记 / 分享（正式范围），或复制 / 采纳并合并 / 分享（中转站范围）。
 */

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiComposerBar
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.basic.MochiDialogScrollContent
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiPopoverBox
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiIconDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiRemovableChip
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.mochiTopBandBackdropSource
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.LocalMochiBottomBarInset
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 正式笔记范围：弹窗勾选的 URI / 单篇 / 分类 / 全部；中转站范围只在额外勾选正式笔记时才读。 */
private fun authorizedNotes(context: Context, scope: AiScopeDraft): List<AiNote> {
    val all = NoteRepository.listNotes(context)
    val selected = when {
        scope.inboxScope && scope.selectedNoteUris.isEmpty() -> emptyList()
        scope.selectedNoteUris.isNotEmpty() -> all.filter { it.uri in scope.selectedNoteUris }
        scope.noteUri != null -> all.filter { it.uri == scope.noteUri }
        scope.category.isNullOrBlank() -> all
        else -> all.filter { n -> n.folder == scope.category || n.folder.startsWith("$scope.category/") }
    }
    return selected.map {
        AiNote(
            title = it.title,
            folder = it.folder,
            content = NoteSearch.text(context, it.uri),
            uri = it.uri,
        )
    }
}

/** 中转站范围：只读选中的中转站条目。 */
private fun authorizedInbox(context: Context, scope: AiScopeDraft): List<AiNote> {
    if (!scope.inboxScope || scope.inboxIds.isEmpty()) return emptyList()
    return scope.inboxIds.mapNotNull { id -> InboxStore.get(context, id) }
        .map { AiNote(it.title, "中转站", NoteSearch.withVoiceCaptions(context, it.body), "inbox:${it.id}") }
}

/** 给当前回答标注知识库范围，方便用户知道 AI 这次“看了哪里”。 */
private fun aiScopeLabel(scope: AiScopeDraft, noteCount: Int): String {
    val parts = mutableListOf<String>()
    if (scope.inboxScope) parts += "中转站 ${scope.inboxIds.size} 条"
    when {
        scope.noteUri != null -> parts += "当前笔记：${scope.noteTitle?.takeIf { it.isNotBlank() } ?: "未命名"}"
        !scope.category.isNullOrBlank() -> parts += "分类：${scope.category}"
        scope.selectedNoteUris.isNotEmpty() -> parts += "选定笔记 ${scope.selectedNoteUris.size} 篇"
        scope.inboxScope && scope.inboxIds.isNotEmpty() -> Unit
        else -> parts += "项目全部笔记 $noteCount 篇"
    }
    return parts.joinToString(" + ").ifBlank { "无笔记" }
}

internal fun formatSessionDate(ts: Long): String =
    SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(Date(ts))

@Composable
fun AiTab(
    nav: MochiNavigator,
    toast: MochiToastState,
    editorTarget: MutableState<EditorTarget?>,
    aiScope: AiScopeDraft,
    onOpenSettings: () -> Unit,
    openChatSessionId: MutableState<String?>,
    notesRefresh: MutableState<Int>,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var input by rememberSaveable { mutableStateOf("") }
    var webSearchEnabled by remember { mutableStateOf(Prefs.isWebSearchEnabled(context)) }
    val changesSheetState = rememberMochiSheetState()
    // 提问范围弹窗（标准 MochiDialog：中转站 / 全部笔记 / 全部 多选）
    var showContentPicker by remember { mutableStateOf(false) }
    var fullscreenInput by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    // 正式范围回复「转笔记」：先选分类
    var noteReplyToSave by remember { mutableStateOf<String?>(null) }
    var showNoteSavePicker by remember { mutableStateOf(false) }
    // 当前对话：sessionId 为 null 表示还没落盘的新对话
    var sessionId by rememberSaveable { mutableStateOf<String?>(null) }
    // 切换对话时递增；旧请求的迟到结果不能写进新对话
    var chatEpoch by remember { mutableStateOf(0) }
    val messages = remember { mutableStateListOf<ChatMessage>() }
    val listState = rememberLazyListState()
    // 待发送的附件（图片 / 文件，都是复制进应用私有目录后的本地文件）
    val pendingAttachments = remember { mutableStateListOf<ChatAttachment>() }
    var attachOpen by remember { mutableStateOf(false) }

    /** 保存当前会话；切换新对话 / 打开历史对话前先同步落盘，避免状态被覆盖前还没写文件。 */
    fun persistCurrentChat(): Boolean {
        if (messages.isEmpty()) return true
        val id = sessionId ?: ChatStore.newId().also { sessionId = it }
        val firstUser = messages.firstOrNull { it.role == "user" }
        val title = firstUser?.text?.replace('\n', ' ')?.trim()?.take(20)?.takeIf { it.isNotBlank() }
            ?: if (firstUser != null) "图片提问" else "新对话"
        val saved = ChatStore.save(
            context,
            ChatSession(id, title, System.currentTimeMillis(), messages.toMutableList()),
        )
        if (!saved) toast.show("对话保存失败，请检查存储空间")
        return saved
    }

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

    // 历史页点某条对话后，在这里打开它
    LaunchedEffect(openChatSessionId.value) {
        val id = openChatSessionId.value ?: return@LaunchedEffect
        val s = withContext(Dispatchers.IO) { ChatStore.list(context).firstOrNull { it.id == id } }
        if (s == null) {
            openChatSessionId.value = null
            return@LaunchedEffect
        }
        if (!persistCurrentChat()) {
            openChatSessionId.value = null
            return@LaunchedEffect
        }
        chatEpoch++
        loading = false
        sessionId = s.id
        messages.clear()
        messages.addAll(s.messages)
        openChatSessionId.value = null
    }

    // 对话有内容就自动存盘（标题取首条提问前 20 字）
    LaunchedEffect(messages.size) {
        if (messages.isEmpty()) return@LaunchedEffect
        persistCurrentChat()
    }

    // 新消息到来时滚到最新一条（正向列表，最新在底部）
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.size)
    }

    fun newChat() {
        if (!persistCurrentChat()) return
        chatEpoch++
        loading = false
        messages.clear()
        sessionId = null
        input = ""
        pendingAttachments.clear()
        // 新对话清掉本次选中的内容，回到默认「全部笔记」
        aiScope.clearInbox()
    }

    fun toggleWebSearch() {
        val next = !webSearchEnabled
        webSearchEnabled = next
        Prefs.setWebSearchEnabled(context, next)
        toast.show(if (next) "联网搜索：由 AI 决定" else "联网搜索已关闭")
    }

    fun copyText(text: String) {
        clipboard.setText(AnnotatedString(text))
        toast.show("已复制")
    }

    fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, "分享")) }
            .onFailure { toast.show("没有可用的分享方式") }
    }

    fun openSource(source: ChatSource) {
        when (source.kind) {
            "note" -> {
                if (source.uri.isNotBlank()) {
                    editorTarget.value = EditorTarget(
                        uri = source.uri,
                        folder = source.detail.takeIf { it.isNotBlank() },
                        title = source.title,
                    )
                    nav.push("editor")
                }
            }
            "web" -> if (source.url.isNotBlank()) {
                runCatching { uriHandler.openUri(source.url) }
                    .onFailure { toast.show("无法打开这个链接") }
            }
        }
    }

    fun showChangeToast(title: String, change: AiChange?) {
        if (change == null) {
            toast.show(title)
            return
        }
        toast.show(
            title = title,
            subtitle = "点此撤销",
            durationMillis = 5000,
            onClick = {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { AiChangeStore.restore(context, change.id) }
                    if (ok) {
                        notesRefresh.value++
                        toast.show("已撤销这次 AI 改动")
                    } else {
                        toast.show("撤销失败，文件可能已经被移动或删除")
                    }
                }
            },
        )
    }

    fun saveReplyAsNote(text: String, folder: String?) {
        val title = text.lineSequence().firstOrNull { it.isNotBlank() }
            ?.removePrefix("#")?.trim()?.take(24) ?: "AI 回复"
        val note = NoteRepository.create(context, folder, title, text)
        if (note == null) {
            toast.show("保存失败，请先新建项目并选择文件夹")
        } else {
            val change = AiChangeStore.recordNoteCreated(context, "AI 存为笔记", note)
            notesRefresh.value++
            showChangeToast("已存为笔记", change)
        }
    }

    fun adoptReply(text: String) {
        if (aiScope.inboxIds.isEmpty()) {
            toast.show("请先选择中转站条目")
            return
        }
        val ids = aiScope.inboxIds.toList()
        scope.launch {
            val (newId, change) = withContext(Dispatchers.IO) {
                val before = if (ids.size == 1) InboxStore.get(context, ids.first()) else null
                val adoptedId = InboxStore.adopt(context, ids, text)
                val change = if (ids.size == 1 && before != null) {
                    val after = InboxStore.get(context, ids.first())
                    if (after != null && after.body != before.body) {
                        AiChangeStore.recordInboxEdit(context, "AI 采纳并合并", before)
                    } else {
                        null
                    }
                } else if (adoptedId != null) {
                    val item = InboxStore.get(context, adoptedId)
                    AiChangeStore.recordInboxCreated(context, "AI 采纳并合并", adoptedId, item?.title ?: "整理稿")
                } else {
                    null
                }
                adoptedId to change
            }
            val ok = if (ids.size == 1) change != null else newId != null
            if (ok) {
                showChangeToast(if (newId != null) "已生成整理稿" else "已采纳到草稿", change)
            } else {
                toast.show("采纳失败")
            }
        }
    }

    fun send() {
        val q = input.trim()
        val atts = pendingAttachments.toList()
        if ((q.isBlank() && atts.isEmpty()) || loading || !configured) return
        input = ""
        pendingAttachments.clear()
        attachOpen = false
        val epoch = chatEpoch
        messages.add(ChatMessage("user", q, attachments = atts))
        persistCurrentChat()
        loading = true
        scope.launch {
            val notes = authorizedNotes(context, aiScope)
            val inbox = authorizedInbox(context, aiScope)
            val scopeLabel = aiScopeLabel(aiScope, notes.size)
            val ctx = buildString {
                append(AiClient.buildContext(notes))
                if (inbox.isNotEmpty()) {
                    append("\n\n【中转站内容】以下是用户选中的中转站草稿（还没成型的设想，不是正式设定）：\n\n")
                    inbox.forEach { n ->
                        append("## ").append(n.title.ifBlank { "未命名" }).append("\n")
                        append(n.content.trim()).append("\n\n")
                    }
                }
            }
            val customPrompt = Prefs.getAiCustomPrompt(context).trim()
            // 联网权限由用户开关决定；开启后由 AI 自己判断要不要搜、搜什么、可以搜多条。
            val aiConfig = AiClient.currentConfig(context)
            val explicitSearch = webSearchEnabled && q.isNotBlank() && asksWebSearch(q)
            val searchPlanResult = if (webSearchEnabled && q.isNotBlank() && !explicitSearch) {
                planWebSearch(aiConfig, q, ctx, atts.isNotEmpty(), customPrompt)
            } else {
                null
            }
            val plannedQueries = searchPlanResult?.getOrNull()?.queries
            val fallbackQuery = cleanSearchQuery(q)
            val webQueries: List<String> = when {
                !webSearchEnabled || q.isBlank() -> emptyList()
                // 明确说“搜一下 / 查一下”时直接用清洗后的短查询，省掉一轮额外的 AI 规划请求
                explicitSearch -> listOfNotNull(fallbackQuery)
                plannedQueries != null && plannedQueries.isNotEmpty() -> plannedQueries
                // AI 判断不需要搜索
                plannedQueries != null -> emptyList()
                // AI 规划调用失败 / 不支持 JSON 时，用清洗后的短查询搜一次
                else -> listOfNotNull(fallbackQuery)
            }
            val webResults = if (webQueries.isNotEmpty()) WebSearch.searchMany(webQueries) else emptyList()
            val webQuery = webQueries.takeIf { it.isNotEmpty() }?.joinToString("、")
            val baseSystem = "你是 cataimd 的笔记助手，也是一个知识丰富的大模型。回答规则：\n" +
                "1. 用户的问题如果在「笔记（文档）」里能找到答案，优先按文档回答，不要与文档冲突，并说明这是笔记里的内容。\n" +
                "2. 【硬性要求】文档里没有的内容，你必须直接用你自己训练时学到的知识来回答，就像正常的大模型助手一样。禁止因为「文档里没有」就说「不知道」「无法回答」「不要编造」；只有当你对这个知识点确实完全不了解时，才可以说不知道。\n" +
                "3. 本次消息里如果提供了「网络搜索结果」，涉及现实世界、最新信息或需要核实的事实，优先基于这些结果回答；如果没有提供网络搜索结果，就照常按第 2 条用自身知识回答，不要反复说「联网失败」或「没有搜索结果」。\n" +
                "4. 来源：如果本次提供了「来源编号」，在用到某来源的句子末尾标注 [N1] / [I1] / [W1] / [F1]；只使用真实存在且确实用到的编号，不要编造。若依据你自己的训练知识回答，请标注 [K]。App 会在回答末尾展示来源，正文里不要另写来源清单。\n" +
                "笔记的名称和分类都在上下文的「笔记目录」里，提到某篇笔记时请写出它的名称。"
            val inboxSystem = "你在帮用户整理「中转站」里还没成型的设想。正式笔记是已确定的设定，只作依据和约束；中转站内容是草稿。请先梳理、指出与正式设定的冲突，只给 2–3 个方向，不要直接改写正文，除非用户要求。"
            val system = (if (aiScope.inboxScope) baseSystem + "\n\n" + inboxSystem else baseSystem) +
                (if (!webSearchEnabled) {
                    "\n\n用户当前关闭了自动联网。不要声称已联网搜索，也不要引用网络结果；只使用笔记和自身知识回答。"
                } else {
                    ""
                }) +
                (if (customPrompt.isNotBlank()) {
                    "\n\n【用户自定义提示词】\n以下要求是用户为助手设置的附加要求，请在不违背以上回答规则和来源标注要求的前提下尽量遵守：\n" + customPrompt
                } else {
                    ""
                })
            val ask = q.ifBlank { "请看看这些附件，说明里面有什么、要点是什么。" }

            // 附件准备放 IO 线程：图片转 base64，文件读文本内容
            val imgs = atts.filter { it.kind == "image" }
            val files = atts.filter { it.kind == "file" }
            val (encodedPairs, fileTexts) = withContext(Dispatchers.IO) {
                val enc = imgs.mapNotNull { a -> ChatImages.encode(a.path)?.let { a to it } }
                val ft = files.map { it to ChatFiles.text(it.path) }
                enc to ft
            }
            val encoded = encodedPairs.map { it.second }
            val citedImages = encodedPairs.map { it.first }
            val citationCtx = buildAiCitationContext(
                notes = notes,
                inbox = inbox,
                webResults = webResults,
                files = fileTexts.map { it.first },
                images = citedImages,
            )

            val user = buildString {
                if (citationCtx.promptSection.isNotBlank()) {
                    append(citationCtx.promptSection)
                    append("\n\n")
                }
                if (ctx.isNotBlank()) {
                    append("以下是授权范围内的内容（「笔记目录」列出全部正式笔记名称；若含「中转站内容」，则是用户选中的草稿）：\n\n")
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
                        append("本次已联网搜索，搜索词是「").append(webQuery).append("」，以下是网络上找到的内容：\n")
                        webResults.forEachIndexed { i, r ->
                            append(i + 1).append(". ").append(r.title).append("\n")
                            if (r.url.isNotBlank()) append("   链接：").append(r.url).append("\n")
                            if (r.snippet.isNotBlank()) append("   摘要：").append(r.snippet).append("\n")
                        }
                        append("\n")
                        append("请按来源编号引用上面的联网结果（如 [W1]）；不要编造不存在的网页或编号。\n\n")
                    } else {
                        append("（说明：这次联网搜索没有取到内容，但这不影响你回答。你仍然必须用你自己学过的知识，把用户问的这个问题认真、完整地回答出来，不要再说「联网失败」「没有搜索结果」「无法回答」「不知道」这类话，除非你对这个知识点确实完全没有印象。涉及到自身知识的句子请标注 [K]。）\n\n")
                    }
                }
                append("请回答：").append(ask)
            }
            val result = AiClient.chatRetry(aiConfig, system, user, encoded)
            if (epoch != chatEpoch) return@launch
            val answer = result.getOrNull()
            if (answer != null) {
                val (clean, sources) = applyAiCitations(answer, citationCtx)
                messages.add(
                    ChatMessage(
                        role = "assistant",
                        text = clean,
                        sources = sources,
                        scopeLabel = scopeLabel,
                        webQuery = webQuery,
                    ),
                )
                persistCurrentChat()
            } else {
                val e = result.exceptionOrNull()
                val msg = e?.message ?: e?.javaClass?.simpleName ?: "未知错误"
                val text = when {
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
                messages.add(ChatMessage("assistant", text))
                persistCurrentChat()
            }
            if (epoch == chatEpoch) loading = false
        }
    }

    // ComposerBar 自带 ime + navigationBars 避让，会跟随键盘；键盘弹出时不额外留 Dock 空距，让输入框贴住键盘
    val density = LocalDensity.current
    val imeBottom = with(density) { WindowInsets.ime.getBottom(density).toDp() }
    val navBottom = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    // Dock 栏高度进入页面时取一次固定值：收起键盘时若它还在做动画，会和 ime 动画不同步，导致输入坞先往下掉再弹回
    val bottomBarInsetAtEnter = LocalMochiBottomBarInset.current
    val bottomBarInset = remember { bottomBarInsetAtEnter }
    val dockContent = (maxOf(bottomBarInset, imeBottom) - maxOf(imeBottom, navBottom)).coerceAtLeast(0.dp)

    // 只有有附件时才显示输入坞里的附件芯片行；联网开关放到左下角的小地球按钮。
    val attachmentsSlot: (@Composable () -> Unit)? = if (pendingAttachments.isEmpty()) {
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
    // 输入条左边 + 的展开菜单：联网开关放在这里，默认由 AI 决定是否搜索。
    val attachItems = remember(webSearchEnabled, fullscreenInput) {
        buildList {
            add(
                MochiItem(
                    if (webSearchEnabled) "联网搜索：由 AI 决定" else "联网搜索：已关闭",
                    checked = webSearchEnabled,
                    icon = { MochiLucideIcon("globe", tint = it) },
                    onClick = {
                        attachOpen = false
                        toggleWebSearch()
                    },
                ),
            )
            add(
                MochiItem(
                    "相册",
                    icon = { MochiLucideIcon("image-plus", tint = it) },
                    onClick = {
                        attachOpen = false
                        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                ),
            )
            add(
                MochiItem(
                    "文件",
                    icon = { MochiLucideIcon("file-text", tint = it) },
                    onClick = {
                        attachOpen = false
                        pickFile.launch(arrayOf("*/*"))
                    },
                ),
            )
            if (!fullscreenInput) {
                add(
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
            add(
                MochiItem(
                    "AI 改动记录",
                    icon = { MochiLucideIcon("rotate-ccw", tint = it) },
                    onClick = {
                        attachOpen = false
                        changesSheetState.show()
                    },
                ),
            )
        }.toPersistentList()
    }

    if (fullscreenInput) {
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
                    MochiIconDropdown(
                        expanded = attachOpen,
                        onExpandedChange = { attachOpen = it },
                        items = attachItems,
                        onItemClick = {},
                        size = 38.dp,
                        behavior = MochiDropdownDefaults.iconBehavior(upward = false),
                    ) {
                        MochiLucideIcon("plus", size = 22.dp, contentDescription = "更多输入选项")
                    }
                    MochiBarButton(text = "发送", onClick = { send(); fullscreenInput = false })
                },
            )
            if (pendingAttachments.isNotEmpty()) {
                AttachmentChips(
                    attachments = pendingAttachments,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    onRemove = { a ->
                        pendingAttachments.remove(a)
                        if (a.kind == "image") ChatImages.delete(a.path) else ChatFiles.delete(a.path)
                    },
                )
            }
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
    GlassPage {
        Box(Modifier.fillMaxSize()) {
            MochiLazyCompactTitleScaffold(
                title = "",
                listState = listState,
                navigationIcon = {
                    MochiBarIconButton(
                        onClick = { nav.push("chat-history") },
                        navId = "ai.history",
                        contentKey = "history",
                    ) {
                        MochiLucideIcon("equal", size = 22.dp, contentDescription = "历史对话")
                    }
                },
                actions = {
                    MochiBarIconButton(onClick = { changesSheetState.show() }) {
                        MochiLucideIcon("rotate-ccw", size = 22.dp, contentDescription = "AI 改动记录")
                    }
                    MochiBarIconButton(onClick = { newChat() }) {
                        MochiLucideIcon("plus", size = 22.dp, contentDescription = "新建对话")
                    }
                },
            ) {
                if (!configured) {
                    item {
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
                    // 正向列表：旧消息在上、新消息在下；追加消息时已有消息 key 不变
                    items(messages.size, key = { it }) { i ->
                        val m = messages[i]
                        ChatBubble(
                            m = m,
                            isInboxScope = aiScope.inboxScope,
                            onCopy = { copyText(it) },
                            onToNote = { text ->
                                noteReplyToSave = text
                                showNoteSavePicker = true
                            },
                            onAdopt = { adoptReply(it) },
                            onShare = { shareText(it) },
                            onOpenSource = { openSource(it) },
                        )
                    }
                    // 底部让位给悬浮输入坞
                    item(key = "dock-space") {
                        Spacer(Modifier.height(dockContent + 88.dp))
                    }
                }
            }
            // 标题脚手架只接受 String 标题：去掉「AI」标题，把提问范围胶囊用浮层放在正中
            MochiBarButton(
                aiScope.label(),
                onClick = { showContentPicker = true },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding(),
            )
        }

        // 底部输入坞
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
                        MochiLucideIcon("plus", size = 22.dp, contentDescription = "添加附件和联网设置")
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = dockContent),
            )
        }
    }
    }

    // 提问范围：标准 MochiDialog，SegmentedControl 切换 中转站 / 全部笔记 / 全部，多选后确定
    if (showContentPicker) {
        val inboxItems by produceState(emptyList<InboxItem>()) {
            value = withContext(Dispatchers.IO) { InboxStore.list(context) }
        }
        val notes by produceState(emptyList<Note>()) {
            value = withContext(Dispatchers.IO) { NoteRepository.listNotes(context) }
        }
        var tab by remember { mutableStateOf(0) }
        var selInbox by remember { mutableStateOf(aiScope.inboxIds) }
        var selNotes by remember { mutableStateOf(aiScope.selectedNoteUris) }
        val totalSelected = selInbox.size + selNotes.size

        fun inFolder(n: Note, c: String) = n.folder == c || n.folder.startsWith("$c/")

        val visibleInbox = if (tab == 0) inboxItems else emptyList()
        val visibleNotes = if (tab == 1) notes else emptyList()
        val visibleCategories = if (tab == 2) categories else emptyList()
        val visibleCount = visibleInbox.size + visibleNotes.size + visibleCategories.size

        val allVisibleSelected = when {
            visibleCount == 0 -> false
            tab == 0 -> visibleInbox.all { it.id in selInbox }
            tab == 1 -> visibleNotes.all { it.uri in selNotes }
            else -> visibleCategories.all { c -> notes.filter { inFolder(it, c) }.all { it.uri in selNotes } }
        }

        fun toggleAll() {
            when (tab) {
                0 -> if (allVisibleSelected) {
                    visibleInbox.forEach { selInbox = selInbox - it.id }
                } else {
                    visibleInbox.forEach { selInbox = selInbox + it.id }
                }
                1 -> if (allVisibleSelected) {
                    visibleNotes.forEach { selNotes = selNotes - it.uri }
                } else {
                    visibleNotes.forEach { selNotes = selNotes + it.uri }
                }
                else -> visibleCategories.forEach { c ->
                    val uris = notes.filter { inFolder(it, c) }.map { it.uri }.toSet()
                    selNotes = if (allVisibleSelected) selNotes - uris else selNotes + uris
                }
            }
        }

        MochiDialog(
            visible = true,
            onDismissRequest = { showContentPicker = false },
            title = "选择要问 AI 的内容",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { showContentPicker = false },
                MochiDialogAction("确定", MochiDialogActionRole.Primary, enabled = totalSelected > 0) {
                    val inInbox = selInbox.isNotEmpty()
                    aiScope.inboxScope = inInbox
                    aiScope.inboxIds = selInbox
                    aiScope.selectedNoteUris = selNotes
                    if (!inInbox) {
                        aiScope.noteUri = null
                        aiScope.noteTitle = null
                        aiScope.category = null
                    }
                    showContentPicker = false
                },
            ),
        ) {
            Column {
                MochiSegmentedControl(
                    selectedIndex = tab,
                    onSelect = { tab = it },
                    items = persistentListOf("中转站", "笔记", "分类"),
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "已选 $totalSelected 条",
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                    // 小文字按钮：和「已选 N 条」同行靠右，不再用黑色大胶囊
                    Text(
                        if (allVisibleSelected) "清空" else "全选",
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .clickable { toggleAll() }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                MochiDialogScrollContent {
                    MochiListSection {
                        visibleInbox.forEach { item ->
                            MochiListRow(
                                title = item.title,
                                subtitle = item.body.lineSequence().firstOrNull { it.isNotBlank() }?.take(60),
                                leading = { MochiLucideIcon("inbox") },
                                trailing = { MochiCheckbox(checked = item.id in selInbox, onCheckedChange = null) },
                                onClick = {
                                    selInbox = if (item.id in selInbox) selInbox - item.id else selInbox + item.id
                                },
                            )
                        }
                        visibleNotes.forEach { n ->
                            MochiListRow(
                                title = n.title,
                                subtitle = n.folder.ifBlank { "无分类" },
                                leading = {
                                    MochiLucideIcon(if (n.folder.isNotBlank()) "folder" else "file-text")
                                },
                                trailing = { MochiCheckbox(checked = n.uri in selNotes, onCheckedChange = null) },
                                onClick = {
                                    selNotes = if (n.uri in selNotes) selNotes - n.uri else selNotes + n.uri
                                },
                            )
                        }
                        visibleCategories.forEach { c ->
                            val inCat = notes.filter { inFolder(it, c) }
                            val catUris = inCat.map { it.uri }.toSet()
                            val catSelected = catUris.isNotEmpty() && catUris.all { it in selNotes }
                            MochiListRow(
                                title = c,
                                subtitle = "${inCat.size} 篇",
                                leading = { MochiLucideIcon("folder") },
                                trailing = { MochiCheckbox(checked = catSelected, onCheckedChange = null) },
                                onClick = {
                                    selNotes = if (catSelected) selNotes - catUris else selNotes + catUris
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // 正式范围回复「转笔记」：选分类
    if (showNoteSavePicker) {
        val text = noteReplyToSave
        if (text != null) {
            MochiDialog(
                visible = true,
                onDismissRequest = { showNoteSavePicker = false },
                title = "存到分类",
                actions = persistentListOf(
                    MochiDialogAction("取消", MochiDialogActionRole.Cancel) { showNoteSavePicker = false },
                ),
            ) {
                MochiDialogScrollContent {
                    MochiListSection {
                        MochiListRow(
                            title = "全部笔记",
                            leading = { MochiLucideIcon("notebook-text") },
                            onClick = {
                                saveReplyAsNote(text, null)
                                showNoteSavePicker = false
                            },
                        )
                        categories.forEach { c ->
                            MochiListRow(
                                title = c,
                                leading = { MochiLucideIcon("folder") },
                                onClick = {
                                    saveReplyAsNote(text, c)
                                    showNoteSavePicker = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    AiChangesSheet(
        state = changesSheetState,
        toast = toast,
        onRestored = { notesRefresh.value++ },
    )
}

@Composable
private fun ChatBubble(
    m: ChatMessage,
    isInboxScope: Boolean,
    onCopy: (String) -> Unit,
    onToNote: (String) -> Unit,
    onAdopt: (String) -> Unit,
    onShare: (String) -> Unit,
    onOpenSource: (ChatSource) -> Unit,
) {
    val isUser = m.role == "user"
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    color = if (isUser) MochiTheme.colorScheme.primary
                    else MochiDefaults.groupedContainer(),
                    shape = MochiRoundedRectangle(18.dp),
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
                    // 长按选中文字；不再挂长按菜单，也不再给气泡加点击 / 拖拽 modifier
                    SelectionContainer {
                        // 和用户气泡同字号：正文 body 17，不再用笔记正文的小号 14
                        MarkdownView(
                            m.text,
                            Modifier.fillMaxWidth(),
                            fontSize = MochiTheme.textStyles.body.fontSize.value,
                        )
                    }
                }
            }
        }

        // 每条 AI 回复底部放可视化操作按钮，放在来源折叠栏上面，避免被长来源列表压到看不见
        if (!isUser && m.text.isNotBlank()) {
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ReplyActionButton("复制", "copy") { onCopy(m.text) }
                if (isInboxScope) {
                    ReplyActionButton("采纳并合并", "check") { onAdopt(m.text) }
                } else {
                    ReplyActionButton("转笔记", "square-pen") { onToNote(m.text) }
                }
                ReplyActionButton("分享", "share-2") { onShare(m.text) }
            }
        }

        if (!isUser && (m.scopeLabel.isNotBlank() || m.sources.isNotEmpty() || m.webQuery != null)) {
            ChatSourcesPanel(m = m, onOpenSource = onOpenSource)
        }
    }
}

@Composable
private fun ChatSourcesPanel(m: ChatMessage, onOpenSource: (ChatSource) -> Unit) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val read = m.sources.filter { it.kind != "model" }
    val cited = m.sources.filter { it.used }
    val webFailed = !m.webQuery.isNullOrBlank() && read.none { it.kind == "web" }
    var expanded by remember(m.ts) { mutableStateOf(false) }
    var readExpanded by remember(m.ts) { mutableStateOf(false) }
    val summaryParts = buildList {
        if (cited.isNotEmpty()) add("引用 ${cited.size}")
        if (read.isNotEmpty()) add("读取 ${read.size}")
        if (!m.webQuery.isNullOrBlank()) add(if (webFailed) "联网无结果" else "已联网")
    }
    val summary = if (summaryParts.isEmpty()) "来源与检索" else "来源 · " + summaryParts.joinToString(" · ")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, start = 2.dp, end = 2.dp),
    ) {
        MochiButton(
            onClick = { expanded = !expanded },
            style = MochiButtonStyle.Outlined,
            minHeight = 32.dp,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        ) {
            MochiLucideIcon(if (expanded) "chevron-up" else "chevron-down", size = 14.dp)
            Spacer(Modifier.width(4.dp))
            Text(
                summary,
                style = ts.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (m.scopeLabel.isNotBlank()) {
                    Text(
                        "知识库：${m.scopeLabel}",
                        style = ts.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                if (!m.webQuery.isNullOrBlank()) {
                    Text(
                        if (webFailed) "联网搜索：${m.webQuery}（没有取到结果）" else "联网搜索：${m.webQuery}",
                        style = ts.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                if (cited.isNotEmpty()) {
                    Text("引用来源", style = ts.labelSmall, color = cs.onSurfaceVariant)
                    cited.forEach { source -> ChatSourceRow(source, onOpenSource) }
                } else if (read.isNotEmpty()) {
                    Text("未标注具体引用来源", style = ts.labelSmall, color = cs.onSurfaceVariant)
                }
                if (read.isNotEmpty()) {
                    MochiButton(
                        onClick = { readExpanded = !readExpanded },
                        style = MochiButtonStyle.Text,
                        minHeight = 28.dp,
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                    ) {
                        MochiLucideIcon(if (readExpanded) "chevron-up" else "chevron-down", size = 13.dp)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "本次读取 ${read.size} 个来源",
                            style = ts.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    if (readExpanded) {
                        read.forEach { source -> ChatSourceRow(source, onOpenSource) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatSourceRow(source: ChatSource, onOpenSource: (ChatSource) -> Unit) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val label = when (source.kind) {
        "note" -> "笔记 · ${source.title}" + source.detail.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
        "inbox" -> "中转站 · ${source.title}"
        "web" -> "网页 · ${source.title}"
        "file" -> "文件 · ${source.title}"
        "image" -> "图片 · ${source.title}"
        "model" -> "模型自身知识 · 未经联网核实"
        else -> source.title
    }
    val openable = (source.kind == "note" && source.uri.isNotBlank()) ||
        (source.kind == "web" && source.url.isNotBlank())
    if (openable) {
        MochiButton(
            onClick = { onOpenSource(source) },
            style = MochiButtonStyle.Text,
            minHeight = 30.dp,
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
        ) {
            Text(
                label,
                style = ts.labelSmall,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Text(
            label,
            style = ts.labelSmall,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ReplyActionButton(label: String, icon: String, onClick: () -> Unit) {
    MochiButton(
        onClick = onClick,
        style = MochiButtonStyle.Tonal,
        minHeight = 34.dp,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 5.dp),
    ) {
        MochiLucideIcon(icon, size = 14.dp)
        Spacer(Modifier.width(4.dp))
        Text(label, style = MochiTheme.textStyles.labelSmall)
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
