package com.catnote.notes

/**
 * 笔记主页：搜索框、分类列表（含回收站入口、标题右侧统一排序入口）、笔记列表。
 * 笔记支持右滑删除（进回收站）、长按菜单（置顶 / 移动分类 / 分享 / 重命名 / 删除），
 * 关键词搜不到时还能让 AI 理解全部笔记后给出总结。
 */


import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogScrollContent
import ui.feice.mochi.basic.MochiDialogTextField
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiIconDropdown
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListSectionHeader
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.theme.MochiTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 带符号图标的行：分隔线从文字起点开始，即 RowPadding + SymbolWidth + SymbolGap。 */
private val ROW_DIVIDER_INSET =
    MochiListDefaults.RowPadding + MochiListDefaults.SymbolWidth + MochiListDefaults.SymbolGap

/** Siri 风格跑马灯的彩色渐变：两端透明，中间一段柔和的彩虹色，作为黑白界面的细条点缀。 */
private val SiriMarqueeColors = listOf(
    Color.Transparent,
    Color(0xFFFF6B6B),
    Color(0xFFFFB84D),
    Color(0xFFFFE066),
    Color(0xFF6BE585),
    Color(0xFF5AC8FA),
    Color(0xFFA78BFA),
    Color.Transparent,
)

/**
 * 搜索完成反馈：一条 Siri 风格的彩色跑马灯细光带，从左侧流动到右侧后自动淡出。
 * 只有 3dp 高，贴在结果标题下方，不遮挡任何主要内容。
 */
@Composable
private fun SiriSearchMarquee(active: Boolean, onFinished: () -> Unit) {
    if (!active) return
    val progress = remember { Animatable(0f) }
    LaunchedEffect(active) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(950, easing = FastOutSlowInEasing))
        onFinished()
    }
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = MochiListDefaults.TextRowPadding)
            .height(3.dp)
            .clip(RoundedCornerShape(1.5.dp))
            .drawBehind {
                val w = size.width
                val sweep = w * 1.5f
                val start = -sweep + progress.value * (w + sweep)
                drawRect(
                    brush = Brush.linearGradient(
                        colors = SiriMarqueeColors,
                        start = Offset(start, 0f),
                        end = Offset(start + sweep, 0f),
                    ),
                )
            },
    )
}

private fun formatDate(ts: Long): String {
    if (ts <= 0L) return ""
    return SimpleDateFormat("M月d日", Locale.getDefault()).format(Date(ts))
}

/** 从 AI 返回里尽量提取 JSON 的 summary 和 notes 标题数组；解析失败就把整段当总结。 */
private fun parseAiSearch(text: String): Pair<String, List<String>> {
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start < 0 || end <= start) return text to emptyList()
    return try {
        val obj = JSONObject(text.substring(start, end + 1))
        val summary = obj.optString("summary").orEmpty()
        val arr = obj.optJSONArray("notes")
        val titles = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val t = arr.optString(i)
                    if (t.isNotBlank()) add(t)
                }
            }
        }
        summary to titles
    } catch (e: Exception) {
        text to emptyList()
    }
}

