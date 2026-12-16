package com.catnote.notes

import android.content.Context

/** 首页布局：tree = 现在的树状图，list = 原来的列表。默认保持树状图。 */
object HomeViewMode {
    private const val PREFS = "catnote"
    private const val KEY = "homeTreeView"

    fun get(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)

    fun set(ctx: Context, tree: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY, tree).apply()
    }
}
