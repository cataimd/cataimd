package com.catnote.notes

import android.content.Context
import org.json.JSONObject

/**
 * 每篇笔记各自的显示字号（阅读模式「更多 → 字体」那套，Safari 的「每站点缩放」逻辑）。
 * 存在 catnote 偏好里：{ "<笔记 URI>": 18, ... }，没有记录的笔记用默认小号。
 */
object NoteFontSizes {
    const val SMALL = 14
    const val MEDIUM = 16
    const val LARGE = 18
    const val DEFAULT_SP = SMALL
    const val MIN_SP = 12
    const val MAX_SP = 24

    private const val PREFS = "catnote"
    private const val KEY = "noteFontSizes"

    /** 读到某篇笔记的字号，没有记录或数据坏了就返回默认。 */
    fun get(ctx: Context, uri: String?): Int {
        if (uri.isNullOrBlank()) return DEFAULT_SP
        val v = load(ctx).optInt(uri, 0)
        return if (v in MIN_SP..MAX_SP) v else DEFAULT_SP
    }

    /** 改某篇笔记的字号并立刻持久化。 */
    fun set(ctx: Context, uri: String, sp: Int) {
        if (uri.isBlank()) return
        val value = sp.coerceIn(MIN_SP, MAX_SP)
        val all = load(ctx)
        all.put(uri, value)
        save(ctx, all)
    }

    /** 删除笔记时一起清掉；没有记录什么也不做。 */
    fun remove(ctx: Context, uri: String?) {
        if (uri.isNullOrBlank()) return
        val all = load(ctx)
        if (all.has(uri)) {
            all.remove(uri)
            save(ctx, all)
        }
    }

    private fun save(ctx: Context, all: JSONObject) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, all.toString()).apply()
    }

    private fun load(ctx: Context): JSONObject = runCatching {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
    }.getOrElse { JSONObject() }
}
