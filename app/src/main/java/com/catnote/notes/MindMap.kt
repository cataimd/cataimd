package com.catnote.notes

/**
 * 思维导图渲染：把「# 主题 + 缩进列表」的大纲文本画成真正的树状思维导图。
 *
 * 布局算法移植自 SimpleMindMap 的逻辑结构图（LogicalStructure.js，MIT 协议）：
 *   1. 先序遍历测量每个节点文本的宽高，子节点按「父节点右侧 + 层间距」定 left，
 *      返回时累计 childrenAreaHeight（整棵子树占的高度，含垂直间距）；
 *   2. 再先序定 top：每个节点的子节点群相对该节点垂直居中；
 *   3. 最后做兄弟节点调整：某棵子树比父节点高时，把父节点的上下兄弟推开，让父节点居中。
 * 连线用三次贝塞尔曲线从父节点右边缘连到子节点左边缘。
 * 纯黑白主题；点击有子节点的节点可展开 / 收起。
 */

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiContextMenu
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogTextField
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.theme.MochiTheme

/** 思维导图节点。 */
data class MindNode(
    var text: String,
    val children: MutableList<MindNode> = mutableListOf(),
    var expand: Boolean = true,
)

/** 把缩进大纲文本解析成树。 */
fun parseMindMap(text: String): MutableList<MindNode> {
    val roots = mutableListOf<MindNode>()
    val stack = ArrayDeque<MindNode>()
    for (raw in text.lineSequence()) {
        val line = raw.trimEnd()
        if (line.isBlank()) continue
        if (line.trimStart().startsWith("<!--")) continue
        val indent = line.takeWhile { it == ' ' || it == '\t' }
            .sumOf { if (it == '\t') 2 else 1 }
        val depth = indent / 2
        var content = line.trim()
        if (content.startsWith("# ")) {
            content = content.removePrefix("# ")
        } else {
            content = content.removePrefix("- ").removePrefix("* ").removePrefix("+ ")
        }
        if (content.isBlank()) continue
        val node = MindNode(content)
        while (stack.size > depth + 1) stack.removeLast()
        if (stack.isEmpty()) {
            roots.add(node)
        } else {
            stack.last().children.add(node)
        }
        stack.addLast(node)
    }
    return roots
}

/**
 * 把树序列化回「# 主题 + 缩进列表」大纲文本。
 * 注意：不看 expand 状态，永远把整棵树写全，避免收起时编辑丢节点。
 */
fun serializeMindMap(roots: List<MindNode>): String {
    val sb = StringBuilder()
    fun write(n: MindNode, depth: Int) {
        val prefix = if (depth == 0) "# " else "${"  ".repeat(depth)}- "
        sb.appendLine("$prefix${n.text}")
        for (child in n.children) write(child, depth + 1)
    }
    for (root in roots) write(root, 0)
    return sb.toString().trimEnd()
}

/** 在树里找到 target 的父节点；target 是根节点时返回 null。 */
private fun findParentMindNode(roots: List<MindNode>, target: MindNode): MindNode? {
    for (root in roots) {
        if (root.children.any { it === target }) return root
        findParentMindNode(root.children, target)?.let { return it }
    }
    return null
}

/** 删除节点及其子树；最后一个根节点不删（至少留一个）。 */
private fun removeMindNode(roots: MutableList<MindNode>, target: MindNode): Boolean {
    if (roots.size == 1 && roots.first() === target) return false
    if (roots.remove(target)) return true
    for (root in roots) {
        if (root.children.remove(target)) return true
        if (removeMindNode(root.children, target)) return true
    }
    return false
}

/** 布局后带坐标的节点。 */
private class MeasuredNode(
    val node: MindNode,
    val layer: Int,
    val parent: MeasuredNode?,
    var left: Float,
    var top: Float,
    val width: Float,
    val height: Float,
) {
    val children = mutableListOf<MeasuredNode>()
    var areaHeight = 0f
}

