package com.catnote.notes

/**
 * 编辑器：阅读 / 编辑两种模式。编辑时是无边框输入 + 底部格式工具栏（可左右滑动），
 * 正文带撤回 / 重做；有未保存的修改时点返回会弹窗询问保存。
 * 思维导图作为 ```mindmap 代码块嵌在正文里，阅读模式渲染成树状图。
 */


import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupDropdownItem
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiBottomToolbar
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogTextField
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiIconDropdown
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiOpenMode
import ui.feice.mochi.basic.MochiTrigger
import ui.feice.mochi.navigation.LocalMochiBottomBarInset
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiPopoverBox
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiStepper
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.effect.glass.MochiBackdrop
import ui.feice.mochi.effect.glass.MochiGlassSurface
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/** 顶栏底部离屏幕顶的距离：状态栏 + 栏高。滚动内容加滚动边缘模糊时用（各页面共用）。 */
@Composable
internal fun titleBarBottom(): Dp {
    val density = LocalDensity.current
    return with(density) { WindowInsets.statusBars.getTop(density).toDp() } + MochiTitleBarDefaults.Height
}

/**
 * 正文的撤回 / 重做：连续打字的 1.2 秒内的细碎改动合并成一步，
 * 撤回按「一段操作」回退，不会一个字一个字退。历史最多 100 步。
 */
internal class TextFieldUndoRedo(initial: TextFieldValue) {
    // 历史栈只做数据存取，不用 SnapshotStateList：打字时避免频繁快照通知拖累顶栏重组。
    private val undoStack = ArrayDeque<TextFieldValue>()
    private val redoStack = ArrayDeque<TextFieldValue>()
    private var lastPushAt = 0L

    var value by mutableStateOf(initial)
        private set

