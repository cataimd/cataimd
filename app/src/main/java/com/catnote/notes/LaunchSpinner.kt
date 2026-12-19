package com.catnote.notes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 应用启动时的圆弧加载动画（应用内自绘）。
 *
 * 系统启动画面（Android 12+ SplashScreen）的图标已换成透明占位，
 * 不再播放旧的应用方形图标动画；进入 Compose 后由这里无缝接一枚同色圆弧加载动画，
 * 显示一小段时间后淡出，露出主界面。
 */
@Composable
internal fun CatNoteLaunchHost(content: @Composable () -> Unit) {
    var showSpinner by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(520)
        showSpinner = false
    }
    Box(Modifier.fillMaxSize()) {
        content()
        AnimatedVisibility(
            visible = showSpinner,
            enter = androidx.compose.animation.EnterTransition.None,
            exit = fadeOut(tween(180)),
        ) {
            LaunchSpinnerOverlay()
        }
    }
}

@Composable
private fun LaunchSpinnerOverlay() {
    val dark = isSystemInDarkTheme()
    // 与 res/values(-night)/colors.xml 里的 catnote_window_background / catnote_splash_spinner 保持一致
    val bg = if (dark) Color(0xFF111111) else Color(0xFFFAFAFA)
    val fg = if (dark) Color(0xFFF2F2F2) else Color(0xFF111111)
    val transition = rememberInfiniteTransition(label = "launchSpinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "launchSpinnerAngle",
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(72.dp)) {
            val strokeWidth = 7.dp.toPx()
            val inset = strokeWidth / 2f
            drawArc(
                color = fg,
                startAngle = angle - 90f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - strokeWidth, size.height - strokeWidth),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
    }
}