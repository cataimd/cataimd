package com.catnote.notes

/**
 * 数据备份：把笔记目录（分类文件夹、.md、attachments 附件）打包成 zip，
 * 支持「导出到本地文件」和「上传 / 下载 WebDAV 云盘」两种迁移方式。
 * 只用 Android 自带网络与 zip 能力，不引入第三方 SDK，保持免费、开源、离线优先。
 */

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 单个备份文件大小上限（附件图片占大头），防止低内存机型被一张超大图打崩。 */
private const val MAX_FILE_BYTES = 100L * 1024 * 1024

object BackupRepository {

    /** 把整棵笔记树打包成 zip，写进缓存目录，返回文件；失败返回 null。 */
    fun exportZip(ctx: Context): File? {
        val root = NoteRepository.rootFolder(ctx) ?: return null
        val out = File(ctx.cacheDir, "catnote-backup.zip")
        return try {
            ZipOutputStream(FileOutputStream(out).buffered()).use { zos ->
                zos.setLevel(6)
                writeDir(ctx, root, "", zos)
            }
            out
        } catch (e: Exception) {
            runCatching { out.delete() }
            null
        }
    }

    private fun writeDir(ctx: Context, dir: DocumentFile, prefix: String, zos: ZipOutputStream) {
        for (f in dir.listFiles()) {
            val name = f.name ?: continue
            val rel = if (prefix.isEmpty()) name else "$prefix/$name"
            if (f.isDirectory) {
                writeDir(ctx, f, rel, zos)
            } else {
                zos.putNextEntry(ZipEntry(rel))
                try {
                    ctx.contentResolver.openInputStream(f.uri)?.use { ins -> ins.copyTo(zos) }
                } finally {
                    zos.closeEntry()
                }
            }
        }
    }

    /** 解压 zip 写回笔记目录（同名覆盖、不同名合并），返回写入的文件数。 */
    fun importZip(ctx: Context, file: File): Int {
        val root = NoteRepository.rootFolder(ctx) ?: return 0
        var count = 0
        try {
            ZipInputStream(FileInputStream(file).buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    try {
                        val name = sanitize(entry.name)
                        if (name != null && writeToTree(ctx, root, name, zis)) count++
                    } finally {
                        zis.closeEntry()
                    }
                }
            }
        } catch (e: Exception) {
            // 已写入的部分保留，返回目前进度
        }
        return count
    }

    /** 防 zip 路径穿越，返回清洗后的相对路径；不合法返回 null。 */
    private fun sanitize(name: String): String? {
        if (name.startsWith("/") || name.contains("\\") || name.contains("..")) return null
        val parts = name.split('/').filter { it.isNotBlank() && it != "." }
        return parts.joinToString("/").ifBlank { null }
    }

    private fun writeToTree(ctx: Context, root: DocumentFile, relPath: String, ins: InputStream): Boolean {
        if (relPath.endsWith("/")) return false
        val bytes = try {
            ins.readBytes()
        } catch (e: Exception) {
            return false
        }
        if (bytes.size > MAX_FILE_BYTES) return false
        val parts = relPath.split('/').filter { it.isNotBlank() }
        if (parts.isEmpty()) return false
        var dir = root
        for (i in 0 until parts.size - 1) {
            dir = dir.listFiles().firstOrNull { it.isDirectory && it.name == parts[i] }
                ?: dir.createDirectory(parts[i]) ?: return false
        }
        val name = parts.last()
        // 覆盖同名文件：先删旧的再建新的
        dir.listFiles().firstOrNull { it.name == name }?.let { runCatching { it.delete() } }
        val doc = dir.createFile(guessMime(name), name) ?: return false
        return try {
            ctx.contentResolver.openOutputStream(doc.uri, "w")?.use { it.write(bytes) } != null
        } catch (e: Exception) {
            false
        }
    }

    private fun guessMime(name: String): String = when {
        name.endsWith(".md", ignoreCase = true) -> "text/markdown"
        name.endsWith(".png", ignoreCase = true) -> "image/png"
        name.endsWith(".jpg", ignoreCase = true) || name.endsWith(".jpeg", ignoreCase = true) -> "image/jpeg"
        name.endsWith(".gif", ignoreCase = true) -> "image/gif"
        name.endsWith(".webp", ignoreCase = true) -> "image/webp"
        name.endsWith(".svg", ignoreCase = true) -> "image/svg+xml"
        else -> "application/octet-stream"
    }
}

