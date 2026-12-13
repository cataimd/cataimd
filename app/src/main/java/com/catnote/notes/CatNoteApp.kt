package com.catnote.notes

/**
 * 应用总装配：黑白主题 + 毛玻璃材质、页面路由（笔记列表 / 编辑器 / 导入 / 回收站 / 分类查看）、
 * 底部四个标签页（笔记 / 新建 / AI / 设置）。新建页的草稿也在这里保管，切走时自动保存。
 */


import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiNavDefaults
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.MochiTabScaffold
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.navigation.rememberMochiTabScaffoldState
import ui.feice.mochi.theme.MochiGlass
import ui.feice.mochi.theme.MochiGlassStyle
import ui.feice.mochi.theme.MochiScrollEdge
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.mochiGlassMaterials

/** 编辑器要打开的目标（新建或已有笔记）。 */
data class EditorTarget(
    val uri: String?,
    val folder: String?,
    val title: String,
)

/** 从笔记列表「问 AI」带过来的提问范围，跨标签页共享：单篇笔记 / 分类 / 全部笔记。 */
class AiScopeDraft {
    var noteUri by mutableStateOf<String?>(null)
    var noteTitle by mutableStateOf<String?>(null)
    var category by mutableStateOf<String?>(null)
}

/** AI 服务设置草稿：设置页和服务商列表页共用，跨页面修改后点「保存」才写入 Prefs。 */
class AiSettingsDraft(context: android.content.Context) {
    var provider by mutableStateOf(Prefs.getAiProvider(context) ?: inferAiProvider(Prefs.getAiBaseUrl(context)))
    var baseUrl by mutableStateOf(Prefs.getAiBaseUrl(context))
    var apiKey by mutableStateOf(Prefs.getAiKey(context))
    var model by mutableStateOf(Prefs.getAiModel(context))

    fun persist(context: android.content.Context) {
        Prefs.setAiProvider(context, provider)
        Prefs.setAiBaseUrl(context, AiClient.clean(baseUrl))
        Prefs.setAiKey(context, AiClient.clean(apiKey))
        Prefs.setAiModel(context, AiClient.clean(model))
    }
}

// Dock 栏标签顺序：笔记 / 新建 / AI / 设置
private const val TAB_NOTES = 0
private const val TAB_NEW = 1
private const val TAB_AI = 2
private const val TAB_SETTINGS = 3

