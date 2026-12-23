package com.catnote.notes

/**
 * 应用总装配：黑白主题 + 毛玻璃材质、页面路由（笔记列表 / 编辑器 / 导入 / 回收站 / 分类查看）、
 * 底部四个标签页（笔记 / 新建 / AI / 设置）。新建页的草稿也在这里保管，切走时自动保存。
 */


import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.rememberMochiSolidBackdrop
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiNavDefaults
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiGlassStyle
import ui.feice.mochi.theme.MochiScrollEdge
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.MochiTopBarStyle
import ui.feice.mochi.theme.mochiGlassMaterials
import ui.feice.mochi.utils.MochiHapticProfile

/** 编辑器要打开的目标（新建或已有笔记）。 */
data class EditorTarget(
    val uri: String?,
    val folder: String?,
    val title: String,
)

/** 从笔记列表「问 AI」带过来的提问范围，跨标签页共享：单篇笔记 / 分类 / 全部笔记 / 中转站。 */
class AiScopeDraft {
    var noteUri by mutableStateOf<String?>(null)
    var noteTitle by mutableStateOf<String?>(null)
    var category by mutableStateOf<String?>(null)

    // 中转站范围：选中的中转站条目
    var inboxScope by mutableStateOf(false)
    var inboxIds by mutableStateOf<Set<String>>(emptySet())
    // 弹窗里额外勾选的正式笔记 URI（中转站范围下也生效）
    var selectedNoteUris by mutableStateOf<Set<String>>(emptySet())

    /** 进入中转站范围：选好条目。 */
    fun setInbox(ids: Set<String>) {
        inboxScope = true
        inboxIds = ids
        noteUri = null
        noteTitle = null
        category = null
        selectedNoteUris = emptySet()
    }

    /** 离开中转站范围，回到普通笔记范围。 */
    fun clearInbox() {
        inboxScope = false
        inboxIds = emptySet()
        selectedNoteUris = emptySet()
    }

    /** 切换项目时清空引用范围，避免把上一个项目的笔记带进 AI。 */
    fun reset() {
        noteUri = null
        noteTitle = null
        category = null
        inboxScope = false
        inboxIds = emptySet()
        selectedNoteUris = emptySet()
    }

    /** 顶栏范围标签文字。 */
    fun label(): String = when {
        inboxScope && inboxIds.isNotEmpty() -> "中转站 · ${inboxIds.size} 条"
        inboxScope -> "中转站"
        noteUri != null -> noteTitle ?: "当前笔记"
        category != null -> category!!
        selectedNoteUris.isNotEmpty() -> "已选 ${selectedNoteUris.size} 篇"
        else -> "全部笔记"
    }
}

/** AI 服务设置草稿：设置页和服务商列表页共用，跨页面修改后点「保存」才写入 Prefs。 */
class AiSettingsDraft(context: android.content.Context) {
    var provider by mutableStateOf(Prefs.getAiProvider(context) ?: inferAiProvider(Prefs.getAiBaseUrl(context)))
    var baseUrl by mutableStateOf(Prefs.getAiBaseUrl(context))
    var apiKey by mutableStateOf(Prefs.getAiKey(context))
    var model by mutableStateOf(Prefs.getAiModel(context))
    var customPrompt by mutableStateOf(Prefs.getAiCustomPrompt(context))

    fun persist(context: android.content.Context) {
        Prefs.setAiProvider(context, provider)
        Prefs.setAiBaseUrl(context, AiClient.clean(baseUrl))
        Prefs.setAiKey(context, AiClient.clean(apiKey))
        Prefs.setAiModel(context, AiClient.clean(model))
        Prefs.setAiCustomPrompt(context, customPrompt.trim())
    }
}

// Dock 栏标签顺序：笔记 / 新建 / AI / 设置；中转站是笔记主页 push 进来的二级页面，不占 Dock
private const val TAB_NOTES = 0
private const val TAB_NEW = 1
private const val TAB_AI = 2
private const val TAB_SETTINGS = 3

