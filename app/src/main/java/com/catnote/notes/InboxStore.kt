package com.catnote.notes

/**
 * 中转站（Inbox）本地存取：还没成型的想法先存这里，不进笔记列表、不进分类层级。
 *
 * 和笔记是两套数据：中转站条目不占笔记位置，不参与分类计数；之后可以手动编辑回写，
 * 或由 AI 整理成正式笔记。转成笔记后只回链笔记 URI，条目保留为「已转笔记」状态。
 * 中转站内容默认不进「全部笔记」、全局搜索、图谱、设定校对、相关笔记，也不进 AI 的「全部笔记」。
 */

import android.content.Context
import org.json.JSONObject
import java.io.File
import kotlin.random.Random

/** 中转站状态：[INBOX_PENDING] 待整理；[INBOX_CONVERTED] 已转成正式笔记。 */
const val INBOX_PENDING = "pending"
const val INBOX_CONVERTED = "converted"

/** 一条中转站草稿。source: "new"（新建页保存）/ "widget"（桌面小组件）/ "adopt"（AI 整理稿）。 */
data class InboxItem(
    val id: String,
    var title: String,
    var body: String,
    var category: String?,
    val createdAt: Long,
    var status: String = INBOX_PENDING,
    var linkedNoteUri: String? = null,
    val source: String = "new",
    var pinned: Boolean = false,
)

/** 中转站本地持久化：每条草稿一个 JSON 文件，存在应用私有目录的 inbox/ 下。 */
object InboxStore {
    private const val DIR = "inbox"

    private fun dir(ctx: Context): File = File(ctx.filesDir, DIR).apply { mkdirs() }
    private fun file(ctx: Context, id: String): File = File(dir(ctx), "$id.json")

    fun newId(): String = System.currentTimeMillis().toString(36) + Random.nextInt(100, 1000)

    fun newItem(
        title: String,
        body: String,
        category: String?,
        source: String = "new",
    ): InboxItem = InboxItem(
        id = newId(),
        title = title.ifBlank { "无标题" },
        body = body,
        category = category,
        createdAt = System.currentTimeMillis(),
        source = source,
    )

    fun list(ctx: Context): List<InboxItem> =
        dir(ctx).listFiles { f -> f.extension == "json" }.orEmpty()
            .mapNotNull { f -> runCatching { parse(f.readText()) }.getOrNull() }
            .sortedWith(compareByDescending<InboxItem> { it.pinned }.thenByDescending { it.createdAt })

    fun get(ctx: Context, id: String): InboxItem? =
        runCatching { parse(file(ctx, id).readText()) }.getOrNull()

    fun save(ctx: Context, item: InboxItem) {
        runCatching { file(ctx, item.id).writeText(toJson(item)) }
    }

    /** 更新标题和正文（编辑页自动保存用）；保留分类 / 置顶 / 状态不变。 */
    fun update(ctx: Context, id: String, title: String, body: String) {
        runCatching {
            val item = get(ctx, id) ?: return@runCatching
            item.title = title.ifBlank { "无标题" }
            item.body = body
            save(ctx, item)
        }
    }

    /** 置顶 / 取消置顶。 */
    fun togglePinned(ctx: Context, id: String) {
        runCatching {
            val item = get(ctx, id) ?: return@runCatching
            item.pinned = !item.pinned
            save(ctx, item)
        }
    }

    /** 删除一条中转站条目（直接删文件，不进笔记回收站）。 */
    fun delete(ctx: Context, id: String) {
        file(ctx, id).delete()
    }

    /** 转成笔记后回链笔记 URI，并标记为已转笔记；不删除原条目。 */
    fun markConverted(ctx: Context, id: String, noteUri: String) {
        runCatching {
            val item = get(ctx, id) ?: return@runCatching
            item.status = INBOX_CONVERTED
            item.linkedNoteUri = noteUri
            save(ctx, item)
        }
    }

    /**
     * 采纳并合并：把 AI 回复并入中转站。
     * - 选 1 条：回复追加到该条目末尾，中间加一行「— AI 建议 —」，原文不动。
     * - 选多条：新建一条「整理稿」条目，开头列出所选各条原文，后面接 AI 整理，原条目保留。
     * 返回新建的条目 id（多条时），或 null（单条并入时）。
     */
    fun adopt(
        ctx: Context,
        ids: List<String>,
        aiReply: String,
    ): String? {
        if (ids.size == 1) {
            val item = get(ctx, ids.first()) ?: return null
            val merged = buildString {
                append(item.body.trimEnd())
                if (isNotBlank()) append("\n\n")
                append("— AI 建议 —\n")
                append(aiReply.trim())
            }
            item.body = merged
            save(ctx, item)
            return null
        }
        // 多条：新建整理稿，开头按创建时间列出各条原文
        val items = ids.mapNotNull { get(ctx, it) }.sortedBy { it.createdAt }
        if (items.isEmpty()) return null
        val body = buildString {
            items.forEachIndexed { i, it ->
                append("## ").append(it.title)
                if (it.body.isNotBlank()) {
                    append("\n").append(it.body.trim())
                }
                if (i != items.lastIndex) append("\n\n")
            }
            append("\n\n— AI 整理 —\n").append(aiReply.trim())
        }
        val draft = newItem("整理稿", body, null, source = "adopt")
        save(ctx, draft)
        return draft.id
    }

    private fun parse(text: String): InboxItem {
        val o = JSONObject(text)
        return InboxItem(
            id = o.optString("id"),
            title = o.optString("title"),
            body = o.optString("body"),
            category = if (o.isNull("category")) null else o.optString("category"),
            createdAt = o.optLong("createdAt"),
            status = o.optString("status", INBOX_PENDING),
            linkedNoteUri = if (o.isNull("linkedNoteUri")) null else o.optString("linkedNoteUri"),
            source = o.optString("source", "new"),
            pinned = o.optBoolean("pinned", false),
        )
    }

    private fun toJson(item: InboxItem): String = JSONObject()
        .put("id", item.id)
        .put("title", item.title)
        .put("body", item.body)
        .put("category", item.category)
        .put("createdAt", item.createdAt)
        .put("status", item.status)
        .put("linkedNoteUri", item.linkedNoteUri)
        .put("source", item.source)
        .put("pinned", item.pinned)
        .toString()
}
