package com.catnote.notes

/**
 * 设置页：主菜单保留外观与界面、云备份两个二级入口，以及存储、AI 服务、关于。
 * 外观与界面的字号、列表/树状、底部导航文字在二级页设置；
 * 云备份的 WebDAV 配置和备份恢复也在二级页。
 * 服务商点击进入独立列表页；模型点击弹出悬浮菜单并自动从服务商拉取。
 */


import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import androidx.compose.ui.Alignment
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogTextField
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiListTextFieldRow
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.MochiToastState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiCompactTitleScaffold
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.MochiTabScaffoldDefaults
import ui.feice.mochi.theme.MochiTheme

/** 设置页的展示：主菜单，以及从主菜单进入的二级页。 */
enum class SettingsPage { Main, Appearance, CloudBackup, AiPrompt }

@Composable
fun SettingsScreen(
    nav: MochiNavigator,
    toast: MochiToastState,
    editorTarget: MutableState<EditorTarget?>,
    draft: AiSettingsDraft,
    uiFontScale: MutableFloatState,
    homeTree: MutableState<Boolean>,
    bottomNavLabelMode: MutableState<Int>,
    page: SettingsPage = SettingsPage.Main,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var storageUri by remember { mutableStateOf(Prefs.getTreeUri(context)) }
    var voiceModeLabel by remember { mutableStateOf(VoicePrefs.mode(context).label) }
    var modelOpen by remember { mutableStateOf(false) }

    // 云备份：WebDAV 配置随输随存，不依赖顶部「保存」；备份/恢复是即时动作
    val initialWebDavProvider = Prefs.getWebDavProvider(context)
    var webdavProvider by remember { mutableStateOf(initialWebDavProvider) }
    var webdavUrl by remember {
        mutableStateOf(Prefs.getWebDavUrl(context).ifBlank { webDavPresetById(initialWebDavProvider).url })
    }
    var webdavUser by remember { mutableStateOf(Prefs.getWebDavUser(context)) }
    var webdavPass by remember { mutableStateOf(Prefs.getWebDavPass(context)) }
    var backupBusy by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }

    // 从「云盘服务商」列表页选完返回时，重新读一遍已选服务商和地址，让界面跟着变
    LaunchedEffect(nav.current) {
        if (nav.current == "root" || nav.current == "cloud-backup") {
            webdavProvider = Prefs.getWebDavProvider(context)
            val savedUrl = Prefs.getWebDavUrl(context)
            webdavUrl = savedUrl.ifBlank { webDavPresetById(webdavProvider).url }
            voiceModeLabel = VoicePrefs.mode(context).label
        }
    }

    val preset = aiPresetById(draft.provider)

    // 模型选项：默认用内置预设；点开时用 API Key 从服务商拉取真实模型列表，拉不到就回退内置
    var modelOptions by remember(draft.provider) { mutableStateOf(preset.models) }
    var loadingModels by remember { mutableStateOf(false) }

    fun refreshModels() {
        if (draft.provider == "custom" || loadingModels) return
        scope.launch {
            loadingModels = true
            val remote = AiClient.listModels(draft.baseUrl, draft.apiKey)
            if (!remote.isNullOrEmpty()) modelOptions = remote
            loadingModels = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val used = ProjectStore.folderUsedByOther(context, uri.toString(), ProjectStore.activeId(context))
            if (used != null) {
                toast.show("这个文件夹与项目「${used.name}」的文件夹重叠，请选独立文件夹")
            } else {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
                Prefs.setTreeUri(context, uri.toString())
                storageUri = uri.toString()
                toast.show("存储位置已更新")
            }
        }
    }

    fun persist() {
        draft.persist(context)
    }

    // 导出备份 zip 到用户选的位置（微信文件、系统下载、任意网盘 App 都能接住）
    val exportZipPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    val zip = BackupRepository.exportZip(context) ?: return@withContext false
                    try {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            zip.inputStream().use { it.copyTo(out) }
                        }
                        true
                    } catch (e: Exception) {
                        false
                    }
                }
                toast.show(if (ok) "备份文件已导出" else "导出失败")
            }
        }
    }

    // 从本地 zip 备份恢复（换手机时把备份文件传过来，再选这个文件即可）
    val importZipPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val n = withContext(Dispatchers.IO) {
                    val tmp = File(context.cacheDir, "catnote-restore.zip")
                    try {
                        context.contentResolver.openInputStream(uri)?.use { ins ->
                            tmp.outputStream().use { ins.copyTo(it) }
                        }
                        BackupRepository.importZip(context, tmp)
                    } catch (e: Exception) {
                        0
                    } finally {
                        runCatching { tmp.delete() }
                    }
                }
                toast.show(if (n > 0) "已恢复 $n 个文件" else "恢复失败（请先选好项目文件夹）")
            }
        }
    }

    fun backupToCloud() {
        if (backupBusy) return
        if (webdavUrl.isBlank()) {
            toast.show("请先选择云盘服务商或填写服务器地址")
            return
        }
        if (webdavUser.isBlank() || webdavPass.isBlank()) {
            toast.show("请先填写用户名和密码")
            return
        }
        backupBusy = true
        scope.launch {
            val err = withContext(Dispatchers.IO) {
                val zip = BackupRepository.exportZip(context) ?: return@withContext "备份打包失败（请先选好项目文件夹）"
                val bytes = zip.readBytes()
                if (bytes.size > 100 * 1024 * 1024) "备份文件超过 100MB，建议改用「导出备份文件」"
                else WebDav.put(webdavUrl, webdavUser, webdavPass, bytes, ProjectStore.backupFileName(context))
            }
            backupBusy = false
            if (err == null) toast.show("已备份到云盘") else toast.show("备份失败：$err")
        }
    }

    fun restoreFromCloud() {
        if (backupBusy) return
        if (webdavUrl.isBlank()) {
            toast.show("请先选择云盘服务商或填写服务器地址")
            return
        }
        if (webdavUser.isBlank() || webdavPass.isBlank()) {
            toast.show("请先填写用户名和密码")
            return
        }
        backupBusy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                WebDav.get(webdavUrl, webdavUser, webdavPass, ProjectStore.backupFileName(context)).mapCatching { bytes ->
                    val tmp = File(context.cacheDir, "catnote-restore.zip")
                    try {
                        tmp.writeBytes(bytes)
                        BackupRepository.importZip(context, tmp)
                    } finally {
                        runCatching { tmp.delete() }
                    }
                }
            }
            backupBusy = false
            r.fold(
                onSuccess = { n -> toast.show(if (n > 0) "已恢复 $n 个文件" else "恢复失败（请先选好项目文件夹）") },
                onFailure = { e -> toast.show("恢复失败：${e.message?.take(80) ?: "未知错误"}") },
            )
        }
    }

    // 模型菜单项：当前可选模型列表，勾出已选
    val modelItems = remember(modelOptions, draft.model) {
        persistentListOf(
            *modelOptions.map { m ->
                MochiItem(
                    m,
                    checked = draft.model == m || (draft.model.isBlank() && m == modelOptions.firstOrNull()),
                    onClick = {
                        draft.model = m
                        modelOpen = false
                    },
                )
            }.toTypedArray(),
        )
    }

    val pageTitle = when (page) {
        SettingsPage.Main -> "设置"
        SettingsPage.Appearance -> "外观与界面"
        SettingsPage.CloudBackup -> "云备份"
        SettingsPage.AiPrompt -> "自定义提示词"
    }
    MochiCompactTitleScaffold(
        title = pageTitle,
        navigationIcon = if (page == SettingsPage.Main) {
            null
        } else {
            { MochiBackButton(onClick = { nav.pop() }) }
        },
        actions = if (page == SettingsPage.Main || page == SettingsPage.AiPrompt) {
            {
                MochiBarButton("保存", onClick = {
                    persist()
                    toast.show("已保存")
                })
            }
        } else {
            null
        },
    ) {
        if (page == SettingsPage.Appearance) {
            MochiListSection(header = "外观") {
                Column(Modifier.fillMaxWidth().padding(horizontal = MochiListDefaults.TextRowPadding).padding(vertical = 8.dp)) {
                    Text(
                        "界面字号",
                        style = MochiTheme.textStyles.body,
                        color = MochiTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    MochiSegmentedControl(
                        selectedIndex = when (uiFontScale.floatValue) {
                            UiFontScale.LARGE -> 2
                            UiFontScale.SMALL -> 0
                            else -> 1
                        },
                        onSelect = { idx ->
                            val scale = when (idx) {
                                0 -> UiFontScale.SMALL
                                2 -> UiFontScale.LARGE
                                else -> UiFontScale.MEDIUM
                            }
                            uiFontScale.floatValue = scale
                            UiFontScale.set(context, scale)
                        },
                        items = persistentListOf("小", "中", "大"),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "列表与树状",
                        style = MochiTheme.textStyles.body,
                        color = MochiTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    MochiSegmentedControl(
                        selectedIndex = if (homeTree.value) 1 else 0,
                        onSelect = { idx ->
                            val tree = idx == 1
                            homeTree.value = tree
                            HomeViewMode.set(context, tree)
                        },
                        items = persistentListOf("列表", "树状"),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "底部导航栏文字",
                        style = MochiTheme.textStyles.body,
                        color = MochiTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    MochiSegmentedControl(
                        selectedIndex = bottomNavLabelMode.value,
                        onSelect = { mode ->
                            bottomNavLabelMode.value = mode
                            BottomNavPrefs.setMode(context, mode)
                        },
                        items = persistentListOf("全部", "仅选中", "不显示"),
                    )
                }
            }

        } else if (page == SettingsPage.CloudBackup) {
            MochiListSection(header = "云备份") {
                // 服务商：像 AI 服务商一样进独立列表页选，选中自动填好服务器地址
                MochiListRow(
                    title = "云盘服务商",
                    value = webDavPresetById(webdavProvider).name,
                    leading = { MochiLucideIcon("cloud") },
                    chevron = true,
                    onClick = { nav.push("webdav-providers") },
                )
                MochiListTextFieldRow(
                    value = webdavUrl,
                    onValueChange = { webdavUrl = it; Prefs.setWebDavUrl(context, it) },
                    label = "服务器地址",
                    placeholder = "https://dav.jianguoyun.com/dav",
                )
                MochiListTextFieldRow(
                    value = webdavUser,
                    onValueChange = { webdavUser = it; Prefs.setWebDavUser(context, it) },
                    label = "用户名",
                    placeholder = "坚果云账号或应用名",
                )
                MochiListTextFieldRow(
                    value = webdavPass,
                    onValueChange = { webdavPass = it; Prefs.setWebDavPass(context, it) },
                    label = "密码",
                    placeholder = "应用密码",
                    secure = true,
                )
                MochiListRow(
                    title = "立即备份到云盘",
                    subtitle = "当前项目的全部笔记和附件打包上传到 WebDAV",
                    leading = { MochiLucideIcon("cloud-upload") },
                    loading = backupBusy,
                    enabled = !backupBusy,
                    onClick = { backupToCloud() },
                )
                MochiListRow(
                    title = "从云盘恢复",
                    subtitle = "下载当前项目的备份并合并到现有笔记（同名会覆盖）",
                    leading = { MochiLucideIcon("cloud-download") },
                    enabled = !backupBusy,
                    onClick = { confirmRestore = true },
                )
                MochiListRow(
                    title = "导出备份文件",
                    subtitle = "生成 zip，可手动传到任意网盘或电脑",
                    leading = { MochiLucideIcon("download") },
                    onClick = { exportZipPicker.launch(ProjectStore.backupFileName(context)) },
                )
                MochiListRow(
                    title = "从备份文件恢复",
                    subtitle = "选择之前导出的 zip 备份，恢复到当前项目",
                    leading = { MochiLucideIcon("upload") },
                    onClick = { importZipPicker.launch(arrayOf("*/*")) },
                )
            }

        } else if (page == SettingsPage.AiPrompt) {
            MochiListSection(header = "AI 问答附加要求") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MochiListDefaults.TextRowPadding)
                        .padding(vertical = 12.dp),
                ) {
                    Text(
                        "会追加到 AI 问答的默认提示词后面，只影响 AI 对话；语音识别、AI 搜索、任务拆解等专用功能不受影响。留空即使用默认提示词。",
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    MochiTextField(
                        value = draft.customPrompt,
                        onValueChange = { draft.customPrompt = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = "例如：回答先给结论，尽量简洁；不确定时直说。",
                        singleLine = false,
                        maxLines = 8,
                    )
                }
                MochiListRow(
                    title = "恢复默认提示词",
                    subtitle = "清空自定义内容，立即恢复内置默认提示词",
                    leading = { MochiLucideIcon("rotate-ccw") },
                    enabled = draft.customPrompt.isNotBlank(),
                    onClick = {
                        draft.customPrompt = ""
                        Prefs.setAiCustomPrompt(context, "")
                        toast.show("已恢复默认提示词")
                    },
                )
            }

        } else {
            MochiListSection {
                MochiListRow(
                    title = "外观与界面",
                    subtitle = "字号、列表与树状、底部导航文字",
                    leading = { MochiLucideIcon("palette") },
                    chevron = true,
                    onClick = { nav.push("appearance") },
                )
                MochiListRow(
                    title = "云备份",
                    subtitle = "WebDAV 配置、备份与恢复",
                    leading = { MochiLucideIcon("cloud") },
                    chevron = true,
                    onClick = { nav.push("cloud-backup") },
                )
            }

            MochiListSection(header = "存储") {
                MochiListRow(
                    title = "存储位置",
                    value = if (storageUri != null) "已选择" else "未选择",
                    leading = { MochiLucideIcon("folder-open") },
                    chevron = true,
                    onClick = { picker.launch(null) },
                )
                MochiListRow(
                    title = "导入笔记",
                    subtitle = "从 Obsidian 库或本地文件夹导入 Markdown",
                    leading = { MochiLucideIcon("import") },
                    chevron = true,
                    onClick = { nav.push("import") },
                )
            }

            MochiListSection(header = "AI 服务") {
                MochiListRow(
                    title = "服务商",
                    value = preset.name,
                    chevron = true,
                    onClick = { nav.push("providers") },
                )
                if (draft.provider == "custom") {
                    MochiListTextFieldRow(
                        value = draft.baseUrl,
                        onValueChange = { draft.baseUrl = it },
                        label = "接口地址",
                        placeholder = "https://api.openai.com/v1",
                    )
                }
                MochiListTextFieldRow(
                    value = draft.apiKey,
                    onValueChange = { draft.apiKey = it },
                    label = "API Key",
                    placeholder = "sk-…",
                    secure = true,
                )
                if (draft.provider == "custom") {
                    MochiListTextFieldRow(
                        value = draft.model,
                        onValueChange = { draft.model = it },
                        label = "模型",
                        placeholder = "gpt-4o-mini",
                    )
                } else {
                    // 模型：液态玻璃胶囊按钮，点开向上弹悬浮菜单（和添加附件同款），同时自动拉取服务商模型
                    MochiDropdown(
                        expanded = modelOpen,
                        onExpandedChange = { open ->
                            modelOpen = open
                            if (open) refreshModels()
                        },
                        items = modelItems,
                        onItemClick = {},
                        behavior = MochiDropdownDefaults.behavior(upward = true),
                        colors = MochiDropdownDefaults.dropdownColors(
                            buttonColor = MochiButtonDefaults.barColors().container,
                            buttonContentColor = MochiButtonDefaults.barColors().content,
                            panelColor = if (MochiTheme.colorScheme.isDark) {
                                MochiTheme.colorScheme.surfaceContainerHighest
                            } else {
                                Color.White
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "模型",
                            style = MochiTheme.textStyles.body,
                            color = MochiTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.weight(1f))
                        if (loadingModels) {
                            MochiActivityIndicator()
                        } else {
                            Text(
                                draft.model.ifBlank { preset.models.firstOrNull().orEmpty() },
                                style = MochiTheme.textStyles.body,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        MochiLucideIcon(
                            "chevron-down",
                            size = 14.dp,
                            tint = MochiTheme.colorScheme.onSurfaceVariant,
                            contentDescription = null,
                        )
                    }
                }
                MochiListRow(
                    title = "自定义提示词",
                    subtitle = if (draft.customPrompt.isBlank()) {
                        "使用默认提示词；仅用于 AI 问答"
                    } else {
                        "已自定义；仅用于 AI 问答"
                    },
                    leading = { MochiLucideIcon("pencil") },
                    chevron = true,
                    onClick = { nav.push("ai-prompt") },
                )
            }

            MochiListSection(header = "语音") {
                MochiListRow(
                    title = "语音笔记",
                    subtitle = "录音、字幕和 AI 整理，支持系统语音、AI 语音、离线 SenseVoice 和 X-ASR",
                    value = voiceModeLabel,
                    leading = { MochiLucideIcon("mic") },
                    chevron = true,
                    onClick = { nav.push("voice") },
                )
            }

            MochiListSection(header = "关于") {
                MochiListRow(
                    title = "cataimd",
                    value = "v1.0 · 本地离线笔记",
                    leading = { MochiLucideIcon("info") },
                    chevron = true,
                    onClick = { nav.push("about") },
                )
                MochiListRow(
                    title = "导出崩溃日志",
                    leading = { MochiLucideIcon("bug") },
                    chevron = true,
                    onClick = {
                        val dir = context.getExternalFilesDir(null) ?: context.filesDir
                        val f = File(dir, "catnote-crash.log")
                        val text = if (f.exists()) {
                            runCatching { f.readText() }.getOrNull().orEmpty()
                        } else {
                            ""
                        }
                        if (text.isBlank()) {
                            toast.show("暂无崩溃记录")
                        } else {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "catnote 崩溃日志")
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            runCatching { context.startActivity(Intent.createChooser(intent, "导出崩溃日志")) }
                                .onFailure { toast.show("没有可用的分享方式") }
                        }
                    },
                )
                MochiListRow(
                    title = "使用引导",
                    leading = { MochiLucideIcon("book-open") },
                    chevron = true,
                    onClick = { nav.push("onboarding") },
                )
            }

        }

        Spacer(Modifier.height(MochiTabScaffoldDefaults.contentBottomPadding()))
    }

    if (page == SettingsPage.CloudBackup && confirmRestore) {
        MochiDialog(
            visible = true,
            onDismissRequest = { confirmRestore = false },
            title = "从云盘恢复？",
            message = "会下载云盘上的备份并合并进现有笔记，同名文件会被覆盖。建议先备份一次再恢复。",
            actions = persistentListOf(
                MochiDialogAction("取消", MochiDialogActionRole.Cancel),
                MochiDialogAction("恢复", MochiDialogActionRole.Primary) {
                    confirmRestore = false
                    restoreFromCloud()
                },
            ),
        )
    }
}
