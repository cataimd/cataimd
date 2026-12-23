package com.catnote.notes

/**
 * AI 网络层：兼容 OpenAI 格式的聊天接口（DeepSeek / OpenAI / Kimi / 智谱 / 通义 / 硅基流动都能用），
 * 负责把授权范围内的笔记拼成上下文、发请求、拿回回答。
 */


import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 主流 AI 服务预设：选好服务和模型后只需填 API Key。 */
data class AiProviderPreset(
    val id: String,
    val name: String,
    val baseUrl: String,
    val models: List<String>,
)

val AI_PRESETS: List<AiProviderPreset> = listOf(
    // —— 国内 ——
    AiProviderPreset("deepseek", "DeepSeek（深度求索）", "https://api.deepseek.com/v1",
        listOf("deepseek-chat", "deepseek-reasoner")),
    AiProviderPreset("openai", "OpenAI", "https://api.openai.com/v1",
        listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini", "o4-mini")),
    AiProviderPreset("moonshot", "Kimi（月之暗面）", "https://api.moonshot.cn/v1",
        listOf("moonshot-v1-8k", "moonshot-v1-32k", "moonshot-v1-128k", "moonshot-v1-8k-vision-preview")),
    AiProviderPreset("zhipu", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4",
        listOf("glm-4-flash", "glm-4-plus", "glm-4-air", "glm-4v-flash", "glm-4v-plus")),
    AiProviderPreset("qwen", "通义千问（阿里）", "https://dashscope.aliyuncs.com/compatible-mode/v1",
        listOf("qwen-turbo", "qwen-plus", "qwen-max", "qwen-vl-max", "qwen-vl-plus")),
    AiProviderPreset("siliconflow", "硅基流动 SiliconFlow", "https://api.siliconflow.cn/v1",
        listOf("deepseek-ai/DeepSeek-V3", "deepseek-ai/DeepSeek-R1", "Qwen/Qwen2.5-7B-Instruct", "Qwen/Qwen2.5-VL-72B-Instruct")),
    AiProviderPreset("baichuan", "百川 Baichuan", "https://api.baichuan-ai.com/v1",
        listOf("Baichuan4", "Baichuan3-Turbo", "Baichuan3-Turbo-128k")),
    AiProviderPreset("minimax", "MiniMax（海螺）", "https://api.minimax.chat/v1",
        listOf("MiniMax-Text-01", "abab6.5s-chat")),
    AiProviderPreset("yi", "零一万物 Yi", "https://api.lingyiwanwu.com/v1",
        listOf("yi-large", "yi-medium", "yi-lightning", "yi-vision")),
    AiProviderPreset("spark", "讯飞星火", "https://spark-api-open.xf-yun.com/v1",
        listOf("generalv3.5", "4.0Ultra", "generalv3")),
    AiProviderPreset("hunyuan", "腾讯混元", "https://api.hunyuan.cloud.tencent.com/v1",
        listOf("hunyuan-turbos-latest", "hunyuan-large", "hunyuan-vision")),
    AiProviderPreset("volcano", "火山方舟（豆包）", "https://ark.cn-beijing.volces.com/api/v3",
        listOf("doubao-1-5-pro-32k-250115", "doubao-1-5-lite-32k-250115", "doubao-1-5-vision-pro-32k-250115")),
    AiProviderPreset("stepfun", "阶跃星辰 StepFun", "https://api.stepfun.com/v1",
        listOf("step-1-8k", "step-1-32k", "step-1v-8k")),
    AiProviderPreset("novita-cn", "Novita 国内站", "https://api.novita.vip/v3/openai",
        listOf("deepseek/deepseek-r1", "deepseek/deepseek-v3")),
    // —— 国外 ——
    AiProviderPreset("anthropic", "Anthropic（Claude）", "https://api.anthropic.com/v1",
        listOf("claude-3-5-sonnet-20241022", "claude-3-5-haiku-20241022", "claude-3-7-sonnet-20250219")),
    AiProviderPreset("google", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai",
        listOf("gemini-2.0-flash", "gemini-2.5-pro", "gemini-2.5-flash")),
    AiProviderPreset("groq", "Groq", "https://api.groq.com/openai/v1",
        listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant", "mixtral-8x7b-32768")),
    AiProviderPreset("mistral", "Mistral AI", "https://api.mistral.ai/v1",
        listOf("mistral-large-latest", "mistral-small-latest", "mistral-medium-latest")),
    AiProviderPreset("together", "Together AI", "https://api.together.xyz/v1",
        listOf("meta-llama/Llama-3.3-70B-Instruct-Turbo", "deepseek-ai/DeepSeek-R1", "Qwen/Qwen2.5-72B-Instruct-Turbo")),
    AiProviderPreset("fireworks", "Fireworks AI", "https://api.fireworks.ai/inference/v1",
        listOf("accounts/fireworks/models/llama-v3p1-70b-instruct", "accounts/fireworks/models/deepseek-r1")),
    AiProviderPreset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1",
        listOf("openai/gpt-4o-mini", "anthropic/claude-3.5-sonnet", "deepseek/deepseek-chat")),
    AiProviderPreset("xai", "xAI（Grok）", "https://api.x.ai/v1",
        listOf("grok-3", "grok-3-mini", "grok-2-1212")),
    AiProviderPreset("perplexity", "Perplexity", "https://api.perplexity.ai",
        listOf("sonar", "sonar-pro", "sonar-reasoning")),
    AiProviderPreset("cerebras", "Cerebras", "https://api.cerebras.ai/v1",
        listOf("llama3.1-8b", "llama3.1-70b")),
    AiProviderPreset("deepinfra", "DeepInfra", "https://api.deepinfra.com/v1/openai",
        listOf("meta-llama/Llama-3.3-70B-Instruct", "deepseek-ai/DeepSeek-R1", "Qwen/Qwen2.5-72B-Instruct")),
    AiProviderPreset("hyperbolic", "Hyperbolic", "https://api.hyperbolic.xyz/v1",
        listOf("meta-llama/Llama-3.3-70B-Instruct", "deepseek-ai/DeepSeek-V3")),
    AiProviderPreset("novita", "Novita AI", "https://api.novita.ai/v3/openai",
        listOf("deepseek/deepseek-r1", "deepseek/deepseek-v3", "meta-llama/llama-3.3-70b-instruct")),
    AiProviderPreset("nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1",
        listOf("meta/llama-3.3-70b-instruct", "deepseek-ai/deepseek-r1")),
    AiProviderPreset("cloudflare", "Cloudflare Workers AI", "https://api.cloudflare.com/client/v4/accounts/YOUR_ACCOUNT/ai/v1",
        listOf("@cf/meta/llama-3.3-70b-instruct", "@cf/deepseek-ai/deepseek-r1-distill-qwen-32b")),
    AiProviderPreset("custom", "自定义", "", emptyList()),
)

fun aiPresetById(id: String?): AiProviderPreset = AI_PRESETS.firstOrNull { it.id == id } ?: AI_PRESETS.first()

/** 老用户迁移：根据已填的接口地址猜服务商；猜不到且地址为空时默认 DeepSeek。 */
fun inferAiProvider(baseUrl: String): String {
    val b = baseUrl.trim().lowercase()
    if (b.isBlank()) return "deepseek"
    return AI_PRESETS.firstOrNull { it.id != "custom" && it.baseUrl.lowercase().contains(b.trimEnd('/')) }
        ?.id
        ?: AI_PRESETS.firstOrNull { p -> p.id != "custom" && b.contains(p.id) }?.id
        ?: "custom"
}

/** 粗略判断模型能不能看图：命中常见视觉模型命名特征就算支持。 */
fun modelSupportsVision(model: String): Boolean {
    val m = model.lowercase()
    val hints = listOf("gpt-4o", "gpt-4.1", "-vl", "vl-", "vision", "4v", "omni", "qwen2.5-vl", "glm-4.5v")
    return hints.any { m.contains(it) }
}

/** 一张待发送的图片（已压缩、已转 base64）。 */
data class AiImage(val mime: String, val base64: String)

/** 兼容 OpenAI Chat Completions 协议的极简 AI 客户端。 */
object AiClient {

    data class Config(val baseUrl: String, val apiKey: String, val model: String)

    suspend fun chat(
        config: Config,
        system: String,
        user: String,
        images: List<AiImage> = emptyList(),
    ): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val conn = URL(endpoint(config.baseUrl)).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 30_000
                conn.readTimeout = 180_000
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Authorization", "Bearer ${clean(config.apiKey)}")
                // 搜索后再发 AI 请求时，服务端可能已经回收长连接；复用旧连接会报 Software caused connection abort
                conn.setRequestProperty("Connection", "close")

                // 纯文本走字符串 content；带图时按 OpenAI 多模态格式拼 content 数组
                val userMessage = JSONObject().put("role", "user")
                if (images.isEmpty()) {
                    userMessage.put("content", user)
                } else {
                    val parts = JSONArray()
                        .put(JSONObject().put("type", "text").put("text", user))
                    images.forEach { img ->
                        parts.put(
                            JSONObject()
                                .put("type", "image_url")
                                .put(
                                    "image_url",
                                    JSONObject().put("url", "data:${img.mime};base64,${img.base64}"),
                                ),
                        )
                    }
                    userMessage.put("content", parts)
                }

                val body = JSONObject()
                    .put("model", clean(config.model))
                    .put("stream", false)
                    .put(
                        "messages",
                        JSONArray()
                            .put(JSONObject().put("role", "system").put("content", system))
                            .put(userMessage),
                    )
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                if (code in 200..299) {
                    val content = JSONObject(text)
                        .getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .optString("content")
                    Result.success(content.ifBlank { "（模型没有返回内容）" })
                } else {
                    Result.failure(Exception("HTTP $code: ${errorSummary(text)}"))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    /** 网络连接被服务端中途断开时重试一次；HTTP 业务错误不重试。 */
    suspend fun chatRetry(
        config: Config,
        system: String,
        user: String,
        images: List<AiImage> = emptyList(),
    ): Result<String> {
        val first = chat(config, system, user, images)
        if (first.isSuccess || first.exceptionOrNull() !is IOException) return first
        delay(350)
        return chat(config, system, user, images)
    }

    /** 去掉所有空白（含全角空格、换行）：手输或粘贴地址/Key 时混进的空格会让主机名直接非法。 */
    fun clean(s: String): String = s.replace(Regex("[\\s　]+"), "")

    /** 按当前设置拼出可用的连接配置：预设服务商强制用预设地址，模型不属于当前预设则回退第一个。 */
    fun currentConfig(context: Context): Config {
        val provider = Prefs.getAiProvider(context) ?: inferAiProvider(Prefs.getAiBaseUrl(context))
        val preset = aiPresetById(provider)
        val baseUrl = if (provider == "custom") Prefs.getAiBaseUrl(context) else preset.baseUrl
        val storedModel = Prefs.getAiModel(context)
        val model = when {
            provider == "custom" -> storedModel
            storedModel in preset.models -> storedModel
            else -> preset.models.firstOrNull().orEmpty()
        }
        return Config(baseUrl, Prefs.getAiKey(context), model)
    }

    private fun endpoint(base: String): String {
        val b = clean(base).trimEnd('/')
        return when {
            b.endsWith("/chat/completions") -> b
            b.endsWith("/v1") -> "$b/chat/completions"
            else -> "$b/chat/completions"
        }
    }

    /** 从服务商拉取可用模型列表（GET /models，OpenAI 兼容）；没配 Key、地址不支持或失败返回 null。 */
    suspend fun listModels(baseUrl: String, apiKey: String): List<String>? =
        withContext(Dispatchers.IO) {
            try {
                val b = clean(baseUrl).trimEnd('/')
                if (b.isBlank() || clean(apiKey).isBlank()) return@withContext null
                val url = if (b.endsWith("/models")) b else "$b/models"
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("Authorization", "Bearer ${clean(apiKey)}")
                conn.setRequestProperty("Connection", "close")
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                if (code !in 200..299) return@withContext null
                val data = JSONObject(text).optJSONArray("data") ?: return@withContext null
                (0 until data.length()).mapNotNull { i ->
                    data.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() }
                }.sorted()
            } catch (e: Exception) {
                null
            }
        }

    private fun errorSummary(text: String): String = try {
        JSONObject(text).getJSONObject("error").optString("message")
            .takeIf { it.isNotBlank() } ?: text.take(300)
    } catch (e: Exception) {
        text.take(300)
    }

    /**
     * 拼上下文：先给一份完整「笔记目录」（所有笔记的名称和分类），再逐篇给正文。
     *
     * 之前只把「## 标题 + 正文」一篇篇往后堆，超过字数上限就直接中断，后面的笔记连名字都传不进去，
     * 模型自然只知道前排几篇的内容、说不出别的笔记叫什么。现在目录永远完整，正文按篇平分预算。
     */
    fun buildContext(notes: List<AiNote>, maxChars: Int = 10_000): String {
        if (notes.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("【笔记目录】共 ").append(notes.size)
            .append(" 篇，以下名称就是本次授权范围里的全部笔记：\n")
        notes.forEachIndexed { i, n ->
            sb.append(i + 1).append(". ").append(n.title.ifBlank { "未命名" })
            if (n.folder.isNotBlank()) sb.append("（分类：").append(n.folder).append("）")
            sb.append('\n')
        }
        sb.append("\n【笔记正文】\n\n")
        val budget = (maxChars - sb.length).coerceAtLeast(1500)
        // 每篇平分剩余预算，单篇最少 600 字最多 5000 字，避免一篇大笔记吃光全部额度
        val per = (budget / notes.size).coerceIn(600, 5000)
        for (n in notes) {
            val title = n.title.ifBlank { "未命名" }
            val body = n.content.trim()
            sb.append("## ").append(title)
            if (n.folder.isNotBlank()) sb.append("（分类：").append(n.folder).append("）")
            sb.append("\n")
            sb.append(body.take(per))
            if (body.length > per) sb.append("\n…（本篇正文过长，已截断）")
            sb.append("\n\n")
        }
        return sb.toString()
    }
}

/** 送进模型的笔记：名称 + 分类 + 正文 + 来源 URI（用于回答里的可点击引用）。 */
data class AiNote(
    val title: String,
    val folder: String,
    val content: String,
    val uri: String = "",
)

/** 聊天图片：从相册选图 → 压缩成最长边 1280 的 JPEG 存进应用私有目录，发送时再转 base64。 */
object ChatImages {
    private const val MAX_SIDE = 1280
    private const val QUALITY = 85

    private fun dir(ctx: Context): File = ProjectScope.dir(ctx, "chat_images")

    /** 保存一张选中的图片，返回本地路径；失败返回 null。压缩 + 按 EXIF 方向转正。 */
    fun save(ctx: Context, uri: Uri): String? = try {
        val raw = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            ?: return null
        val rotated = rotateByExif(ctx, uri, raw)
        val scaled = scaleDown(rotated)
        val f = File(dir(ctx), "img_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        FileOutputStream(f).use { scaled.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        if (scaled !== raw) raw.recycle()
        if (scaled !== rotated) rotated.recycle()
        scaled.recycle()
        f.absolutePath
    } catch (e: Exception) {
        null
    }

    private fun rotateByExif(ctx: Context, uri: Uri, src: Bitmap): Bitmap = try {
        val orientation = ctx.contentResolver.openInputStream(uri)?.use {
            android.media.ExifInterface(it).getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL,
            )
        } ?: android.media.ExifInterface.ORIENTATION_NORMAL
        val degrees = when (orientation) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) src else {
            val m = Matrix().apply { postRotate(degrees) }
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        }
    } catch (e: Exception) {
        src
    }

    private fun scaleDown(src: Bitmap): Bitmap {
        val max = maxOf(src.width, src.height)
        if (max <= MAX_SIDE) return src
        val ratio = MAX_SIDE.toFloat() / max
        return Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).toInt().coerceAtLeast(1),
            (src.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }

    /** 读本地图片转成接口要的 base64；文件没了就跳过。 */
    fun encode(path: String): AiImage? = try {
        val bytes = File(path).readBytes()
        if (bytes.isEmpty()) null
        else AiImage("image/jpeg", Base64.encodeToString(bytes, Base64.NO_WRAP))
    } catch (e: Exception) {
        null
    }

    fun delete(path: String) {
        runCatching { File(path).delete() }
    }
}

/** 聊天文件：从系统文件选择器把文件复制进应用私有目录，发送时读取其中的文本内容。
 * 二进制文件（图片、视频、压缩包等）读不出文字，只能作为文件名提示传给模型，读不到正文。
 */
object ChatFiles {
    private const val MAX_TEXT = 12_000

    private fun dir(ctx: Context): File = ProjectScope.dir(ctx, "chat_files")

    private fun displayName(ctx: Context, uri: Uri): String =
        runCatching {
            ctx.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "文件"

    /** 复制选中文件到私有目录，返回本地路径；失败返回 null。 */
    fun save(ctx: Context, uri: Uri): Pair<String, String>? = try {
        val name = displayName(ctx, uri)
        val f = File(dir(ctx), "file_${System.currentTimeMillis()}_${(100..999).random()}")
        ctx.contentResolver.openInputStream(uri)?.use { ins ->
            FileOutputStream(f).use { out -> ins.copyTo(out) }
        } ?: return null
        f.absolutePath to name
    } catch (e: Exception) {
        null
    }

    /** 读取文件的文本内容（限制长度）；读不出文字返回空串。 */
    fun text(path: String): String = try {
        val bytes = File(path).readBytes()
        // 前 8000 字节里混进太多控制字符就当成二进制，不硬读
        val sample = bytes.copyOfRange(0, minOf(8000, bytes.size))
        val bad = sample.count { b -> b.toInt() in 0..8 || b.toInt() in 14..31 }
        if (bad > sample.size / 20) return ""
        String(bytes, Charsets.UTF_8).take(MAX_TEXT)
    } catch (e: Exception) {
        ""
    }

    fun delete(path: String) {
        runCatching { File(path).delete() }
    }
}

/** 一条联网搜索结果。 */
data class WebResult(val title: String, val url: String, val snippet: String)

/** AI 自己决定是否联网、搜什么之后得到的搜索计划。 */
data class WebSearchPlan(val queries: List<String>)

/** 明确的联网指令词。 */
private val WEB_TRIGGERS = listOf(
    "联网搜索", "联网搜", "联网查", "联网回答",
    "上网搜", "上网查",
    "网上搜", "网上查", "网络上搜",
    "在线搜索", "在线搜",
    "网络搜索",
    "搜索一下", "搜一下", "搜搜",
    "帮我搜", "帮我搜索",
    "帮我查一下", "帮我查一查", "帮我查查", "帮我查",
    "查一下", "查一查", "查查",
    "百度一下", "谷歌一下",
)

/** 用户明确要求搜索 / 查资料；命中时用清洗后的短查询直接搜索，不再额外请 AI 规划。 */
fun asksWebSearch(q: String): Boolean = WEB_TRIGGERS.any { q.contains(it) }

private val SEARCH_QUERY_PREFIXES = listOf(
    "帮我上网搜一下", "帮我上网搜", "帮我上网查一下", "帮我上网查",
    "帮我联网搜索一下", "帮我联网搜一下", "帮我联网搜",
    "帮我搜索一下", "帮我搜一下", "帮我查一下", "帮我找一下",
    "帮我搜索", "帮我搜", "帮我查", "帮我找",
    "请帮我上网搜一下", "请帮我上网搜", "请帮我搜一下", "请帮我查一下",
    "请帮我", "请你帮我", "麻烦你帮我", "麻烦你", "麻烦帮我",
    "可以帮我", "能不能帮我", "能不能",
    "上网搜索一下", "上网搜索", "上网搜一下", "上网搜", "上网查一下", "上网查",
    "联网搜索一下", "联网搜索", "联网搜一下", "联网搜", "联网查一下", "联网查",
    "网上搜一下", "网上搜", "网上查一下", "网上查", "网络上搜",
    "在线搜索", "在线搜",
    "搜索一下", "搜一下", "搜一搜", "搜搜", "搜下", "一搜", "查一下", "查一查", "查查", "查下", "一查", "找一下", "找找",
    "请问一下", "请问", "问一下", "问下", "问一问", "问问",
    "我想问一下", "我想问", "我想知道", "我想了解一下", "我想了解", "了解一下",
    "你知道", "能告诉我", "告诉我", "介绍一下", "解释一下", "说一下", "说说",
    "请你", "帮我",
).sortedByDescending { it.length }

private val SEARCH_QUERY_SUFFIXES = listOf(
    "帮我上网搜一下", "帮我上网搜", "帮我上网查一下", "帮我上网查",
    "帮我搜一下", "帮我搜索一下", "帮我查一下", "帮我找一下",
    "上网搜一下", "上网搜索一下", "上网搜", "上网查一下",
    "联网搜一下", "联网搜索一下", "联网搜索", "联网搜",
    "网上搜一下", "网上搜", "网上查一下", "网上查",
    "搜索一下", "搜一下", "搜一搜", "搜下", "一搜", "查一下", "查一查", "查查", "查下", "一查", "找一下", "找找",
    "谢谢", "谢谢啦", "感谢", "麻烦了", "麻烦了", "可以吗", "好吗", "行吗", "行不行", "好不好",
    "一下",
).sortedByDescending { it.length }

private fun String.trimSearchPunctuation(): String =
    trim { it.isWhitespace() || it in "，,。.!！?？:：、；;（）()【】[]《》“”" }

/**
 * 把「问一下新西兰的历史上网搜一下」这类整句话收拾成搜索引擎能用的短查询。
 * 必应 RSS 对自然语言整句会按第一个词/字去搜，不能把用户的整句话原样丢过去。
 */
internal fun cleanSearchQuery(raw: String): String? {
    var s = raw.trimSearchPunctuation()
    if (s.isBlank()) return null
    var changed = true
    while (changed && s.isNotEmpty()) {
        changed = false
        for (prefix in SEARCH_QUERY_PREFIXES) {
            if (s.startsWith(prefix)) {
                s = s.removePrefix(prefix).trimSearchPunctuation()
                changed = true
                break
            }
        }
    }
    changed = true
    while (changed && s.isNotEmpty()) {
        changed = false
        for (suffix in SEARCH_QUERY_SUFFIXES) {
            if (s.endsWith(suffix)) {
                s = s.removeSuffix(suffix).trimSearchPunctuation()
                changed = true
                break
            }
        }
    }
    return s.takeIf { it.isNotBlank() }
}

private val WEB_SEARCH_PLANNER_SYSTEM = """
你是 cataimd 的联网搜索规划器。只决定是否需要联网、应该搜什么，不回答用户。
需要联网：
1. 用户明确说“搜索 / 查一下 / 联网 / 帮我找资料”等；
2. 问题涉及现实世界、最新消息、实时数据、人物 / 机构 / 产品 / 作品 / 事件，或需要外部信息核实；
3. 笔记上下文不足，或用户想了解笔记之外的内容；如果问题在讨论虚构设定，
   但需要对照现实中的法律、政策、新闻、产品、人物、事件或任何最新事实，也要联网核实；
4. 用户要求“多搜一些 / 大范围搜索 / 多找几个角度”。
不需要联网：纯闲聊、常识问答、算术、翻译 / 改写 / 润色 / 总结用户已有文字、只基于给定笔记的整理。
需要联网时：
- 生成 1–4 条互补的搜索词，保留核心实体、时间、地点等限定信息；
- 每条搜索词保持短查询（约 2–30 个字），去掉“问一下 / 帮我搜一下 / 上网搜一下”等口语指令，不要把用户整句原样当搜索词；
- 可以从不同角度、同义词、官方来源、关联主题拆成多条，允许大范围搜索笔记之外的公开信息；
- 不要只取用户原话的第一个字或一个单字；
- 用户明确要求联网时必须 search=true；用户说“多搜一些 / 大范围”时尽量给 3–4 条。
只输出严格的 JSON（不要 Markdown 代码块、不要解释）：
{"search":true,"queries":["搜索词1","搜索词2"]}
不搜索时输出：
{"search":false,"queries":[]}
""".trimIndent()

/**
 * 让 AI 自己判断这次是否需要联网，以及要搜哪些词。
 * 失败时返回 failure，由调用方回退到旧规则；成功但 queries 为空表示 AI 判断不需要搜索。
 */
internal suspend fun planWebSearch(
    config: AiClient.Config,
    question: String,
    context: String,
    hasAttachments: Boolean,
    customPrompt: String = "",
): Result<WebSearchPlan> {
    val q = question.trim()
    if (q.isBlank()) return Result.success(WebSearchPlan(emptyList()))
    val plannerUser = buildString {
        if (context.isNotBlank()) {
            append("【笔记上下文（节选，用来判断笔记是否已经能回答）】\n")
            append(context.take(6000))
            append("\n\n")
        }
        if (hasAttachments) append("【附件】用户本次附带了图片或文件。\n\n")
        if (customPrompt.isNotBlank()) {
            append("【用户自定义要求】\n")
            append(customPrompt.take(1000))
            append("\n\n")
        }
        append("【用户最新问题】\n").append(q)
    }
    return AiClient.chatRetry(config, WEB_SEARCH_PLANNER_SYSTEM, plannerUser).mapCatching { text ->
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) error("联网规划没有返回 JSON")
        val obj = JSONObject(text.substring(start, end + 1))
        if (!obj.optBoolean("search", false)) {
            WebSearchPlan(emptyList())
        } else {
            val arr = obj.optJSONArray("queries")
            val minLength = if (q.length <= 1) 1 else 2
            val queries = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val raw = arr.optString(i).trim()
                        val query = cleanSearchQuery(raw)
                        if (query != null && query.length >= minLength && query !in this) add(query)
                    }
                }
            }.take(4)
            WebSearchPlan(queries.ifEmpty { listOf(cleanSearchQuery(q) ?: q) })
        }
    }
}