private class MindLayout(
    val nodes: List<MeasuredNode>,
    val width: Float,
    val height: Float,
)

/** 逻辑结构图布局：根在最左，子节点向右展开。 */
private fun computeMindLayout(
    roots: List<MindNode>,
    textMeasurer: TextMeasurer,
    rootStyle: TextStyle,
    childStyle: TextStyle,
    density: Density,
): MindLayout {
    val hp = with(density) { 13.dp.toPx() }
    val vp = with(density) { 7.dp.toPx() }
    val minW = with(density) { 44.dp.toPx() }
    val marginX = with(density) { 48.dp.toPx() }
    val marginY = with(density) { 14.dp.toPx() }
    val rootGap = with(density) { 28.dp.toPx() }

    fun measure(node: MindNode, parent: MeasuredNode?, layer: Int): MeasuredNode {
        val style = if (layer == 0) rootStyle else childStyle
        val layout = textMeasurer.measure(AnnotatedString(node.text), style)
        val w = maxOf(layout.size.width.toFloat() + hp * 2f, minW)
        val h = layout.size.height.toFloat() + vp * 2f
        val left = if (parent == null) 0f else parent.left + parent.width + marginX
        val m = MeasuredNode(node, layer, parent, left, 0f, w, h)
        if (node.expand) {
            for (child in node.children) {
                m.children.add(measure(child, m, layer + 1))
            }
        }
        val len = m.children.size
        m.areaHeight = if (len == 0) 0f
        else m.children.sumOf { it.height.toDouble() }.toFloat() + (len + 1) * marginY
        return m
    }

    fun computeTop(m: MeasuredNode) {
        if (m.children.isNotEmpty()) {
            var t = m.top + m.height / 2f - m.areaHeight / 2f + marginY
            for (child in m.children) {
                child.top = t
                t += child.height + marginY
            }
        }
        for (child in m.children) computeTop(child)
    }

    fun shiftChildren(m: MeasuredNode, offset: Float) {
        for (child in m.children) {
            child.top += offset
            shiftChildren(child, offset)
        }
    }

    fun updateBrothers(m: MeasuredNode, add: Float) {
        val parent = m.parent ?: return
        val siblings = parent.children
        val index = siblings.indexOf(m)
        siblings.forEachIndexed { i, item ->
            if (item === m) return@forEachIndexed
            val off = if (i < index) -add else add
            item.top += off
            shiftChildren(item, off)
        }
        updateBrothers(parent, add)
    }

    fun adjust(m: MeasuredNode) {
        if (m.node.expand && m.children.isNotEmpty()) {
            val diff = m.areaHeight - 2f * marginY - m.height
            if (diff > 0f) updateBrothers(m, diff / 2f)
        }
        for (child in m.children) adjust(child)
    }

    fun collect(m: MeasuredNode, out: MutableList<MeasuredNode>) {
        out.add(m)
        for (child in m.children) collect(child, out)
    }

    val all = mutableListOf<MeasuredNode>()
    var cursorTop = 0f
    for (root in roots) {
        val m = measure(root, null, 0)
        m.top = cursorTop
        computeTop(m)
        adjust(m)
        collect(m, all)
        cursorTop += maxOf(m.height, m.areaHeight) + rootGap
    }

    if (all.isEmpty()) return MindLayout(all, 0f, 0f)

    var minTop = Float.MAX_VALUE
    var maxBottom = Float.MIN_VALUE
    var maxRight = 0f
    for (n in all) {
        minTop = minOf(minTop, n.top)
        maxBottom = maxOf(maxBottom, n.top + n.height)
        maxRight = maxOf(maxRight, n.left + n.width)
    }
    if (minTop < 0f) {
        val shift = -minTop
        for (n in all) n.top += shift
    }
    return MindLayout(all, maxRight, maxBottom - minTop)
}

