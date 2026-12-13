package com.catnote.notes

/**
 * 关系图谱（Obsidian 那种网状图）：把所有笔记画成一个个点，互相有关的笔记之间连一条线。
 * 相关程度用本地关键词重合算（不联网）：专有名词 / 《书名号》提到得越多，靠得越近、线越粗。
 * 双指缩放、单指拖动平移，点一个点直接打开那篇笔记。
 */

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.mochiTopBandBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private data class GraphNodeData(val uri: String, val title: String, val folder: String)

private data class GraphEdgeData(val a: Int, val b: Int, val weight: Float)

private data class GraphLayout(
    val nodes: List<GraphNodeData>,
    val edges: List<GraphEdgeData>,
    val xs: FloatArray,
    val ys: FloatArray,
)

/** 按共同关键词建边：每篇只保留最相关的几条，避免图太乱。 */
private fun buildEdges(nodes: List<GraphNodeData>, contents: List<String>, maxPerNode: Int = 5): List<GraphEdgeData> {
    val keySets = contents.map { extractKeywords(it).toSet() }
    val seen = mutableSetOf<Pair<Int, Int>>()
    val out = mutableListOf<GraphEdgeData>()
    for (i in nodes.indices) {
        val scored = (0 until nodes.size)
            .filter { it != i }
            .map { j -> j to keySets[i].intersect(keySets[j]).size }
            .filter { it.second >= 1 }
            .sortedByDescending { it.second }
            .take(maxPerNode)
        for ((j, w) in scored) {
            val a = min(i, j)
            val b = maxOf(i, j)
            if (seen.add(a to b)) out.add(GraphEdgeData(a, b, w.toFloat()))
        }
    }
    return out
}

/**
 * 力导向布局（仿 Obsidian 图谱，Fruchterman-Reingold 思想）：
 * 相关的笔记相互吸引、聚成一簇；无关的相互排斥、自然散开；再往中心轻微拉一下保持居中。
 * 用「理想边长 k」控制距离，近距离斥力很大，节点不会被吸成一个点。
 */
private fun forceLayout(
    nodes: List<GraphNodeData>,
    edges: List<GraphEdgeData>,
    iterations: Int = 180,
): Pair<FloatArray, FloatArray> {
    val n = nodes.size
    val xs = FloatArray(n)
    val ys = FloatArray(n)
    if (n == 0) return xs to ys
    if (n == 1) {
        xs[0] = 0f
        ys[0] = 0f
        return xs to ys
    }
    // 初始：圆形排布 + 一点随机扰动，避免完全对称卡死
    for (i in 0 until n) {
        val angle = 2f * PI.toFloat() * i / n - PI.toFloat() / 2f
        xs[i] = cos(angle) * 220f + (Random.nextFloat() - 0.5f) * 40f
        ys[i] = sin(angle) * 220f + (Random.nextFloat() - 0.5f) * 40f
    }
    // 理想边长：笔记越多，平均每篇可占的空间越小
    val k = (320f / kotlin.math.sqrt(n.toFloat())).coerceIn(110f, 280f)
    var temp = 36f
    repeat(iterations) {
        val fx = FloatArray(n)
        val fy = FloatArray(n)
        // 两两排斥：k²/d
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                var dx = xs[i] - xs[j]
                var dy = ys[i] - ys[j]
                var d2 = dx * dx + dy * dy
                if (d2 < 1f) {
                    dx = Random.nextFloat() - 0.5f
                    dy = Random.nextFloat() - 0.5f
                    d2 = dx * dx + dy * dy
                }
                val d = kotlin.math.sqrt(d2)
                val f = k * k / d
                val ux = dx / d
                val uy = dy / d
                fx[i] += ux * f
                fy[i] += uy * f
                fx[j] -= ux * f
                fy[j] -= uy * f
            }
        }
        // 有关联的相互吸引：d²/k（弱一点，避免过度抱团）
        for (e in edges) {
            val dx = xs[e.b] - xs[e.a]
            val dy = ys[e.b] - ys[e.a]
            val d = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val f = d * d / k * 0.12f * e.weight
            val ux = dx / d
            val uy = dy / d
            fx[e.a] += ux * f
            fy[e.a] += uy * f
            fx[e.b] -= ux * f
            fy[e.b] -= uy * f
        }
        // 轻微中心引力，别让整张图飘走
        for (i in 0 until n) {
            fx[i] -= xs[i] * 0.04f
            fy[i] -= ys[i] * 0.04f
        }
        // 温度限速移动，然后逐步冷却
        for (i in 0 until n) {
            val f = kotlin.math.sqrt(fx[i] * fx[i] + fy[i] * fy[i])
            if (f > 0.001f) {
                val move = min(f, temp)
                xs[i] += fx[i] / f * move
                ys[i] += fy[i] / f * move
            }
        }
        temp *= 0.98f
    }
    return xs to ys
}

/** 标题太长会互相压住，显示时截短一点。 */
private fun shortTitle(s: String, max: Int = 10): String =
    if (s.length > max) s.take(max) + "…" else s

