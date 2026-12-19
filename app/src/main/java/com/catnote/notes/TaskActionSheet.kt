package com.catnote.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.json.JSONArray
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiCheckbox
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogScrollContent
import ui.feice.mochi.basic.MochiDialogTextField
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

internal sealed interface TaskDialogState {
    data class AddChild(val line: Int) : TaskDialogState
    data class Delete(val line: Int) : TaskDialogState
    data class AiBreakdown(val line: Int) : TaskDialogState
}

/** 长按待办行弹出的分类同款菜单；移动直接走二级菜单，添加/删除/AI 用普通 MochiDialog。 */
internal fun buildTaskMenuItems(
    markdown: String,
    sourceLine: Int,
    onAddChild: (Int) -> Unit,
    onMove: (Int, Int?) -> Unit,
    onAi: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onCopy: ((MarkdownTask) -> Unit)? = null,
): List<MochiItem> {
    val task = SubtaskMarkdown.find(markdown, sourceLine) ?: return emptyList()
    val targets = SubtaskMarkdown.moveTargets(markdown, sourceLine)
    return buildList {
        val copy = onCopy
        if (copy != null) {
            add(
                MochiItem(
                    "复制待办文字",
                    icon = { MochiLucideIcon("copy", tint = it) },
                    onClick = { copy(task) },
                ),
            )
        }
        if (task.indent == 0) {
            add(
                MochiItem(
                    "添加子待办",
                    icon = { MochiLucideIcon("plus", tint = it) },
                    onClick = { onAddChild(sourceLine) },
                ),
            )
        }
        if (targets.isNotEmpty()) {
            add(
                MochiItem(
                    "移动到…",
                    icon = { MochiLucideIcon("folder-input", tint = it) },
                    submenu = targets.map { target ->
                        MochiItem(
                            target.text.ifBlank { "（未命名）" }.take(30),
                            icon = { MochiLucideIcon("file-text", tint = it) },
                            onClick = { onMove(sourceLine, target.line) },
                        )
                    }.toPersistentList(),
                ),
            )
        }
        if (task.indent > 0) {
            add(
                MochiItem(
                    "提升为顶层",
                    icon = { MochiLucideIcon("arrow-up", tint = it) },
                    onClick = { onMove(sourceLine, null) },
                ),
            )
        }
        if (task.indent == 0) {
            add(
                MochiItem(
                    "AI 拆解子待办",
                    icon = { MochiLucideIcon("sparkles", tint = it) },
                    onClick = { onAi(sourceLine) },
                ),
            )
        }
        add(
            MochiItem(
                "删除待办",
                destructive = true,
                divider = true,
                icon = { MochiLucideIcon("trash", tint = it) },
                onClick = { onDelete(sourceLine) },
            ),
        )
    }
}

@Composable
internal fun TaskMenuDialogs(
    dialog: TaskDialogState?,
    markdown: () -> String,
    noteTitle: String,
    toast: MochiToastState,
    onDismiss: () -> Unit,
    onChange: (newMarkdown: String, message: String, ai: Boolean, cursorOffset: Int?) -> Unit,
) {
    when (val d = dialog) {
        null -> Unit
        is TaskDialogState.AddChild -> {
            var childText by remember(d) { mutableStateOf("") }
            val task = SubtaskMarkdown.find(markdown(), d.line)
            MochiDialog(
                visible = true,
                onDismissRequest = onDismiss,
                title = "添加子待办",
                message = task?.text?.takeIf { it.isNotBlank() },
                actions = persistentListOf(
                    MochiDialogAction("取消", MochiDialogActionRole.Cancel) { onDismiss() },
                    MochiDialogAction(
                        "添加",
                        MochiDialogActionRole.Primary,
                        enabled = childText.isNotBlank(),
                    ) {
                        val result = SubtaskMarkdown.addChildWithCursor(markdown(), d.line, childText)
                        if (result == null) {
                            toast.show("找不到这条待办，可能已经被修改")
                        } else {
                            val (newMd, cursor) = result
                            onChange(newMd, "已添加子待办", false, cursor)
                        }
                        onDismiss()
                    },
                ),
            ) {
                MochiDialogTextField(
                    value = childText,
                    onValueChange = { childText = it },
                    placeholder = "子待办内容",
                )
            }
        }

        is TaskDialogState.Delete -> {
            val task = SubtaskMarkdown.find(markdown(), d.line)
            MochiDialog(
                visible = true,
                onDismissRequest = onDismiss,
                title = "删除待办",
                message = if (task == null) {
                    "找不到这条待办，可能已经被修改。"
                } else if (task.indent == 0) {
                    "确定删除「${task.text.take(24)}」和它下面的所有子待办吗？"
                } else {
                    "确定删除「${task.text.take(24)}」吗？"
                },
                actions = persistentListOf(
                    MochiDialogAction("取消", MochiDialogActionRole.Cancel) { onDismiss() },
                    MochiDialogAction("删除", MochiDialogActionRole.Destructive) {
                        val newMd = SubtaskMarkdown.removeTask(markdown(), d.line)
                        if (newMd == null) {
                            toast.show("找不到这条待办，可能已经被修改")
                        } else {
                            onChange(newMd, "已删除待办", false, null)
                        }
                        onDismiss()
                    },
                ),
            )
        }

        is TaskDialogState.AiBreakdown -> {
            TaskAiBreakdownDialog(
                line = d.line,
                markdown = markdown,
                noteTitle = noteTitle,
                toast = toast,
                onDismiss = onDismiss,
                onChange = onChange,
            )
        }
    }
}

