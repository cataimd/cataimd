package com.catnote.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.rememberMochiSolidBackdrop
import ui.feice.mochi.theme.MochiDefaults

/**
 * 整页背景容器：给页面里的菜单 / 弹层提供液态玻璃取样背景。
 *
 * 之前的实现用 mochiBackdropSource 对整页做 graphicsLayer 录制，部分设备 / GPU 上会 native 闪退。
 * 现在改用纯色玻璃来源（zero-pyramid 快路径）：不录制页面内容，菜单仍是液态玻璃的观感，
 * 但不会触发整页录制，低端机也稳定。
 */
@Composable
fun GlassPage(
    modifier: Modifier = Modifier,
    background: Color = MochiDefaults.groupedBackground(),
    content: @Composable BoxScope.() -> Unit,
) {
    val currentBackground = rememberUpdatedState(background)
    val backdrop = rememberMochiSolidBackdrop { currentBackground.value }
    CompositionLocalProvider(LocalMochiBackdrop provides backdrop) {
        Box(modifier.fillMaxSize().background(background), content = content)
    }
}
