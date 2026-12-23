package com.catnote.notes

/**
 * 数据层：偏好设置（SharedPreferences）、笔记仓库（基于系统 SAF 读写用户自选目录里的 .md 文件）、
 * 回收站（删掉的笔记先存到应用私有目录，可找回 / 永久删除）、系统分享。
 */


import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** 笔记条目（本地 MD 文件）。 */
data class Note(
    val uri: String,
    val title: String,
    val fileName: String,
    val folder: String,
    val lastModified: Long,
)

/** 思维导图用 Markdown 注释作为首行标记（旧版兼容），正常渲染时不可见。 */
const val MINDMAP_MARKER = "<!--catnote:mindmap-->"
/** 「添加」菜单里插入的思维导图代码块模板。 */
const val MINDMAP_TEMPLATE = "```mindmap\n# 主题\n- 分支一\n  - 子分支 A\n  - 子分支 B\n- 分支二\n```"

/** SharedPreferences 持久化。 */
object Prefs {
    private const val NAME = "catnote"

    private fun sp(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** 当前项目的笔记文件夹；旧单文件夹版本首次访问会自动迁移成一个默认项目。 */
    fun getTreeUri(ctx: Context): String? = ProjectStore.activeTreeUri(ctx)

    /** 新手引导是否看过。首次升级后所有人显示一次；之后可从“关于”里重新打开。 */
    fun isOnboardingSeen(ctx: Context): Boolean = sp(ctx).getBoolean("onboarding_seen_v2", false)
    fun setOnboardingSeen(ctx: Context, v: Boolean) =
        sp(ctx).edit().putBoolean("onboarding_seen_v2", v).apply()

    fun setTreeUri(ctx: Context, uri: String?) {
        if (uri == null) return
        val active = ProjectStore.active(ctx)
        if (active != null) ProjectStore.updateTreeUri(ctx, active.id, uri)
        else ProjectStore.create(ctx, "默认项目", uri)
    }

    fun getImportTreeUri(ctx: Context): String? = sp(ctx).getString("import_tree_uri", null)
    fun setImportTreeUri(ctx: Context, uri: String?) =
        sp(ctx).edit().putString("import_tree_uri", uri).apply()

    fun getAiBaseUrl(ctx: Context): String = sp(ctx).getString("ai_base_url", "") ?: ""
    fun setAiBaseUrl(ctx: Context, v: String) = sp(ctx).edit().putString("ai_base_url", v).apply()

    fun getAiKey(ctx: Context): String = sp(ctx).getString("ai_key", "") ?: ""
    fun setAiKey(ctx: Context, v: String) = sp(ctx).edit().putString("ai_key", v).apply()

    fun getAiProvider(ctx: Context): String? = sp(ctx).getString("ai_provider", null)
    fun setAiProvider(ctx: Context, v: String) = sp(ctx).edit().putString("ai_provider", v).apply()

    private fun pinnedKey(ctx: Context): String = ProjectScope.prefKey(ctx, "pinned_notes")
    fun getPinnedNotes(ctx: Context): Set<String> =
        sp(ctx).getStringSet(pinnedKey(ctx), emptySet()) ?: emptySet()
    fun setPinnedNotes(ctx: Context, v: Set<String>) =
        sp(ctx).edit().putStringSet(pinnedKey(ctx), v).apply()
    fun togglePinned(ctx: Context, uri: String): Boolean {
        val cur = getPinnedNotes(ctx)
        val next = if (uri in cur) cur - uri else cur + uri
        setPinnedNotes(ctx, next)
        return uri in next
    }

    fun getAiModel(ctx: Context): String = sp(ctx).getString("ai_model", "") ?: ""
    fun setAiModel(ctx: Context, v: String) = sp(ctx).edit().putString("ai_model", v).apply()

    /** 用户给 AI 问答追加的自定义提示词；留空表示使用内置默认提示词。 */
    fun getAiCustomPrompt(ctx: Context): String = sp(ctx).getString("ai_custom_prompt", "") ?: ""
    fun setAiCustomPrompt(ctx: Context, v: String) =
        sp(ctx).edit().putString("ai_custom_prompt", v).apply()

    /** 最近一次搜索关键词：点进笔记时用它高亮正文里的匹配位置。 */
    private fun searchHighlightKey(ctx: Context): String = ProjectScope.prefKey(ctx, "search_highlight")
    fun getSearchHighlight(ctx: Context): String? = sp(ctx).getString(searchHighlightKey(ctx), null)
    fun setSearchHighlight(ctx: Context, v: String?) =
        sp(ctx).edit().putString(searchHighlightKey(ctx), v).apply()

    /** AI 自动联网：默认开启；关闭后连“帮我搜一下”也不会联网。 */
    fun isWebSearchEnabled(ctx: Context): Boolean = sp(ctx).getBoolean("ai_web_search_enabled", true)
    fun setWebSearchEnabled(ctx: Context, v: Boolean) =
        sp(ctx).edit().putBoolean("ai_web_search_enabled", v).apply()

    private fun aiScopeAllKey(ctx: Context): String = ProjectScope.prefKey(ctx, "ai_scope_all")
    private fun aiScopeFoldersKey(ctx: Context): String = ProjectScope.prefKey(ctx, "ai_scope_folders")
    fun getAiScopeAll(ctx: Context): Boolean = sp(ctx).getBoolean(aiScopeAllKey(ctx), false)
    fun setAiScopeAll(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(aiScopeAllKey(ctx), v).apply()

    fun getAiScopeFolders(ctx: Context): Set<String> =
        sp(ctx).getStringSet(aiScopeFoldersKey(ctx), emptySet()) ?: emptySet()
    fun setAiScopeFolders(ctx: Context, v: Set<String>) =
        sp(ctx).edit().putStringSet(aiScopeFoldersKey(ctx), v).apply()

    /** 只要求填了 Key：预设服务商的地址/模型都能自动补齐；自定义才需要手填地址。 */
    fun isAiConfigured(ctx: Context): Boolean {
        if (getAiKey(ctx).isBlank()) return false
        val provider = getAiProvider(ctx) ?: inferAiProvider(getAiBaseUrl(ctx))
        return if (provider == "custom") getAiBaseUrl(ctx).isNotBlank() else true
    }

    // ── 云备份（WebDAV）──
    fun getWebDavProvider(ctx: Context): String = sp(ctx).getString("webdav_provider", "jianguoyun") ?: "jianguoyun"
    fun setWebDavProvider(ctx: Context, v: String) = sp(ctx).edit().putString("webdav_provider", v).apply()

    fun getWebDavUrl(ctx: Context): String = sp(ctx).getString("webdav_url", "") ?: ""
    fun setWebDavUrl(ctx: Context, v: String) = sp(ctx).edit().putString("webdav_url", v.trim()).apply()

    fun getWebDavUser(ctx: Context): String = sp(ctx).getString("webdav_user", "") ?: ""
    fun setWebDavUser(ctx: Context, v: String) = sp(ctx).edit().putString("webdav_user", v.trim()).apply()

    fun getWebDavPass(ctx: Context): String = sp(ctx).getString("webdav_pass", "") ?: ""
    fun setWebDavPass(ctx: Context, v: String) = sp(ctx).edit().putString("webdav_pass", v).apply()

    // ── 分类自定义顺序 ──
    private fun categoryOrderKey(ctx: Context): String = ProjectScope.prefKey(ctx, "category_order")

    fun getCategoryOrder(ctx: Context): List<String> {
        val raw = sp(ctx).getString(categoryOrderKey(ctx), null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val name = arr.optString(i)
                    if (name.isNotBlank()) add(name)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun setCategoryOrder(ctx: Context, order: List<String>) {
        sp(ctx).edit().putString(categoryOrderKey(ctx), JSONArray(order).toString()).apply()
    }
}

/** 分类的手动顺序：只有用户移动过分类后才写入偏好；没移动时保持按名称排序。 */
object CategoryOrder {
    fun move(ctx: Context, displayed: List<String>, name: String, delta: Int): Boolean {
        val from = displayed.indexOf(name)
        if (from < 0) return false
        val to = from + delta
        if (to !in displayed.indices) return false
        val next = displayed.toMutableList()
        val moved = next.removeAt(from)
        next.add(to, moved)
        Prefs.setCategoryOrder(ctx, next)
        return true
    }

    fun rename(ctx: Context, oldName: String, newName: String) {
        val order = Prefs.getCategoryOrder(ctx)
        if (oldName in order) {
            Prefs.setCategoryOrder(ctx, order.map { if (it == oldName) newName else it })
        }
    }

    fun remove(ctx: Context, name: String) {
        val order = Prefs.getCategoryOrder(ctx)
        if (name in order) Prefs.setCategoryOrder(ctx, order.filter { it != name })
    }

    /** 新建分类排在最后；已有自定义顺序时直接追加，没有时建立一份当前顺序。 */
    fun appendNew(ctx: Context, name: String) {
        val saved = Prefs.getCategoryOrder(ctx)
        if (saved.isNotEmpty()) {
            if (name !in saved) Prefs.setCategoryOrder(ctx, saved + name)
            return
        }
        val all = NoteRepository.listCategories(ctx)
        if (name in all) {
            Prefs.setCategoryOrder(ctx, all.filter { it != name } + name)
        }
    }
}

/** 基于 SAF（用户自选目录）的本地文件仓库，所有笔记都是 .md。 */
object NoteRepository {

    /** 文件名里不能出现的字符统一换成空格，避免建文件 / 改名直接失败。 */
    private fun safeFileName(title: String): String =
        title.trim().ifBlank { "未命名" }
            .replace(Regex("[/\\\\:*?\"<>|\\n\\r\\t]"), " ")
            .trim()
            .ifBlank { "未命名" }
            .take(80)
    fun rootFolder(ctx: Context): DocumentFile? {
        val uri = Prefs.getTreeUri(ctx) ?: return null
        return try {
            DocumentFile.fromTreeUri(ctx, Uri.parse(uri))
        } catch (e: Exception) {
            null
        }
    }

    fun listNotes(ctx: Context): List<Note> {
        val root = rootFolder(ctx) ?: return emptyList()
        val out = mutableListOf<Note>()
        collect(root, "", out)
        return out.sortedByDescending { it.lastModified }
    }

    private fun collect(dir: DocumentFile, folder: String, out: MutableList<Note>) {
        for (f in dir.listFiles()) {
            when {
                f.isDirectory -> collect(f, if (folder.isEmpty()) f.name.orEmpty() else "$folder/${f.name.orEmpty()}", out)
                f.name?.endsWith(".md", ignoreCase = true) == true -> {
                    val name = f.name!!
                    out.add(
                        Note(
                            uri = f.uri.toString(),
                            title = name.removeSuffix(".md"),
                            fileName = name,
                            folder = folder,
                            lastModified = f.lastModified(),
                        ),
                    )
                }
            }
        }
    }

    fun listCategories(ctx: Context): List<String> {
        val root = rootFolder(ctx) ?: return emptyList()
        val names = root.listFiles().filter { it.isDirectory }.mapNotNull { it.name }
        val order = Prefs.getCategoryOrder(ctx)
        if (order.isEmpty()) return names.sorted()
        val rank = order.withIndex().associate { it.value to it.index }
        return names.sortedWith(compareBy<String>({ rank[it] ?: Int.MAX_VALUE }, { it }))
    }

    /** 单篇笔记文件的最后修改时间，供阅读页「笔记信息」显示。 */
    fun lastModified(ctx: Context, uri: String): Long = try {
        DocumentFile.fromSingleUri(ctx, Uri.parse(uri))?.lastModified() ?: 0L
    } catch (e: Exception) {
        0L
    }

    fun read(ctx: Context, uri: String): String = try {
        ctx.contentResolver.openInputStream(Uri.parse(uri))?.bufferedReader()?.use { it.readText() } ?: ""
    } catch (e: Exception) {
        ""
    }

    fun write(ctx: Context, uri: String, content: String): Boolean {
        val u = Uri.parse(uri)
        // 不同 SAF 提供方对写入模式支持不一样：先试截断写 "wt"，不行再退回 "w" / 默认流
        for (mode in listOf("wt", "w")) {
            try {
                val out = ctx.contentResolver.openOutputStream(u, mode) ?: continue
                out.bufferedWriter().use { it.write(content) }
                return true
            } catch (e: Exception) {
                // 换下一个模式
            }
        }
        return try {
            val out = ctx.contentResolver.openOutputStream(u) ?: return false
            out.bufferedWriter().use { it.write(content) }
            true
        } catch (e: Exception) {
            false
        }
    }

    fun create(ctx: Context, folder: String?, title: String, content: String): Note? {
        val root = rootFolder(ctx) ?: return null
        val dir = if (folder.isNullOrBlank()) root else (findOrCreateFolder(root, folder) ?: root)
        val safe = safeFileName(title) + ".md"
        val doc = dir.createFile("text/markdown", safe) ?: return null
        write(ctx, doc.uri.toString(), content)
        return Note(
            uri = doc.uri.toString(),
            title = safe.removeSuffix(".md"),
            fileName = safe,
            folder = folder.orEmpty(),
            lastModified = System.currentTimeMillis(),
        )
    }

    /**
     * 重命名笔记，成功返回新的 uri，失败返回 null。
     *
     * 关键点：不能在 `DocumentFile.fromSingleUri` 拿到的对象上改——那种对象是只读壳子，
     * renameTo 直接不生效（旧版本就是这么写的，所以改了标题永远「保存失败」）。
     * 必须从授权目录树里找到真正的 DocumentFile（TreeDocumentFile），它才能改名并同步新 uri。
     */
    fun rename(ctx: Context, uri: String, newTitle: String): String? {
        val target = Uri.parse(uri)
        val doc = rootFolder(ctx)?.let { findInTree(it, target) }
            ?: runCatching { DocumentFile.fromSingleUri(ctx, target) }.getOrNull()
            ?: return null
        val safe = safeFileName(newTitle)
        var finalName = "$safe.md"
        // 同目录已有同名文件就加序号，别把别人的笔记覆盖掉
        val parent = runCatching { doc.parentFile }.getOrNull()
        val siblings = parent?.listFiles()?.mapNotNull { it.name }?.toSet().orEmpty()
        if (finalName in siblings && "$finalName" != doc.name) {
            val base = finalName.removeSuffix(".md")
            var i = 1
            while ("$base ($i).md" in siblings) i++
            finalName = "$base ($i).md"
        }
        if (finalName == doc.name) return doc.uri.toString()
        return try {
            if (doc.renameTo(finalName)) doc.uri.toString() else null
        } catch (e: Exception) {
            null
        }
    }

    /** 在授权目录树里按 uri 找到对应的 DocumentFile。 */
    private fun findInTree(dir: DocumentFile, target: Uri): DocumentFile? {
        for (f in dir.listFiles()) {
            if (f.uri == target) return f
            if (f.isDirectory) findInTree(f, target)?.let { return it }
        }
        return null
    }

    fun delete(ctx: Context, uri: String): Boolean = try {
        DocumentFile.fromSingleUri(ctx, Uri.parse(uri))?.delete() ?: false
    } catch (e: Exception) {
        false
    }

    /** 在授权目录树里按 attachments 相对路径删除文件（音频、字幕 sidecar 用）。 */
    fun deleteRelative(ctx: Context, relPath: String): Boolean {
        val root = rootFolder(ctx) ?: return false
        val parts = relPath.split('/').filter { it.isNotBlank() }
        if (parts.isEmpty()) return false
        var dir = root
        for (i in 0 until parts.size - 1) {
            dir = dir.listFiles().firstOrNull { it.isDirectory && it.name == parts[i] } ?: return false
        }
        val file = dir.listFiles().firstOrNull { !it.isDirectory && it.name == parts.last() } ?: return false
        return runCatching { file.delete() }.getOrDefault(false)
    }

    /** 删除前先存进回收站，失败则不动原文件，避免删了找不回。 */
    fun deleteToTrash(ctx: Context, uri: String, title: String, folder: String?): Boolean {
        if (!TrashRepository.add(ctx, title, folder.orEmpty(), read(ctx, uri))) return false
        return delete(ctx, uri)
    }

    /** 在目标分类里创建文件，重名时自动加「 (n)」序号；content 写入失败会清理掉新文件。 */
    fun createDeduped(ctx: Context, folder: String?, fileName: String, content: String): Boolean {
        val root = rootFolder(ctx) ?: return false
        val dir = if (folder.isNullOrBlank()) root
        else findOrCreateFolder(root, folder) ?: return false
        val existing = dir.listFiles().mapNotNull { it.name }.toSet()
        var finalName = fileName.ifBlank { "未命名.md" }
        if (finalName in existing) {
            val base = finalName.removeSuffix(".md")
            var i = 1
            while ("$base ($i).md" in existing) i++
            finalName = "$base ($i).md"
        }
        val doc = dir.createFile("text/markdown", finalName) ?: return false
        if (!write(ctx, doc.uri.toString(), content)) {
            doc.delete()
            return false
        }
        return true
    }

    /** 跨目录移动：读内容 → 目标目录建新文件 → 写回 → 删源文件。 */
    fun move(ctx: Context, uri: String, targetFolder: String?): Boolean {
        val source = try {
            DocumentFile.fromSingleUri(ctx, Uri.parse(uri))
        } catch (e: Exception) {
            null
        } ?: return false
        val name = source.name ?: return false
        if (!createDeduped(ctx, targetFolder, name, read(ctx, uri))) return false
        return try {
            source.delete()
        } catch (e: Exception) {
            false
        }
    }

    /** 只读文件开头一小段，取第一条有效行做列表预览（避免打开整个大文件）。 */
    fun readPreview(ctx: Context, uri: String): String = try {
        ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { ins ->
            val buf = ByteArray(1024)
            val n = ins.read(buf)
            if (n <= 0) return ""
            String(buf, 0, n, Charsets.UTF_8)
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("<!--") && !it.startsWith("```") }
                ?.trimStart('#', ' ')
                ?.trim()
                ?.take(48)
                ?: ""
        } ?: ""
    } catch (e: Exception) {
        ""
    }

    fun createFolder(ctx: Context, name: String): Boolean {
        val root = rootFolder(ctx) ?: return false
        return try {
            root.createDirectory(name.trim()) != null
        } catch (e: Exception) {
            false
        }
    }

    fun deleteFolder(ctx: Context, name: String): Boolean {
        val root = rootFolder(ctx) ?: return false
        val dir = root.listFiles().firstOrNull { it.isDirectory && it.name == name } ?: return false
        return deleteRecursive(dir)
    }

    /** 重命名顶层分类文件夹（目录名变了，笔记的 folder 路径在下次扫描时自动跟着变）。 */
    fun renameFolder(ctx: Context, name: String, newName: String): Boolean {
        val root = rootFolder(ctx) ?: return false
        val target = newName.trim()
        if (target.isEmpty() || target == name) return false
        val dir = root.listFiles().firstOrNull { it.isDirectory && it.name == name } ?: return false
        if (root.listFiles().any { it.isDirectory && it.name == target }) return false
        return try {
            dir.renameTo(target)
        } catch (e: Exception) {
            false
        }
    }

    /** 把外部文件复制到笔记目录的 attachments 子目录，返回相对路径（比如 attachments/a.jpg）。 */
    fun saveAttachment(ctx: Context, folder: String?, sourceUri: Uri, displayName: String): String? {
        val root = rootFolder(ctx) ?: return null
        val dir = if (folder.isNullOrBlank()) root else findOrCreateFolder(root, folder) ?: return null
        val attDir = findOrCreateFolder(dir, "attachments") ?: return null
        val base = displayName.substringBeforeLast('.').ifBlank { "附件" }
        val ext = displayName.substringAfterLast('.', "").let { if (it.isBlank()) "" else ".$it" }
        val existing = attDir.listFiles().mapNotNull { it.name }.toSet()
        var finalName = "$base$ext"
        var i = 1
        while (finalName in existing) {
            finalName = "$base ($i)$ext"
            i++
        }
        val mime = runCatching { ctx.contentResolver.getType(sourceUri) }.getOrNull() ?: "application/octet-stream"
        val doc = attDir.createFile(mime, finalName) ?: return null
        val ok = try {
            ctx.contentResolver.openInputStream(sourceUri)?.use { ins ->
                ctx.contentResolver.openOutputStream(doc.uri, "w")?.use { out -> ins.copyTo(out) }
            } != null
        } catch (e: Exception) {
            false
        }
        if (!ok) {
            runCatching { doc.delete() }
            return null
        }
        val prefix = if (folder.isNullOrBlank()) "" else "$folder/"
        return "${prefix}attachments/$finalName"
    }

    /**
     * 语音笔记专用：把 WAV 和同名字幕 sidecar 一起写进 attachments。
     * 返回（音频相对路径, 字幕相对路径）；任何一步失败都会把已创建的文件删掉。
     */
    fun saveVoiceAttachment(
        ctx: Context,
        folder: String?,
        baseName: String,
        wavBytes: ByteArray,
        metaJson: String,
    ): Pair<String, String>? {
        val root = rootFolder(ctx) ?: return null
        val dir = if (folder.isNullOrBlank()) root else findOrCreateFolder(root, folder) ?: return null
        val attDir = findOrCreateFolder(dir, "attachments") ?: return null
        val base = baseName.ifBlank { "voice" }
        val existing = attDir.listFiles().mapNotNull { it.name }.toSet()
        var finalBase = base
        var i = 1
        while ("$finalBase.wav" in existing || "$finalBase.voice.json" in existing) {
            i++
            finalBase = "$base-$i"
        }
        val audio = attDir.createFile("audio/wav", "$finalBase.wav") ?: return null
        val audioOk = try {
            ctx.contentResolver.openOutputStream(audio.uri, "w")?.use { it.write(wavBytes) } != null
        } catch (e: Exception) {
            false
        }
        if (!audioOk) {
            runCatching { audio.delete() }
            return null
        }
        val sidecar = attDir.createFile("application/json", "$finalBase.voice.json")
        if (sidecar == null) {
            runCatching { audio.delete() }
            return null
        }
        val sidecarOk = try {
            ctx.contentResolver.openOutputStream(sidecar.uri, "w")?.use { it.write(metaJson.toByteArray(Charsets.UTF_8)) } != null
        } catch (e: Exception) {
            false
        }
        if (!sidecarOk) {
            runCatching { audio.delete() }
            runCatching { sidecar.delete() }
            return null
        }
        val prefix = if (folder.isNullOrBlank()) "" else "$folder/"
        return "${prefix}attachments/$finalBase.wav" to "${prefix}attachments/$finalBase.voice.json"
    }

    /** 按相对路径在笔记目录里找文件的 uri（渲染附件 / 打开附件用）。 */
    fun resolvePath(ctx: Context, relPath: String): String? {
        val root = rootFolder(ctx) ?: return null
        val parts = relPath.split('/').filter { it.isNotBlank() }
        if (parts.isEmpty()) return null
        var dir = root
        for (i in 0 until parts.size - 1) {
            dir = dir.listFiles().firstOrNull { it.isDirectory && it.name == parts[i] } ?: return null
        }
        return dir.listFiles().firstOrNull { !it.isDirectory && it.name == parts.last() }?.uri?.toString()
    }

    private fun deleteRecursive(dir: DocumentFile): Boolean {
        for (f in dir.listFiles()) {
            if (f.isDirectory) deleteRecursive(f) else f.delete()
        }
        return dir.delete()
    }

    private fun findOrCreateFolder(root: DocumentFile, name: String): DocumentFile? {
        root.listFiles().firstOrNull { it.isDirectory && it.name == name }?.let { return it }
        return try {
            root.createDirectory(name)
        } catch (e: Exception) {
            null
        }
    }
}

/** 从系统文件选择器导入 Markdown 文件。 */
object ImportRepository {
    fun displayName(ctx: Context, uri: Uri): String =
        DocumentFile.fromSingleUri(ctx, uri)?.name
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "note.md"

    /** 批量导入选中的文件到指定分类（null = 无分类），只收 .md，返回成功篇数。 */
    fun importFiles(ctx: Context, uris: List<Uri>, targetFolder: String?): Int {
        var ok = 0
        for (uri in uris) {
            val name = displayName(ctx, uri)
            if (!name.endsWith(".md", ignoreCase = true)) continue
            val content = NoteRepository.read(ctx, uri.toString())
            if (NoteRepository.createDeduped(ctx, targetFolder, name, content)) ok++
        }
        return ok
    }
}

/** 回收站里的笔记：删除后先落到这里，可以找回或永久删除。 */
data class TrashItem(
    val id: String,
    val title: String,
    val folder: String,
    val deletedAt: Long,
)

/** 应用私有目录里的回收站，正文存成 .md 文件，元信息存 index.json。 */
object TrashRepository {
    private fun dir(ctx: Context): File = ProjectScope.dir(ctx, "trash")

    private fun indexFile(ctx: Context): File = File(dir(ctx), "index.json")

    private fun load(ctx: Context): List<TrashItem> {
        val f = indexFile(ctx)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        TrashItem(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            folder = o.optString("folder"),
                            deletedAt = o.optLong("deletedAt"),
                        ),
                    )
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(ctx: Context, items: List<TrashItem>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("folder", it.folder)
                    .put("deletedAt", it.deletedAt),
            )
        }
        indexFile(ctx).writeText(arr.toString())
    }

    fun list(ctx: Context): List<TrashItem> = load(ctx).sortedByDescending { it.deletedAt }

    fun add(ctx: Context, title: String, folder: String, content: String): Boolean {
        return try {
            val id = "${System.currentTimeMillis()}-${(0..9999).random()}"
            File(dir(ctx), "$id.md").writeText(content)
            save(ctx, load(ctx) + TrashItem(id, title, folder, System.currentTimeMillis()))
            true
        } catch (e: Exception) {
            false
        }
    }

    fun content(ctx: Context, id: String): String =
        try {
            File(dir(ctx), "$id.md").readText()
        } catch (e: Exception) {
            ""
        }

    fun restore(ctx: Context, id: String): Boolean {
        val item = load(ctx).firstOrNull { it.id == id } ?: return false
        val name = item.title.trim().ifBlank { "未命名" } + ".md"
        return if (NoteRepository.createDeduped(ctx, item.folder.ifBlank { null }, name, content(ctx, id))) {
            remove(ctx, id)
            true
        } else {
            false
        }
    }

    fun remove(ctx: Context, id: String) {
        File(dir(ctx), "$id.md").delete()
        save(ctx, load(ctx).filter { it.id != id })
    }

    fun purgeAll(ctx: Context) {
        dir(ctx).listFiles()?.forEach { it.delete() }
    }
}

/** 调系统分享，把笔记以 Markdown 文本发出去（微信、QQ、保存到其他 App 都行）。 */
fun shareMarkdown(ctx: Context, title: String, content: String) {
    val text = if (content.trimStart().startsWith("#")) content else "# $title\n\n$content"
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(android.content.Intent.EXTRA_SUBJECT, title)
        putExtra(android.content.Intent.EXTRA_TEXT, text)
    }
    ctx.startActivity(android.content.Intent.createChooser(intent, "分享笔记"))
}
