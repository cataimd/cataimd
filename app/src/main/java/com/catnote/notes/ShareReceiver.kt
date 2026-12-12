package com.catnote.notes

/**
 * 系统「分享」进来的 Markdown / 文本文件。
 *
 * 别人从文件管理器、备忘录、Obsidian 等 App 把一个 .md / .txt 分享到 catnote 时，
 * 这里接收文件内容，然后弹出一个分类选择面板，让用户决定存到哪个分类。
 */

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogScrollContent
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

/** 从分享 Intent 里解析出文件名和正文；读不到正文返回 null。 */
data class SharedDoc(val fileName: String, val content: String)

fun parseSharedDoc(context: Context, intent: Intent?): SharedDoc? {
    intent ?: return null
    if (intent.action != Intent.ACTION_SEND) return null

    // 优先读 EXTRA_STREAM（分享文件）；不卡 MIME 类型，靠文件名和内容兜底
    @Suppress("DEPRECATION")
    val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
    if (stream != null) {
        val name = queryDisplayName(context, stream)?.substringAfterLast('/') ?: "分享笔记.md"
        val content = readStream(context, stream)
        if (content != null) return SharedDoc(name, content)
    }

    // 其次读 EXTRA_TEXT（分享纯文本）
    val text = intent.getStringExtra(Intent.EXTRA_TEXT)
    if (!text.isNullOrBlank()) {
        val name = (intent.getStringExtra(Intent.EXTRA_SUBJECT)
            ?: text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(24)
            ?: "分享笔记") + ".md"
        return SharedDoc(name, text)
    }
    return null
}

private fun readStream(context: Context, uri: Uri): String? {
    // 有些提供方只给了一次性读取权限或读不了 text/plain，多试几种方式
    return runCatching {
        context.contentResolver.openInputStream(uri)?.use { ins ->
            String(ins.readBytes(), Charsets.UTF_8)
        }
    }.getOrNull() ?: runCatching {
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
    }.getOrNull()
}

private fun queryDisplayName(context: Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull()

/**
 * 分享接收弹窗：显示文件名，让用户选分类，确认后写入笔记目录。
 */
@Composable
fun ShareReceiveDialog(
    doc: SharedDoc,
    categories: List<String>,
    onDone: (folder: String?) -> Unit,
    onCancel: () -> Unit,
) {
    var folder by remember { mutableStateOf<String?>(null) }
    MochiDialog(
        visible = true,
        onDismissRequest = onCancel,
        title = "存到分类",
        actions = persistentListOf(
            MochiDialogAction("取消", MochiDialogActionRole.Cancel, onClick = onCancel),
            MochiDialogAction("保存", MochiDialogActionRole.Primary) { onDone(folder) },
        ),
    ) {
        Column(Modifier.padding(bottom = 8.dp)) {
            Text(
                doc.fileName,
                style = MochiTheme.textStyles.body,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            MochiDialogScrollContent {
                MochiListSection {
                    MochiListRow(
                        title = "无分类",
                        checked = folder == null,
                        leading = { MochiLucideIcon("folder") },
                        onClick = { folder = null },
                    )
                    categories.forEach { c ->
                        MochiListRow(
                            title = c,
                            checked = folder == c,
                            leading = { MochiLucideIcon("folder") },
                            onClick = { folder = c },
                        )
                    }
                }
            }
        }
    }
}
