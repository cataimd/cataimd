package com.catnote.notes

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiHeroIconButton
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiSheetState
import ui.feice.mochi.basic.MochiWavyProgressRing
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.theme.MochiTheme

private enum class VoicePhase { Idle, Listening, Transcribing, Done, Error }

/**
 * 录音状态机：所有模式都先用本地 AudioRecord 录下 16k 单声道 PCM，
 * 停止后再用所选引擎生成带时间戳的字幕。是否把音频插入笔记在结果页决定。
 */
@Stable
private class VoiceSession(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var phase by mutableStateOf(VoicePhase.Idle)
        private set
    var level by mutableStateOf(0f)
        private set
    var seconds by mutableIntStateOf(0)
        private set
    var transcript by mutableStateOf("")
        private set
    var segments by mutableStateOf<List<VoiceSegment>>(emptyList())
        private set
    var durationMs by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var mode by mutableStateOf(VoicePrefs.mode(context))
        private set

    private val recorder = VoiceRecorder()
    private var timerJob: Job? = null
    private var currentMode: VoiceMode = VoicePrefs.mode(context)
    private var generation = 0
    private var pcmData: ByteArray? = null

    fun recordingPcm(): ByteArray? = pcmData

    /** 只改每句字幕文字，句数、开始/结束时间保持不变。 */
    fun applyCaptionTexts(texts: List<String>): Boolean {
        if (phase != VoicePhase.Done) return false
        val current = segments
        if (current.isEmpty() || current.size != texts.size) return false
        val cleaned = texts.map { it.trim() }
        if (cleaned.any { it.isBlank() }) return false
        segments = current.mapIndexed { index, segment -> segment.copy(text = cleaned[index]) }
        transcript = segments.joinToString("\n") { it.text }
        return true
    }

    fun reset() {
        generation++
        stopAll()
        currentMode = VoicePrefs.mode(context)
        mode = currentMode
        phase = VoicePhase.Idle
        level = 0f
        seconds = 0
        transcript = ""
        segments = emptyList()
        durationMs = 0
        error = null
        pcmData = null
    }

    fun cancel() {
        generation++
        stopAll()
        phase = VoicePhase.Idle
        level = 0f
        seconds = 0
        transcript = ""
        segments = emptyList()
        durationMs = 0
        error = null
        pcmData = null
    }

    fun dispose() {
        stopAll()
    }

    fun fail(message: String) {
        generation++
        stopAll()
        level = 0f
        error = message
        phase = VoicePhase.Error
    }

    fun start() {
        if (phase == VoicePhase.Listening || phase == VoicePhase.Transcribing) return
        generation++
        stopAll()
        error = null
        transcript = ""
        segments = emptyList()
        durationMs = 0
        pcmData = null
        seconds = 0
        level = 0f
        currentMode = VoicePrefs.mode(context)
        mode = currentMode
        when (currentMode) {
            VoiceMode.SYSTEM -> {
                // 系统语音字幕可能受 Android 版本 / 系统语音服务限制；录音始终先录下来，
                // 识别失败时结果页会保留音频并提示切换 AI 或离线。
                startAudio()
            }
            VoiceMode.AI -> {
                val preset = voicePresetById(VoicePrefs.providerId(context))
                when {
                    VoicePrefs.baseUrl(context).isBlank() -> fail("还没有配置语音接口地址。请到「设置 → 语音」填写")
                    VoicePrefs.apiKey(context).isBlank() -> fail("还没有填写语音 API Key。请到「设置 → 语音」配置")
                    preset.protocol == VoiceProtocol.OpenAI && VoicePrefs.model(context).isBlank() ->
                        fail("还没有配置语音模型。请到「设置 → 语音」配置")
                    else -> startAudio()
                }
            }
            VoiceMode.OFFLINE -> {
                if (!VoiceModelStore.isReady(context)) {
                    fail("离线模型还没下载。请到「设置 → 语音」点下载")
                } else {
                    startAudio()
                }
            }
            VoiceMode.XASR -> {
                if (!XAsrModelStore.isReady(context)) {
                    fail("X-ASR 离线模型还没下载。请到「设置 → 语音」下载或导入离线包")
                } else {
                    startAudio()
                }
            }
        }
    }

    fun stop() {
        if (phase != VoicePhase.Listening) return
        phase = VoicePhase.Transcribing
        timerJob?.cancel()
        VoiceRecordingBridge.stopHandler = null
        VoiceRecordingBridge.active = false
        VoiceRecordingService.stop(context)
        recorder.stop()
    }

    private fun startAudio() {
        phase = VoicePhase.Listening
        val gen = generation
        VoiceRecordingBridge.level = 0f
        VoiceRecordingBridge.stopHandler = { stop() }
        VoiceRecordingService.start(context)
        startTimer()
        recorder.start(scope = scope, maxSeconds = 120, onLevel = { l ->
            if (gen == generation) {
                level = l
                VoiceRecordingBridge.level = l
            }
        }, onDone = { pcm ->
            if (gen != generation) return@start
            if (phase == VoicePhase.Idle || phase == VoicePhase.Error || phase == VoicePhase.Done) return@start
            VoiceRecordingBridge.stopHandler = null
            VoiceRecordingBridge.active = false
            VoiceRecordingService.stop(context)
            val data = pcm
            if (data == null || data.size == 0) {
                fail("没有录到声音，请靠近麦克风再试一次")
            } else {
                transcribe(data)
            }
        })
    }

    private fun transcribe(pcm: ByteArray) {
        phase = VoicePhase.Transcribing
        val gen = generation
        timerJob?.cancel()
        pcmData = pcm
        durationMs = pcm.size * 1000 / 32000
        scope.launch {
            val result = runCatching {
                VoiceRecognition.transcribe(context, pcm, currentMode)
            }
            if (gen != generation || phase == VoicePhase.Idle) return@launch
            result.fold(
                onSuccess = { value ->
                    transcript = value.text
                    segments = value.segments
                    durationMs = value.durationMs
                    level = 0f
                    phase = VoicePhase.Done
                },
                onFailure = { e ->
                    fail(e.message?.takeIf { it.isNotBlank() } ?: "识别失败，请重试")
                },
            )
        }
    }

    private fun startTimer() {
        val gen = generation
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive && gen == generation && phase == VoicePhase.Listening) {
                delay(1000)
                if (phase != VoicePhase.Listening) break
                seconds += 1
                if (seconds >= 120) {
                    stop()
                    break
                }
            }
        }
    }

    private fun stopAll() {
        timerJob?.cancel()
        timerJob = null
        VoiceRecordingBridge.stopHandler = null
        VoiceRecordingBridge.active = false
        VoiceRecordingService.stop(context)
        recorder.cancel()
    }
}

