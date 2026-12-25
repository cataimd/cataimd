package com.catnote.notes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiPageControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon

private data class OnboardingPage(
    val icon: String,
    val title: String,
    val body: String,
)

private val onboardingPages = listOf(
    OnboardingPage(
        icon = "file-text",
        title = "欢迎使用 cataimd",
        body = "笔记是普通的 Markdown（.md）文件，保存在你选择的本地文件夹里；不锁在私有数据库，随时可以带走。",
    ),
    OnboardingPage(
        icon = "folders",
        title = "用项目分开不同的世界",
        body = "每个项目都有独立的笔记、分类、中转站、回收站和聊天记录。右上角管理项目，左上角进入中转站和回收站。",
    ),
    OnboardingPage(
        icon = "inbox",
        title = "中转站和分类",
        body = "还没想好的想法先放中转站，之后再整理成笔记。分类支持列表/树状、颜色和长按调整顺序。",
    ),
    OnboardingPage(
        icon = "sparkles",
        title = "AI 和备份",
        body = "AI 配置在所有项目中共用，聊天记录按项目分开；支持 WebDAV/zip 备份和 Obsidian 导入。",
    ),
    OnboardingPage(
        icon = "mic",
        title = "语音笔记",
        body = "录音始终会保留本地音频；字幕可选 AI、离线 SenseVoice、离线 X-ASR 或系统语音。停止后可以逐句修改字幕，后台录音会显示通知和实时动态，字幕也会进入全局搜索和 AI 检索。系统语音需 Android 13+。",
    ),
    OnboardingPage(
        icon = "list-checks",
        title = "待办和子待办",
        body = "阅读模式里长按待办行，可以添加子待办、移动到其他待办、提升为顶层、删除，或让 AI 拆解。子待办缩进并显示父项进度，父子完成状态各自独立；AI 拆解会先显示结果让你勾选。",
    ),
    OnboardingPage(
        icon = "layout-grid",
        title = "实时动态和桌面小组件",
        body = "录音通知里能看到实时音量条并直接停止。Android 16/17 的实时动态/流体云如果没出现，请到系统设置允许 cataimd；桌面 2×2 小组件可以快速记笔记、待办或语音。",
    ),
    OnboardingPage(
        icon = "rotate-ccw",
        title = "AI 有据可查、可回滚",
        body = "AI 回答会列出知识库、引用来源和本次读取来源，点来源可跳转；AI 写入笔记、语音或待办后可在「AI 改动记录」撤销。联网搜索开启后由 AI 自己决定是否搜索、搜什么，可在加号菜单里关闭。",
    ),
)

/**
 * 新手引导：轮播页面。跳过也会记住；重新打开由“设置 › 关于 › 使用引导”负责。
 */
@Composable
fun OnboardingScreen(
    onFinish: () -> Unit,
    onSkip: () -> Unit,
    finishLabel: String = "开始使用",
) {
    var page by rememberSaveable { mutableStateOf(0) }
    val lastPage = page == onboardingPages.lastIndex

    BackHandler {
        if (page > 0) page-- else onSkip()
    }

    GlassPage {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    MochiButton(
                        onClick = onSkip,
                        style = MochiButtonStyle.Text,
                    ) {
                        Text("跳过")
                    }
                }

                Box(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    val item = onboardingPages[page]
                    MochiEmptyState(
                        title = item.title,
                        message = item.body,
                        icon = { MochiLucideIcon(item.icon, size = 56.dp) },
                    )
                }

                MochiPageControl(
                    pageCount = onboardingPages.size,
                    position = { page.toFloat() },
                    onPageSelect = { page = it },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (page > 0) {
                        MochiButton(
                            onClick = { page-- },
                            style = MochiButtonStyle.Tonal,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("上一步")
                        }
                    }
                    MochiButton(
                        onClick = { if (lastPage) onFinish() else page++ },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (lastPage) finishLabel else "下一步")
                    }
                }
            }
        }
    }
}
