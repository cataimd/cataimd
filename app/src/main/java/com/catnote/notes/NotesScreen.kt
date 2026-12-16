package com.catnote.notes

/**
 * 笔记主页：搜索、中转站/回收站入口、Obsidian 风格分类树。
 * 分类可展开、默认收起，展开后缩进显示笔记；没有分类的笔记直接作为顶层条目。
 * 没有「全部笔记」入口；笔记仍支持右滑删除、长按菜单，搜索不到时还能让 AI 总结。
 */


import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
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
import ui.feice.mochi.basic.MochiSkeleton
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListSectionHeader
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.theme.MochiTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 带符号图标的行：分隔线从文字起点开始，即 RowPadding + SymbolWidth + SymbolGap。 */
private val ROW_DIVIDER_INSET =
    MochiListDefaults.RowPadding + MochiListDefaults.SymbolWidth + MochiListDefaults.SymbolGap

private fun formatDate(ts: Long): String {
    if (ts <= 0L) return ""
    return SimpleDateFormat("M月d日", Locale.getDefault()).format(Date(ts))
}

/** 首页树里各处的笔记排序：名称按中文拼音，其它按时间；置顶永远排最前。 */
private fun sortNotes(notes: List<Note>, pinned: Set<String>, sortMode: Int): List<Note> {
    val collator = java.text.Collator.getInstance(Locale.CHINESE)
    val sorted = when (sortMode) {
        1 -> notes.sortedWith { a, b -> collator.compare(a.title, b.title) }
        2 -> notes.sortedWith { a, b -> collator.compare(b.title, a.title) }
        else -> notes.sortedByDescending { it.lastModified }
    }
    return sorted.sortedByDescending { it.uri in pinned }
}

/** 分类树的展开状态：记住哪些分类正展开，页面重建后保持。 */
private object ExpandState {
    private const val PREFS = "catnote"
    private const val KEY = "expandedCategories"

    fun load(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY, emptySet())?.toSet() ?: emptySet()

    fun save(context: Context, expanded: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY, expanded).apply()
    }
}

/** 笔记列表缓存索引：冷启动先显示上次快照，后台刷新后再覆盖，避免闪空列表。 */
private object NoteCache {
    private const val PREFS = "catnote"
    private const val KEY = "noteCache"

