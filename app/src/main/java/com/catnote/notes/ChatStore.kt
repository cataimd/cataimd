package com.catnote.notes

/**
 * AI 历史对话的本地存取：每次对话存成一个 JSON 文件（应用私有目录），
 * 按更新时间排序，支持列表读取、单条删除。
 */


import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 消息里附带的一个附件。kind: "image"（图片）/ "file"（文件），path 是应用私有目录里的本地文件。 */
data class ChatAttachment(
    val kind: String,
    val path: String,
    val name: String,
)

/** AI 回答的来源：note = 笔记、web = 联网搜索、file = 上传文件/图片、inbox = 中转站。 */
data class ChatSource(
    val kind: String,
    val title: String,
    val uri: String = "",
    val url: String = "",
    val detail: String = "",
    val used: Boolean = false,
)

/** 一条聊天消息。role: "user" / "assistant"。attachments 是随消息发送的图片 / 文件。 */
data class ChatMessage(
    val role: String,
    val text: String,
    val ts: Long = System.currentTimeMillis(),
    val attachments: List<ChatAttachment> = emptyList(),
    val sources: List<ChatSource> = emptyList(),
    val scopeLabel: String = "",
    val webQuery: String? = null,
)

/** 一段对话：id 即文件名，title 取首条用户提问。 */
data class ChatSession(
    val id: String,
    var title: String,
    var updatedAt: Long,
    val messages: MutableList<ChatMessage>,
)

/** AI 对话的本地持久化：每个对话一个 JSON 文件，存在应用私有目录。 */
object ChatStore {
    private fun dir(ctx: Context): File = ProjectScope.dir(ctx, "chat")
    private fun file(ctx: Context, id: String): File = File(dir(ctx), "$id.json")

    fun newId(): String = System.currentTimeMillis().toString(36) + (100..999).random()

    /** 只用于历史页空状态诊断：磁盘上有几个会话文件（含未替换完成的临时文件）。 */
    fun fileCount(ctx: Context): Int =
        dir(ctx).listFiles { f -> f.extension == "json" || f.name.endsWith(".json.tmp") }
            .orEmpty().size

    fun list(ctx: Context): List<ChatSession> {
        val folder = dir(ctx)
        val byId = LinkedHashMap<String, ChatSession>()
        fun keep(session: ChatSession?) {
            if (session == null || session.id.isBlank()) return
            val old = byId[session.id]
            if (old == null || session.updatedAt >= old.updatedAt) byId[session.id] = session
        }
        // 上次写盘中断时，临时文件可能是唯一完整副本；先读它，正式 .json 更新时间更新时会覆盖
        folder.listFiles { f -> f.name.endsWith(".json.tmp") }.orEmpty().forEach { f ->
            keep(runCatching { parse(f.readText()) }.getOrNull())
        }
        folder.listFiles { f -> f.extension == "json" }.orEmpty().forEach { f ->
            keep(runCatching { parse(f.readText()) }.getOrNull())
        }
        return byId.values.sortedByDescending { it.updatedAt }
    }

    fun save(ctx: Context, s: ChatSession): Boolean =
        runCatching {
            val target = file(ctx, s.id)
            val temp = File(target.parentFile, "${target.name}.tmp")
            val json = toJson(s)
            temp.writeText(json)
            // 先写临时文件再替换，避免写到一半被杀进程时把整段历史截成坏 JSON
            if (!temp.renameTo(target)) {
                target.writeText(json)
                temp.delete()
            }
            true
        }.getOrDefault(false)

    fun delete(ctx: Context, id: String) {
        // 顺手清掉这段对话用到的图片 / 文件，别让私有目录越攒越大
        val target = file(ctx, id)
        val temp = File(target.parentFile, "${target.name}.tmp")
        val session = runCatching { parse(target.readText()) }.getOrNull()
            ?: runCatching { parse(temp.readText()) }.getOrNull()
        session
            ?.messages
            ?.flatMap { it.attachments }
            ?.forEach { a ->
                if (a.kind == "image") ChatImages.delete(a.path) else ChatFiles.delete(a.path)
            }
        target.delete()
        temp.delete()
    }

