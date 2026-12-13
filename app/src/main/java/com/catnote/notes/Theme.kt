package com.catnote.notes

/**
 * 黑白主题：不用组件库的自动取色（黑种子会偏红），直接手写一套纯灰阶配色，
 * 浅色是白底黑字，深色是黑底白字，保证界面干干净净只有黑白灰。
 */


import androidx.compose.ui.graphics.Color
import ui.feice.mochi.theme.MochiColorScheme

/** 纯黑白配色：浅色为白底黑字，深色为黑底白字，仅危险操作保留红色。 */
fun grayscaleMochiScheme(isDark: Boolean): MochiColorScheme = if (isDark) {
    MochiColorScheme(
        isDark = true,
        primary = Color(0xFFF0F0F0),
        onPrimary = Color(0xFF111111),
        primaryContainer = Color(0xFF3A3A3A),
        onPrimaryContainer = Color(0xFFF0F0F0),
        inversePrimary = Color(0xFF111111),
        secondary = Color(0xFFC6C6C6),
        onSecondary = Color(0xFF111111),
        secondaryContainer = Color(0xFF3A3A3A),
        onSecondaryContainer = Color(0xFFC6C6C6),
        tertiary = Color(0xFFC6C6C6),
        onTertiary = Color(0xFF111111),
        tertiaryContainer = Color(0xFF3A3A3A),
        onTertiaryContainer = Color(0xFFC6C6C6),
        background = Color(0xFF111111),
        onBackground = Color(0xFFE6E6E6),
        surface = Color(0xFF111111),
        onSurface = Color(0xFFE6E6E6),
        surfaceVariant = Color(0xFF2E2E2E),
        onSurfaceVariant = Color(0xFFA8A8A8),
        surfaceTint = Color(0xFFF0F0F0),
        inverseSurface = Color(0xFFE6E6E6),
        inverseOnSurface = Color(0xFF2E2E2E),
        error = Color(0xFFF2B8B5),
        onError = Color(0xFF601410),
        errorContainer = Color(0xFF8C1D18),
        onErrorContainer = Color(0xFFF9DEDC),
        outline = Color(0xFF8E8E8E),
        outlineVariant = Color(0xFF3A3A3A),
        scrim = Color(0xFF000000),
        shadow = Color(0xFF000000),
        surfaceBright = Color(0xFF3A3A3A),
        surfaceDim = Color(0xFF111111),
        surfaceContainerLowest = Color(0xFF0A0A0A),
        surfaceContainerLow = Color(0xFF1A1A1A),
        surfaceContainer = Color(0xFF1E1E1E),
        surfaceContainerHigh = Color(0xFF282828),
        surfaceContainerHighest = Color(0xFF323232),
    )
} else {
    MochiColorScheme(
        isDark = false,
        primary = Color(0xFF101010),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDEDEDE),
        onPrimaryContainer = Color(0xFF101010),
        inversePrimary = Color(0xFFC0C0C0),
        secondary = Color(0xFF404040),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFE4E4E4),
        onSecondaryContainer = Color(0xFF141414),
        tertiary = Color(0xFF404040),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFE4E4E4),
        onTertiaryContainer = Color(0xFF141414),
        background = Color(0xFFFAFAFA),
        onBackground = Color(0xFF101010),
        surface = Color(0xFFFAFAFA),
        onSurface = Color(0xFF101010),
        surfaceVariant = Color(0xFFE8E8E8),
        onSurfaceVariant = Color(0xFF5A5A5A),
        surfaceTint = Color(0xFF101010),
        inverseSurface = Color(0xFF2A2A2A),
        inverseOnSurface = Color(0xFFF0F0F0),
        error = Color(0xFFB3261E),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFF9DEDC),
        onErrorContainer = Color(0xFF410E0B),
        outline = Color(0xFF7A7A7A),
        outlineVariant = Color(0xFFC6C6C6),
        scrim = Color(0xFF000000),
        shadow = Color(0xFF000000),
        surfaceBright = Color(0xFFFAFAFA),
        surfaceDim = Color(0xFFE0E0E0),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF2F2F2),
        surfaceContainer = Color(0xFFECECEC),
        surfaceContainerHigh = Color(0xFFE5E5E5),
        surfaceContainerHighest = Color(0xFFDEDEDE),
    )
}
