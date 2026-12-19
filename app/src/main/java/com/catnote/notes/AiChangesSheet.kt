package com.catnote.notes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiSheetState
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

/** AI 改动记录：列出本地保存的 AI 写入快照，可以撤销。 */
@Composable
internal fun AiChangesSheet(
    state: MochiSheetState,
    toast: MochiToastState,
    onRestored: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var changes by remember { mutableStateOf<List<AiChange>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    var restoringId by remember { mutableStateOf<String?>(null) }
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles

    LaunchedEffect(state.isVisible, tick) {
        if (state.isVisible) {
            changes = withContext(Dispatchers.IO) { AiChangeStore.list(context) }
                .filterNot { it.restored }
        }
    }

    MochiSheet(state = state) {
        MochiSheetScaffold(
            header = { MochiSheetHeader(title = "AI 改动记录") },
        ) {
            Text(
                "AI 改写、目录、语音整理、存成笔记和中转站合并，都会在写入前留一份本地快照。撤销只影响本地文件。",
                style = ts.subhead,
                color = cs.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            if (changes.isEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "还没有可以撤销的 AI 改动",
                    style = ts.body,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Column(Modifier.fillMaxWidth()) {
                    changes.forEach { change ->
                        MochiListRow(
                            title = change.label,
                            subtitle = "${formatSessionDate(change.at)} · ${change.title.ifBlank { "未命名" }}",
                            leading = { MochiLucideIcon("rotate-ccw") },
                            trailing = {
                                MochiButton(
                                    onClick = {
                                        if (restoringId == null) {
                                            restoringId = change.id
                                            scope.launch {
                                                val ok = withContext(Dispatchers.IO) {
                                                    AiChangeStore.restore(context, change.id)
                                                }
                                                restoringId = null
                                                if (ok) {
                                                    tick++
                                                    onRestored()
                                                    toast.show("已撤销这次 AI 改动")
                                                } else {
                                                    toast.show("撤销失败，文件可能已经被移动或删除")
                                                }
                                            }
                                        }
                                    },
                                    style = MochiButtonStyle.Text,
                                    enabled = restoringId == null,
                                    minHeight = 32.dp,
                                ) {
                                    Text(if (restoringId == change.id) "撤销中…" else "撤销")
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