    fun save(context: Context, notes: List<Note>) {
        val arr = JSONArray()
        notes.forEach { n ->
            arr.put(
                JSONObject()
                    .put("uri", n.uri)
                    .put("title", n.title)
                    .put("fileName", n.fileName)
                    .put("folder", n.folder)
                    .put("lastModified", n.lastModified),
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }

    fun load(context: Context): List<Note>? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return null
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        Note(
                            uri = o.optString("uri"),
                            title = o.optString("title"),
                            fileName = o.optString("fileName"),
                            folder = o.optString("folder"),
                            lastModified = o.optLong("lastModified"),
                        ),
                    )
                }
            }
        }.getOrNull()
    }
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
    trashRefresh: MutableState<Int>,
    aiScope: AiScopeDraft,
    onOpenSettings: () -> Unit,
    onOpenAi: () -> Unit,
    onNewNote: () -> Unit,
    inboxTopRight: MutableState<Boolean>,
    trashTopRight: MutableState<Boolean>,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    // 分类展开状态用 SharedPreferences 记住；默认全部收起
    var expandedCategories by remember { mutableStateOf(ExpandState.load(context)) }
    val toggleCategory: (String) -> Unit = { name ->
        val next = if (name in expandedCategories) expandedCategories - name else expandedCategories + name
        expandedCategories = next
        ExpandState.save(context, next)
    }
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
    // 中转站首次引导：第一次打开笔记页弹一次，看完写进 SharedPreferences
    var showInboxIntro by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!context.getSharedPreferences("catnote", Context.MODE_PRIVATE)
                .getBoolean("inboxIntroSeen", false)
        ) {
            showInboxIntro = true
        }
    }

    LaunchedEffect(pendingTarget) {
        val t = pendingTarget ?: return@LaunchedEffect
        editorTarget.value = t
        nav.push("editor")
        pendingTarget = null
    }

    val hasStorage = Prefs.getTreeUri(context) != null
    val extRefresh = notesRefresh.value
    // 回收站数字与回收站页共用 trashRefresh，不同步各读一次
    val trashCount by produceState<Int?>(null, trashRefresh.value) {
        value = withContext(Dispatchers.IO) { TrashRepository.list(context).size }
    }
    // 中转站条数：只作中转站入口的角标，不参与笔记搜索 / AI / 图谱
    val inboxCount by produceState<Int?>(null, refresh, extRefresh) {
        value = withContext(Dispatchers.IO) {
            InboxStore.list(context).count { it.status == INBOX_PENDING }
        }
    }
    // 扫描文件树 / 全文搜索都放 IO 线程；冷启动先读缓存快照显示，避免闪空列表
    val cachedNotes = remember { NoteCache.load(context) }
    val categories by produceState<List<String>?>(null, refresh, extRefresh) {
        value = withContext(Dispatchers.IO) { NoteRepository.listCategories(context) }
    }
    val allNotes by produceState<List<Note>?>(cachedNotes, refresh, extRefresh) {
        val fresh = withContext(Dispatchers.IO) { NoteRepository.listNotes(context) }
        NoteCache.save(context, fresh)
        value = fresh
    }
    val pinned by produceState(emptySet<String>(), refresh, extRefresh) {
        value = withContext(Dispatchers.IO) { Prefs.getPinnedNotes(context) }
    }
    // 搜索用：按关键词筛选并排序；首页分类树另用 allNotes 分组
    val notes by produceState<List<Note>?>(null, refresh, extRefresh, query, pinned, sortMode, allNotes) {
        val all = allNotes
        value = if (all == null) {
            null
        } else withContext(Dispatchers.IO) {
            val q = query.trim()
            val filtered = if (q.isEmpty()) all else all.filter { n ->
                // 全文搜索：标题和正文内容都匹配
                n.title.contains(q, ignoreCase = true) ||
                    runCatching { NoteRepository.read(context, n.uri).contains(q, ignoreCase = true) }.getOrDefault(false)
            }
            sortNotes(filtered, pinned, sortMode)
        }
    }
    val sortedTreeNotes = remember(allNotes, pinned, sortMode) {
        sortNotes(allNotes.orEmpty(), pinned, sortMode)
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

    // 笔记行：搜索结果和分类树共用；滑动删除 / 长按菜单 / 置顶保持不变
    val NoteItem: @Composable (Note, Dp, Boolean) -> Unit = { n, indent, inTree ->
        val preview by produceState<String?>(null, n.uri, refresh) {
            value = withContext(Dispatchers.IO) {
                NoteRepository.readPreview(context, n.uri)
                    .takeIf { it.isNotBlank() && !it.equals(n.title, ignoreCase = true) }
            }
        }
        val isPinned = n.uri in pinned
        val noteCats = categories.orEmpty()
        val rowColors = MochiListDefaults.colors()
        // 树里不要文档图标，只留文字；搜索结果仍保留图标
        val leadingIcon: (@Composable () -> Unit)? =
            if (inTree) null else { { MochiLucideIcon("file-text") } }
        val menuItems = remember(n.uri, noteCats, n.folder, isPinned) {
            val moveTargets = buildList {
                if (n.folder.isNotBlank()) {
                    add(MochiItem("无分类", onClick = { moveNote(n, null) }))
                }
                noteCats.filter { it != n.folder }.forEach { c ->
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
            background = if (inTree) Color.Transparent else rowColors.container,
            dividerInset = ROW_DIVIDER_INSET + indent,
        ) {
            MochiContextMenu(items = menuItems, blurBackdrop = false) {
                MochiListRow(
                    title = n.title,
                    subtitle = if (inTree) null else preview,
                    value = if (inTree) null else formatDate(n.lastModified),
                    leading = leadingIcon,
                    chevron = !inTree,
                    modifier = if (inTree) {
                        Modifier.padding(start = indent).height(36.dp)
                    } else {
                        Modifier.padding(start = indent)
                    },
                    onClick = {
                        Prefs.setSearchHighlight(context, query.trim().takeIf { it.isNotBlank() })
                        pendingTarget = EditorTarget(n.uri, n.folder, n.title)
                    },
                )
            }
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

    // 页面纯色 backdrop：分类/笔记长按菜单走液态玻璃
    GlassPage {
        MochiLazyCompactTitleScaffold(
            title = "笔记",
            actions = {
                val topInbox = inboxTopRight.value
                val topTrash = trashTopRight.value
                if (topInbox && topTrash) {
                    MochiBarGroup {
                        MochiBarGroupItem(onClick = { nav.push("inbox") }) {
                            MochiLucideIcon("inbox", size = 22.dp, contentDescription = "中转站")
                        }
                        MochiBarGroupItem(onClick = { nav.push("trash") }) {
                            MochiLucideIcon("trash", size = 22.dp, contentDescription = "回收站")
                        }
                    }
                } else {
                    if (topInbox) {
                        MochiBarIconButton(onClick = { nav.push("inbox") }) {
                            MochiLucideIcon("inbox", size = 22.dp, contentDescription = "中转站")
                        }
                    }
                    if (topTrash) {
                        MochiBarIconButton(onClick = { nav.push("trash") }) {
                            MochiLucideIcon("trash", size = 22.dp, contentDescription = "回收站")
                        }
                    }
                }
            },
            searchBar = {
                MochiSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "搜索笔记",
                    onSearch = {
                        if (query.isNotBlank()) {
                            val n = notes.orEmpty()
                            toast.show(if (n.isEmpty()) "没有找到相关笔记" else "找到 ${n.size} 篇笔记")
                        }
                    },
                )
            },
            onRefresh = { refresh++ },
        ) {
            val loading = allNotes == null || categories == null ||
                (query.isNotBlank() && notes == null)
            when {
                !hasStorage -> item {
                    MochiEmptyState(
                        title = "选择存储位置",
                        message = "笔记会以 Markdown 文件保存在你选择的本地文件夹里。",
                        icon = { MochiLucideIcon("folder-open", size = 48.dp) },
                        action = { MochiButton(onClick = onOpenSettings) { Text("选择文件夹") } },
                    )
                }

                loading -> item {
                    MochiSkeleton(loading = true) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            repeat(6) {
                                Box(Modifier.fillMaxWidth().height(52.dp))
                            }
                        }
                    }
                }

                query.isNotBlank() -> {
                    val results = notes.orEmpty()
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
                    if (results.isEmpty()) {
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
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = MochiListDefaults.TextRowPadding)
                                        .padding(bottom = MochiListDefaults.HeaderGap),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "找到 ${results.size} 篇",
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
                                MochiListSection {
                                    results.forEach { n ->
                                        key(n.uri) { NoteItem(n, 0.dp, false) }
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    val all = allNotes.orEmpty()
                    val cats = categories.orEmpty()
                    val rootNotes = sortedTreeNotes.filter { it.folder.isBlank() }
                    val inboxInList = !inboxTopRight.value
                    val trashInList = !trashTopRight.value
                    item {
                        Column(Modifier.fillMaxWidth()) {
                            if (inboxInList && trashInList) {
                                // 两个入口都在当前位置时，仍作为一组普通入口
                                MochiListSection {
                                    MochiListRow(
                                        title = "中转站",
                                        leading = { MochiLucideIcon("inbox") },
                                        value = inboxCount?.let { if (it > 0) "$it 条" else null },
                                        chevron = true,
                                        onClick = { nav.push("inbox") },
                                    )
                                    MochiListRow(
                                        title = "回收站",
                                        leading = { MochiLucideIcon("trash") },
                                        value = trashCount?.let { if (it > 0) "$it 篇" else null },
                                        chevron = true,
                                        onClick = { nav.push("trash") },
                                    )
                                }

                                Spacer(Modifier.height(20.dp))
                            }

                            // 分类标题：左边小标题，右边排序 + 新建分类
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
                                MochiIconDropdown(
                                    expanded = sortMenuOpen,
                                    onExpandedChange = { sortMenuOpen = it },
                                    items = sortItems,
                                    onItemClick = {},
                                    size = 30.dp,
                                ) {
                                    MochiLucideIcon("arrow-up-down", size = 16.dp, contentDescription = "排序方式")
                                }
                                Spacer(Modifier.size(8.dp))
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

                            if (cats.isEmpty()) {
                                Text(
                                    "还没有分类",
                                    style = MochiTheme.textStyles.subhead,
                                    color = MochiTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = MochiListDefaults.TextRowPadding),
                                )
                            }

                            if ((inboxInList != trashInList) || cats.isNotEmpty() || rootNotes.isNotEmpty()) {
                                // 视觉上没有圆角卡片：透明 MochiListCard + 关分割线；点击/长按/滑动仍由 mochi 的行组件提供
                                val treeListColors = MochiListDefaults.colors(container = Color.Transparent)
                                MochiListCard(
                                    colors = treeListColors,
                                    showDividers = false,
                                ) {
                                    if (inboxInList != trashInList) {
                                        if (inboxInList) {
                                            MochiListRow(
                                                title = "中转站",
                                                leading = { MochiLucideIcon("inbox") },
                                                value = inboxCount?.let { if (it > 0) "$it 条" else null },
                                                chevron = true,
                                                modifier = Modifier.height(40.dp),
                                                onClick = { nav.push("inbox") },
                                            )
                                        } else {
                                            MochiListRow(
                                                title = "回收站",
                                                leading = { MochiLucideIcon("trash") },
                                                value = trashCount?.let { if (it > 0) "$it 篇" else null },
                                                chevron = true,
                                                modifier = Modifier.height(40.dp),
                                                onClick = { nav.push("trash") },
                                            )
                                        }
                                    }
                                    cats.forEach { c ->
                                        key(c) {
                                            val isExpanded = c in expandedCategories
                                            val arrowRotation by animateFloatAsState(
                                                targetValue = if (isExpanded) 90f else 0f,
                                                label = "categoryArrow",
                                            )
                                            // 分类长按菜单：上移/下移 → 分隔线 → 问 AI/重命名 → 分隔线 → 删除
                                            val catMenuItems = remember(c, cats) {
                                                val index = cats.indexOf(c)
                                                val canMoveUp = index > 0
                                                val canMoveDown = index >= 0 && index < cats.lastIndex
                                                buildList {
                                                    if (canMoveUp) {
                                                        add(
                                                            MochiItem(
                                                                "上移",
                                                                icon = { MochiLucideIcon("arrow-up", tint = it) },
                                                                onClick = {
                                                                    if (CategoryOrder.move(context, cats, c, -1)) refresh++
                                                                },
                                                            ),
                                                        )
                                                    }
                                                    if (canMoveDown) {
                                                        add(
                                                            MochiItem(
                                                                "下移",
                                                                icon = { MochiLucideIcon("arrow-down", tint = it) },
                                                                onClick = {
                                                                    if (CategoryOrder.move(context, cats, c, 1)) refresh++
                                                                },
                                                            ),
                                                        )
                                                    }
                                                    add(
                                                        MochiItem(
                                                            "问 AI",
                                                            divider = canMoveUp || canMoveDown,
                                                            icon = { MochiLucideIcon("bot", tint = it) },
                                                            onClick = {
                                                                aiScope.noteUri = null
                                                                aiScope.noteTitle = null
                                                                aiScope.category = c
                                                                onOpenAi()
                                                            },
                                                        ),
                                                    )
                                                    add(
                                                        MochiItem(
                                                            "重命名",
                                                            icon = { MochiLucideIcon("square-pen", tint = it) },
                                                            onClick = { pendingRenameCategory = c },
                                                        ),
                                                    )
                                                    add(
                                                        MochiItem(
                                                            "删除",
                                                            destructive = true,
                                                            divider = true,
                                                            icon = { MochiLucideIcon("trash", tint = it) },
                                                            onClick = { pendingDeleteCategory = c },
                                                        ),
                                                    )
                                                }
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
                                                background = Color.Transparent,
                                                dividerInset = ROW_DIVIDER_INSET,
                                            ) {
                                                MochiContextMenu(items = catMenuItems, blurBackdrop = false) {
                                                    MochiListRow(
                                                        title = c,
                                                        value = all.count {
                                                            it.folder == c || it.folder.startsWith("$c/")
                                                        }.let { if (it > 0) "$it 篇" else null },
                                                        modifier = Modifier.height(40.dp),
                                                        leading = {
                                                            MochiLucideIcon(
                                                                "chevron-right",
                                                                modifier = Modifier.rotate(arrowRotation),
                                                                size = 14.dp,
                                                                tint = MochiTheme.colorScheme.onSurfaceVariant,
                                                            )
                                                        },
                                                        onClick = { toggleCategory(c) },
                                                    )
                                                }
                                            }
                                            if (isExpanded) {
                                                sortedTreeNotes
                                                    .filter { it.folder == c || it.folder.startsWith("$c/") }
                                                    .forEach { n ->
                                                        key(n.uri) { NoteItem(n, 64.dp, true) }
                                                    }
                                            }
                                        }
                                    }
                                    // 根目录（没有分类）的笔记直接作为顶层条目，排在分类之后
                                    rootNotes.forEach { n ->
                                        key(n.uri) { NoteItem(n, 40.dp, true) }
                                    }
                                }
                            }
                        }
                    }
                    if (all.isEmpty()) {
                        item {
                            MochiEmptyState(
                                title = "还没有笔记",
                                message = "点底部「新建」马上开始写，或先创建分类。",
                                icon = { MochiLucideIcon("file-text", size = 48.dp) },
                                action = { MochiButton(onClick = onNewNote) { Text("新建笔记") } },
                            )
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
                        if (deletingCategory in expandedCategories) {
                            expandedCategories = expandedCategories - deletingCategory
                            ExpandState.save(context, expandedCategories)
                        }
                        CategoryColors.remove(context, deletingCategory)
                        CategoryOrder.remove(context, deletingCategory)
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
                MochiDialogAction(
                    "保存",
                    MochiDialogActionRole.Primary,
                    enabled = newName.isNotBlank() &&
                        newName.trim() != "无分类" && newName.trim() != "未分类",
                ) {
                    val target = newName.trim()
                    if (NoteRepository.renameFolder(context, renamingCategory, target)) {
                        if (renamingCategory in expandedCategories) {
                            expandedCategories = expandedCategories - renamingCategory + target
                            ExpandState.save(context, expandedCategories)
                        }
                        CategoryColors.rename(context, renamingCategory, target)
                        CategoryOrder.rename(context, renamingCategory, target)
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
                        trashRefresh.value++
                        NoteFontSizes.remove(context, deletingNote.uri)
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
                MochiDialogAction(
                    "创建",
                    MochiDialogActionRole.Primary,
                    enabled = name.isNotBlank() &&
                        name.trim() != "无分类" && name.trim() != "未分类",
                ) {
                    if (NoteRepository.createFolder(context, name)) {
                        CategoryOrder.appendNew(context, name.trim())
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

    if (showInboxIntro) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showInboxIntro = false },
            title = "中转站",
            message = "还没想好的设定、灵感先放这里，不会混进正式笔记，也不会被 AI 的「全部笔记」读到。\n\n点「中转站」这一行就能进入。\n\n在里面写或用 AI 展开，完善后点「转笔记」存成正式笔记。",
            actions = persistentListOf(
                MochiDialogAction("知道了", MochiDialogActionRole.Primary) {
                    context.getSharedPreferences("catnote", Context.MODE_PRIVATE)
                        .edit().putBoolean("inboxIntroSeen", true).apply()
                    showInboxIntro = false
                },
            ),
        )
    }

    }
}
