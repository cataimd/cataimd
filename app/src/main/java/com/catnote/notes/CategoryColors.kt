package com.catnote.notes

import android.content.Context
import androidx.compose.ui.graphics.Color
import org.json.JSONObject

/**
 * 分类颜色：存在 SharedPreferences 的 JSON map（分类名 → #RRGGBB），不写进 .md 文件。
 * 只有 6 个低饱和色 + 无颜色；没选颜色的分类保持空心文件夹图标。
 */
object CategoryColors {
    val palette = listOf(
        "#5B8DEF", // 蓝
        "#4DB6AC", // 青
        "#66BB6A", // 绿
        "#F5A623", // 橙
        "#EF5B5B", // 红
        "#8E7CC3", // 紫
    )

    private const val PREFS = "catnote"
    private const val KEY = "categoryColors"

    private fun key(ctx: Context): String = ProjectScope.prefKey(ctx, KEY)

    fun get(ctx: Context, name: String): Color? {
        if (name.isBlank()) return null
        val hex = load(ctx).optString(name, "")
        return parse(hex)
    }

    /** 取分类颜色的原始 #RRGGBB，用于调色板回显选中项。 */
    fun getHex(ctx: Context, name: String): String? {
        if (name.isBlank()) return null
        val hex = load(ctx).optString(name, "")
        return hex.ifBlank { null }
    }

    fun set(ctx: Context, name: String, hex: String?) {
        if (name.isBlank()) return
        val all = load(ctx)
        if (hex.isNullOrBlank()) all.remove(name) else all.put(name, hex)
        save(ctx, all)
    }

    /** 重命名分类时把颜色搬到新名字下。 */
    fun rename(ctx: Context, old: String, new: String) {
        if (old.isBlank()) return
        val all = load(ctx)
        if (all.has(old)) {
            val value = all.optString(old)
            all.remove(old)
            if (new.isNotBlank()) all.put(new, value)
            save(ctx, all)
        }
    }

    /** 删除分类时一起清掉颜色。 */
    fun remove(ctx: Context, name: String) {
        if (name.isBlank()) return
        val all = load(ctx)
        if (all.has(name)) {
            all.remove(name)
            save(ctx, all)
        }
    }

    private fun parse(hex: String): Color? = runCatching {
        if (hex.isBlank()) null else Color(android.graphics.Color.parseColor(hex))
    }.getOrNull()

    private fun save(ctx: Context, all: JSONObject) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(key(ctx), all.toString()).apply()
    }

    private fun load(ctx: Context): JSONObject = runCatching {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key(ctx), null)
        if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
    }.getOrElse { JSONObject() }
}