@Composable
internal fun VoiceNoteSheet(
    state: MochiSheetState,
    folder: String?,
    onInsert: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember(context, scope) { VoiceSession(context, scope) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val audioOk = grants[Manifest.permission.RECORD_AUDIO] == true ||
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!audioOk) {
            session.fail("需要麦克风权限才能录音")
        } else {
            val notificationOk = Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!notificationOk) {
                android.widget.Toast.makeText(
                    context,
                    "通知权限未开启，后台录音时不会显示提示和停止按钮",
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            }
            session.start()
        }
    }

    var insertAudio by remember { mutableStateOf(true) }
    var aiIndex by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var insertJob by remember { mutableStateOf<Job?>(null) }
    var editingCaptions by remember { mutableStateOf(false) }
    var captionDrafts by remember { mutableStateOf<List<String>>(emptyList()) }
    var captionError by remember { mutableStateOf<String?>(null) }

    fun requestStart() {
        val missing = mutableListOf<String>()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missing.isEmpty()) {
            session.start()
        } else {
            permission.launch(missing.toTypedArray())
        }
    }

    fun rawCaptionText(): String {
        val joined = session.segments.joinToString("\n") { it.text }.trim()
        return joined.ifBlank { session.transcript.trim() }
    }

    fun submit(audio: Boolean) {
        if (busy) return
        val aiKind = when (aiIndex) {
            1 -> VoiceOrganizeKind.NOTES
            2 -> VoiceOrganizeKind.TODOS
            3 -> VoiceOrganizeKind.SUMMARY
            else -> null
        }
        actionError = null
        busy = true
        insertJob = scope.launch {
            var aiText: String? = null
            if (aiKind != null) {
                val aiResult = VoiceOrganizer.organize(context, session.transcript, aiKind)
                if (aiResult.isFailure) {
                    actionError = aiResult.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: "AI 整理失败"
                    busy = false
                    return@launch
                }
                aiText = aiResult.getOrNull()
            }
            val aiSuffix = aiText?.takeIf { it.isNotBlank() }?.let { VoiceNoteStore.aiBlock(it) }.orEmpty()
            if (audio) {
                val pcm = session.recordingPcm()
                if (pcm == null) {
                    actionError = "没有可保存的录音"
                    busy = false
                    return@launch
                }
                val saved = VoiceNoteStore.save(
                    context = context,
                    folder = folder,
                    pcm = pcm,
                    durationMs = session.durationMs,
                    segments = session.segments,
                    transcript = session.transcript,
                )
                if (saved == null) {
                    actionError = "保存录音失败，请先选好项目文件夹"
                    busy = false
                    return@launch
                }
                val base = VoiceNoteStore.audioMarkdown(saved.audioPath, session.durationMs)
                onInsert((base + aiSuffix).trim())
            } else {
                val raw = rawCaptionText()
                if (raw.isBlank()) {
                    actionError = "没有可插入的字幕"
                    busy = false
                    return@launch
                }
                onInsert((raw + aiSuffix).trim())
            }
            busy = false
            state.hide()
        }
    }

    fun submitAudioOnly() {
        if (busy) return
        actionError = null
        busy = true
        insertJob = scope.launch {
            val pcm = session.recordingPcm()
            if (pcm == null) {
                actionError = "没有可保存的录音"
                busy = false
                return@launch
            }
            val saved = VoiceNoteStore.save(
                context = context,
                folder = folder,
                pcm = pcm,
                durationMs = session.durationMs,
                segments = emptyList(),
                transcript = "",
            )
            if (saved == null) {
                actionError = "保存录音失败，请先选好项目文件夹"
                busy = false
                return@launch
            }
            onInsert(VoiceNoteStore.audioMarkdown(saved.audioPath, session.durationMs))
            busy = false
            state.hide()
        }
    }

    fun beginCaptionEdit() {
        if (busy || session.segments.isEmpty()) return
        captionDrafts = session.segments.map { it.text }
        captionError = null
        editingCaptions = true
    }

    fun cancelCaptionEdit() {
        editingCaptions = false
        captionDrafts = emptyList()
        captionError = null
    }

    fun saveCaptionEdit() {
        val cleaned = captionDrafts.map { it.trim() }
        if (cleaned.size != session.segments.size || cleaned.any { it.isBlank() }) {
            captionError = "每句字幕都不能为空"
            return
        }
        if (!session.applyCaptionTexts(cleaned)) {
            captionError = "字幕修改失败，请重试"
            return
        }
        editingCaptions = false
        captionDrafts = emptyList()
        captionError = null
    }

    LaunchedEffect(state.isVisible) {
        insertJob?.cancel()
        insertJob = null
        busy = false
        actionError = null
        editingCaptions = false
        captionDrafts = emptyList()
        captionError = null
        insertAudio = true
        aiIndex = 0
        if (state.isVisible) session.reset() else session.cancel()
    }
    DisposableEffect(session) {
        onDispose { session.dispose() }
    }

    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles
    val targetLevel = if (session.phase == VoicePhase.Listening) session.level else 0f
    val smoothLevel by animateFloatAsState(
        targetValue = targetLevel,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 70f),
        label = "voiceNoteLevel",
    )

    MochiSheet(state = state) {
        MochiSheetScaffold(
            header = {
                MochiSheetHeader(
                    title = "语音笔记",
                    actions = {
                        MochiBarButton(
                            text = "取消",
                            enabled = !busy,
                            onClick = {
                                insertJob?.cancel()
                                insertJob = null
                                busy = false
                                session.cancel()
                                state.hide()
                            },
                        )
                    },
                )
            },
        ) {
            val modeDetail = when (session.mode) {
                VoiceMode.AI -> "AI 语音 · ${voicePresetById(VoicePrefs.providerId(context)).name}"
                VoiceMode.OFFLINE -> "离线 SenseVoice · 本机识别"
                VoiceMode.XASR -> "离线 X-ASR · 本机识别"
                VoiceMode.SYSTEM -> "系统语音 · 录完交给系统识别"
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(modeDetail, style = ts.subhead, color = cs.onSurfaceVariant)

                when {
                    session.phase == VoicePhase.Done && editingCaptions -> {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "修改识别结果",
                            style = ts.subhead,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "只改字幕文字，不改每句的开始/结束时间；保存后点句子回放仍然对应原录音。",
                            style = ts.labelSmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        VoiceCaptionFields(
                            segments = session.segments,
                            drafts = captionDrafts,
                            enabled = !busy,
                            onDraftChange = { index, text ->
                                captionDrafts = captionDrafts.toMutableList().also { list ->
                                    if (index in list.indices) list[index] = text
                                }
                            },
                        )
                        if (captionError != null) {
                            Spacer(Modifier.height(10.dp))
                            Text(captionError ?: "", style = ts.subhead, color = cs.error, modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            MochiButton(
                                onClick = { cancelCaptionEdit() },
                                enabled = !busy,
                                style = MochiButtonStyle.Text,
                                modifier = Modifier.weight(1f),
                            ) { Text("取消修改") }
                            MochiButton(
                                onClick = { saveCaptionEdit() },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) { Text("保存修改") }
                        }
                    }

                    session.phase == VoicePhase.Done -> {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "识别完成",
                            style = ts.subhead,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            session.transcript,
                            style = ts.body,
                            color = cs.onSurface,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        MochiButton(
                            onClick = { beginCaptionEdit() },
                            enabled = !busy,
                            style = MochiButtonStyle.Text,
                        ) { Text("修改识别结果") }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "插入方式",
                            style = ts.subhead,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        MochiSegmentedControl(
                            selectedIndex = if (insertAudio) 0 else 1,
                            onSelect = {
                                insertAudio = it == 0
                                actionError = null
                            },
                            items = persistentListOf("录音 + 字幕", "仅字幕"),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (insertAudio) "保存音频并插入字幕；点音频卡可显示/隐藏字幕。"
                            else "只把字幕文字插入笔记，不保存音频。",
                            style = ts.labelSmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "AI 整理（可选）",
                            style = ts.subhead,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        MochiSegmentedControl(
                            selectedIndex = aiIndex,
                            onSelect = {
                                aiIndex = it
                                actionError = null
                            },
                            items = persistentListOf("不整理", "整理", "待办", "摘要"),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "使用设置里的 AI 服务；AI 整理稿会作为独立段落追加，不改原始字幕。",
                            style = ts.labelSmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (actionError != null) {
                            Spacer(Modifier.height(10.dp))
                            Text(actionError ?: "", style = ts.subhead, color = cs.error, modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            MochiButton(
                                onClick = {
                                    session.reset()
                                    insertAudio = true
                                    aiIndex = 0
                                    actionError = null
                                    requestStart()
                                },
                                enabled = !busy,
                                style = MochiButtonStyle.Tonal,
                                modifier = Modifier.weight(1f),
                            ) { Text("重新录制") }
                            MochiButton(
                                onClick = { submit(insertAudio) },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) { Text(if (busy) "处理中…" else "插入笔记") }
                        }
                    }

                    session.phase == VoicePhase.Error && session.recordingPcm() != null -> {
                        Spacer(Modifier.height(18.dp))
                        Text(
                            session.error ?: "字幕识别失败",
                            style = ts.subhead,
                            color = cs.error,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "录音已经保存在内存里；可以先保存录音（无字幕），或重新录制，或改用 AI / 离线字幕。",
                            style = ts.subhead,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (actionError != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(actionError ?: "", style = ts.subhead, color = cs.error, modifier = Modifier.fillMaxWidth())
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            MochiButton(
                                onClick = {
                                    session.reset()
                                    actionError = null
                                    requestStart()
                                },
                                enabled = !busy,
                                style = MochiButtonStyle.Tonal,
                                modifier = Modifier.weight(1f),
                            ) { Text("重新录制") }
                            MochiButton(
                                onClick = { submitAudioOnly() },
                                enabled = !busy,
                                modifier = Modifier.weight(1f),
                            ) { Text(if (busy) "处理中…" else "保存录音") }
                        }
                    }

                    else -> {
                        Spacer(Modifier.height(18.dp))
                        val listening = session.phase == VoicePhase.Listening
                        val working = listening || session.phase == VoicePhase.Transcribing
                        MochiWavyProgressRing(
                            progress = if (working) null else 0f,
                            active = working,
                            size = 252.dp,
                            strokeWidth = 5.dp,
                            amplitude = (11f + smoothLevel.coerceIn(0f, 1f) * 22f).dp,
                            waves = 5,
                            content = {
                                MochiHeroIconButton(
                                    onClick = {
                                        when (session.phase) {
                                            VoicePhase.Listening -> session.stop()
                                            VoicePhase.Transcribing -> Unit
                                            else -> requestStart()
                                        }
                                    },
                                    enabled = session.phase != VoicePhase.Transcribing,
                                    size = 86.dp,
                                    style = MochiButtonStyle.Filled,
                                ) {
                                    MochiLucideIcon(
                                        if (listening) "square" else "mic",
                                        size = if (listening) 30.dp else 34.dp,
                                        contentDescription = if (listening) "停止录音" else "开始录音",
                                    )
                                }
                            },
                        )
                        Spacer(Modifier.height(14.dp))
                        when (session.phase) {
                            VoicePhase.Listening -> {
                                Text(
                                    formatVoiceSeconds(session.seconds),
                                    style = ts.titleMedium,
                                    color = cs.onSurface,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text("正在听…", style = ts.subhead, color = cs.onSurfaceVariant)
                            }
                            VoicePhase.Transcribing -> {
                                MochiActivityIndicator()
                                Spacer(Modifier.height(8.dp))
                                Text("正在识别…", style = ts.subhead, color = cs.onSurfaceVariant)
                            }
                            VoicePhase.Error -> {
                                Text(
                                    session.error ?: "识别失败，请重试",
                                    style = ts.subhead,
                                    color = cs.error,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text("点击麦克风重试", style = ts.subhead, color = cs.onSurfaceVariant)
                            }
                            else -> {
                                Spacer(Modifier.height(6.dp))
                                Text("点击开始录音，停止后生成字幕", style = ts.subhead, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatVoiceSeconds(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return "%02d:%02d".format(safe / 60, safe % 60)
}