@Composable
fun CatNoteApp(sharedDoc: SharedDoc? = null, onSharedHandled: () -> Unit = {}) {
    val dark = isSystemInDarkTheme()
    // 厚实玻璃 + 一层同色雾面染色，让模糊更深、更“实”；黑白配色不变。
    // 顶栏滚动边缘用硬模糊（Frosted）：内容滚进栏下时整块均匀模糊 + 半透明底色，和设置页一致
    val materials = remember(dark) {
        mochiGlassMaterials(
            MochiGlass(
                style = MochiGlassStyle.Thick,
                tint = if (dark) Color.Black.copy(alpha = 0.32f) else Color.White.copy(alpha = 0.32f),
            ),
            scrollEdge = MochiScrollEdge.Default,
        )
    }
    // 返回时下层页面几乎不压暗，保证笔记卡片的白色背景清晰可见，文字不会“直接暴露”
    val navSpec = MochiNavDefaults.spec(scrim = Color.Black.copy(alpha = 0.05f))
    MochiTheme(
        colors = grayscaleMochiScheme(dark),
        materials = materials,
    ) {
        val nav = rememberMochiNavigator("root")
        val toast = rememberMochiToastState()
        val editorTarget = remember { mutableStateOf<EditorTarget?>(null) }
        val notesRefresh = remember { mutableIntStateOf(0) }
        val context = LocalContext.current
        // 保存在 CatNoteApp 这一层：分享弹窗收起后协程还活着，写文件不会被取消
        val scope = rememberCoroutineScope()
        val aiDraft = remember { AiSettingsDraft(context) }
        val aiScope = remember { AiScopeDraft() }
        // 编辑器（push 页面）里点「问 AI」：先退回主页，再切到 AI 标签
        val aiTabRequest = remember { mutableStateOf(false) }
        ProvideMochiOverscroll {
            // windowGlass=false：返回动画走纯色底，避免毛玻璃转场把下层页面背景“抠掉”、只剩文字
            MochiNavHost(nav, Modifier.fillMaxSize(), spec = navSpec, windowGlass = false) { route ->
                when (route) {
                    "root" -> RootTabs(nav, toast, editorTarget, notesRefresh, aiDraft, aiScope, aiTabRequest)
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
                    "trash" -> TrashScreen(nav, toast, notesRefresh)
                    "about" -> AboutScreen(nav)
                    "providers" -> ProvidersScreen(nav, aiDraft)
                    "webdav-providers" -> WebDavProvidersScreen(nav)
                }
            }
            // 系统分享进来的 Markdown/文本：弹分类选择，保存进笔记
            val doc = sharedDoc
            if (doc != null) {
                val cats = remember(doc) { mutableStateOf<List<String>?>(null) }
                LaunchedEffect(doc) {
                    cats.value = withContext(Dispatchers.IO) { NoteRepository.listCategories(context) }
                }
                val list = cats.value
                if (list != null) {
                    // 只处理一次：点保存/取消后立即收起弹窗，写文件放后台。
                    // 否则弹窗停在屏幕上，每点一次「保存」就多存一篇（同名文件会自动加 (1)(2)…）。
                    var handled by remember(doc) { mutableStateOf(false) }
                    ShareReceiveDialog(
                        doc = doc,
                        categories = list,
                        onDone = { folder ->
                            if (!handled) {
                                handled = true
                                onSharedHandled()
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        NoteRepository.createDeduped(context, folder, doc.fileName, doc.content)
                                    }
                                    notesRefresh.value++
                                    toast.show(if (ok) "已保存到 ${folder ?: "无分类"}" else "保存失败")
                                }
                            }
                        },
                        onCancel = {
                            if (!handled) {
                                handled = true
                                onSharedHandled()
                            }
                        },
                    )
                }
            }
            MochiToastHost(toast)
        }
    }
}

@Composable
private fun RootTabs(
    nav: MochiNavigator,
    toast: MochiToastState,
    editorTarget: MutableState<EditorTarget?>,
    notesRefresh: MutableState<Int>,
    aiDraft: AiSettingsDraft,
    aiScope: AiScopeDraft,
    aiTabRequest: MutableState<Boolean>,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
            // AI 和设置原先用的 sparkles/settings 在空心状态下看着也是实心，换成空心感一致的图标；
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
                    toast.show("保存失败，请先在设置里选择存储位置")
                }
            }
        } else {
            draft.reset()
        }
    }
    LaunchedEffect(tabState.selectedIndex) {
        if (tabState.selectedIndex == TAB_NEW) {
            draft.reset()
        } else {
            saveDraft()
        }
    }

    MochiTabScaffold(
        items = items,
        state = tabState,
        // 关掉左右滑切标签：不然会抢走工具栏的横向滚动手势，格式按钮划不动
        swipeBetweenTabs = false,
    ) { index ->
        when (index) {
            TAB_NOTES -> NotesTab(
                nav = nav,
                toast = toast,
                editorTarget = editorTarget,
                notesRefresh = notesRefresh,
                aiScope = aiScope,
                onOpenSettings = { tabState.select(TAB_SETTINGS) },
                onOpenAi = { tabState.select(TAB_AI) },
                onNewNote = { tabState.select(TAB_NEW) },
            )
            TAB_NEW -> NewNoteTab(
                draft = draft,
                onDone = {
                    saveDraft()
                    tabState.select(TAB_NOTES)
                },
            )
            TAB_AI -> AiTab(
                nav = nav,
                toast = toast,
                editorTarget = editorTarget,
                aiScope = aiScope,
                onOpenSettings = { tabState.select(TAB_SETTINGS) },
            )
            else -> SettingsScreen(nav, toast, editorTarget, aiDraft)
        }
    }
}