    // 可撤销/可重做单独用 Boolean 状态暴露，只有值真正变化时才触发一次重组。
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** 记录一次编辑（打字、粘贴、工具栏操作都走这里）。 */
    fun record(next: TextFieldValue) {
        // 只是移动光标、文字没变：不算操作，不进历史
        if (next.text == value.text) {
            value = next
            return
        }
        val now = System.currentTimeMillis()
        val simpleEdit = kotlin.math.abs(next.text.length - value.text.length) == 1
        if (!simpleEdit || now - lastPushAt > 1200L) {
            undoStack.addLast(value)
            if (undoStack.size > 100) undoStack.removeFirst()
            lastPushAt = now
        }
        redoStack.clear()
        value = next
        canUndo = undoStack.isNotEmpty()
        canRedo = false
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.addLast(value)
        value = undoStack.removeLast()
        lastPushAt = 0L
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.addLast(value)
        value = redoStack.removeLast()
        lastPushAt = 0L
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    fun reset(next: TextFieldValue) {
        undoStack.clear()
        redoStack.clear()
        value = next
        lastPushAt = 0L
        canUndo = false
        canRedo = false
    }
}

/** 行内包裹：**粗体**、*斜体*、~~删除线~~、`代码`。再点一次取消包裹。 */
private fun wrapInline(tf: TextFieldValue, prefix: String, suffix: String = prefix): TextFieldValue {
    val text = tf.text
    val start = tf.selection.min
    val end = tf.selection.max
    val wrapped =
        start - prefix.length >= 0 && end + suffix.length <= text.length &&
            text.substring(start - prefix.length, start) == prefix &&
            text.substring(end, end + suffix.length) == suffix
    return if (wrapped) {
        val t = text.removeRange(end, end + suffix.length).removeRange(start - prefix.length, start)
        val s = start - prefix.length
        TextFieldValue(t, TextRange(s, s + (end - start)))
    } else {
        val selected = text.substring(start, end)
        val t = text.substring(0, start) + prefix + selected + suffix + text.substring(end)
        if (selected.isEmpty()) {
            TextFieldValue(t, TextRange(start + prefix.length))
        } else {
            TextFieldValue(t, TextRange(start + prefix.length, end + prefix.length))
        }
    }
}

/** 对选区覆盖到的每一行加 / 去行首前缀（列表、任务、引用）。 */
private fun toggleLinePrefix(tf: TextFieldValue, prefix: String): TextFieldValue {
    val text = tf.text
    if (text.isEmpty()) return TextFieldValue(prefix, TextRange(prefix.length))
    val selMin = tf.selection.min
    val selMax = tf.selection.max
    val lineStart = text.lastIndexOf('\n', (selMin - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
    var lineEnd = text.indexOf('\n', (selMax - 1).coerceAtLeast(selMin))
    if (lineEnd < 0) lineEnd = text.length
    val lines = text.substring(lineStart, lineEnd).split('\n')
    val allHave = lines.all { it.isBlank() || it.startsWith(prefix) }
    val newRegion = lines.joinToString("\n") { l ->
        when {
            l.isBlank() -> l
            allHave -> l.removePrefix(prefix)
            else -> prefix + l
        }
    }
    val t = text.substring(0, lineStart) + newRegion + text.substring(lineEnd)
    return TextFieldValue(t, TextRange(lineStart, lineStart + newRegion.length))
}

/** 有序列表：给选区覆盖的每一行按 1. 2. 3. 编号；再点一次去掉编号。 */
private fun toggleOrderedList(tf: TextFieldValue): TextFieldValue {
    val text = tf.text
    if (text.isEmpty()) return TextFieldValue("1. ", TextRange(3))
    val selMin = tf.selection.min
    val selMax = tf.selection.max
    val lineStart = text.lastIndexOf('\n', (selMin - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
    var lineEnd = text.indexOf('\n', (selMax - 1).coerceAtLeast(selMin))
    if (lineEnd < 0) lineEnd = text.length
    val lines = text.substring(lineStart, lineEnd).split('\n')
    val orderedRegex = Regex("^\\d+\\.\\s+")
    val allHave = lines.all { it.isBlank() || orderedRegex.containsMatchIn(it) }
    val newRegion = if (allHave) {
        lines.joinToString("\n") { l -> if (l.isBlank()) l else l.replace(orderedRegex, "") }
    } else {
        lines.mapIndexed { i, l -> if (l.isBlank()) l else "${i + 1}. $l" }.joinToString("\n")
    }
    val t = text.substring(0, lineStart) + newRegion + text.substring(lineEnd)
    return TextFieldValue(t, TextRange(lineStart, lineStart + newRegion.length))
}
private fun setHeading(tf: TextFieldValue, level: Int): TextFieldValue {
    val text = tf.text
    if (text.isEmpty()) {
        val p = "#".repeat(level) + " "
        return TextFieldValue(p, TextRange(p.length))
    }
    val selMin = tf.selection.min
    val selMax = tf.selection.max
    val lineStart = text.lastIndexOf('\n', (selMin - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
    var lineEnd = text.indexOf('\n', (selMax - 1).coerceAtLeast(selMin))
    if (lineEnd < 0) lineEnd = text.length
    val headingRegex = Regex("^#{1,6}\\s+")
    val target = if (level > 0) "#".repeat(level) + " " else ""
    val lines = text.substring(lineStart, lineEnd).split('\n')
    val newRegion = lines.joinToString("\n") { l ->
        val bare = l.replace(headingRegex, "")
        if (level > 0 && l.removePrefix(target) == l) target + bare else bare
    }
    val t = text.substring(0, lineStart) + newRegion + text.substring(lineEnd)
    return TextFieldValue(t, TextRange(lineStart, lineStart + newRegion.length))
}

/** 插入链接：选中文字作为链接文字，光标落在地址处方便直接改。 */
private fun insertLink(tf: TextFieldValue): TextFieldValue {
    val text = tf.text
    val start = tf.selection.min
    val end = tf.selection.max
    val label = text.substring(start, end).ifEmpty { "链接文字" }
    val insert = "[$label](https://)"
    val t = text.substring(0, start) + insert + text.substring(end)
    val urlStart = start + label.length + 2
    return TextFieldValue(t, TextRange(urlStart, urlStart + 8))
}

/**
 * 编辑区底部工具栏：一条可以左右滑动的透明按钮排，最前可加附件，右端可放字数。
 *
 * 横向拖动在 Initial 阶段接管，避免被外层容器抢走手势；轻点不触发拖动，按钮点击不受影响。
 * 主编辑器本轮改成三个独立玻璃控件（+ / 字号 / 字数），此函数保留 leading/trailing 以兼容
 * 中转站编辑页和新笔记页；主编辑器调用时不传 leading/trailing。
 */
@Composable
internal fun FormatToolbar(
    state: TextFieldUndoRedo,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    // 不在这里读 state.value：正文每敲一个字都变化，若在这里读会拖累整个工具栏重组。
    // 各按钮只在被点中的那一刻取最新正文（事件回调里读，不参与重组）。
    val onChange = state::record
    val scrollState = remember { ScrollState(0) }
    // 按钮透明：直接浮在正文上，不垫白/灰底板
    val scheme = MochiTheme.colorScheme
    val colors = remember(scheme) {
        MochiButtonColors(
            container = Color.Transparent,
            content = scheme.onSurface,
            outline = Color.Transparent,
            pressedContainer = Color.Transparent,
            glow = Color.Transparent,
            disabledContainer = Color.Transparent,
            disabledContent = scheme.onSurface.copy(alpha = 0.38f),
        )
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        }
        Box(Modifier.weight(1f)) {
            Row(
                Modifier
                    // 手写横向拖动：在 Initial（最先）阶段处理，父容器抢不走手势
                    .horizontalScroll(scrollState)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MochiBarGroup(colors = colors) {
                    FormatToolButton("letter-b", "粗体", "bold") { onChange(wrapInline(state.value, "**")) }
                    FormatToolButton("italic", "斜体", "italic") { onChange(wrapInline(state.value, "*")) }
                    FormatToolButton("strikethrough", "删除线", "strike") { onChange(wrapInline(state.value, "~~")) }
                    FormatToolButton("heading-1", "标题1", "h1") { onChange(setHeading(state.value, 1)) }
                    FormatToolButton("heading-2", "标题2", "h2") { onChange(setHeading(state.value, 2)) }
                    FormatToolButton("heading-3", "标题3", "h3") { onChange(setHeading(state.value, 3)) }
                    FormatToolButton("list", "列表", "list") { onChange(toggleLinePrefix(state.value, "- ")) }
                    FormatToolButton("list-todo", "待办", "todo") { onChange(toggleLinePrefix(state.value, "- [ ] ")) }
                    FormatToolButton("text-quote", "引用", "quote") { onChange(toggleLinePrefix(state.value, "> ")) }
                    FormatToolButton("code-xml", "代码", "code") { onChange(wrapInline(state.value, "`")) }
                    FormatToolButton("link", "链接", "link") { onChange(insertLink(state.value)) }
                }
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        }
    }
}

/**
 * 编辑区底部悬浮工具栏（编辑页 / 新建页 / 中转站编辑页共用）：
 * 左加号固定圆按钮，右格式胶囊固定圆角、内部横向滚动；整条无白底，浮在键盘 / Dock 上方。
 */
@Composable
internal fun EditorBottomToolbar(
    state: TextFieldUndoRedo,
    attachItems: ImmutableList<MochiItem>,
    attachOpen: Boolean,
    onAttachOpenChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: MochiBackdrop? = null,
) {
    val onChange = state::record
    val scrollState = remember { ScrollState(0) }
    val density = LocalDensity.current
    val imeBottom = with(density) { WindowInsets.ime.getBottom(density).toDp() }
    val navBottom = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    val dockInset = LocalMochiBottomBarInset.current
    // 让位按 max(标签栏, 键盘, 导航栏)：键盘收起停在标签栏上方，弹出停在键盘上方
    val bottomInset = maxOf(dockInset, imeBottom, navBottom)

    // 插入和字体/格式拆成两个独立悬浮层：加号一个圆按钮、格式一条玻璃胶囊，不叠玻璃
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = bottomInset + 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 左：加号圆按钮，插入菜单永远朝上展开（放不下再回退）
        MochiIconDropdown(
            expanded = attachOpen,
            onExpandedChange = onAttachOpenChange,
            items = attachItems,
            onItemClick = {},
            size = 48.dp,
            behavior = MochiDropdownDefaults.iconBehavior(upward = true),
        ) {
            MochiLucideIcon("plus", size = 24.dp, contentDescription = "添加")
        }
        // 右：字体/格式调整单独一条玻璃胶囊，横向滚动
        MochiGlassSurface(
            modifier = Modifier.weight(1f).height(48.dp),
            material = MochiTheme.materials.bar,
            backdrop = backdrop,
            cornerRadius = null,
        ) {
            Box(
                Modifier
                    .fillMaxSize(),
            ) {
                Row(
                    Modifier
                        .horizontalScroll(scrollState)
                        .fillMaxHeight()
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FormatPillButton("letter-b", "粗体") { onChange(wrapInline(state.value, "**")) }
                    FormatPillButton("italic", "斜体") { onChange(wrapInline(state.value, "*")) }
                    FormatPillButton("strikethrough", "删除线") { onChange(wrapInline(state.value, "~~")) }
                    FormatPillButton("heading-1", "H1") { onChange(setHeading(state.value, 1)) }
                    FormatPillButton("heading-2", "H2") { onChange(setHeading(state.value, 2)) }
                    FormatPillButton("heading-3", "H3") { onChange(setHeading(state.value, 3)) }
                    FormatPillButton("list", "无序") { onChange(toggleLinePrefix(state.value, "- ")) }
                    FormatPillButton("list-ordered", "有序") { onChange(toggleOrderedList(state.value)) }
                    FormatPillButton("list-todo", "待办") { onChange(toggleLinePrefix(state.value, "- [ ] ")) }
                    FormatPillButton("text-quote", "引用") { onChange(toggleLinePrefix(state.value, "> ")) }
                    FormatPillButton("code-xml", "代码") { onChange(wrapInline(state.value, "`")) }
                    FormatPillButton("link", "链接") { onChange(insertLink(state.value)) }
                }
            }
        }
    }
}

/** 胶囊内的格式按钮：普通 clickable，不带按压手势，横向拖动交给外层 horizontalScroll。 */
@Composable
private fun FormatPillButton(icon: String, label: String, onClick: () -> Unit) {
    val tint = MochiTheme.colorScheme.onSurface
    Box(
        Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            MochiLucideIcon(icon, size = 16.dp, tint = tint)
            Text(label, style = MochiTheme.textStyles.labelSmall, color = tint)
        }
    }
}

/** 顶栏撤销/重做合并按钮：默认撤销，点一下撤销后变重做；长按弹「撤销 / 重做」两项菜单。 */
@Composable
internal fun UndoRedoButton(state: TextFieldUndoRedo) {
    var showRedo by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val canUndo = state.canUndo
    val canRedo = state.canRedo
    val enabled = if (showRedo) canRedo else canUndo
    val icon = if (showRedo) "redo-2" else "undo-2"
    val label = if (showRedo) "重做" else "撤销"
    val menuItems = remember(showRedo) {
        persistentListOf(
            MochiItem("撤销", icon = { MochiLucideIcon("undo-2", tint = it) }, onClick = {
                if (state.canUndo) {
                    state.undo()
                    showRedo = true
                }
            }),
            MochiItem("重做", icon = { MochiLucideIcon("redo-2", tint = it) }, onClick = {
                if (state.canRedo) {
                    state.redo()
                    showRedo = false
                }
            }),
        )
    }
    // 长按才展开、按钮整个变形成菜单（Cover）：像「更多」一样一个按钮分裂成两个选项，不再保留原按钮
    val behavior = remember {
        MochiDropdownDefaults.iconBehavior(
            openMode = MochiOpenMode.Cover,
            align = MochiAlign.End,
        ).copy(trigger = MochiTrigger.LongPress)
    }
    // 和「更多」菜单同一套配色
    val menuColors = MochiDropdownDefaults.dropdownColors(
        buttonColor = MochiButtonDefaults.barColors().container,
        buttonContentColor = MochiButtonDefaults.barColors().content,
        panelColor = if (MochiTheme.colorScheme.isDark) {
            MochiTheme.colorScheme.surfaceContainerHighest
        } else {
            Color.White
        },
    )
    MochiIconDropdown(
        expanded = menuOpen,
        onExpandedChange = { menuOpen = it },
        items = menuItems,
        onItemClick = {},
        size = MochiButtonDefaults.BarItemSize,
        behavior = behavior,
        colors = menuColors,
        barGlass = true,
        enabled = enabled,
        onClick = {
            if (showRedo) {
                if (state.canRedo) {
                    state.redo()
                    showRedo = false
                }
            } else {
                if (state.canUndo) {
                    state.undo()
                    showRedo = true
                }
            }
        },
    ) {
        MochiLucideIcon(icon, size = 20.dp, contentDescription = label)
    }
}

/** 顶栏正中：实时字数胶囊，和阅读模式的「编辑」按钮同款白/玻璃胶囊；撤销/重做和完成在右侧。 */
@Composable
internal fun EditorBarTitle(state: TextFieldUndoRedo) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val count = state.value.text.count { !it.isWhitespace() }
        MochiBarButton("$count 字", onClick = {})
    }
}

/** 顶栏中间实时字数：不含空格和换行，单独订阅正文，避免拖累整条工具栏。 */
@Composable
private fun LiveWordCount(state: TextFieldUndoRedo) {
    val count = state.value.text.count { !it.isWhitespace() }
    Text(
        "$count 字",
        modifier = Modifier.widthIn(min = 56.dp),
        style = MochiTheme.textStyles.labelSmall,
        color = MochiTheme.colorScheme.onSurfaceVariant,
    )
}

/** 编辑模式工具栏右端的实时字数：不含空格和换行（新建页和编辑器共用）。 */
@Composable
internal fun EditWordCount(bodyState: TextFieldUndoRedo) {
    val count = bodyState.value.text.count { !it.isWhitespace() }
    Text(
        "$count 字",
        style = MochiTheme.textStyles.labelSmall,
        color = MochiTheme.colorScheme.onSurfaceVariant,
    )
}

/** 底部悬浮「字数」胶囊：只读，点击看统计详情；打字时只重组它自己。 */
@Composable
private fun WordCountCapsule(bodyState: TextFieldUndoRedo, onClick: () -> Unit) {
    val count = bodyState.value.text.count { !it.isWhitespace() }
    MochiBarButton("$count 字", onClick = onClick)
}

/**
 * 字号选择器（放在 MochiPopoverBox 里，固定高度，不嵌滚动容器）：
 * 小 / 中 / 大三个快捷按钮 + 12–36 滑块，拖动实时预览。
 */
@Composable
private fun FontSizePicker(
    current: Float,
    onPreview: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MochiBarButton("小", onClick = { onPreview(NoteFontSizes.SMALL.toFloat()) }, modifier = Modifier.weight(1f))
            MochiBarButton("中", onClick = { onPreview(NoteFontSizes.MEDIUM.toFloat()) }, modifier = Modifier.weight(1f))
            MochiBarButton("大", onClick = { onPreview(NoteFontSizes.LARGE.toFloat()) }, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(14.dp))
        MochiSlider(
            value = current,
            onValueChange = onPreview,
            valueRange = NoteFontSizes.MIN_SP.toFloat()..NoteFontSizes.MAX_SP.toFloat(),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "${current.toInt()}",
            style = MochiTheme.textStyles.titleMedium,
            color = MochiTheme.colorScheme.onSurface,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

/** 工具栏格式按钮：组件库图标 + 中文标签，横向滚动胶囊里的每一项。 */
@Composable
private fun RowScope.FormatToolButton(
    icon: String,
    label: String,
    contentKey: String,
    onClick: () -> Unit,
) {
    val tint = MochiTheme.colorScheme.onSurface
    MochiBarGroupItem(onClick = onClick, contentKey = contentKey) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            MochiLucideIcon(icon, size = 16.dp, tint = tint)
            Text(label, style = MochiTheme.textStyles.labelSmall, color = tint)
        }
    }
}

/** 在当前光标处插入一段文本（换行补齐），光标落到插入内容之后。 */
internal fun insertSnippet(tf: TextFieldValue, snippet: String): TextFieldValue {
    val text = tf.text
    val pos = tf.selection.min
    val before = text.substring(0, pos)
    val after = text.substring(pos)
    val pre = if (before.isEmpty() || before.endsWith("\n")) "" else "\n"
    val post = if (after.isEmpty() || after.startsWith("\n")) "" else "\n"
    val insert = pre + snippet + post
    val t = before + insert + after
    val cursor = (before + insert).length
    return TextFieldValue(t, TextRange(cursor))
}

/** 编辑模式的正文输入框：独立成组，正文变化只重组这一块，不拖累标题、工具栏和顶栏。 */
@Composable
private fun EditorBodyField(
    bodyState: TextFieldUndoRedo,
    bodyStyle: TextStyle,
    cursorBrush: Brush,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val placeholderColor = MochiTheme.colorScheme.onSurfaceVariant
    BasicTextField(
        value = bodyState.value,
        onValueChange = { bodyState.record(it) },
        textStyle = bodyStyle,
        cursorBrush = cursorBrush,
        modifier = modifier,
        decorationBox = { inner ->
            Box {
                if (bodyState.value.text.isEmpty()) {
                    Text(placeholder, style = bodyStyle, color = placeholderColor)
                }
                inner()
            }
        },
    )
}

@Composable
fun EditorScreen(
    nav: MochiNavigator,
    toast: MochiToastState,
    target: EditorTarget?,
    notesRefresh: MutableState<Int>,
    aiScope: AiScopeDraft,
    onOpenAi: () -> Unit,
    onOpenNote: (EditorTarget) -> Unit = {},
) {
    val context = LocalContext.current

    if (target == null) {
        LaunchedEffect(Unit) { nav.pop() }
        return
    }

    val raw = remember(target.uri) { if (target.uri != null) NoteRepository.read(context, target.uri) else "" }
    // 从搜索点进来时，记住关键词用于正文高亮
    val highlight = remember(target.uri) { Prefs.getSearchHighlight(context).takeIf { !it.isNullOrBlank() } }
    var title by rememberSaveable(target.uri) { mutableStateOf(target.title) }
    // 改名后文件 uri 会变（SAF 的 rename 返回新 uri），后续读写 / 删除都跟着换
    var currentUri by remember(target.uri) { mutableStateOf(target.uri) }
    // 正文带撤回 / 重做；用 remember 而不是 rememberSaveable：长文本每敲一个字都序列化一次会明显卡顿
    val bodyState = remember(target.uri) {
        TextFieldUndoRedo(TextFieldValue(raw))
    }
    // 已有内容的普通笔记默认进入阅读模式；新笔记直接编辑
    var preview by rememberSaveable(target.uri) {
        mutableStateOf(target.uri != null && raw.isNotBlank())
    }
    var confirmDelete by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    var attachOpen by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showWordCount by remember { mutableStateOf(false) }
    var pendingPop by remember { mutableStateOf(false) }
    // 编辑模式的正文滚动：进度条和「滚到底部」都靠它
    val editScrollState = rememberScrollState()
    // 目录面板（底部弹层，可拖到全屏）和阅读列表的滚动状态：点目录项滚动到对应块
    val tocSheetState = rememberMochiSheetState()
    val proofSheetState = rememberMochiSheetState()
    val relatedSheetState = rememberMochiSheetState()
    val readerListState = rememberLazyListState()
    // 设定校对：先本地规则扫一遍（不联网），供「更多」菜单右侧直接显示冲突数量
    val proofAllOthers by produceState(emptyList<ProofDoc>(), currentUri, notesRefresh.value) {
        value = withContext(Dispatchers.IO) {
            val all = NoteRepository.listNotes(context).filter { it.uri != currentUri }
            all.map { ProofDoc(it.uri, it.title, it.folder, NoteRepository.read(context, it.uri)) }
        }
    }
    val proofLocal by produceState(emptyList<ProofIssue>(), currentUri, preview, proofAllOthers) {
        value = if (preview) {
            withContext(Dispatchers.IO) { localProofCheck(bodyState.value.text, proofAllOthers) }
        } else {
            emptyList()
        }
    }
    // 相关笔记：复用已读好的其他笔记内容，本地按共同关键词算关联，正文末尾展示
    val related by produceState(emptyList<RelatedNote>(), currentUri, preview, proofAllOthers) {
        value = if (preview) {
            withContext(Dispatchers.IO) { localRelatedNotes(bodyState.value.text, proofAllOthers) }
        } else {
            emptyList()
        }
    }
    // 置顶状态跟着当前文件走（改名后 uri 会变，重新读一次）
    var isPinned by remember(currentUri) {
        mutableStateOf(currentUri != null && currentUri in Prefs.getPinnedNotes(context))
    }
    // 添加思维导图：打开可视化编辑器，编辑完再插回正文，不用先保存再看
    var mindMapComposer by remember { mutableStateOf(false) }
    var mindMapDraft by remember { mutableStateOf("# 主题\n- 分支一\n- 分支二") }
    // 添加 / 编辑表格：先选行列数，再进可视化编辑器，完成插回标准 Markdown 表格
    var tableComposer by remember { mutableStateOf(false) }
    var tableDraft by remember { mutableStateOf(defaultTableMarkdown()) }
    var tableEditingSource by remember { mutableStateOf<String?>(null) }
    var showTableSizePicker by remember { mutableStateOf(false) }
    // 每篇笔记自己的显示字号（sp）：打开时按 URI 读一次进 state，阅读 / 编辑共用；滑动不读 SharedPreferences
    var fontSize by remember(currentUri) { mutableStateOf(NoteFontSizes.get(context, currentUri).toFloat()) }

    // 缓存标题 / 正文样式和光标刷，避免每次重组都新建对象、加重 GC
    val themeStyles = MochiTheme.textStyles
    val colorScheme = MochiTheme.colorScheme
    val titleStyle = remember { themeStyles.headlineMedium.copy(color = colorScheme.onSurface) }
    val bodyStyle = remember(fontSize) { themeStyles.body.copy(color = colorScheme.onSurface, fontSize = fontSize.sp) }
    val cursorBrush = remember { SolidColor(colorScheme.onSurface) }

    // 工具栏 + 的菜单：图片 / 文件复制进笔记目录的 attachments 子文件夹，再往正文插入引用
    val editorScope = rememberCoroutineScope()
    fun insertAttachment(uri: android.net.Uri, isImage: Boolean) {
        editorScope.launch {
            val result = withContext(Dispatchers.IO) {
                val cr = context.contentResolver
                val name = runCatching {
                    cr.query(uri, null, null, null, null)?.use { c ->
                        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
                    }
                }.getOrNull()?.substringAfterLast('/')?.ifBlank { null }
                    ?: if (isImage) "图片.jpg" else "附件"
                NoteRepository.saveAttachment(context, target.folder, uri, name)?.let { it to name }
            }
            if (result == null) {
                toast.show("附件添加失败，请先在设置里选择存储位置")
            } else {
                val (rel, name) = result
                val snippet = if (isImage) "![图片]($rel)" else "[📎 $name]($rel)"
                bodyState.record(insertSnippet(bodyState.value, snippet))
            }
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) insertAttachment(uri, true)
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) insertAttachment(uri, false)
    }

    // 打开时的原始内容，用于判断有没有未保存的修改（保存成功后会把基准更新掉）
    var baseTitle by remember(target.uri) { mutableStateOf(target.title) }
    var baseBody by remember(target.uri) { mutableStateOf(raw) }
    // 字体面板作为「更多」菜单的二级面板：闭包捕获稳定的 State，字体改完菜单还开着也能读到最新值
    val latestFontSize = rememberUpdatedState(fontSize)
    val latestFontPreview = rememberUpdatedState<(Float) -> Unit>({ new ->
        fontSize = new
        currentUri?.let { uri -> NoteFontSizes.set(context, uri, new.toInt()) }
    })
    // 「更多」只放这篇笔记自身的内容操作：目录 / 字数 / 问 AI / 删除。
    // 置顶、移动分类、重命名、分享都是「列表级 / 管理」操作，只留在主页长按菜单，不进阅读页。
    val moreItems = remember(preview, currentUri, bodyState.value.text, proofLocal.size, related.size) {
        val wordCount = bodyState.value.text.count { !it.isWhitespace() }
        buildList {
            if (preview) {
                add(
                    MochiItem(
                        "目录",
                        icon = { MochiLucideIcon("list", tint = it) },
                        onClick = { tocSheetState.show() },
                    ),
                )
                add(
                    MochiItem(
                        "字体",
                        icon = { MochiLucideIcon("type", tint = it) },
                        // 二级面板：点「字体」菜单不关，原地从菜单切成字体调节，点外面才收起
                        panel = { _ ->
                            FontSizePicker(
                                current = latestFontSize.value,
                                onPreview = { new -> latestFontPreview.value(new) },
                            )
                        },
                    ),
                )
                add(
                    MochiItem(
                        "设定校对",
                        icon = { MochiLucideIcon("badge-check", tint = it) },
                        trailing = if (proofLocal.isNotEmpty()) "${proofLocal.size} 处" else null,
                        onClick = { proofSheetState.show() },
                    ),
                )
                add(
                    MochiItem(
                        "相关笔记",
                        icon = { MochiLucideIcon("link", tint = it) },
                        trailing = if (related.isNotEmpty()) "${related.size} 篇" else null,
                        onClick = { relatedSheetState.show() },
                    ),
                )
                add(
                    MochiItem(
                        "字数统计",
                        icon = { MochiLucideIcon("info", tint = it) },
                        trailing = "$wordCount 字",
                        onClick = { showWordCount = true },
                    ),
                )
                add(
                    MochiItem(
                        "问 AI",
                        icon = { MochiLucideIcon("bot", tint = it) },
                        onClick = {
                            aiScope.noteUri = currentUri
                            aiScope.noteTitle = title
                            aiScope.category = null
                            onOpenAi()
                            pendingPop = true
                        },
                    ),
                )
                add(
                    MochiItem(
                        "关系图谱",
                        icon = { MochiLucideIcon("diagram-flow-horizontal", tint = it) },
                        onClick = { nav.push("graph") },
                    ),
                )
                if (currentUri != null) {
                    add(
                        MochiItem(
                            "删除笔记",
                            destructive = true,
                            divider = true,
                            icon = { MochiLucideIcon("trash", tint = it) },
                            onClick = { confirmDelete = true },
                        ),
                    )
                }
            }
        }.toPersistentList()
    }
    // + 按钮旁展开的附件菜单（和 ⋯ 菜单同款下拉）
    val attachItems = remember {
        kotlinx.collections.immutable.persistentListOf(
            MochiItem(
                "图片",
                icon = { MochiLucideIcon("image-plus", tint = it) },
                onClick = {
                    pickImage.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
            ),
            MochiItem(
                "文件",
                icon = { MochiLucideIcon("paperclip", tint = it) },
                onClick = { pickFile.launch(arrayOf("*/*")) },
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
                    tableEditingSource = null
                    showTableSizePicker = true
                },
            ),
        )
    }

    LaunchedEffect(pendingPop) {
        if (pendingPop) {
            pendingPop = false
            nav.pop()
        }
    }

    fun save(): Boolean {
        val body = bodyState.value.text
        val content = body
        val desiredTitle = title.trim().ifBlank { "未命名" }
        val uriNow = currentUri

        // 全新的笔记：直接建文件，建完把 uri / 标题记下来，后面再保存就走改写
        if (uriNow == null) {
            val note = NoteRepository.create(context, target.folder, desiredTitle, content)
            if (note == null) {
                toast.show("保存失败，请先在设置里选择存储位置")
                return false
            }
            currentUri = note.uri
            title = note.title
            baseTitle = note.title
            baseBody = bodyState.value.text
            notesRefresh.value++
            return true
        }

        if (!NoteRepository.write(context, uriNow, content)) {
            toast.show("保存失败")
            return false
        }
        // 标题改了才改名；改名失败不退化成「整次保存失败」，内容已经写进去了
        var ok = true
        if (desiredTitle != baseTitle) {
            val newUri = NoteRepository.rename(context, uriNow, desiredTitle)
            if (newUri == null) {
                toast.show("内容已保存，但改名失败（可能有同名文件或没有权限）")
                ok = false
            } else {
                currentUri = newUri
                title = desiredTitle
                baseTitle = desiredTitle
                notesRefresh.value++
            }
        }
        baseBody = bodyState.value.text
        return ok
    }

    // 内容铺满全屏、顶栏浮在上面：设置页同款标题脚手架提供透明顶栏 + 滚动渐变模糊
    GlassPage {
        Box(Modifier.fillMaxSize()) {
            if (preview) {
                // 阅读模式：整页分块懒加载，长文只渲染可见部分；内容滚进顶栏下方被模糊
                val blocks = remember(bodyState.value.text) { parseBlocks(bodyState.value.text) }
                MochiLazyCompactTitleScaffold(
                    title = "",
                    listState = readerListState,
                    navigationIcon = {
                        MochiBackButton(
                            onClick = {
                                val changed = title != baseTitle || bodyState.value.text != baseBody
                                if (changed) showExitDialog = true else pendingPop = true
                            },
                        )
                    },
                    actions = {
                        if (moreItems.isNotEmpty()) {
                            // 阅读模式的「更多」：目录 / 字体 / 设定校对 / 相关笔记 / 字数统计 / 问 AI / 删除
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
                        }
                    },
                ) {
                    MarkdownReaderItems(
                        blocks = blocks,
                        highlight = highlight,
                        topTitle = {
                            HighlightedText(
                                title,
                                MochiTheme.textStyles.headlineMedium,
                                MochiTheme.colorScheme.onSurface,
                                highlight,
                            )
                            Spacer(Modifier.height(12.dp))
                            if (bodyState.value.text.isBlank()) {
                                Text(
                                    "（还没有内容，点上方「编辑」开始写）",
                                    style = MochiTheme.textStyles.subhead,
                                    color = MochiTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        onMindMapChange = { old, new ->
                            val current = bodyState.value.text
                            val idx = current.indexOf(old)
                            if (old != new && idx >= 0) {
                                bodyState.record(TextFieldValue(current.replaceRange(idx, idx + old.length, new)))
                                save()
                            }
                        },
                        onTableEdit = { source ->
                            tableEditingSource = source
                            tableDraft = source
                            tableComposer = true
                        },
                        bottomContent = {
                            RelatedNotesSection(related) { r ->
                                onOpenNote(EditorTarget(r.uri, r.folder.ifBlank { null }, r.title))
                            }
                        },
                        fontSize = fontSize,
                    )
                }
            } else {
                // 编辑模式：正文滚动由脚手架接管，顶栏字数居中，底部工具栏浮在脚手架外
                val wordCount = bodyState.value.text.count { !it.isWhitespace() }
                MochiCompactTitleScaffold(
                    title = "$wordCount 字",
                    scrollState = editScrollState,
                    navigationIcon = {
                        MochiBackButton(
                            onClick = {
                                val changed = title != baseTitle || bodyState.value.text != baseBody
                                if (changed) showExitDialog = true else pendingPop = true
                            },
                        )
                    },
                    actions = {
                        if (moreItems.isNotEmpty()) {
                            // 更多按钮：点「字体」用 MochiItem.panel 原地二级切换，不关菜单、不另开浮层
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
                        }
                        // 撤销/重做合并按钮 + 完成，作为单个子项包进 Row，间距 4dp，紧挨在一起
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            UndoRedoButton(bodyState)
                            MochiBarIconButton(
                                onClick = {
                                    // 保存成功：已有笔记自动切到阅读模式；新建保存后退出
                                    if (save()) {
                                        if (target.uri != null) preview = true else pendingPop = true
                                    }
                                },
                            ) {
                                MochiLucideIcon("check", size = 22.dp, contentDescription = "完成")
                            }
                        }
                    },
                ) {
                    BasicTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        textStyle = titleStyle,
                        cursorBrush = cursorBrush,
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            Box {
                                if (title.isEmpty()) {
                                    Text(
                                        "标题",
                                        style = titleStyle,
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
                        bodyStyle = bodyStyle,
                        cursorBrush = cursorBrush,
                        placeholder = "开始输入…",
                        modifier = Modifier.fillMaxWidth(),
                    )

                    // 底部让位给悬浮工具栏
                    Spacer(Modifier.height(120.dp))
                }
            }

            if (!preview) {
                EditorBottomToolbar(
                    state = bodyState,
                    attachItems = attachItems,
                    attachOpen = attachOpen,
                    onAttachOpenChange = { attachOpen = it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            } else {
                // 标题脚手架只接受 String 标题，阅读模式的「编辑」用浮层放回顶栏正中间
                MochiBarButton(
                    "编辑",
                    onClick = { preview = false },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding(),
                )
            }
        }

        // 思维导图可视化编辑器：添加时直接在这里点节点编辑，完成后再插回正文，不用先保存再看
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

        // 表格可视化编辑器：新建时先选行列，编辑时直接打开现有表格；完成写回标准 Markdown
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
                                val source = tableEditingSource
                                val newMd = tableDraft.trimEnd()
                                if (source != null) {
                                    val current = bodyState.value.text
                                    val idx = current.indexOf(source)
                                    if (newMd != source && idx >= 0) {
                                        bodyState.record(
                                            TextFieldValue(current.replaceRange(idx, idx + source.length, newMd)),
                                        )
                                        save()
                                    }
                                } else {
                                    bodyState.record(insertSnippet(bodyState.value, newMd))
                                }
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
            actions = kotlinx.collections.immutable.persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("创建", MochiDialogActionRole.Primary) {
                    tableDraft = newTableMarkdown(rows, cols)
                    tableEditingSource = null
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

    // 目录面板：底部半透明弹层，顶部小把手一路拖到全屏；点条目收起面板并滚动到对应块
    // （阅读列表前两项是顶部留白和标题，所以块序号要 +2）
    if (preview) {
        TocSheet(
            state = tocSheetState,
            markdown = { bodyState.value.text },
            toast = toast,
            onSaveToc = { items ->
                val newMd = saveTocToMarkdown(bodyState.value.text, items)
                val uri = currentUri
                if (uri != null && NoteRepository.write(context, uri, newMd)) {
                    bodyState.record(TextFieldValue(newMd))
                    baseBody = newMd
                    true
                } else {
                    false
                }
            },
            onJump = { blockIndex ->
                tocSheetState.hide()
                editorScope.launch { readerListState.animateScrollToItem(blockIndex + 2) }
            },
        )
        ProofSheet(
            state = proofSheetState,
            currentTitle = title,
            markdown = { bodyState.value.text },
            allOthers = proofAllOthers,
            toast = toast,
            onApplyCurrent = { newMd ->
                val uri = currentUri
                if (uri != null && NoteRepository.write(context, uri, newMd)) {
                    bodyState.record(TextFieldValue(newMd))
                    baseBody = newMd
                    true
                } else {
                    false
                }
            },
            onNoteChanged = { notesRefresh.value++ },
        )
        RelatedNotesSheet(
            state = relatedSheetState,
            related = related,
            onOpen = { r ->
                relatedSheetState.hide()
                onOpenNote(EditorTarget(r.uri, r.folder.ifBlank { null }, r.title))
            },
        )
    }

    // 阅读模式「更多 → 字数统计」：点一下看这篇文章的详细数字
    if (showWordCount) {
        val text = bodyState.value.text
        val charsNoSpace = text.count { !it.isWhitespace() }
        val charsTotal = text.length
        val paragraphs = text.split(Regex("\\n\\s*\\n")).count { it.isNotBlank() }
        val lines = text.count { it == '\n' } + 1
        MochiDialog(
            visible = true,
            onDismissRequest = { showWordCount = false },
            title = "字数统计",
            actions = kotlinx.collections.immutable.persistentListOf(
                MochiDialogAction("关闭", MochiDialogActionRole.Cancel),
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("字数（不含空格）：$charsNoSpace", style = MochiTheme.textStyles.body, color = MochiTheme.colorScheme.onSurface)
                Text("字符数（含空格）：$charsTotal", style = MochiTheme.textStyles.body, color = MochiTheme.colorScheme.onSurface)
                Text("段落数：$paragraphs", style = MochiTheme.textStyles.body, color = MochiTheme.colorScheme.onSurface)
                Text("行数：$lines", style = MochiTheme.textStyles.body, color = MochiTheme.colorScheme.onSurface)
            }
        }
    }

    if (showRenameDialog) {
        var newName by remember { mutableStateOf(title) }
        MochiDialog(
            visible = true,
            onDismissRequest = { showRenameDialog = false },
            title = "重命名笔记",
            actions = kotlinx.collections.immutable.persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("保存", MochiDialogActionRole.Primary, enabled = newName.isNotBlank()) {
                    val uri = currentUri
                    if (uri != null) {
                        val newUri = NoteRepository.rename(context, uri, newName.trim())
                        if (newUri != null) {
                            // 置顶记录绑在 uri 上：改名后 uri 变了，把置顶状态搬到新 uri
                            if (isPinned) {
                                Prefs.togglePinned(context, uri)
                                Prefs.togglePinned(context, newUri)
                            }
                            currentUri = newUri
                            title = newName.trim()
                            baseTitle = newName.trim()
                            isPinned = newUri in Prefs.getPinnedNotes(context)
                            notesRefresh.value++
                            toast.show("已重命名")
                        } else {
                            toast.show("重命名失败（可能有同名文件或没有权限）")
                        }
                    }
                },
            ),
        ) {
            MochiDialogTextField(value = newName, onValueChange = { newName = it }, placeholder = "笔记名称")
        }
    }

    if (confirmDelete) {
        MochiDialog(
            visible = true,
            onDismissRequest = { confirmDelete = false },
            title = "删除笔记？",
            message = "将把「$title」移入回收站，之后可以找回。",
            actions = kotlinx.collections.immutable.persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                    currentUri?.let {
                        NoteRepository.deleteToTrash(context, it, title, target.folder)
                        NoteFontSizes.remove(context, it)
                    }
                    notesRefresh.value++
                    pendingPop = true
                },
            ),
        )
    }

    if (showExitDialog) {
        MochiDialog(
            visible = true,
            onDismissRequest = { showExitDialog = false },
            title = "保存修改？",
            message = "当前笔记还有没保存的修改。",
            actions = kotlinx.collections.immutable.persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("不保存", MochiDialogActionRole.Destructive) {
                    showExitDialog = false
                    pendingPop = true
                },
                MochiDialogAction("保存", MochiDialogActionRole.Primary) {
                    showExitDialog = false
                    if (save()) pendingPop = true
                },
            ),
        )
    }
}
