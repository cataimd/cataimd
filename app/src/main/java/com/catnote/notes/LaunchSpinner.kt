package com.catnote.notes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 原生启动动画（系统启动页的 CatNote 图标放大）结束后，再叠一层短暂的圆环加载动画。
 * 启动页图标由主题的 windowSplashScreenAnimatedIcon（ic_splash_blank，现在是静态 CatNote 图标）
 * 负责；这里只负责加载阶段，不再画方形图标。
 */
@Composable
fun CatNoteLaunchHost(content: @Composable () -> Unit) {
    var showLoading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        // 等首帧真正画出来再计时，确保圆环不会被系统启动页整个盖过去。
        withFrameNanos { }
        delay(520)
        showLoading = false
    }

    Box(Modifier.fillMaxSize()) {
        content()
        AnimatedVisibility(
            visible = showLoading,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            LaunchSpinnerOverlay()
        }
    }
}

@Composable
internal fun LaunchSpinnerOverlay() {
    Box(
        Modifier
            .fillMaxSize()
            .background(MochiDefaults.groupedBackground()),
        contentAlignment = Alignment.Center,
    ) {
        MochiProgressRing(
            progress = null,
            size = 40.dp,
            strokeWidth = 3.5.dp,
            color = MochiTheme.colorScheme.primary,
            trackColor = MochiTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        )
    }
}