@Composable
fun CatNoteApp(sharedDoc: SharedDoc? = null, onSharedHandled: () -> Unit = {}) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    // 界面字号（设置 › 外观 小/中/大）：只缩放界面文字，笔记正文走 NoteFontSizes
    val uiFontScale = remember { mutableFloatStateOf(UiFontScale.get(context)) }
    // 首页布局：设置 › 外观「列表与树状」，立即生效并记住
    val homeTree = remember { mutableStateOf(HomeViewMode.get(context)) }
    // 项目切换后重建主页和 AI 范围，避免缓存上一个项目的笔记、聊天或分类状态
    val projectRevision = remember { mutableIntStateOf(0) }
    ProjectStore.ensureInitialized(context)
    // 新手引导：升级后第一次打开显示一次，跳过也会记住；之后可从“设置 › 关于 › 使用引导”重开
    var showOnboarding by remember { mutableStateOf(!Prefs.isOnboardingSeen(context)) }
    // 底部导航栏标签文字：设置 › 外观里三档模式，默认仅选中项显示文字
    val bottomNavLabelMode = remember { mutableStateOf(BottomNavPrefs.mode(context)) }
    // 厚实玻璃 + 一层同色雾面染色，让模糊更深、更“实”；黑白配色不变。
    // 顶栏滚动边缘用渐变模糊（GradientBlur）：栏底透明，内容滚进栏下时从透明渐变出半透明底色 + 均匀模糊
    val materials = remember(dark) {
        mochiGlassMaterials(
            MochiGlass(
                style = MochiGlassStyle.Thick,
                tint = if (dark) Color.Black.copy(alpha = 0.32f) else Color.White.copy(alpha = 0.32f),
            ),
            scrollEdge = MochiScrollEdge.of(MochiTopBarStyle.GradientBlur),
        )
    }
    // 返回时下层页面几乎不压暗，保证笔记卡片的白色背景清晰可见，文字不会“直接暴露”
    val navSpec = MochiNavDefaults.spec(scrim = Color.Black.copy(alpha = 0.05f))
    MochiTheme(
        colors = grayscaleMochiScheme(dark),
        materials = materials,
        textStyles = uiTextStyles(uiFontScale.floatValue),
    ) {
        val nav = rememberMochiNavigator("root")
        // 桌面小组件/快捷记录请求：先从任意 push 页面回到根页，再交给 RootTabs 切标签 / 开语音。
        var pendingWidgetRequest by remember { mutableStateOf<WidgetRequest?>(null) }
        val incomingWidgetRequest = WidgetRequestState.current
        LaunchedEffect(incomingWidgetRequest?.id) {
            val request = incomingWidgetRequest ?: return@LaunchedEffect
            WidgetRequestState.clear()
            if (nav.current == "editor") {
                val save = WidgetRequestState.leaveSave?.second
                if (save != null && !save()) return@LaunchedEffect
            }
            nav.popTo(0)
            pendingWidgetRequest = request
        }
        val toast = rememberMochiToastState()
        // Toast 用 Sheet 玻璃；之前因为顶层没有背景来源而回落成黑色纯色。
        // 给一个同页面底色的安全来源（不做整页录制），让 Mochi 的玻璃材质真正生效。
        val toastBg = rememberUpdatedState(MochiDefaults.groupedBackground())
        val toastBackdrop = rememberMochiSolidBackdrop { toastBg.value }
        val editorTarget = remember { mutableStateOf<EditorTarget?>(null) }
        val notesRefresh = remember { mutableIntStateOf(0) }
        // 回收站统一刷新源：分类页「回收站 N 篇」和回收站页列表共用，删除/恢复/清空后都更新它
        val trashRefresh = remember { mutableIntStateOf(0) }
        // 中转站正在编辑的草稿 id：中转站列表点一条草稿时设置，编辑页读它
        val inboxEditId = remember { mutableStateOf<String?>(null) }
        // 回收站正在预览的那一篇：列表点一条时设置，只读页读它
        val trashViewItem = remember { mutableStateOf<TrashItem?>(null) }
        val aiDraft = remember { AiSettingsDraft(context) }
        val voiceDraft = remember { VoiceSettingsDraft(context) }
        val aiScope = remember { AiScopeDraft() }
        // 编辑器（push 页面）里点「问 AI」：先退回主页，再切到 AI 标签
        val aiTabRequest = remember { mutableStateOf(false) }
        // AI 历史页点某条对话后带回主页打开：跨 push 页面共享
        val openChatSessionId = remember { mutableStateOf<String?>(null) }
        ProvideMochiOverscroll {
            Box(Modifier.fillMaxSize()) {
            // windowGlass=false：返回动画走纯色底，避免毛玻璃转场把下层页面背景“抠掉”、只剩文字
            MochiNavHost(nav, Modifier.fillMaxSize(), spec = navSpec, windowGlass = false) { route ->
                when (route) {
                    "root" -> key(projectRevision.value) {
                        RootTabs(
                            nav, toast, editorTarget, notesRefresh, trashRefresh, aiDraft, aiScope,
                            aiTabRequest, openChatSessionId, uiFontScale, homeTree, bottomNavLabelMode,
                            widgetRequest = pendingWidgetRequest,
                            onWidgetRequestHandled = { pendingWidgetRequest = null },
                        )
                    }
                    "editor" -> EditorScreen(
                        nav, toast, editorTarget.value, notesRefresh, aiScope,
                        onOpenAi = { aiTabRequest.value = true },
                        onOpenNote = { t ->
                            editorTarget.value = t
                            nav.push("editor")
                        },
                    )
                    "graph" -> GraphScreen(
                        nav, notesRefresh, editorTarget.value?.uri,
                        onOpenNote = { t ->
                            editorTarget.value = t
                            nav.push("editor")
                        },
                    )
                    "import" -> ImportScreen(nav, toast, notesRefresh)
                    "trash" -> TrashScreen(nav, toast, notesRefresh, trashRefresh, trashViewItem)
                    "trash-reader" -> TrashReaderScreen(nav, toast, trashViewItem.value, notesRefresh, trashRefresh)
                    "inbox" -> InboxScreen(
                        nav, toast, notesRefresh, inboxEditId, aiScope,
                        onOpenAi = { aiTabRequest.value = true },
                    )
                    "inbox-editor" -> InboxEditorScreen(
                        nav, toast, inboxEditId.value, notesRefresh, aiScope,
                        onOpenAi = { aiTabRequest.value = true },
                    )
                    "chat-history" -> ChatHistoryScreen(nav, toast, openChatSessionId)
                    "about" -> AboutScreen(nav)
                    "providers" -> ProvidersScreen(nav, aiDraft)
                    "voice" -> VoiceSettingsScreen(nav, toast, voiceDraft)
                    "voice-providers" -> VoiceProvidersScreen(nav, voiceDraft)
                    "webdav-providers" -> WebDavProvidersScreen(nav)
                    "projects" -> ProjectsScreen(
                        nav, toast,
                        onProjectsChanged = {
                            projectRevision.value++
                            aiScope.reset()
                            openChatSessionId.value = null
                            inboxEditId.value = null
                            trashViewItem.value = null
                        },
                    )
                    "onboarding" -> OnboardingScreen(
                        onFinish = {
                            Prefs.setOnboardingSeen(context, true)
                            nav.pop()
                        },
                        onSkip = {
                            Prefs.setOnboardingSeen(context, true)
                            nav.pop()
                        },
                    )
                    "appearance" -> SettingsScreen(
                        nav, toast, editorTarget, aiDraft,
                        uiFontScale, homeTree, bottomNavLabelMode,
                        page = SettingsPage.Appearance,
                    )
                    "cloud-backup" -> SettingsScreen(
                        nav, toast, editorTarget, aiDraft,
                        uiFontScale, homeTree, bottomNavLabelMode,
                        page = SettingsPage.CloudBackup,
                    )
                    "ai-prompt" -> SettingsScreen(
                        nav, toast, editorTarget, aiDraft,
                        uiFontScale, homeTree, bottomNavLabelMode,
                        page = SettingsPage.AiPrompt,
                    )
                }
            }
            // 系统分享进来的 Markdown/文本：弹分类选择，保存进笔记
            if (sharedDoc != null) {
                val cats = remember { mutableStateOf<List<String>?>(null) }
                LaunchedEffect(sharedDoc) {
                    cats.value = withContext(Dispatchers.IO) { NoteRepository.listCategories(context) }
                }
                val list = cats.value
                if (list != null) {
                    ShareReceiveDialog(
                        doc = sharedDoc,
                        categories = list,
                        onDone = { folder ->
                            val ok = NoteRepository.createDeduped(context, folder, sharedDoc.fileName, sharedDoc.content)
                            notesRefresh.value++
                            toast.show(if (ok) "已保存到 ${folder ?: "无分类"}" else "保存失败")
                            onSharedHandled()
                        },
                        onCancel = { onSharedHandled() },
                    )
                }
            }
            CompositionLocalProvider(LocalMochiBackdrop provides toastBackdrop) {
                MochiToastHost(toast)
            }
            if (showOnboarding) {
                val noProject = ProjectStore.active(context) == null
                OnboardingScreen(
                    finishLabel = if (noProject) "新建项目" else "开始使用",
                    onFinish = {
                        Prefs.setOnboardingSeen(context, true)
                        showOnboarding = false
                        if (ProjectStore.active(context) == null) nav.push("projects")
                    },
                    onSkip = {
                        Prefs.setOnboardingSeen(context, true)
                        showOnboarding = false
                    },
                )
            }
            }
        }
    }
}

