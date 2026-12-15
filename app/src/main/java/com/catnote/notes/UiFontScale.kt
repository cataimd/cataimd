package com.catnote.notes

import android.content.Context
import androidx.compose.ui.text.TextStyle
import ui.feice.mochi.theme.MochiTextStyles
import ui.feice.mochi.theme.defaultTextStyles

/**
 * 界面字号（设置 › 外观）：小 / 中 / 大三档，只影响界面文字（首页大标题、分类行、列表等），
 * 不影响笔记正文（正文字号走 NoteFontSizes，独立控制）。
 * 存在 catnote 偏好里，值是缩放系数。
 */
object UiFontScale {
    const val SMALL = 0.9f
    const val MEDIUM = 1.0f
    const val LARGE = 1.15f
    const val DEFAULT = MEDIUM

    private const val PREFS = "catnote"
    private const val KEY = "uiFontScale"

    fun get(ctx: Context): Float {
        val v = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY, DEFAULT)
        return if (v in 0.8f..1.3f) v else DEFAULT
    }

    fun set(ctx: Context, scale: Float) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putFloat(KEY, scale.coerceIn(0.8f, 1.3f)).apply()
    }
}

private fun TextStyle.scaled(f: Float): TextStyle = copy(
    fontSize = fontSize * f,
    lineHeight = lineHeight * f,
)

/** 按 [f] 等比缩放整套界面字阶；正文已经自己传 fontSize，不受这里影响。 */
fun MochiTextStyles.scaled(f: Float): MochiTextStyles = if (f == 1f) this else copy(
    displayLarge = displayLarge.scaled(f),
    displayMedium = displayMedium.scaled(f),
    displaySmall = displaySmall.scaled(f),
    headlineLarge = headlineLarge.scaled(f),
    headlineMedium = headlineMedium.scaled(f),
    headlineSmall = headlineSmall.scaled(f),
    titleLarge = titleLarge.scaled(f),
    titleMedium = titleMedium.scaled(f),
    titleSmall = titleSmall.scaled(f),
    bodyLarge = bodyLarge.scaled(f),
    bodyMedium = bodyMedium.scaled(f),
    bodySmall = bodySmall.scaled(f),
    labelLarge = labelLarge.scaled(f),
    labelMedium = labelMedium.scaled(f),
    labelSmall = labelSmall.scaled(f),
    largeTitle = largeTitle.scaled(f),
    navTitle = navTitle.scaled(f),
    body = body.scaled(f),
    subhead = subhead.scaled(f),
    footnote = footnote.scaled(f),
)

/** 缩放后的默认字阶（给 CatNoteApp 的主题用）。 */
fun uiTextStyles(scale: Float): MochiTextStyles = defaultTextStyles().scaled(scale)