@Composable
fun NotesTab(
    nav: MochiNavigator,
    toast: MochiToastState,
    editorTarget: MutableState<EditorTarget?>,
    notesRefresh: MutableState<Int>,
    aiScope: AiScopeDraft,
    onOpenSettings: () -> Unit,
    onOpenAi: () -> Unit,
    onNewNote: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var aiSearchOpen by remember { mutableStateOf(false) }
    var aiLoading by remember { mutableStateOf(false) }
    var aiSummary by remember { mutableStateOf<String?>(null) }
    var aiNotes by remember { mutableStateOf<List<Note>>(emptyList()) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var pendingTarget by remember { mutableStateOf<EditorTarget?>(null) }
    var pendingDeleteCategory by remember { mutableStateOf<String?>(null) }
    var pendingRenameCategory by remember { mutableStateOf<String?>(null) }
    var pendingDeleteNote by remember { mutableStateOf<Note?>(null) }
    var pendingRenameNote by remember { mutableStateOf<Note?>(null) }
    var showNewCategory by remember { mutableStateOf(false) }
    // 排序方式：0=按添加时间（新在前）1=名称 A→Z 2=名称 Z→A；入口统一在笔记列表标题右侧
    var sortMode by rememberSaveable { mutableStateOf(0) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    // 搜索完成反馈：用户按键盘搜索键后播放一次 Siri 跑马灯，不打断输入
    var searchMarquee by remember { mutableStateOf(false) }

    LaunchedEffect(pendingTarget) {
        val t = pendingTarget ?: return@LaunchedEffect
        editorTarget.value = t
        nav.push("editor")
        pendingTarget = null
    }

    val hasStorage = Prefs.getTreeUri(context) != null
    val extRefresh = notesRefresh.value
    // 扫描文件树 / 全文搜索都放 IO 线程，避免新建、刷新时主线程卡顿
    val categories by produceState(emptyList<String>(), refresh, extRefresh) {
        value = withContext(Dispatchers.IO) { NoteRepository.listCategories(context) }
    }
    val allNotes by produceState(emptyList<Note>(), refresh, extRefresh) {
        value = withContext(Dispatchers.IO) { NoteRepository.listNotes(context) }
    }
    val pinned by produceState(emptySet<String>(), refresh, extRefresh) {
        value = withContext(Dispatchers.IO) { Prefs.getPinnedNotes(context) }
    }
    val notes by produceState(emptyList<Note>(), refresh, extRefresh, query, category, pinned, sortMode, allNotes) {
        value = withContext(Dispatchers.IO) {
            val q = query.trim()
            val filtered = if (q.isEmpty()) allNotes else allNotes.filter { n ->
                // 全文搜索：标题和正文内容都匹配
                n.title.contains(q, ignoreCase = true) ||
                    runCatching { NoteRepository.read(context, n.uri).contains(q, ignoreCase = true) }.getOrDefault(false)
            }
            val inCategory = if (category.isNullOrBlank()) filtered
            else filtered.filter { it.folder == category || it.folder.startsWith("$category/") }
            // 名称排序用中文拼音（A→Z / Z→A），其它按添加时间（新的在前）
            val collator = java.text.Collator.getInstance(Locale.CHINESE)
            val sorted = when (sortMode) {
                1 -> inCategory.sortedWith { a, b -> collator.compare(a.title, b.title) }
                2 -> inCategory.sortedWith { a, b -> collator.compare(b.title, a.title) }
                else -> inCategory.sortedByDescending { it.lastModified }
            }
            // 置顶的排在最上面（组内仍按当前排序）
            sorted.sortedByDescending { it.uri in pinned }
        }
    }

    val moveNote: (Note, String?) -> Unit = { n, target ->
        if (n.folder == (target ?: "")) {
            toast.show("已在该分类")
        } else if (NoteRepository.move(context, n.uri, target)) {
            refresh++
            toast.show("已移动到 ${target ?: "无分类"}")
        } else {
            toast.show("移动失败")
        }
    }

    // 排序菜单项：当前方式打勾，选中即换
    val sortItems = remember(sortMode) {
        persistentListOf(
            MochiItem(
                "按添加时间",
                icon = { MochiLucideIcon("clock", tint = it) },
                checked = sortMode == 0,
                onClick = { sortMode = 0; sortMenuOpen = false },
            ),
            MochiItem(
                "名称 A→Z",
                icon = { MochiLucideIcon("arrow-down-a-z", tint = it) },
                checked = sortMode == 1,
                onClick = { sortMode = 1; sortMenuOpen = false },
            ),
            MochiItem(
                "名称 Z→A",
                icon = { MochiLucideIcon("arrow-up-z-a", tint = it) },
                checked = sortMode == 2,
                onClick = { sortMode = 2; sortMenuOpen = false },
            ),
        )
    }

    // AI 搜索：普通关键词搜不到时，让 AI 基于全部笔记找相关内容并给总结
    fun startAiSearch(q: String) {
        if (!Prefs.isAiConfigured(context)) {
            toast.show("请先在设置里配置 AI 服务")
            return
        }
        aiSearchOpen = true
        aiLoading = true
        aiSummary = null
        aiNotes = emptyList()
        aiError = null
        scope.launch {
            val all = withContext(Dispatchers.IO) { NoteRepository.listNotes(context) }
            val ctx = withContext(Dispatchers.IO) {
                AiClient.buildContext(
                    all.map { AiNote(it.title, it.folder, NoteRepository.read(context, it.uri)) },
                )
            }
            val system = "你是 CatNote 的本地笔记助手。用户用关键词搜索笔记，请基于提供的全部笔记内容找到相关信息并做总结。只输出一个 JSON 对象，不要输出解释、Markdown 代码块或多余文字，格式为：{\"summary\":\"用简体中文写的总结，300字内\",\"notes\":[\"相关笔记标题1\",\"相关笔记标题2\"]}。没有相关笔记时 notes 用空数组 []。"
            val user = if (ctx.isBlank()) {
                "（当前没有任何笔记内容）\n用户搜索的关键词：$q"
            } else {
                "以下是全部笔记：\n\n$ctx\n\n用户搜索的关键词：$q\n\n请基于笔记回答。"
            }
            val result = AiClient.chat(AiClient.currentConfig(context), system, user)
            result.onSuccess { text ->
                val (summary, titles) = parseAiSearch(text)
                aiSummary = summary.ifBlank { text }
                aiNotes = titles.mapNotNull { t -> all.firstOrNull { it.title == t } }
            }.onFailure { e ->
                val msg = e.message ?: e.javaClass.simpleName
                aiError = when {
                    msg.contains("401") -> "鉴权失败：API Key 不对或已过期，请到设置检查。"
                    msg.contains("Invalid host") || msg.contains("Unable to resolve host") ->
                        "接口地址不对：请到「设置 → AI 服务」重新选一次服务商。"
                    msg.contains("timeout", ignoreCase = true) || msg.contains("connect", ignoreCase = true) ->
                        "连不上服务器，请检查网络后重试。"
                    else -> "请求失败：$msg"
                }
            }
            aiLoading = false
        }
    }

    MochiLazyLargeTitleScaffold(
        title = "笔记",
        searchBar = {
            MochiSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = "搜索笔记",
                onSearch = { if (query.isNotBlank()) searchMarquee = true },
            )
        },
        onRefresh = { refresh++ },
    ) {
        when {
            !hasStorage -> item {
                MochiEmptyState(
                    title = "选择存储位置",
                    message = "笔记会以 Markdown 文件保存在你选择的本地文件夹里。",
                    icon = { MochiLucideIcon("folder-open", size = 48.dp) },
                    action = { MochiButton(onClick = onOpenSettings) { Text("选择文件夹") } },
                )
            }

            notes.isEmpty() && query.isBlank() && category == null -> item {
                MochiEmptyState(
                    title = "还没有笔记",
                    message = "点底部「新建」马上开始写，或先创建分类。",
                    icon = { MochiLucideIcon("file-text", size = 48.dp) },
                    action = { MochiButton(onClick = onNewNote) { Text("新建笔记") } },
                )
            }

            else -> {
                // 分类标题和分类卡片放在同一项里：间距就是普通分组标题的 10dp，不会离卡片老远
                item {
                    Column(Modifier.fillMaxWidth()) {
                        // 「分类」标题在最左，最右边一个新建分类图标按钮（和排序按钮同款小白圆钮）
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = MochiListDefaults.TextRowPadding)
                                .padding(bottom = MochiListDefaults.HeaderGap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "分类",
                                style = MochiTheme.textStyles.navTitle,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.weight(1f))
                            MochiIconButton(
                                onClick = { showNewCategory = true },
                                size = 30.dp,
                                colors = MochiButtonColors(
                                    container = if (MochiTheme.colorScheme.isDark) {
                                        MochiTheme.colorScheme.surfaceContainerHighest
                                    } else {
                                        Color.White
                                    },
                                    content = MochiTheme.colorScheme.onSurface,
                                    outline = Color.Transparent,
                                    pressedContainer = Color.Transparent,
                                    glow = Color.White.copy(alpha = if (MochiTheme.colorScheme.isDark) 0.16f else 0.3f),
                                    disabledContainer = if (MochiTheme.colorScheme.isDark) {
                                        MochiTheme.colorScheme.surfaceContainerHighest
                                    } else {
                                        Color.White
                                    },
                                    disabledContent = MochiTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                                ),
                            ) {
                                MochiLucideIcon("folder-plus", size = 16.dp, contentDescription = "新建分类")
                            }
                        }
                        MochiListSection {
                            MochiListRow(
                                title = "全部笔记",
                                checked = category == null,
                                leading = { MochiLucideIcon("notebook-text") },
                                onClick = { category = null },
                            )
                            MochiListRow(
                                title = "回收站",
                                leading = { MochiLucideIcon("trash") },
                                value = TrashRepository.list(context).size.let { if (it > 0) "$it 篇" else null },
                                chevron = true,
                                onClick = { nav.push("trash") },
                            )
                            categories.forEach { c ->
                                key(c) {
                                    // 分类长按菜单：问 AI / 重命名 / 删除（不支持分享、置顶）
                                    val catMenuItems = remember(c) {
                                        persistentListOf(
                                            MochiItem(
                                                "问 AI",
                                                icon = { MochiLucideIcon("bot", tint = it) },
                                                onClick = {
                                                    aiScope.noteUri = null
                                                    aiScope.noteTitle = null
                                                    aiScope.category = c
                                                    onOpenAi()
                                                },
                                            ),
                                            MochiItem(
                                                "重命名",
                                                icon = { MochiLucideIcon("square-pen", tint = it) },
                                                onClick = { pendingRenameCategory = c },
                                            ),
                                            MochiItem(
                                                "删除",
                                                destructive = true,
                                                divider = true,
                                                icon = { MochiLucideIcon("trash", tint = it) },
                                                onClick = { pendingDeleteCategory = c },
                                            ),
                                        )
                                    }
                                    MochiSwipeRow(
                                        actions = persistentListOf(
                                            MochiSwipeAction(
                                                label = "",
                                                color = MochiTheme.colorScheme.error,
                                                onClick = { pendingDeleteCategory = c },
                                                icon = { tint -> MochiLucideIcon("trash", size = 18.dp, tint = tint) },
                                            ),
                                        ),
                                        dividerInset = ROW_DIVIDER_INSET,
                                    ) {
                                        MochiContextMenu(items = catMenuItems) {
                                            MochiListRow(
                                                title = c,
                                                checked = category == c,
                                                leading = { MochiLucideIcon("folder") },
                                                value = allNotes.count {
                                                    it.folder == c || it.folder.startsWith("$c/")
                                                }.let { if (it > 0) "$it 篇" else null },
                                                onClick = { category = c },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (query.isNotBlank() && hasStorage) {
                    item {
                        MochiListSection {
                            MochiListRow(
                                title = "AI 搜索",
                                subtitle = "普通搜索不够？让 AI 理解全部笔记并总结",
                                leading = { MochiLucideIcon("sparkles") },
                                chevron = true,
                                onClick = { startAiSearch(query) },
                            )
                        }
                    }
                }

                if (notes.isEmpty()) {
                    item {
                        MochiEmptyState(
                            title = "没有找到笔记",
                            message = "换个关键词或分类试试。",
                            icon = { MochiLucideIcon("search-x", size = 48.dp) },
                        )
                    }
                } else {
                    item {
                        Column(Modifier.fillMaxWidth()) {
                        // 列表标题：左边是当前分类名，右边统一的排序入口（和 AI 页附件同款弹层）
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = MochiListDefaults.TextRowPadding)
                                .padding(bottom = MochiListDefaults.HeaderGap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (query.isNotBlank()) "找到 ${notes.size} 篇" else category ?: "全部笔记",
                                style = MochiTheme.textStyles.navTitle,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.weight(1f))
                            MochiIconDropdown(
                                expanded = sortMenuOpen,
                                onExpandedChange = { sortMenuOpen = it },
                                items = sortItems,
                                onItemClick = {},
                                size = 30.dp,
                            ) {
                                MochiLucideIcon("arrow-up-down", size = 16.dp, contentDescription = "排序方式")
                            }
                        }
                        if (query.isNotBlank()) {
                            SiriSearchMarquee(
                                active = searchMarquee,
                                onFinished = { searchMarquee = false },
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        MochiListSection {
                            notes.forEach { n ->
                                key(n.uri) {
                                    val preview by produceState<String?>(null, n.uri, refresh) {
                                        value = withContext(Dispatchers.IO) {
                                            NoteRepository.readPreview(context, n.uri)
                                                .takeIf { it.isNotBlank() && !it.equals(n.title, ignoreCase = true) }
                                        }
                                    }
                                    val isPinned = n.uri in pinned
                                    val menuItems = remember(n.uri, categories, n.folder, isPinned) {
                                        val moveTargets = buildList {
                                            if (n.folder.isNotBlank()) {
                                                add(MochiItem("无分类", onClick = { moveNote(n, null) }))
                                            }
                                            categories.filter { it != n.folder }.forEach { c ->
                                                add(
                                                    MochiItem(
                                                        c,
                                                        icon = { MochiLucideIcon("folder", tint = it) },
                                                        onClick = { moveNote(n, c) },
                                                    ),
                                                )
                                            }
                                        }.toPersistentList()
                                        buildList {
                                            add(
                                                MochiItem(
                                                    if (isPinned) "取消置顶" else "置顶",
                                                    icon = {
                                                        MochiLucideIcon(if (isPinned) "pin-off" else "pin", tint = it)
                                                    },
                                                    onClick = {
                                                        val nowPinned = Prefs.togglePinned(context, n.uri)
                                                        refresh++
                                                        toast.show(if (nowPinned) "已置顶" else "已取消置顶")
                                                    },
                                                ),
                                            )
                                            add(
                                                MochiItem(
                                                    "问 AI",
                                                    icon = { MochiLucideIcon("bot", tint = it) },
                                                    onClick = {
                                                        aiScope.noteUri = n.uri
                                                        aiScope.noteTitle = n.title
                                                        aiScope.category = null
                                                        onOpenAi()
                                                    },
                                                ),
                                            )
                                            if (moveTargets.isNotEmpty()) {
                                                add(
                                                    MochiItem(
                                                        "移动到分类",
                                                        icon = { MochiLucideIcon("folder-input", tint = it) },
                                                        submenu = moveTargets,
                                                    ),
                                                )
                                            }
                                            add(
                                                MochiItem(
                                                    "分享",
                                                    icon = { MochiLucideIcon("share-2", tint = it) },
                                                    onClick = {
                                                        shareMarkdown(context, n.title, NoteRepository.read(context, n.uri))
                                                    },
                                                ),
                                            )
                                            add(
                                                MochiItem(
                                                    "重命名",
                                                    icon = { MochiLucideIcon("square-pen", tint = it) },
                                                    onClick = { pendingRenameNote = n },
                                                ),
                                            )
                                            add(
                                                MochiItem(
                                                    "删除",
                                                    destructive = true,
                                                    divider = true,
                                                    icon = { MochiLucideIcon("trash", tint = it) },
                                                    onClick = { pendingDeleteNote = n },
                                                ),
                                            )
                                        }.toPersistentList()
                                    }
                                    MochiSwipeRow(
                                        actions = persistentListOf(
                                            MochiSwipeAction(
                                                label = "",
                                                color = MochiTheme.colorScheme.error,
                                                onClick = { pendingDeleteNote = n },
                                                icon = { tint -> MochiLucideIcon("trash", size = 18.dp, tint = tint) },
                                            ),
                                        ),
                                        dividerInset = ROW_DIVIDER_INSET,
                                    ) {
                                        MochiContextMenu(items = menuItems) {
                                            MochiListRow(
                                                title = n.title,
                                                subtitle = preview,
                                                value = formatDate(n.lastModified),
                                                leading = { MochiLucideIcon("file-text") },
                                                titleTrailing = if (isPinned) {
                                                    {
                                                        MochiLucideIcon(
                                                            "pin",
                                                            size = 14.dp,
                                                            tint = MochiTheme.colorScheme.onSurfaceVariant,
                                                            contentDescription = "已置顶",
                                                        )
                                                    }
                                                } else {
                                                    null
                                                },
                                                chevron = true,
                                                onClick = {
                                                    Prefs.setSearchHighlight(context, query.trim().takeIf { it.isNotBlank() })
                                                    pendingTarget = EditorTarget(n.uri, n.folder, n.title)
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
        }
    }

    if (aiSearchOpen) {
        MochiDialog(
            visible = true,
            onDismissRequest = { aiSearchOpen = false },
            title = "AI 搜索",
            actions = persistentListOf(
                MochiDialogAction("关闭", MochiDialogActionRole.Cancel),
            ),
        ) {
            MochiDialogScrollContent {
                if (aiLoading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 6.dp),
                    ) {
                        MochiActivityIndicator()
                        Text(
                            "正在理解全部笔记…",
                            style = MochiTheme.textStyles.subhead,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val err = aiError
                if (err != null) {
                    Text(
                        err,
                        style = MochiTheme.textStyles.body,
                        color = MochiTheme.colorScheme.error,
                    )
                }
                val summary = aiSummary
                if (summary != null) {
                    MarkdownView(summary, Modifier.fillMaxWidth())
                    if (aiNotes.isEmpty() && aiError == null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "没有找到相关笔记。",
                            style = MochiTheme.textStyles.subhead,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (aiNotes.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    MochiListSection(header = "相关笔记") {
                        aiNotes.forEach { n ->
                            MochiListRow(
                                title = n.title,
                                value = n.folder.ifBlank { "无分类" },
                                leading = { MochiLucideIcon("file-text") },
                                chevron = true,
                                onClick = {
                                    aiSearchOpen = false
                                    Prefs.setSearchHighlight(context, query.trim().takeIf { it.isNotBlank() })
                                    pendingTarget = EditorTarget(n.uri, n.folder, n.title)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    val deletingCategory = pendingDeleteCategory
    if (deletingCategory != null) {
        MochiDialog(
            visible = true,
            onDismissRequest = { pendingDeleteCategory = null },
            title = "删除分类？",
            message = "将删除「$deletingCategory」及其中的全部笔记，无法恢复。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                    if (NoteRepository.deleteFolder(context, deletingCategory)) {
                        if (category == deletingCategory) category = null
                        refresh++
                        toast.show("已删除分类")
                    } else {
                        toast.show("删除失败")
                    }
                },
            ),
        )
    }

    val renamingCategory = pendingRenameCategory
    if (renamingCategory != null) {
        var newName by remember(renamingCategory) { mutableStateOf(renamingCategory) }
        MochiDialog(
            visible = true,
            onDismissRequest = { pendingRenameCategory = null },
            title = "重命名分类",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("保存", MochiDialogActionRole.Primary, enabled = newName.isNotBlank()) {
                    val target = newName.trim()
                    if (NoteRepository.renameFolder(context, renamingCategory, target)) {
                        if (category == renamingCategory) category = target
                        refresh++
                        toast.show("已重命名")
                    } else {
                        toast.show("重命名失败")
                    }
                },
            ),
        ) {
            MochiDialogTextField(value = newName, onValueChange = { newName = it }, placeholder = "分类名称")
        }
    }

    val deletingNote = pendingDeleteNote
    if (deletingNote != null) {
        MochiDialog(
            visible = true,
            onDismissRequest = { pendingDeleteNote = null },
            title = "删除笔记？",
            message = "将把「${deletingNote.title}」移入回收站，之后可以找回。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                    if (NoteRepository.deleteToTrash(context, deletingNote.uri, deletingNote.title, deletingNote.folder)) {
                        refresh++
                        toast.show("已移入回收站")
                    } else {
                        toast.show("删除失败")
                    }
                },
            ),
        )
    }

    val renaming = pendingRenameNote
    if (renaming != null) {
        var newTitle by remember(renaming.uri) { mutableStateOf(renaming.title) }
        MochiDialog(
            visible = true,
            onDismissRequest = { pendingRenameNote = null },
            title = "重命名笔记",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("保存", MochiDialogActionRole.Primary, enabled = newTitle.isNotBlank()) {
                    if (NoteRepository.rename(context, renaming.uri, newTitle) != null) {
                        refresh++
                        toast.show("已重命名")
                    } else {
                        toast.show("重命名失败")
                    }
                },
            ),
        ) {
            MochiDialogTextField(value = newTitle, onValueChange = { newTitle = it }, placeholder = "标题")
        }
    }

    if (showNewCategory) {
        var name by remember { mutableStateOf("") }
        MochiDialog(
            visible = true,
            onDismissRequest = { showNewCategory = false },
            title = "新建分类",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("创建", MochiDialogActionRole.Primary, enabled = name.isNotBlank()) {
                    if (NoteRepository.createFolder(context, name)) {
                        refresh++
                        toast.show("已创建分类「${name.trim()}」")
                    } else {
                        toast.show("创建失败，可能已存在同名分类")
                    }
                    showNewCategory = false
                },
            ),
        ) {
            MochiDialogTextField(value = name, onValueChange = { name = it }, placeholder = "分类名称")
        }
    }

}