@Composable
private fun RootTabs(
    nav: MochiNavigator,
    toast: MochiToastState,
    editorTarget: MutableState<EditorTarget?>,
    notesRefresh: MutableState<Int>,
    trashRefresh: MutableState<Int>,
    aiDraft: AiSettingsDraft,
    aiScope: AiScopeDraft,
    aiTabRequest: MutableState<Boolean>,
    openChatSessionId: MutableState<String?>,
    uiFontScale: MutableFloatState,
    homeTree: MutableState<Boolean>,
    bottomNavLabelMode: MutableState<Int>,
    widgetRequest: WidgetRequest? = null,
    onWidgetRequestHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val items = remember {
        persistentListOf(
            MochiTabItem(
                label = "笔记",
                selectedIcon = { tint: Color ->
                    MochiLucideIcon("notebook-text", style = MochiIconStyle.Filled, tint = tint)
                },
                icon = { tint: Color ->
                    MochiLucideIcon("notebook-text", tint = tint)
                },
            ),
            MochiTabItem(
                label = "新建",
                selectedIcon = { tint: Color ->
                    MochiLucideIcon("square-pen", style = MochiIconStyle.Filled, tint = tint)
                },
                icon = { tint: Color ->
                    MochiLucideIcon("square-pen", tint = tint)
                },
            ),
            // AI 原先用的 sparkles 在空心状态下看着也是实心，换成空心感一致的 bot；
            // 四个图标都遵循「选中实心、未选中空心」
            MochiTabItem(
                label = "AI",
                selectedIcon = { tint: Color ->
                    MochiLucideIcon("bot", style = MochiIconStyle.Filled, tint = tint)
                },
                icon = { tint: Color ->
                    MochiLucideIcon("bot", tint = tint)
                },
            ),
            MochiTabItem(
                label = "设置",
                selectedIcon = { tint: Color ->
                    MochiLucideIcon("sliders-horizontal", style = MochiIconStyle.Filled, tint = tint)
                },
                icon = { tint: Color ->
                    MochiLucideIcon("sliders-horizontal", tint = tint)
                },
            ),
        )
    }
    val tabState = rememberMochiTabScaffoldState(TAB_NOTES)
    var openVoiceRequest by remember { mutableStateOf(0) }
    var pendingNewNoteTemplate by remember { mutableStateOf<String?>(null) }

    // 编辑器里点「问 AI」后：回到主页，把标签切到 AI
    LaunchedEffect(aiTabRequest.value) {
        if (aiTabRequest.value) {
            aiTabRequest.value = false
            tabState.select(TAB_AI)
        }
    }

    // 新建页草稿：进来清空，切走时把写了内容的存成笔记（写文件放后台，避免点完成按钮卡顿）
    val draft = remember { NewNoteDraft() }
    val saveDraft: () -> Unit = {
        if (draft.hasContent) {
            val title = draft.title.ifBlank { "未命名" }
            val category = draft.category
            val body = draft.bodyText
            draft.reset()
            scope.launch {
                val note = withContext(Dispatchers.IO) {
                    NoteRepository.create(context, category, title, body)
                }
                if (note != null) {
                    notesRefresh.value++
                    toast.show("已保存「${note.title}」")
                } else {
                    toast.show("保存失败，请先新建项目并选择文件夹")
                }
            }
        } else {
            draft.reset()
        }
    }

    // 中转站保存：新建页选「存到中转站」时调用，写文件后回列表
    val saveToInbox: (String, String, String?) -> Unit = { title, body, category ->
        scope.launch {
            val item = withContext(Dispatchers.IO) {
                InboxStore.newItem(title, body, category)
            }
            withContext(Dispatchers.IO) { InboxStore.save(context, item) }
            toast.show("已存到中转站")
        }
    }

    // 桌面「快捷记录」小组件：切到新笔记；语音再展开面板；待办插入一个 Markdown 待办项。
    LaunchedEffect(widgetRequest?.id) {
        val request = widgetRequest ?: return@LaunchedEffect
        when (request.action) {
            WIDGET_ACTION_VOICE -> {
                tabState.select(TAB_NEW)
                openVoiceRequest += 1
            }
            WIDGET_ACTION_NEW -> tabState.select(TAB_NEW)
            WIDGET_ACTION_TODO -> {
                if (tabState.selectedIndex == TAB_NEW) {
                    val current = draft.bodyState.value
                    val separator = if (current.text.isNotBlank() && !current.text.endsWith("\n")) "\n" else ""
                    val next = current.text + separator + "- [ ] "
                    draft.bodyState.record(TextFieldValue(next, TextRange(next.length)))
                } else {
                    pendingNewNoteTemplate = "- [ ] "
                    tabState.select(TAB_NEW)
                }
            }
        }
        onWidgetRequestHandled()
    }

    LaunchedEffect(tabState.selectedIndex) {
        if (tabState.selectedIndex == TAB_NEW) {
            draft.reset()
            pendingNewNoteTemplate?.let { template ->
                draft.bodyState.record(TextFieldValue(template, TextRange(template.length)))
                pendingNewNoteTemplate = null
            }
        } else {
            saveDraft()
        }
    }

    // 切换文字模式时重建标签栏。Mochi 标签栏的点击命中区不会跟着 height/itemWidth 变化刷新，
    // 不重建会出现「图标模式点设置被算成别的标签」的问题。
    key(bottomNavLabelMode.value) {
    MochiTabScaffold(
        items = items,
        state = tabState,
        onSelect = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
        // 标签文字模式由「设置 › 外观」控制；三档：全部 / 仅选中 / 不显示。
        // 标签栏自带的轻震太细，这里改用更明显的系统触觉。
        behavior = when (bottomNavLabelMode.value) {
            BottomNavPrefs.MODE_ALL -> MochiTabBarDefaults.behavior(hapticProfile = MochiHapticProfile.Off)
            BottomNavPrefs.MODE_SELECTED -> MochiTabBarDefaults.iconOnlyBehavior(
                selectedLabelOnly = true,
                hapticProfile = MochiHapticProfile.Off,
            )
            else -> MochiTabBarDefaults.iconOnlyBehavior(hapticProfile = MochiHapticProfile.Off)
        },
        // 关掉左右滑切标签：不然会抢走工具栏的横向滚动手势，格式按钮划不动
        swipeBetweenTabs = false,
        // 滚动时不把标签栏缩成小圆，始终保持展开
        collapseOnScroll = false,
    ) { index ->
        when (index) {
            TAB_NOTES -> if (homeTree.value) {
                NotesTab(
                    nav = nav,
                    toast = toast,
                    editorTarget = editorTarget,
                    notesRefresh = notesRefresh,
                    trashRefresh = trashRefresh,
                    aiScope = aiScope,
                    onOpenAi = { tabState.select(TAB_AI) },
                    onNewNote = { tabState.select(TAB_NEW) },
                )
            } else {
                NotesListTab(
                    nav = nav,
                    toast = toast,
                    editorTarget = editorTarget,
                    notesRefresh = notesRefresh,
                    trashRefresh = trashRefresh,
                    aiScope = aiScope,
                    onOpenAi = { tabState.select(TAB_AI) },
                    onNewNote = { tabState.select(TAB_NEW) },
                )
            }
            TAB_NEW -> NewNoteTab(
                draft = draft,
                onDone = {
                    saveDraft()
                    tabState.select(TAB_NOTES)
                },
                onSaveInbox = saveToInbox,
                openVoiceRequest = openVoiceRequest,
                onOpenVoiceHandled = { openVoiceRequest = 0 },
            )
            TAB_AI -> AiTab(
                nav = nav,
                toast = toast,
                editorTarget = editorTarget,
                aiScope = aiScope,
                onOpenSettings = { tabState.select(TAB_SETTINGS) },
                openChatSessionId = openChatSessionId,
                notesRefresh = notesRefresh,
            )
            else -> SettingsScreen(nav, toast, editorTarget, aiDraft, uiFontScale, homeTree, bottomNavLabelMode)
        }
    }
    }
}
