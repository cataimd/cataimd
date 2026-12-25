package com.catnote.notes

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.theme.MochiTheme

/** 设置 › 语音：字幕识别方式、独立的 AI 语音配置、离线 SenseVoice / X-ASR 下载。 */
@Composable
fun VoiceSettingsScreen(
    nav: MochiNavigator,
    toast: MochiToastState,
    draft: VoiceSettingsDraft,
) {
    val context = LocalContext.current
    val preset = voicePresetById(draft.provider)
    val downloading = VoiceModelStore.downloading
    val progress = VoiceModelStore.progress
    val downloadError = VoiceModelStore.error
    val revision = VoiceModelStore.revision
    val ready = remember(revision) { VoiceModelStore.isReady(context) }
    val xasrDownloading = XAsrModelStore.downloading
    val xasrImporting = XAsrModelStore.importing
    val xasrProgress = XAsrModelStore.progress
    val xasrError = XAsrModelStore.error
    val xasrRevision = XAsrModelStore.revision
    val xasrReady = remember(xasrRevision) { XAsrModelStore.isReady(context) }
    val xasrPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) XAsrModelStore.startImport(context, uri)
    }
    val cs = MochiTheme.colorScheme
    val ts = MochiTheme.textStyles

    MochiCompactTitleScaffold(
        title = "语音",
        navigationIcon = { MochiBackButton(onClick = { nav.pop() }) },
        actions = {
            MochiBarButton("保存", onClick = {
                draft.persist(context)
                toast.show("语音设置已保存")
            })
        },
    ) {
        MochiListSection(header = "字幕识别方式") {
            MochiListRow(
                title = "AI 语音",
                subtitle = "用单独的语音服务商生成字幕，需填 API Key",
                checked = draft.mode == VoiceMode.AI,
                onClick = { draft.mode = VoiceMode.AI },
            )
            MochiListRow(
                title = "离线 SenseVoice",
                subtitle = "SenseVoice 本机生成字幕，不联网",
                checked = draft.mode == VoiceMode.OFFLINE,
                onClick = { draft.mode = VoiceMode.OFFLINE },
            )
            MochiListRow(
                title = "离线 X-ASR",
                subtitle = "X-ASR 中英双语、自动标点，本机生成字幕，不联网",
                checked = draft.mode == VoiceMode.XASR,
                onClick = { draft.mode = VoiceMode.XASR },
            )
            MochiListRow(
                title = "系统语音",
                subtitle = "需要 Android 13+，部分系统语音服务不支持从录音识别",
                checked = draft.mode == VoiceMode.SYSTEM,
                onClick = { draft.mode = VoiceMode.SYSTEM },
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MochiListDefaults.TextRowPadding)
                    .padding(vertical = 8.dp),
            ) {
                Text(
                    "录音始终会录下来；这里只决定字幕由谁生成。插入时可以再选「录音 + 字幕」或「仅字幕」。",
                    style = ts.subhead,
                    color = cs.onSurfaceVariant,
                )
            }
        }

        MochiListSection(header = "AI 语音服务") {
            MochiListRow(
                title = "服务商",
                value = preset.name,
                chevron = true,
                onClick = { nav.push("voice-providers") },
            )
            if (draft.provider == "custom") {
                MochiListTextFieldRow(
                    value = draft.baseUrl,
                    onValueChange = { draft.baseUrl = it },
                    label = "接口地址",
                    placeholder = "https://api.openai.com/v1",
                )
                MochiListTextFieldRow(
                    value = draft.model,
                    onValueChange = { draft.model = it },
                    label = "模型",
                    placeholder = "whisper-1",
                )
            } else {
                MochiListRow(
                    title = "模型",
                    value = if (preset.protocol == VoiceProtocol.DeepSeek) "DeepSeek ASR" else preset.model,
                )
            }
            MochiListTextFieldRow(
                value = draft.apiKey,
                onValueChange = { draft.apiKey = it },
                label = "语音 API Key",
                placeholder = "sk-…",
                secure = true,
            )
        }

        MochiListSection(header = "离线模型") {
            MochiListRow(
                title = "SenseVoice Small",
                subtitle = "离线识别 · 约 239MB",
                leading = { MochiLucideIcon("download") },
                value = when {
                    ready -> "已就绪"
                    downloading -> "${(progress * 100).toInt()}%"
                    else -> "未下载"
                },
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MochiListDefaults.TextRowPadding)
                    .padding(vertical = 8.dp),
            ) {
                if (downloading) {
                    MochiProgressBar(progress = progress, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "正在下载模型，离开这个页面也会继续。",
                        style = ts.subhead,
                        color = cs.onSurfaceVariant,
                    )
                } else if (ready) {
                    Text(
                        "模型已下载。在「字幕识别方式」里选择「离线 SenseVoice」，录音时不再联网。",
                        style = ts.subhead,
                        color = cs.onSurfaceVariant,
                    )
                } else {
                    if (downloadError != null) {
                        Text(
                            "下载失败：$downloadError",
                            style = ts.subhead,
                            color = cs.error,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        "需要约 239MB 存储空间，点下面下载；模型只保存在本机。",
                        style = ts.subhead,
                        color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    MochiButton(
                        onClick = { VoiceModelStore.startDownload(context) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (downloadError != null) "重试下载 SenseVoice" else "下载 SenseVoice 模型")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "SenseVoice Small · FunAudioLLM 模型；离线推理运行时由 sherpa-onnx 提供。",
                    style = ts.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
            MochiListRow(
                title = "X-ASR 中英（带标点）",
                subtitle = "离线识别 · 约 176MB",
                leading = { MochiLucideIcon("download") },
                value = when {
                    xasrReady -> "已就绪"
                    xasrDownloading -> "${(xasrProgress * 100).toInt()}%"
                    else -> "未下载"
                },
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MochiListDefaults.TextRowPadding)
                    .padding(vertical = 8.dp),
            ) {
                if (xasrDownloading) {
                    MochiProgressBar(progress = xasrProgress, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (xasrImporting) {
                            "正在导入离线包，离开这个页面也会继续。"
                        } else {
                            "正在下载 X-ASR 模型，离开这个页面也会继续。"
                        },
                        style = ts.subhead,
                        color = cs.onSurfaceVariant,
                    )
                } else if (xasrReady) {
                    Text(
                        "X-ASR 模型已就绪。在「字幕识别方式」里选择「离线 X-ASR」，录音时不再联网。",
                        style = ts.subhead,
                        color = cs.onSurfaceVariant,
                    )
                } else {
                    if (xasrError != null) {
                        Text(
                            "下载 / 导入失败：$xasrError",
                            style = ts.subhead,
                            color = cs.error,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        "需要约 176MB 存储空间；可以点下面直接下载，或导入提前准备好的 X-ASR 离线包（zip）。",
                        style = ts.subhead,
                        color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    MochiButton(
                        onClick = { XAsrModelStore.startDownload(context) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (xasrError != null) "重试下载 X-ASR" else "下载 X-ASR 模型")
                    }
                    Spacer(Modifier.height(8.dp))
                    MochiButton(
                        onClick = { xasrPicker.launch(arrayOf("*/*")) },
                        style = MochiButtonStyle.Outlined,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("导入本地 X-ASR 离线包")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "X-ASR 中英双语 · 自动标点 · sherpa-onnx int8 模型；离线推理运行时由 sherpa-onnx 提供。",
                    style = ts.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

/** 语音服务商选择页：和 AI 服务商页同一套列表/搜索交互。 */
@Composable
fun VoiceProvidersScreen(nav: MochiNavigator, draft: VoiceSettingsDraft) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            VOICE_PRESETS
        } else {
            VOICE_PRESETS.filter {
                it.name.contains(q, ignoreCase = true) ||
                    it.id.contains(q, ignoreCase = true) ||
                    it.baseUrl.contains(q, ignoreCase = true)
            }
        }
    }
    MochiCompactTitleScaffold(
        title = "语音服务商",
        navigationIcon = { MochiBackButton(onClick = { nav.pop() }) },
        searchBar = {
            MochiSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = "搜索语音服务商",
            )
        },
    ) {
        MochiListSection {
            filtered.forEach { p ->
                MochiListRow(
                    title = p.name,
                    subtitle = p.baseUrl.ifBlank { "下一步填写自定义接口地址" },
                    checked = draft.provider == p.id,
                    onClick = {
                        draft.provider = p.id
                        draft.baseUrl = p.baseUrl
                        draft.model = p.model
                        nav.pop()
                    },
                )
            }
        }
    }
}
