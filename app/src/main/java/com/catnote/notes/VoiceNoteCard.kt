package com.catnote.notes

import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogScrollContent
import ui.feice.mochi.basic.MochiEditMenuBox
import ui.feice.mochi.basic.MochiEditMenuItem
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

/**
 * 笔记正文里的语音块：
 * - 点标题区展开/收起字幕，默认收起；
 * - 中间播放按钮控制回放，点字幕从对应时间开始；
 * - 长按打开 Mochi 编辑菜单：AI 整理、提取待办、摘要、删除音频。
 */
@Composable
internal fun VoiceNoteCard(
    relPath: String,
    onAction: ((VoiceNoteAction, String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val uri = remember(relPath) { NoteRepository.resolvePath(context, relPath) }
    val token = remember(relPath) { Any() }

    var meta by remember(relPath) { mutableStateOf<VoiceNoteMeta?>(null) }
    var expanded by remember(relPath) { mutableStateOf(false) }
    var showDelete by remember(relPath) { mutableStateOf(false) }
    var showCaptionEdit by remember(relPath) { mutableStateOf(false) }
    var captionDrafts by remember(relPath) { mutableStateOf<List<String>>(emptyList()) }
    var captionError by remember(relPath) { mutableStateOf<String?>(null) }
    var captionSaving by remember(relPath) { mutableStateOf(false) }
    var player by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(uri) { mutableStateOf(false) }
    var positionMs by remember(uri) { mutableIntStateOf(0) }
    var playerDurationMs by remember(uri) { mutableIntStateOf(0) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    val cardInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(relPath) {
        meta = withContext(Dispatchers.IO) { VoiceNoteStore.read(context, relPath) }
    }

    DisposableEffect(uri) {
        onDispose {
            VoicePlaybackGate.release(token)
            runCatching { player?.stop() }
            runCatching { player?.release() }
            player = null
            playing = false
        }
    }

    LaunchedEffect(playing) {
        while (playing) {
            val p = player
            if (p != null) {
                positionMs = runCatching { p.currentPosition }.getOrDefault(positionMs)
                if (!runCatching { p.isPlaying }.getOrDefault(false)) playing = false
            }
            delay(80)
        }
    }

    val segments = meta?.segments.orEmpty()
    val hasCaptions = segments.isNotEmpty()
    val totalDuration = playerDurationMs.takeIf { it > 0 } ?: meta?.durationMs ?: 0
    val activeIndex = if (totalDuration > 0) {
        segments.indexOfLast { positionMs >= it.startMs && positionMs < it.endMs }
    } else {
        -1
    }

    fun ensurePlayer(): MediaPlayer? {
        player?.let { return it }
        val uriString = uri
        if (uriString == null) {
            error = "找不到录音文件"
            return null
        }
        val created = runCatching {
            MediaPlayer().apply {
                setDataSource(context, Uri.parse(uriString))
                prepare()
                setOnCompletionListener {
                    playing = false
                    positionMs = 0
                    runCatching { it.seekTo(0) }
                }
                setOnErrorListener { _, _, _ ->
                    playing = false
                    error = "无法播放这段录音"
                    true
                }
            }
        }.getOrNull()
        if (created == null) {
            error = "无法播放这段录音"
            return null
        }
        player = created
        playerDurationMs = runCatching { created.duration }.getOrDefault(0).coerceAtLeast(0)
        error = null
        return created
    }

    fun pauseByOther() {
        runCatching { player?.pause() }
        playing = false
    }

    fun togglePlay() {
        if (playing) {
            runCatching { player?.pause() }
            playing = false
            return
        }
        val p = ensurePlayer() ?: return
        VoicePlaybackGate.claim(token) { pauseByOther() }
        runCatching { p.start() }.onFailure { error = "无法播放这段录音" }
        playing = true
    }

    fun playSegment(index: Int) {
        val segment = segments.getOrNull(index) ?: return
        val p = ensurePlayer() ?: return
        VoicePlaybackGate.claim(token) { pauseByOther() }
        runCatching {
            p.seekTo(segment.startMs)
            p.start()
        }.onFailure { error = "无法播放这段录音" }
        positionMs = segment.startMs
        playing = true
    }

    val menuItems = persistentListOf(
        MochiEditMenuItem(
            "编辑字幕",
            enabled = hasCaptions,
            onClick = {
                val m = meta
                if (m != null) {
                    captionDrafts = m.segments.map { it.text }
                    captionError = null
                    showCaptionEdit = true
                }
            },
        ),
        MochiEditMenuItem("整理成笔记", onClick = { onAction?.invoke(VoiceNoteAction.ORGANIZE_NOTES, relPath) }),
        MochiEditMenuItem("提取待办", onClick = { onAction?.invoke(VoiceNoteAction.EXTRACT_TODOS, relPath) }),
        MochiEditMenuItem("生成摘要", onClick = { onAction?.invoke(VoiceNoteAction.GENERATE_SUMMARY, relPath) }),
        MochiEditMenuItem(
            label = "删除音频",
            destructive = true,
            onClick = { showDelete = true },
        ),
    )

    // 外层圆角裁切同时裁住 Mochi 长按菜单自带的按压高亮，避免高亮按矩形铺成“灰框”。
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MochiRoundedRectangle(16.dp)),
    ) {
        MochiEditMenuBox(
            items = menuItems,
            modifier = Modifier.fillMaxWidth(),
            enabled = onAction != null,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MochiRoundedRectangle(16.dp))
                    .background(cs.onSurface.copy(alpha = 0.06f))
                    .clickable(
                        interactionSource = cardInteraction,
                        indication = null,
                        enabled = hasCaptions,
                    ) { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MochiIconButton(
                        onClick = { togglePlay() },
                        style = MochiButtonStyle.Tonal,
                        size = 42.dp,
                    ) {
                        MochiLucideIcon(
                            if (playing) "pause" else "play",
                            size = 20.dp,
                            contentDescription = if (playing) "暂停" else "播放",
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                "语音录音",
                                style = ts.body,
                                color = cs.onSurface,
                                maxLines = 1,
                            )
                            if (hasCaptions) {
                                Text(
                                    "字幕",
                                    style = ts.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                                MochiLucideIcon(
                                    if (expanded) "chevron-up" else "chevron-down",
                                    size = 15.dp,
                                    tint = cs.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            if (totalDuration > 0) VoiceNoteStore.formatDuration(totalDuration) else "录音",
                            style = ts.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                MochiProgressBar(
                    progress = if (totalDuration > 0) positionMs.toFloat() / totalDuration.toFloat() else 0f,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error ?: "", style = ts.subhead, color = cs.error)
                }

                if (expanded && hasCaptions) {
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        segments.forEachIndexed { index, segment ->
                            val active = index == activeIndex
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MochiRoundedRectangle(8.dp))
                                    .background(if (active) cs.primary.copy(alpha = 0.12f) else Color.Transparent)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { playSegment(index) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    segment.text,
                                    style = ts.body,
                                    color = if (active) cs.primary else cs.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCaptionEdit) {
        val current = meta
        MochiDialog(
            visible = true,
            onDismissRequest = { if (!captionSaving) showCaptionEdit = false },
            title = "修改字幕",
            message = "只改字幕文字，不改每句的开始/结束时间；已经生成的 AI 整理不会自动改写。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) {
                    if (!captionSaving) showCaptionEdit = false
                },
                MochiDialogAction("保存", MochiDialogActionRole.Primary, enabled = !captionSaving) {
                    val m = current
                    val cleaned = captionDrafts.map { it.trim() }
                    if (m == null || cleaned.size != m.segments.size || cleaned.any { it.isBlank() }) {
                        captionError = if (cleaned.any { it.isBlank() }) "每句字幕都不能为空" else "找不到可保存的字幕"
                    } else {
                        captionSaving = true
                        captionError = null
                        scope.launch {
                            val updated = VoiceNoteStore.updateCaptions(
                                context,
                                relPath,
                                m.segments.mapIndexed { index, segment ->
                                    segment.copy(text = cleaned[index])
                                },
                            )
                            if (updated != null) {
                                meta = updated
                                showCaptionEdit = false
                            } else {
                                captionError = "保存字幕失败，请重试"
                            }
                            captionSaving = false
                        }
                    }
                },
            ),
        ) {
            MochiDialogScrollContent {
                if (captionError != null) {
                    Text(captionError ?: "", style = ts.subhead, color = cs.error)
                    Spacer(Modifier.height(8.dp))
                }
                VoiceCaptionFields(
                    segments = current?.segments.orEmpty(),
                    drafts = captionDrafts,
                    enabled = !captionSaving,
                    onDraftChange = { index, text ->
                        captionDrafts = captionDrafts.toMutableList().also { list ->
                            if (index in list.indices) list[index] = text
                        }
                    },
                )
            }
        }
    }

    if (showDelete) {
        val keepEnabled = hasCaptions || meta?.transcript?.isNotBlank() == true
        MochiDialog(
            visible = true,
            onDismissRequest = { showDelete = false },
            title = "删除这段录音？",
            message = "可以选择只删除音频并保留字幕，或者把音频和字幕一起删掉。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel) { showDelete = false },
                MochiDialogAction("保留字幕", MochiDialogActionRole.Primary, enabled = keepEnabled) {
                    showDelete = false
                    onAction?.invoke(VoiceNoteAction.DELETE_KEEP_CAPTIONS, relPath)
                },
                MochiDialogAction("全部删除", MochiDialogActionRole.Destructive) {
                    showDelete = false
                    onAction?.invoke(VoiceNoteAction.DELETE_ALL, relPath)
                },
            ),
        )
    }
}
