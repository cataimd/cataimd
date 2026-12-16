package com.catnote.notes

import android.content.Context

/**
 * 底部导航栏文字模式：
 * ALL 全部标签带文字，SELECTED 只有选中项带文字，NONE 全部只显示图标。
 * 旧版本只存了「显示/隐藏」布尔值；升级时做一次兼容迁移，新安装默认仅选中显示。
 */
object BottomNavPrefs {
    const val MODE_ALL = 0
    const val MODE_SELECTED = 1
    const val MODE_NONE = 2

    private const val PREFS = "catnote"
    private const val KEY = "bottomNavLabelMode"
    private const val OLD_KEY = "bottomNavShowLabels"

    fun mode(ctx: Context): Int {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(KEY)) {
            return prefs.getInt(KEY, MODE_SELECTED).coerceIn(MODE_ALL, MODE_NONE)
        }
        if (prefs.contains(OLD_KEY)) {
            return if (prefs.getBoolean(OLD_KEY, true)) MODE_ALL else MODE_NONE
        }
        return MODE_SELECTED
    }

    fun setMode(ctx: Context, mode: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(KEY, mode.coerceIn(MODE_ALL, MODE_NONE)).apply()
    }
}
