package com.catnote.notes

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.random.Random

/** 一个「项目」= 一个独立笔记文件夹 + 该项目的应用内数据。 */
data class Project(
    val id: String,
    val name: String,
    val treeUri: String,
    val createdAt: Long,
)

/**
 * 项目管理。
 *
 * 旧版本只有一个 tree_uri；升级后第一次访问时自动把它迁成名为「默认项目」的第一个项目。
 * 旧版本的中转站/回收站/聊天/分类颜色等数据仍沿用原键（default 项目专用），其他项目使用
 * 带项目 id 的目录和 SharedPreferences 键，保证互不串数据。
 */
object ProjectStore {
    const val LEGACY_ID = "default"

    private const val PREFS = "catnote"
    private const val KEY_PROJECTS = "projects"
    private const val KEY_ACTIVE = "active_project_id"
    private const val KEY_READY = "projects_ready"
    private const val KEY_DEFAULT_USED = "default_project_used"
    private const val LEGACY_TREE = "tree_uri"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun readProjects(ctx: Context): List<Project> {
        val raw = sp(ctx).getString(KEY_PROJECTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    val name = o.optString("name")
                    val uri = o.optString("treeUri")
                    if (id.isNotBlank() && uri.isNotBlank()) {
                        add(Project(id, name.ifBlank { "未命名项目" }, uri, o.optLong("createdAt")))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeProjects(ctx: Context, projects: List<Project>) {
        val arr = JSONArray()
        projects.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("treeUri", p.treeUri)
                    .put("createdAt", p.createdAt),
            )
        }
        sp(ctx).edit().putString(KEY_PROJECTS, arr.toString()).apply()
    }

    /** 旧版本单文件夹升级成默认项目；幂等。 */
    fun ensureInitialized(ctx: Context) {
        val prefs = sp(ctx)
        if (prefs.getBoolean(KEY_READY, false)) return
        val projects = readProjects(ctx)
        if (projects.isEmpty()) {
            val legacy = prefs.getString(LEGACY_TREE, null)
            if (!legacy.isNullOrBlank()) {
                val p = Project(LEGACY_ID, "默认项目", legacy, System.currentTimeMillis())
                writeProjects(ctx, listOf(p))
                prefs.edit()
                    .putString(KEY_ACTIVE, p.id)
                    .putBoolean(KEY_DEFAULT_USED, true)
                    .putBoolean(KEY_READY, true)
                    .apply()
                return
            }
        } else {
            val active = prefs.getString(KEY_ACTIVE, null)
            if (projects.none { it.id == active }) {
                prefs.edit().putString(KEY_ACTIVE, projects.first().id).apply()
            }
            if (projects.any { it.id == LEGACY_ID }) {
                prefs.edit().putBoolean(KEY_DEFAULT_USED, true).apply()
            }
        }
        prefs.edit().putBoolean(KEY_READY, true).apply()
    }

    fun list(ctx: Context): List<Project> {
        ensureInitialized(ctx)
        return readProjects(ctx)
    }

    fun activeId(ctx: Context): String? {
        ensureInitialized(ctx)
        val projects = readProjects(ctx)
        if (projects.isEmpty()) return null
        val active = sp(ctx).getString(KEY_ACTIVE, null)
        return if (active != null && projects.any { it.id == active }) active else projects.first().id
    }

    fun active(ctx: Context): Project? {
        val id = activeId(ctx) ?: return null
        return readProjects(ctx).firstOrNull { it.id == id }
    }

    fun activeTreeUri(ctx: Context): String? = active(ctx)?.treeUri

    fun setActive(ctx: Context, id: String): Boolean {
        ensureInitialized(ctx)
        if (readProjects(ctx).none { it.id == id }) return false
        sp(ctx).edit().putString(KEY_ACTIVE, id).apply()
        return true
    }

    fun create(ctx: Context, name: String, treeUri: String): Project {
        ensureInitialized(ctx)
        val projects = readProjects(ctx)
        val id = if (projects.isEmpty() && !sp(ctx).getBoolean(KEY_DEFAULT_USED, false)) {
            sp(ctx).edit().putBoolean(KEY_DEFAULT_USED, true).apply()
            LEGACY_ID
        } else {
            "p_" + System.currentTimeMillis().toString(36) + "_" + Random.nextInt(1000, 10000)
        }
        val p = Project(
            id = id,
            name = name.trim().ifBlank { "未命名项目" },
            treeUri = treeUri,
            createdAt = System.currentTimeMillis(),
        )
        writeProjects(ctx, projects + p)
        sp(ctx).edit().putString(KEY_ACTIVE, p.id).apply()
        return p
    }

    fun rename(ctx: Context, id: String, name: String): Boolean {
        ensureInitialized(ctx)
        val next = name.trim()
        if (next.isBlank()) return false
        val projects = readProjects(ctx)
        if (projects.none { it.id == id }) return false
        writeProjects(ctx, projects.map { if (it.id == id) it.copy(name = next) else it })
        return true
    }

    fun updateTreeUri(ctx: Context, id: String, uri: String): Boolean {
        ensureInitialized(ctx)
        val projects = readProjects(ctx)
        if (projects.none { it.id == id }) return false
        writeProjects(ctx, projects.map { if (it.id == id) it.copy(treeUri = uri) else it })
        val key = if (id == LEGACY_ID) "noteCache" else "noteCache__$id"
        sp(ctx).edit().remove(key).apply()
        if (id == LEGACY_ID) sp(ctx).edit().putString(LEGACY_TREE, uri).apply()
        return true
    }

    /** 当前项目之外，是否已有别的项目在用这个文件夹，或与它存在父子目录重叠。 */
    fun folderUsedByOther(ctx: Context, treeUri: String, excludeId: String?): Project? {
        ensureInitialized(ctx)
        val uri = runCatching { Uri.parse(treeUri) }.getOrNull() ?: return null
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        return readProjects(ctx).firstOrNull { other ->
            if (other.id == excludeId) return@firstOrNull false
            if (other.treeUri == treeUri) return@firstOrNull true
            val otherUri = runCatching { Uri.parse(other.treeUri) }.getOrNull() ?: return@firstOrNull false
            if (otherUri.authority != uri.authority) return@firstOrNull false
            val otherId = runCatching { DocumentsContract.getTreeDocumentId(otherUri) }.getOrNull()
            if (docId == null || otherId == null) return@firstOrNull false
            docId == otherId || docId.startsWith("$otherId/") || otherId.startsWith("$docId/")
        }
    }

    /** 云备份文件名按项目分开，避免项目之间互相覆盖；默认项目继续沿用旧文件名。 */
    fun backupFileName(ctx: Context): String {
        val p = active(ctx)
        if (p == null || p.id == LEGACY_ID) return "catnote-backup.zip"
        return "catnote-${p.id}-backup.zip"
    }

    /** 删除项目记录（不在这里删本地文件/私有数据，调用方先清理）。 */
    fun removeRecord(ctx: Context, id: String) {
        ensureInitialized(ctx)
        val projects = readProjects(ctx)
        val remaining = projects.filterNot { it.id == id }
        writeProjects(ctx, remaining)
        val active = sp(ctx).getString(KEY_ACTIVE, null)
        if (active == id) {
            val next = remaining.firstOrNull()?.id
            if (next == null) sp(ctx).edit().remove(KEY_ACTIVE).apply()
            else sp(ctx).edit().putString(KEY_ACTIVE, next).apply()
        }
    }

    /**
     * 删除项目：清项目内私有数据，再删除本地文件夹。返回本地文件夹是否完整删除。
     * 应用内数据会先清掉；文件夹删除失败时项目记录仍会移除，调用方用返回值提示用户。
     */
    fun deleteProject(ctx: Context, project: Project): Boolean {
        ProjectScope.clearProjectData(ctx, project.id)
        val deleted = deleteTreeFolder(ctx, project.treeUri)
        removeRecord(ctx, project.id)
        if (deleted) {
            runCatching {
                ctx.contentResolver.releasePersistableUriPermission(
                    Uri.parse(project.treeUri),
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        return deleted
    }

    private fun deleteTreeFolder(ctx: Context, treeUri: String): Boolean {
        val uri = runCatching { Uri.parse(treeUri) }.getOrNull() ?: return false
        val dir = runCatching { DocumentFile.fromTreeUri(ctx, uri) }.getOrNull() ?: return true
        return deleteRecursive(dir)
    }

    private fun deleteRecursive(dir: DocumentFile): Boolean = runCatching {
        var ok = true
        for (f in dir.listFiles()) {
            if (f.isDirectory) {
                if (!deleteRecursive(f)) ok = false
            } else {
                if (!f.delete()) ok = false
            }
        }
        dir.delete() && ok
    }.getOrDefault(false)
}

/** 把依赖项目的存储位置按项目分开：默认项目用旧目录/旧键，其他项目用项目 id 后缀。 */
object ProjectScope {
    private const val LEGACY_ID = ProjectStore.LEGACY_ID
    private const val PREFS = "catnote"

    private fun idFor(ctx: Context, projectId: String?): String? =
        projectId ?: ProjectStore.activeId(ctx)

    fun prefKey(ctx: Context, base: String): String = prefKeyFor(ctx, null, base)

    fun prefKeyFor(ctx: Context, projectId: String?, base: String): String {
        val id = idFor(ctx, projectId)
        return if (id == null || id == LEGACY_ID) base else "${base}__$id"
    }

    private fun dirFor(ctx: Context, projectId: String?, name: String): File {
        val id = idFor(ctx, projectId)
        val base = if (id == null || id == LEGACY_ID) File(ctx.filesDir, name)
        else File(File(ctx.filesDir, "projects/$id"), name)
        base.mkdirs()
        return base
    }

    fun dir(ctx: Context, name: String): File = dirFor(ctx, null, name)
    fun dataDirFor(ctx: Context, projectId: String?, name: String): File = dirFor(ctx, projectId, name)

    fun clearProjectData(ctx: Context, projectId: String) {
        listOf("inbox", "trash", "chat", "chat_images", "chat_files", "ai_changes").forEach { name ->
            val d = if (projectId == LEGACY_ID) File(ctx.filesDir, name)
            else File(File(ctx.filesDir, "projects/$projectId"), name)
            runCatching { d.deleteRecursively() }
        }
        runCatching { File(File(ctx.filesDir, "projects"), projectId).deleteRecursively() }
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val keys = listOf(
            "category_order",
            "categoryColors",
            "pinned_notes",
            "expandedCategories",
            "noteCache",
            "ai_scope_all",
            "ai_scope_folders",
            "search_highlight",
        )
        val edit = sp.edit()
        keys.forEach { base ->
            val key = if (projectId == LEGACY_ID) base else "${base}__$projectId"
            edit.remove(key)
        }
        edit.apply()
    }
}