/** 极简网页搜索：必应 → 必应网页版 → 360，轮着试，返回标题 / 链接 / 摘要，最多 8 条。 */
object WebSearch {

    /** 记录最后一次实际用上的来源，调试用。 */
    @Volatile
    var lastSource: String = ""
        private set

    /** 记录最后一次尝试各来源的结果，调试用。 */
    @Volatile
    var lastDebug: String = ""
        private set

    suspend fun search(query: String): List<WebResult> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val log = StringBuilder()
        // 国内手机网络访问必应时某个入口可能超时/被拦，两个入口轮着试
        val rssUrls = listOf(
            "https://cn.bing.com/search?q=$q&format=rss&count=8",
            "https://www.bing.com/search?q=$q&format=rss&count=8",
        )
        for (url in rssUrls) {
            val r = fetchRss(url)
            log.append(if (r.isNotEmpty()) "RSS✓${r.size} " else "RSS✗ ")
            if (r.isNotEmpty()) {
                lastSource = if (url.contains("cn.bing")) "必应RSS" else "必应RSS"
                lastDebug = log.toString()
                return@withContext r
            }
        }
        // RSS 拿不到就退回网页版解析
        val html = searchBingHtml(query.trim())
        log.append(if (html.isNotEmpty()) "必应网页✓${html.size} " else "必应网页✗ ")
        if (html.isNotEmpty()) {
            lastSource = "必应网页"
            lastDebug = log.toString()
            return@withContext html
        }
        // 必应都失败再试 360（国内稳定，摘要质量也够 AI 用）
        val s360 = search360(query.trim())
        log.append(if (s360.isNotEmpty()) "360✓${s360.size} " else "360✗ ")
        if (s360.isNotEmpty()) {
            lastSource = "360"
            lastDebug = log.toString()
            return@withContext s360
        }
        lastSource = ""
        lastDebug = log.toString() + "全部失败"
        emptyList()
    }

    /**
     * 并行执行 AI 给出的多条搜索词，按 URL 去重，合并后限制总条数。
     * 任何一条查询失败都不会影响其他查询。
     */
    suspend fun searchMany(queries: List<String>, maxResults: Int = 16): List<WebResult> {
        val cleanQueries = queries.map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(4)
        if (cleanQueries.isEmpty()) return emptyList()
        val batches = coroutineScope {
            cleanQueries.map { query -> async { search(query) } }.awaitAll()
        }
        val seen = HashSet<String>()
        val out = ArrayList<WebResult>()
        for (batch in batches) {
            for (result in batch) {
                val key = result.url.trim().ifBlank {
                    "${result.title.trim()}|${result.snippet.trim()}"
                }
                if (key.isBlank() || !seen.add(key)) continue
                out += result
                if (out.size >= maxResults) return out
            }
        }
        return out
    }

    private fun searchBingHtml(query: String): List<WebResult> {
        val q = URLEncoder.encode(query, "UTF-8")
        return searchBingHtmlOnce("https://www.bing.com/search?q=$q&count=8&mkt=zh-CN")
    }

    private fun searchBingHtmlOnce(url: String): List<WebResult> = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.requestMethod = "GET"
        conn.connectTimeout = 6_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("Connection", "close")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36")
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
        val code = conn.responseCode
        if (code in 300..399) {
            val loc = conn.getHeaderField("Location")
            if (!loc.isNullOrBlank()) {
                val base = URL(url)
                searchBingHtmlOnce(URL(base, loc).toString())
            } else emptyList()
        } else if (code !in 200..299) {
            emptyList()
        } else {
            parseBingHtml(conn.inputStream.bufferedReader().use { it.readText() })
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun search360(query: String): List<WebResult> {
        val q = URLEncoder.encode(query, "UTF-8")
        return search360Once("https://www.so.com/s?q=$q")
    }

    private fun search360Once(url: String): List<WebResult> = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.requestMethod = "GET"
        conn.connectTimeout = 6_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("Connection", "close")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36")
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
        val code = conn.responseCode
        if (code in 300..399) {
            val loc = conn.getHeaderField("Location")
            if (!loc.isNullOrBlank()) {
                val base = URL(url)
                search360Once(URL(base, loc).toString())
            } else emptyList()
        } else if (code !in 200..299) {
            emptyList()
        } else {
            parse360(conn.inputStream.bufferedReader().use { it.readText() })
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun parse360(html: String): List<WebResult> {
        val out = mutableListOf<WebResult>()
        val itemRe = Regex("<li[^>]*class=\"[^\"]*res-list[^\"]*\"[^>]*>.*?</li>", RegexOption.DOT_MATCHES_ALL)
        for (m in itemRe.findAll(html)) {
            val block = m.value
            val a = Regex("<h3[^>]*>.*?<a[^>]*href=\"(.*?)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
                .find(block)
            val link = a?.groupValues?.get(1)?.let { decode(it) }.orEmpty().trim()
            val title = a?.groupValues?.get(2)?.let { stripHtml(decode(it)) }.orEmpty().trim()
            val desc = Regex("<p[^>]*class=\"[^\"]*res-desc[^\"]*\"[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
                .find(block)?.groupValues?.get(1)?.let { stripHtml(decode(it)) }.orEmpty().trim().take(300)
            if (title.isBlank() && desc.isBlank()) continue
            out.add(WebResult(title, link, desc))
            if (out.size >= 8) break
        }
        return out
    }

    private fun parseBingHtml(html: String): List<WebResult> {
        val out = mutableListOf<WebResult>()
        val itemRe = Regex("<li[^>]*class=\"b_algo\"[^>]*>.*?</li>", RegexOption.DOT_MATCHES_ALL)
        for (m in itemRe.findAll(html)) {
            val block = m.value
            val title = Regex("<h2[^>]*>.*?<a[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
                .find(block)?.groupValues?.get(1)?.let { stripHtml(decode(it)) }.orEmpty().trim()
            val link = Regex("<h2[^>]*>.*?<a[^>]*href=\"(.*?)\"", RegexOption.DOT_MATCHES_ALL)
                .find(block)?.groupValues?.get(1)?.let { decode(it) }.orEmpty().trim()
            val desc = Regex("<p[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
                .find(block)?.groupValues?.get(1)?.let { stripHtml(decode(it)) }.orEmpty().trim().take(300)
            if (title.isBlank() && desc.isBlank()) continue
            out.add(WebResult(title, link, desc))
            if (out.size >= 8) break
        }
        return out
    }

    private fun fetchRss(url: String): List<WebResult> {
        // 必应等会跳 http → https 或加参数，手动跟一次，HttpURLConnection 默认不跨域跟
        return fetchRssOnce(url).takeIf { it.isNotEmpty() }
            ?: fetchRssOnce(url) // 有些情况第一次是 302，第二次才会带 Location
    }

    private fun fetchRssOnce(url: String): List<WebResult> = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.requestMethod = "GET"
        conn.connectTimeout = 6_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("Connection", "close")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36")
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
        val code = conn.responseCode
        if (code in 300..399) {
            val loc = conn.getHeaderField("Location")
            if (!loc.isNullOrBlank()) {
                val base = URL(url)
                fetchRssOnce(URL(base, loc).toString())
            } else emptyList()
        } else if (code !in 200..299) {
            emptyList()
        } else {
            parseRss(conn.inputStream.bufferedReader().use { it.readText() })
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun parseRss(xml: String): List<WebResult> {
        val out = mutableListOf<WebResult>()
        val itemRe = Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
        for (m in itemRe.findAll(xml)) {
            val block = m.groupValues[1]
            val title = tag(block, "title")?.let { stripHtml(decode(it)) }.orEmpty().trim()
            val link = tag(block, "link")?.let { decode(it) }.orEmpty().trim()
            val desc = tag(block, "description")?.let { stripHtml(decode(it)) }.orEmpty().trim().take(300)
            if (title.isBlank() && desc.isBlank()) continue
            out.add(WebResult(title, link, desc))
            if (out.size >= 8) break
        }
        return out
    }

    private fun tag(block: String, name: String): String? =
        Regex("<$name[^>]*>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL)
            .find(block)?.groupValues?.get(1)

    private fun decode(s: String): String = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")

    private fun stripHtml(s: String): String = s
        .replace(Regex("<[^>]+>"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
