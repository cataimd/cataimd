package com.catnote.notes

import android.content.Context
import org.json.JSONObject
import java.io.File

/** AI 写入前留下的可撤销记录：笔记修改、笔记新建、中转站修改/新建。 */
internal data class AiChange(
    val id: String,
    val at: Long,
    val label: String,
    val kind: String, // note_edit / note_create / inbox_edit / inbox_create
    val uri: String = "",
    val title: String = "",
    val folder: String = "",
    val beforeContent: String = "",
    val inboxId: String = "",
    val beforeInboxBody: String = "",
    val restored: Boolean = false,
)

/**
 * AI 改动的本地历史。所有内容都留在用户的项目范围里，不上传；
 * AI 改动后可以在 AI 页的「AI 改动记录」里撤销。
 */
internal object AiChangeStore {
    private fun dir(ctx: Context): File = ProjectScope.dir(ctx, "ai_changes")
    private fun file(ctx: Context, id: String): File = File(dir(ctx), "$id.json")

    fun list(ctx: Context): List<AiChange> =
        dir(ctx).listFiles { f -> f.extension == "json" }.orEmpty()
            .mapNotNull { f -> runCatching { parse(f.readText()) }.getOrNull() }
            .sortedByDescending { it.at }

    fun recordNoteEdit(
        ctx: Context,
        label: String,
        uri: String,
        title: String,
        folder: String,
        before: String,
    ): AiChange? = record(
        ctx,
        AiChange(
            id = newId(),
            at = System.currentTimeMillis(),
            label = label,
            kind = "note_edit",
            uri = uri,
            title = title,
            folder = folder,
            beforeContent = before,
        ),
    )

    fun recordNoteCreated(ctx: Context, label: String, note: Note): AiChange? = record(
        ctx,
        AiChange(
            id = newId(),
            at = System.currentTimeMillis(),
            label = label,
            kind = "note_create",
            uri = note.uri,
            title = note.title,
            folder = note.folder,
        ),
    )

    fun recordInboxEdit(ctx: Context, label: String, before: InboxItem): AiChange? = record(
        ctx,
        AiChange(
            id = newId(),
            at = System.currentTimeMillis(),
            label = label,
            kind = "inbox_edit",
            title = before.title,
            inboxId = before.id,
            beforeInboxBody = before.body,
        ),
    )

    fun recordInboxCreated(ctx: Context, label: String, id: String, title: String): AiChange? = record(
        ctx,
        AiChange(
            id = newId(),
            at = System.currentTimeMillis(),
            label = label,
            kind = "inbox_create",
            title = title,
            inboxId = id,
        ),
    )

    /** 执行撤销。返回是否成功；成功后记录被标成 restored，避免重复撤销。 */
    fun restore(ctx: Context, id: String): Boolean {
        val change = list(ctx).firstOrNull { it.id == id } ?: return false
        if (change.restored) return false
        val ok = when (change.kind) {
            "note_edit" -> NoteRepository.write(ctx, change.uri, change.beforeContent)
            "note_create" -> NoteRepository.deleteToTrash(ctx, change.uri, change.title, change.folder)
            "inbox_edit" -> {
                val item = InboxStore.get(ctx, change.inboxId)
                if (item == null) {
                    false
                } else {
                    item.body = change.beforeInboxBody
                    InboxStore.save(ctx, item)
                    true
                }
            }
            "inbox_create" -> if (InboxStore.get(ctx, change.inboxId) == null) {
                false
            } else {
                InboxStore.delete(ctx, change.inboxId)
                true
            }
            else -> false
        }
        if (ok) record(ctx, change.copy(restored = true))
        return ok
    }

    private fun record(ctx: Context, change: AiChange): AiChange? = runCatching {
        dir(ctx).mkdirs()
        file(ctx, change.id).writeText(toJson(change))
        change
    }.getOrNull()

    private fun newId(): String = System.currentTimeMillis().toString(36) + (1000..9999).random()

    private fun parse(text: String): AiChange {
        val o = JSONObject(text)
        return AiChange(
            id = o.optString("id"),
            at = o.optLong("at"),
            label = o.optString("label"),
            kind = o.optString("kind"),
            uri = o.optString("uri"),
            title = o.optString("title"),
            folder = o.optString("folder"),
            beforeContent = o.optString("beforeContent"),
            inboxId = o.optString("inboxId"),
            beforeInboxBody = o.optString("beforeInboxBody"),
            restored = o.optBoolean("restored"),
        )
    }

    private fun toJson(c: AiChange): String = JSONObject()
        .put("id", c.id)
        .put("at", c.at)
        .put("label", c.label)
        .put("kind", c.kind)
        .put("uri", c.uri)
        .put("title", c.title)
        .put("folder", c.folder)
        .put("beforeContent", c.beforeContent)
        .put("inboxId", c.inboxId)
        .put("beforeInboxBody", c.beforeInboxBody)
        .put("restored", c.restored)
        .toString()
}