@Composable
private fun TaskAiBreakdownDialog(
    line: Int,
    markdown: () -> String,
    noteTitle: String,
    toast: MochiToastState,
    onDismiss: () -> Unit,
    onChange: (newMarkdown: String, message: String, ai: Boolean, cursorOffset: Int?) -> Unit,
) {
    val context = LocalContext.current
    var loading by remember(line) { mutableStateOf(true) }
    var error by remember(line) { mutableStateOf<String?>(null) }
    var items by remember(line) { mutableStateOf<List<String>>(emptyList()) }
    var selected by remember(line) { mutableStateOf<List<Boolean>>(emptyList()) }
    val task = SubtaskMarkdown.find(markdown(), line)

    LaunchedEffect(line) {
        if (task == null) {
            loading = false
            error = "找不到这条待办，可能已经被修改"
            return@LaunchedEffect
        }
        if (task.indent > 0) {
            loading = false
            error = "第一版只支持拆解顶层待办"
            return@LaunchedEffect
        }
        if (!Prefs.isAiConfigured(context)) {
            loading = false
            error = "还没有配置 AI 服务。请到「设置 → AI 服务」配置"
            return@LaunchedEffect
        }
        val note = markdown().take(6000)
        val system = "你是任务规划助手。把用户指定的待办拆成 2–5 条具体、可执行的子待办。" +
            "只输出一个 JSON 字符串数组，例如 [\"第一步\",\"第二步\"]，不要输出解释，不要用代码围栏。" +
            "不要编造原文没有的截止时间、负责人或事实；每条子待办尽量不超过 40 字，彼此独立。" +
            "如果这条待办不适合拆解，输出 []。"
        val user = "笔记标题：${noteTitle.ifBlank { "未命名" }}\n父待办：${task.text}\n\n笔记上下文：\n$note"
        val result = AiClient.chat(AiClient.currentConfig(context), system, user)
        val parsed = result.getOrNull()?.let { parseTaskBreakdown(it) }
        loading = false
        if (result.isFailure || parsed == null) {
            error = result.exceptionOrNull()?.message?.take(120) ?: "AI 没有给出可用的子待办"
        } else if (parsed.isEmpty()) {
            error = "AI 认为这条待办不适合拆解"
        } else {
            items = parsed
            selected = parsed.map { true }
        }
    }

    val count = selected.count { it }
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    MochiDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = "AI 拆解子待办",
        message = task?.text?.takeIf { it.isNotBlank() },
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel) { onDismiss() },
            MochiDialogAction(
                "插入 $count 条",
                MochiDialogActionRole.Primary,
                enabled = !loading && count > 0,
            ) {
                val chosen = items.filterIndexed { index, _ -> selected.getOrElse(index) { false } }
                val newMd = SubtaskMarkdown.insertChildren(markdown(), line, chosen)
                if (newMd == null) {
                    toast.show("找不到这条待办，可能已经被修改")
                } else {
                    onChange(newMd, "已插入 ${chosen.size} 条 AI 拆解子待办", true, null)
                }
                onDismiss()
            },
        ),
    ) {
        MochiDialogScrollContent {
            when {
                loading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MochiActivityIndicator(size = 20.dp)
                        Text("正在拆解这条待办…", style = ts.subhead, color = cs.onSurfaceVariant)
                    }
                }

                error != null -> {
                    Text(
                        error.orEmpty(),
                        style = ts.body,
                        color = cs.error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                else -> {
                    Text(
                        "AI 给出的子待办，勾选你要插入的：",
                        style = ts.subhead,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    MochiListSection {
                        items.forEachIndexed { index, text ->
                            MochiListRow(
                                title = text,
                                leading = { MochiLucideIcon("circle") },
                                trailing = {
                                    MochiCheckbox(
                                        checked = selected.getOrElse(index) { false },
                                        onCheckedChange = { checked ->
                                            selected = selected.toMutableList().also { list ->
                                                if (index in list.indices) list[index] = checked
                                            }
                                        },
                                    )
                                },
                                onClick = {
                                    selected = selected.toMutableList().also { list ->
                                        if (index in list.indices) list[index] = !list[index]
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 解析 AI 返回的 JSON 字符串数组；允许外面误包一层代码围栏。 */
private fun parseTaskBreakdown(text: String): List<String>? {
    var raw = text.trim()
    if (raw.startsWith("```") && raw.endsWith("```")) {
        raw = raw.removePrefix("```").removePrefix("json").removePrefix("JSON").trim()
        raw = raw.removeSuffix("```").trim()
    }
    val start = raw.indexOf('[')
    val end = raw.lastIndexOf(']')
    if (start < 0 || end <= start) return null
    val arr = runCatching { JSONArray(raw.substring(start, end + 1)) }.getOrNull() ?: return null
    val out = mutableListOf<String>()
    for (i in 0 until arr.length()) {
        val item = arr.optString(i).trim()
        if (item.isNotEmpty() && item !in out) out.add(item)
        if (out.size >= 5) break
    }
    return out
}