/** 可视化编辑的三种操作：改文字 / 加子节点 / 加同级节点。 */
private enum class MindEditMode { Rename, AddChild, AddSibling }

private data class MindEdit(val node: MindNode, val mode: MindEditMode)

/** 把大纲文本画成真正的思维导图。 */
@Composable
fun MindMapView(
    text: String,
    modifier: Modifier = Modifier,
    editable: Boolean = false,
    onChange: ((String) -> Unit)? = null,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val rootStyle = remember { ts.titleMedium.copy(fontWeight = FontWeight.Bold) }
    val childStyle = remember { ts.body.copy(fontSize = 14.sp) }
    val roots = remember(text) { parseMindMap(text) }
    var layoutVersion by remember(text) { mutableIntStateOf(0) }
    // editing 是「编辑 / 加子节点 / 加同级」的输入框请求；长按菜单由节点外层的 MochiContextMenu 接管
    var editing by remember(text) { mutableStateOf<MindEdit?>(null) }

    val layout = remember(roots, layoutVersion, textMeasurer, density, rootStyle, childStyle) {
        computeMindLayout(roots, textMeasurer, rootStyle, childStyle, density)
    }

    val padPx = with(density) { 12.dp.toPx() }

    fun commit() {
        onChange?.invoke(serializeMindMap(roots))
    }

    Column(modifier.fillMaxWidth()) {
        if (editable) {
            Text(
                "长按节点可编辑、添加子节点或删除；点节点展开 / 收起",
                style = ts.footnote,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        if (roots.isEmpty()) {
            Text(
                "在代码块里用「# 主题 + 缩进列表」写大纲，这里会显示思维导图",
                style = ts.subhead,
                color = cs.onSurfaceVariant,
            )
        } else {
            val contentWidth = with(density) { layout.width.toDp() + 24.dp }
            val contentHeight = with(density) { layout.height.toDp() + 24.dp }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val canvasWidth = if (contentWidth < maxWidth) maxWidth else contentWidth
                val scrollState = rememberScrollState()
                Box(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(scrollState),
                ) {
                    Box(
                        Modifier
                            .width(canvasWidth)
                            .height(contentHeight),
                    ) {
                        // 连线层：贝塞尔曲线 + 收起节点的提示圆点
                        Canvas(Modifier.fillMaxSize()) {
                            val lineColor = cs.onSurfaceVariant.copy(alpha = 0.45f)
                            val lineWidth = 1.5.dp.toPx()
                            for (n in layout.nodes) {
                                val x1 = n.left + n.width + padPx
                                val y1 = n.top + n.height / 2f + padPx
                                for (child in n.children) {
                                    val x2 = child.left + padPx
                                    val y2 = child.top + child.height / 2f + padPx
                                    val dx = (x2 - x1).coerceAtLeast(0f)
                                    val bend = dx * 0.5f
                                    val path = Path().apply {
                                        moveTo(x1, y1)
                                        cubicTo(x1 + bend, y1, x2 - bend, y2, x2, y2)
                                    }
                                    drawPath(path, color = lineColor, style = Stroke(width = lineWidth))
                                }
                                if (n.node.children.isNotEmpty() && !n.node.expand) {
                                    drawCircle(
                                        color = cs.onSurfaceVariant,
                                        radius = 3.dp.toPx(),
                                        center = Offset(
                                            n.left + n.width + padPx + 6.dp.toPx(),
                                            n.top + n.height / 2f + padPx,
                                        ),
                                    )
                                }
                            }
                        }

                        // 节点层：组件库节点卡片 + MochiContextMenu（长按菜单，液态玻璃）
                        layout.nodes.forEach { n ->
                            val isRoot = n.layer == 0
                            val nodeModifier = Modifier
                                .offset {
                                    IntOffset(
                                        (n.left + padPx).roundToInt(),
                                        (n.top + padPx).roundToInt(),
                                    )
                                }
                                .size(
                                    with(density) { n.width.toDp() },
                                    with(density) { n.height.toDp() },
                                )
                            val toggle = {
                                if (n.node.children.isNotEmpty()) {
                                    n.node.expand = !n.node.expand
                                    layoutVersion++
                                }
                            }
                            if (editable) {
                                val menuItems = remember(n.node) {
                                    persistentListOf(
                                        MochiItem(
                                            "编辑文字",
                                            icon = { MochiLucideIcon("square-pen", tint = it) },
                                            onClick = { editing = MindEdit(n.node, MindEditMode.Rename) },
                                        ),
                                        MochiItem(
                                            "添加子节点",
                                            icon = { MochiLucideIcon("corner-down-right", tint = it) },
                                            onClick = { editing = MindEdit(n.node, MindEditMode.AddChild) },
                                        ),
                                        MochiItem(
                                            "添加同级节点",
                                            icon = { MochiLucideIcon("list-plus", tint = it) },
                                            onClick = { editing = MindEdit(n.node, MindEditMode.AddSibling) },
                                        ),
                                        MochiItem(
                                            "删除",
                                            destructive = true,
                                            divider = true,
                                            icon = { MochiLucideIcon("trash", tint = it) },
                                            onClick = {
                                                if (removeMindNode(roots, n.node)) commit()
                                            },
                                        ),
                                    )
                                }
                                MochiContextMenu(items = menuItems, blurBackdrop = false) {
                                    MindNodeBox(
                                        node = n.node,
                                        isRoot = isRoot,
                                        rootStyle = rootStyle,
                                        childStyle = childStyle,
                                        onClick = toggle,
                                        modifier = nodeModifier,
                                    )
                                }
                            } else {
                                MindNodeBox(
                                    node = n.node,
                                    isRoot = isRoot,
                                    rootStyle = rootStyle,
                                    childStyle = childStyle,
                                    onClick = toggle,
                                    modifier = nodeModifier,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 编辑文字 / 添加节点 的输入框
    if (editing != null) {
        val req = editing!!
        var input by remember(req) {
            mutableStateOf(if (req.mode == MindEditMode.Rename) req.node.text else "")
        }
        MochiDialog(
            visible = true,
            onDismissRequest = { editing = null },
            title = when (req.mode) {
                MindEditMode.Rename -> "编辑文字"
                MindEditMode.AddChild -> "添加子节点"
                MindEditMode.AddSibling -> "添加同级节点"
            },
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("确定", MochiDialogActionRole.Primary, enabled = input.isNotBlank()) {
                    val v = input.trim()
                    when (req.mode) {
                        MindEditMode.Rename -> req.node.text = v
                        MindEditMode.AddChild -> {
                            req.node.children.add(MindNode(v))
                            req.node.expand = true
                        }
                        MindEditMode.AddSibling -> {
                            val parent = findParentMindNode(roots, req.node)
                            if (parent == null) {
                                roots.add(MindNode(v))
                            } else {
                                val idx = parent.children.indexOfFirst { it === req.node }
                                parent.children.add(idx + 1, MindNode(v))
                            }
                        }
                    }
                    commit()
                },
            ),
        ) {
            MochiDialogTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = "节点内容",
            )
        }
    }
}

/** 单个思维导图节点卡片：根节点实心、子节点浅底描边；长按由外层 MochiContextMenu 接管，点击展开/收起。 */
@Composable
private fun MindNodeBox(
    node: MindNode,
    isRoot: Boolean,
    rootStyle: TextStyle,
    childStyle: TextStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MochiTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (isRoot) cs.primary else cs.surfaceContainerLow)
            .then(
                if (isRoot) Modifier
                else Modifier.border(1.dp, cs.onSurface.copy(alpha = 0.18f), shape),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            node.text,
            style = if (isRoot) rootStyle.copy(color = cs.onPrimary)
            else childStyle.copy(color = cs.onSurface),
            softWrap = false,
        )
    }
}
