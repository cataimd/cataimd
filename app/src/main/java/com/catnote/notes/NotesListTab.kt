package com.catnote.notes

/**
 * 笔记主页（列表视图，保留原版）：搜索框、分类列表（含回收站入口、标题右侧统一排序入口）、笔记列表。
 * 笔记支持右滑删除（进回收站）、长按菜单（置顶 / 移动分类 / 分享 / 重命名 / 删除），
 * 关键词搜不到时还能让 AI 理解全部笔记后给出总结。
 */


import android.content.Context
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
private val ROW_DIVIDER_INSET_LIST =
    MochiListDefaults.RowPadding + MochiListDefaults.SymbolWidth + MochiListDefaults.SymbolGap

private fun formatDateList(ts: Long): String {
    if (ts <= 0L) return ""
    return SimpleDateFormat("M月d日", Locale.getDefault()).format(Date(ts))
}

/** 笔记列表缓存索引：冷启动先显示上次快照，后台刷新后再覆盖，避免闪空列表。 */
private object NoteCacheList {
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
private fun parseAiSearchList(text: String): Pair<String, List<String>> {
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
fun NotesListTab(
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
    var pendingColorCategory by remember { mutableStateOf<String?>(null) }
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
    // 中转站条数：只作分类卡片首行的角标，不参与笔记搜索 / AI / 图谱
    val inboxCount by produceState<Int?>(null, refresh, extRefresh) {
        value = withContext(Dispatchers.IO) {
            InboxStore.list(context).count { it.status == INBOX_PENDING }
        }
    }
    // 扫描文件树 / 全文搜索都放 IO 线程；冷启动先读缓存快照显示，避免闪空列表
    val cachedNotes = remember { NoteCacheList.load(context) }
    val categories by produceState<List<String>?>(null, refresh, extRefresh) {
        value = withContext(Dispatchers.IO) { NoteRepository.listCategories(context) }
    }
    val allNotes by produceState<List<Note>?>(cachedNotes, refresh, extRefresh) {
        val fresh = withContext(Dispatchers.IO) { NoteRepository.listNotes(context) }
        NoteCacheList.save(context, fresh)
        value = fresh
    }
    val pinned by produceState(emptySet<String>(), refresh, extRefresh) {
        value = withContext(Dispatchers.IO) { Prefs.getPinnedNotes(context) }
    }
    val notes by produceState<List<Note>?>(null, refresh, extRefresh, query, category, pinned, sortMode, allNotes) {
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
                val (summary, titles) = parseAiSearchList(text)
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

    // 页面纯色 backdrop：分类/笔记长按菜单走液态玻璃，不再白底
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
        when {
            !hasStorage -> item {
                MochiEmptyState(
                    title = "选择存储位置",
                    message = "笔记会以 Markdown 文件保存在你选择的本地文件夹里。",
                    icon = { MochiLucideIcon("folder-open", size = 48.dp) },
                    action = { MochiButton(onClick = onOpenSettings) { Text("选择文件夹") } },
                )
            }

            notes == null -> item {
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

            notes.orEmpty().isEmpty() && query.isBlank() && category == null -> item {
                MochiEmptyState(
                    title = "还没有笔记",
                    message = "点底部「新建」马上开始写，或先创建分类。",
                    icon = { MochiLucideIcon("file-text", size = 48.dp) },
                    action = { MochiButton(onClick = onNewNote) { Text("新建笔记") } },
                )
            }

            else -> {
                // 到这里已加载完成（非空）；orEmpty 只为消除可空类型
                val list = notes.orEmpty()
                val all = allNotes.orEmpty()
                val cats = categories.orEmpty()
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
                            // 中转站：不是分类，固定第一行；inbox 图标 + 篇数 + 箭头，长按无菜单
                            if (!inboxTopRight.value) {
                                MochiListRow(
                                    title = "中转站",
                                    leading = { MochiLucideIcon("inbox") },
                                    value = inboxCount?.let { if (it > 0) "$it 条" else null },
                                    chevron = true,
                                    onClick = { nav.push("inbox") },
                                )
                            }
                            MochiListRow(
                                title = "全部笔记",
                                checked = category == null,
                                leading = { MochiLucideIcon("notebook-text") },
                                value = all.size.let { if (it > 0) "$it 篇" else null },
                                onClick = { category = null },
                            )
                            if (!trashTopRight.value) {
                                MochiListRow(
                                    title = "回收站",
                                    leading = { MochiLucideIcon("trash") },
                                    value = trashCount?.let { if (it > 0) "$it 篇" else null },
                                    chevron = true,
                                    onClick = { nav.push("trash") },
                                )
                            }
                            cats.forEach { c ->
                                key(c) {
                                    // 分类长按菜单：上移/下移 → 分隔线 → 问 AI/颜色/重命名 → 分隔线 → 删除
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
                                                    "颜色",
                                                    icon = { MochiLucideIcon("palette", tint = it) },
                                                    onClick = { pendingColorCategory = c },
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
                                        dividerInset = ROW_DIVIDER_INSET_LIST,
                                    ) {
                                        MochiContextMenu(items = catMenuItems, blurBackdrop = false) {
                                            MochiListRow(
                                                title = c,
                                                checked = category == c,
                                                leading = {
                                                    val tint = CategoryColors.get(context, c)
                                                    if (tint != null) {
                                                        MochiLucideIcon("folder", style = MochiIconStyle.Filled, tint = tint)
                                                    } else {
                                                        MochiLucideIcon("folder")
                                                    }
                                                },
                                                value = all.count {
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

                if (list.isEmpty()) {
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
                                if (query.isNotBlank()) "找到 ${list.size} 篇" else category ?: "全部笔记",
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
                            list.forEach { n ->
                                key(n.uri) {
                                    val preview by produceState<String?>(null, n.uri, refresh) {
                                        value = withContext(Dispatchers.IO) {
                                            NoteRepository.readPreview(context, n.uri)
                                                .takeIf { it.isNotBlank() && !it.equals(n.title, ignoreCase = true) }
                                        }
                                    }
                                    val isPinned = n.uri in pinned
                                    val menuItems = remember(n.uri, cats, n.folder, isPinned) {
                                        val moveTargets = buildList {
                                            if (n.folder.isNotBlank()) {
                                                add(MochiItem("无分类", onClick = { moveNote(n, null) }))
                                            }
                                            cats.filter { it != n.folder }.forEach { c ->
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
                                        dividerInset = ROW_DIVIDER_INSET_LIST,
                                    ) {
                                        MochiContextMenu(items = menuItems, blurBackdrop = false) {
                                            MochiListRow(
                                                title = n.title,
                                                subtitle = preview,
                                                value = formatDateList(n.lastModified),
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
                MochiDialogAction("保存", MochiDialogActionRole.Primary, enabled = newName.isNotBlank()) {
                    val target = newName.trim()
                    if (NoteRepository.renameFolder(context, renamingCategory, target)) {
                        if (category == renamingCategory) category = target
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

    val coloringCategory = pendingColorCategory
    if (coloringCategory != null) {
        var color by remember(coloringCategory) { mutableStateOf(CategoryColors.getHex(context, coloringCategory)) }
        MochiDialog(
            visible = true,
            onDismissRequest = { pendingColorCategory = null },
            title = "分类颜色",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { pendingColorCategory = null },
                MochiDialogAction("保存", MochiDialogActionRole.Primary) {
                    CategoryColors.set(context, coloringCategory, color)
                    pendingColorCategory = null
                },
            ),
        ) {
            CategoryColorPaletteList(selected = color, onSelect = { color = it })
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
        var color by remember { mutableStateOf<String?>(null) }
        MochiDialog(
            visible = true,
            onDismissRequest = { showNewCategory = false },
            title = "新建分类",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("创建", MochiDialogActionRole.Primary, enabled = name.isNotBlank()) {
                    if (NoteRepository.createFolder(context, name)) {
                        if (color != null) CategoryColors.set(context, name.trim(), color)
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
            Column {
                MochiDialogTextField(value = name, onValueChange = { name = it }, placeholder = "分类名称")
                Spacer(Modifier.height(14.dp))
                CategoryColorPaletteList(selected = color, onSelect = { color = it })
            }
        }
    }

    if (showInboxIntro) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showInboxIntro = false },
            title = "中转站",
            message = "还没想好的设定、灵感先放这里，不会混进正式笔记，也不会被 AI 的「全部笔记」读到。\n\n点「笔记」右边的小箭头就能进入。\n\n在里面写或用 AI 展开，完善后点「转笔记」存成正式笔记。",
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

/** 分类调色板：无颜色放第一项 + 6 个低饱和色；选中的圆点用外圈 + 对勾标出来，可横向滑动。 */
@Composable
private fun CategoryColorPaletteList(selected: String?, onSelect: (String?) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 第一项：无颜色，选它清掉颜色、文件夹回到空心图标
        val noneSelected = selected == null
        val onSurface = MochiTheme.colorScheme.onSurface
        val outlineVariant = MochiTheme.colorScheme.outlineVariant
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .border(
                    width = if (noneSelected) 2.dp else 1.dp,
                    color = if (noneSelected) onSurface else outlineVariant,
                    shape = CircleShape,
                )
                .clickable { onSelect(null) },
            contentAlignment = Alignment.Center,
        ) {
            if (noneSelected) {
                MochiLucideIcon("check", size = 14.dp, tint = onSurface)
            }
        }
        CategoryColors.palette.forEach { hex ->
            val color = Color(android.graphics.Color.parseColor(hex))
            val isSelected = selected == hex
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                        width = if (isSelected) 2.dp else 0.dp,
                        color = if (isSelected) onSurface else Color.Transparent,
                        shape = CircleShape,
                    )
                    .clickable { onSelect(hex) },
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    MochiLucideIcon("check", size = 14.dp, tint = Color.White)
                }
            }
        }
    }
}