@Composable
fun GraphScreen(
    nav: MochiNavigator,
    notesRefresh: androidx.compose.runtime.MutableState<Int>,
    currentUri: String?,
    onOpenNote: (EditorTarget) -> Unit,
) {
    val context = LocalContext.current
    val layout by produceState<GraphLayout?>(null, notesRefresh.value) {
        value = withContext(Dispatchers.IO) {
            val notes = NoteRepository.listNotes(context)
            if (notes.isEmpty()) {
                null
            } else {
                val contents = notes.map { NoteRepository.read(context, it.uri) }
                val nodes = notes.map { GraphNodeData(it.uri, it.title, it.folder) }
                val edges = buildEdges(nodes, contents)
                val (xs, ys) = forceLayout(nodes, edges)
                GraphLayout(nodes, edges, xs, ys)
            }
        }
    }
    var scale by remember { mutableFloatStateOf(0.9f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var centered by remember { mutableStateOf(false) }
    val cs = MochiTheme.colorScheme
    val labelStyle = MochiTheme.textStyles.body.copy(fontSize = 11.sp)
    val bandDensity = LocalDensity.current
    val bandHeight = titleBarBottom()
    val barBackdrop = rememberMochiBarBackdrop(MochiDefaults.groupedBackground())

    Box(
        Modifier
            .fillMaxSize()
            .background(MochiDefaults.groupedBackground()),
    ) {
        // 内容放进这层，顶栏条带录制它，让节点滚到顶栏下面时透出液态玻璃模糊
        Box(
            Modifier
                .fillMaxSize()
                .mochiTopBandBackdropSource(barBackdrop) { with(bandDensity) { bandHeight.roundToPx() } },
        ) {
        val data = layout
        if (data == null) {
            Box(Modifier.fillMaxSize().padding(top = titleBarBottom())) {
                Text(
                    "还没有笔记，先去写一篇吧",
                    style = MochiTheme.textStyles.subhead,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
        } else {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { size ->
                        if (!centered && size.width > 0 && size.height > 0) {
                            offset = Offset(size.width / 2f, size.height / 2f)
                            centered = true
                        }
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(0.3f, 4f)
                            offset += pan
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { p ->
                            val wx = (p.x - offset.x) / scale
                            val wy = (p.y - offset.y) / scale
                            val hit = data.nodes.indices.firstOrNull { i ->
                                val dx = data.xs[i] - wx
                                val dy = data.ys[i] - wy
                                dx * dx + dy * dy <= 30f * 30f
                            }
                            if (hit != null) {
                                val nd = data.nodes[hit]
                                onOpenNote(EditorTarget(nd.uri, nd.folder.ifBlank { null }, nd.title))
                            }
                        }
                    },
            ) {
                withTransform({
                    translate(offset.x, offset.y)
                    scale(scale, scale, pivot = Offset.Zero)
                }) {
                    // 连线：相关越强越粗
                    for (e in data.edges) {
                        drawLine(
                            color = cs.onSurfaceVariant.copy(alpha = 0.45f),
                            start = Offset(data.xs[e.a], data.ys[e.a]),
                            end = Offset(data.xs[e.b], data.ys[e.b]),
                            strokeWidth = (1f + e.weight * 0.5f).coerceAtMost(3.5f) * (1f / scale),
                        )
                    }
                    // 节点：仿 Obsidian，都是小实心圆；当前笔记高亮放大，其余浅灰
                    data.nodes.forEachIndexed { i, nd ->
                        val cx = data.xs[i]
                        val cy = data.ys[i]
                        val isCurrent = nd.uri == currentUri
                        val r = if (isCurrent) 12f else 8f
                        drawCircle(
                            color = if (isCurrent) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.55f),
                            radius = r,
                            center = Offset(cx, cy),
                        )
                    }
                }
            }

            // 节点标题：固定字号，跟图一起平移缩放；太长截短，避免互相压住
            data.nodes.forEachIndexed { i, nd ->
                val sx = data.xs[i] * scale + offset.x
                val sy = data.ys[i] * scale + offset.y
                val r = if (nd.uri == currentUri) 12f else 8f
                Text(
                    shortTitle(nd.title),
                    style = labelStyle,
                    color = if (nd.uri == currentUri) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier.padding(0.dp).offset {
                        IntOffset(
                            (sx + r * scale + 6f).roundToInt(),
                            (sy - 6f * scale).roundToInt(),
                        )
                    },
                )
            }
        }
        } // 内层内容 Box 结束

        // 顶栏 + 底部操作提示
        MochiTitleBar(
            title = "关系图谱",
            backdrop = barBackdrop,
            navigationIcon = { MochiBackButton(onClick = { nav.pop() }) },
        )
        Box(Modifier.fillMaxSize().padding(bottom = 0.dp), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
            Text(
                "双指缩放 · 拖动平移 · 点节点打开笔记",
                style = MochiTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 24.dp),
            )
        }
    }
}