    /** 清空全部对话：逐条走 delete，连带到私有目录里的图片 / 文件一起清掉。 */
    fun clearAll(ctx: Context) {
        val folder = dir(ctx)
        folder.listFiles { f -> f.extension == "json" }.orEmpty()
            .forEach { f -> delete(ctx, f.nameWithoutExtension) }
        folder.listFiles { f -> f.name.endsWith(".json.tmp") }.orEmpty()
            .forEach { it.delete() }
    }

    private fun parse(text: String): ChatSession {
        val o = JSONObject(text)
        val arr = o.optJSONArray("messages") ?: JSONArray()
        val messages = mutableListOf<ChatMessage>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val atts = m.optJSONArray("attachments")
            val attachments = if (atts != null) {
                buildList {
                    for (k in 0 until atts.length()) {
                        val a = atts.optJSONObject(k) ?: continue
                        add(
                            ChatAttachment(
                                kind = a.optString("kind", "file"),
                                path = a.optString("path"),
                                name = a.optString("name", "附件"),
                            ),
                        )
                    }
                }
            } else {
                // 兼容旧版本只存了图片路径的对话
                val imgs = m.optJSONArray("images")
                buildList {
                    if (imgs != null) for (k in 0 until imgs.length()) {
                        add(ChatAttachment("image", imgs.optString(k), "图片"))
                    }
                }
            }
            val sources = mutableListOf<ChatSource>()
            m.optJSONArray("sources")?.let { sarr ->
                for (k in 0 until sarr.length()) {
                    val so = sarr.optJSONObject(k) ?: continue
                    sources.add(
                        ChatSource(
                            kind = so.optString("kind"),
                            title = so.optString("title"),
                            uri = so.optString("uri"),
                            url = so.optString("url"),
                            detail = so.optString("detail"),
                            used = so.optBoolean("used"),
                        ),
                    )
                }
            }
            messages.add(
                ChatMessage(
                    role = m.optString("role"),
                    text = m.optString("text"),
                    ts = m.optLong("ts"),
                    attachments = attachments,
                    sources = sources,
                    scopeLabel = m.optString("scopeLabel"),
                    webQuery = if (m.has("webQuery")) m.optString("webQuery").takeIf { it.isNotBlank() } else null,
                ),
            )
        }
        return ChatSession(
            id = o.optString("id"),
            title = o.optString("title"),
            updatedAt = o.optLong("updatedAt"),
            messages = messages,
        )
    }

    private fun toJson(s: ChatSession): String {
        val arr = JSONArray()
        s.messages.forEach { m ->
            val o = JSONObject()
                .put("role", m.role)
                .put("text", m.text)
                .put("ts", m.ts)
            if (m.attachments.isNotEmpty()) {
                o.put(
                    "attachments",
                    JSONArray().apply {
                        m.attachments.forEach { a ->
                            put(
                                JSONObject()
                                    .put("kind", a.kind)
                                    .put("path", a.path)
                                    .put("name", a.name),
                            )
                        }
                    },
                )
            }
            if (m.sources.isNotEmpty()) {
                o.put(
                    "sources",
                    JSONArray().apply {
                        m.sources.forEach { source ->
                            put(
                                JSONObject()
                                    .put("kind", source.kind)
                                    .put("title", source.title)
                                    .put("uri", source.uri)
                                    .put("url", source.url)
                                    .put("detail", source.detail)
                                    .put("used", source.used),
                            )
                        }
                    },
                )
            }
            if (m.scopeLabel.isNotBlank()) o.put("scopeLabel", m.scopeLabel)
            if (m.webQuery != null) o.put("webQuery", m.webQuery)
            arr.put(o)
        }
        return JSONObject()
            .put("id", s.id)
            .put("title", s.title)
            .put("updatedAt", s.updatedAt)
            .put("messages", arr)
            .toString()
    }
}
