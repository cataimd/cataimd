package com.catnote.notes

import androidx.compose.runtime.Composable

/**
 * 启动页只交给 Android 系统启动画面处理；这里不再叠加 Compose 加载动画。
 * 之前额外的启动遮罩会在进入主界面时留下灰色方块残影，现已移除。
 */
@Composable
fun CatNoteLaunchHost(content: @Composable () -> Unit) {
    content()
}

/** 兼容旧调用；不再绘制任何启动图形。 */
@Composable
internal fun LaunchSpinnerOverlay() {
}