/** 内置云盘服务预设：地址固定的会自动填好，地址留空的（123 云盘 / TeraCloud / 自定义）需要用户去官网拿专属地址。 */
data class WebDavPreset(
    val id: String,
    val name: String,
    val url: String,
    val note: String,
)

val WEBDAV_PRESETS: List<WebDavPreset> = listOf(
    WebDavPreset("jianguoyun", "坚果云（推荐）", "https://dav.jianguoyun.com/dav/", "免费、国内可用"),
    WebDavPreset("box", "Box", "https://dav.box.com/dav/", "免费 10GB，单文件上限 250MB"),
    WebDavPreset("pcloud", "pCloud（美国区）", "https://webdav.pcloud.com", "免费 10GB"),
    WebDavPreset("yandex", "Yandex Disk", "https://webdav.yandex.com", "免费 10GB，国外"),
    WebDavPreset("cloud123", "123 云盘", "", "需会员，地址在 123 云盘个人中心获取"),
    WebDavPreset("teracloud", "TeraCloud", "", "免费 10GB，地址在 My Page 获取"),
    WebDavPreset("custom", "自定义", "", "自建或其他 WebDAV 服务"),
)

fun webDavPresetById(id: String?): WebDavPreset = WEBDAV_PRESETS.firstOrNull { it.id == id } ?: WEBDAV_PRESETS.first()

/** 极简 WebDAV 客户端：标准协议，坚果云 / Nextcloud / 自建网盘都能用，Basic Auth + PUT/GET。 */
object WebDav {
    private const val BACKUP_NAME = "catnote-backup.zip"

    /** 上传成功返回 null，失败返回可读的错误信息。 */
    fun put(
        base: String,
        user: String,
        pass: String,
        bytes: ByteArray,
        fileName: String = BACKUP_NAME,
    ): String? {
        val url = joinUrl(base, fileName)
        return try {
            val conn = open(url, "PUT", user, pass, bytes.size)
            try {
                conn.outputStream.use { it.write(bytes) }
                val code = conn.responseCode
                if (code in 200..299) null else errorMessage(conn, code)
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            e.message?.take(120) ?: "网络请求失败"
        }
    }

    /** 下载备份，成功返回字节，失败抛异常（调用方用 Result 接）。 */
    fun get(
        base: String,
        user: String,
        pass: String,
        fileName: String = BACKUP_NAME,
    ): Result<ByteArray> = try {
        val url = joinUrl(base, fileName)
        val conn = open(url, "GET", user, pass, -1)
        try {
            val code = conn.responseCode
            if (code in 200..299) {
                Result.success(conn.inputStream.use { it.readBytes() })
            } else {
                Result.failure(java.io.IOException(errorMessage(conn, code)))
            }
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun open(url: String, method: String, user: String, pass: String, bodySize: Int): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = 180_000
            doInput = true
            if (method == "PUT") {
                doOutput = true
                setRequestProperty("Content-Type", "application/zip")
                if (bodySize >= 0) setFixedLengthStreamingMode(bodySize)
            }
            val cred = android.util.Base64.encodeToString(
                "$user:$pass".toByteArray(Charsets.UTF_8),
                android.util.Base64.NO_WRAP,
            )
            setRequestProperty("Authorization", "Basic $cred")
        }
    }

    private fun errorMessage(conn: HttpURLConnection, code: Int): String {
        val body = try {
            conn.errorStream?.bufferedReader()?.use { it.readText() }?.trim()?.take(160).orEmpty()
        } catch (e: Exception) {
            ""
        }
        return when (code) {
            401 -> "用户名或密码不对（401）"
            404 -> "云盘里没找到备份文件（404）"
            405 -> "服务器不支持 WebDAV 上传（405）"
            507 -> "云盘空间不足（507）"
            else -> "请求失败（HTTP $code）${if (body.isBlank()) "" else "：$body"}"
        }
    }

    private fun joinUrl(base: String, name: String): String = base.trimEnd('/') + "/" + name
}
