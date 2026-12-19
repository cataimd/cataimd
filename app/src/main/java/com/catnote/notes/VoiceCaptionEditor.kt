package com.catnote.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme

/**
 * 逐句编辑字幕文字。只改 text，不碰 startMs / endMs，也不增加、删除、合并句子，
 * 所以编辑后点击字幕仍会跳到原来的录音时间。
 */
@Composable
internal fun VoiceCaptionFields(
    segments: List<VoiceSegment>,
    drafts: List<String>,
    enabled: Boolean,
    onDraftChange: (index: Int, text: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        segments.forEachIndexed { index, segment ->
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "${VoiceNoteStore.formatDuration(segment.startMs)} · 第 ${index + 1} 句",
                    style = ts.labelSmall,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                MochiTextField(
                    value = drafts.getOrElse(index) { segment.text },
                    onValueChange = { text -> onDraftChange(index, text) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = enabled,
                    singleLine = false,
                    maxLines = 4,
                    clearButton = false,
                )
            }
        }
    }
}
