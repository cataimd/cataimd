package com.catnote.notes

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.sqrt

enum class VoiceMode(val storage: String, val label: String) {
    AI("ai", "AI 语音"),
    OFFLINE("offline", "离线 SenseVoice"),
    XASR("xasr", "离线 X-ASR"),
    SYSTEM("system", "系统语音"),
    ;

    companion object {
        fun from(value: String?): VoiceMode = values().firstOrNull { it.storage == value } ?: SYSTEM
    }
}

enum class VoiceProtocol {
    OpenAI,
    DeepSeek,
}

/** 语音转写服务商：接口地址和默认模型已经配好，用户只需填 API Key。 */
data class VoiceProviderPreset(
    val id: String,
    val name: String,
    val baseUrl: String,
    val model: String,
    val protocol: VoiceProtocol,
)

val VOICE_PRESETS: List<VoiceProviderPreset> = listOf(
    VoiceProviderPreset(
        "deepseek",
        "DeepSeek（深度求索）",
        "https://api.deepseek.com/v1",
        "",
        VoiceProtocol.DeepSeek,
    ),
    VoiceProviderPreset(
        "openai",
        "OpenAI",
        "https://api.openai.com/v1",
        "whisper-1",
        VoiceProtocol.OpenAI,
    ),
    VoiceProviderPreset(
        "groq",
        "Groq",
        "https://api.groq.com/openai/v1",
        "whisper-large-v3-turbo",
        VoiceProtocol.OpenAI,
    ),
    VoiceProviderPreset(
        "siliconflow",
        "硅基流动 SiliconFlow",
        "https://api.siliconflow.cn/v1",
        "FunAudioLLM/SenseVoiceSmall",
        VoiceProtocol.OpenAI,
    ),
    VoiceProviderPreset(
        "mistral",
        "Mistral AI",
        "https://api.mistral.ai/v1",
        "voxtral-mini-2602",
        VoiceProtocol.OpenAI,
    ),
    VoiceProviderPreset(
        "deepinfra",
        "DeepInfra",
        "https://api.deepinfra.com/v1/openai",
        "openai/whisper-large-v3-turbo",
        VoiceProtocol.OpenAI,
    ),
    VoiceProviderPreset(
        "together",
        "Together AI",
        "https://api.together.xyz/v1",
        "openai/whisper-large-v3",
        VoiceProtocol.OpenAI,
    ),
    VoiceProviderPreset(
        "custom",
        "自定义（OpenAI 兼容）",
        "",
        "",
        VoiceProtocol.OpenAI,
    ),
)

fun voicePresetById(id: String?): VoiceProviderPreset =
    VOICE_PRESETS.firstOrNull { it.id == id } ?: VOICE_PRESETS.first()

/** 语音配置独立于聊天 AI 配置；两边不互相读取 Key 或模型。 */
object VoicePrefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("catnote", Context.MODE_PRIVATE)

    fun mode(ctx: Context): VoiceMode = VoiceMode.from(sp(ctx).getString("voice_mode", null))

    fun providerId(ctx: Context): String = sp(ctx).getString("voice_provider", null) ?: "deepseek"

    fun baseUrl(ctx: Context): String {
        val saved = sp(ctx).getString("voice_base_url", null).orEmpty()
        return saved.ifBlank { voicePresetById(providerId(ctx)).baseUrl }
    }

    fun apiKey(ctx: Context): String = sp(ctx).getString("voice_api_key", "").orEmpty()

    fun model(ctx: Context): String {
        val saved = sp(ctx).getString("voice_model", "").orEmpty()
        return saved.ifBlank { voicePresetById(providerId(ctx)).model }
    }

    fun save(ctx: Context, draft: VoiceSettingsDraft) {
        sp(ctx).edit()
            .putString("voice_mode", draft.mode.storage)
            .putString("voice_provider", draft.provider)
            .putString("voice_base_url", draft.baseUrl.trim())
            .putString("voice_api_key", draft.apiKey.trim())
            .putString("voice_model", draft.model.trim())
            .apply()
    }
}

class VoiceSettingsDraft(context: Context) {
    private val preset = voicePresetById(VoicePrefs.providerId(context))
    var mode by mutableStateOf(VoicePrefs.mode(context))
    var provider by mutableStateOf(preset.id)
    var baseUrl by mutableStateOf(VoicePrefs.baseUrl(context).ifBlank { preset.baseUrl })
    var apiKey by mutableStateOf(VoicePrefs.apiKey(context))
    var model by mutableStateOf(VoicePrefs.model(context).ifBlank { preset.model })

    fun persist(context: Context) = VoicePrefs.save(context, this)
}

class VoiceException(message: String) : Exception(message)

internal object VoiceAudio {
    fun pcmToWav(pcm: ByteArray, sampleRate: Int = 16000): ByteArray {
        val out = ByteArrayOutputStream(pcm.size + 44)
        fun le16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
        fun le32(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        out.write("RIFF".toByteArray())
        le32(36 + pcm.size)
        out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray())
        le32(16)
        le16(1) // PCM
        le16(1) // mono
        le32(sampleRate)
        le32(sampleRate * 2) // byte rate
        le16(2) // block align
        le16(16) // bits
        out.write("data".toByteArray())
        le32(pcm.size)
        out.write(pcm)
        return out.toByteArray()
    }

    fun samples(pcm: ByteArray): FloatArray {
        val shorts = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return FloatArray(shorts.remaining()) {
            shorts.get().toFloat() / 32768f
        }
    }
}

internal object VoiceApi {
    /**
     * 在线语音识别。DeepSeek 走 /v1/tools/asr；其他服务走 OpenAI 兼容的
     * /audio/transcriptions，全部在后台线程完成，不阻塞界面。
     */
    suspend fun transcribeOnline(context: Context, pcm: ByteArray): String = withContext(Dispatchers.IO) {
        val providerId = VoicePrefs.providerId(context)
        val preset = voicePresetById(providerId)
        val baseUrl = VoicePrefs.baseUrl(context).trim().trimEnd('/')
        val apiKey = VoicePrefs.apiKey(context).trim()
        val model = VoicePrefs.model(context).trim().ifBlank { preset.model }
        if (baseUrl.isBlank()) throw VoiceException("还没有填写语音接口地址")
        if (apiKey.isBlank()) throw VoiceException("还没有填写语音 API Key")

        val wav = VoiceAudio.pcmToWav(pcm)
        val endpoint = when (preset.protocol) {
            VoiceProtocol.DeepSeek -> "$baseUrl/tools/asr"
            VoiceProtocol.OpenAI -> {
                if (model.isBlank()) throw VoiceException("还没有配置语音模型")
                "$baseUrl/audio/transcriptions"
            }
        }
        val fields: List<Pair<String, String>> = when (preset.protocol) {
            VoiceProtocol.DeepSeek -> emptyList()
            VoiceProtocol.OpenAI -> listOf("model" to model)
        }
        val boundary = "----cataimdVoice${System.nanoTime()}"
        val body = multipart(boundary, fields, wav)
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 30_000
            readTimeout = 180_000
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json")
            setFixedLengthStreamingMode(body.size)
        }
        try {
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching {
                    val o = JSONObject(raw)
                    o.optJSONObject("error")?.optString("message")
                        ?: o.optString("message")
                }.getOrNull()
                throw VoiceException(msg?.takeIf { it.isNotBlank() } ?: "语音识别失败（HTTP $code）")
            }
            val text = runCatching { JSONObject(raw).optString("text") }.getOrNull().orEmpty()
            if (text.isBlank()) throw VoiceException("没有识别到文字")
            text.trim()
        } finally {
            conn.disconnect()
        }
    }

    suspend fun transcribeOfflineTranscript(
        context: Context,
        pcm: ByteArray,
        xAsr: Boolean = false,
    ): VoiceTranscript = withContext(Dispatchers.IO) {
        if (xAsr) {
            if (!XAsrModelStore.isReady(context)) {
                throw VoiceException("X-ASR 离线模型还没下载，请到「设置 → 语音」下载或导入离线包")
            }
        } else if (!VoiceModelStore.isReady(context)) {
            throw VoiceException("离线模型还没下载，请到「设置 → 语音」下载")
        }
        val samples = VoiceAudio.samples(pcm)
        val config = if (xAsr) {
            val dir = XAsrModelStore.dir(context)
            OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    transducer = OfflineTransducerModelConfig(
                        encoder = File(dir, XAsrModelStore.ENCODER_FILE).absolutePath,
                        decoder = File(dir, XAsrModelStore.DECODER_FILE).absolutePath,
                        joiner = File(dir, XAsrModelStore.JOINER_FILE).absolutePath,
                    ),
                    tokens = File(dir, XAsrModelStore.TOKENS_FILE).absolutePath,
                    numThreads = 2,
                    provider = "cpu",
                ),
                decodingMethod = "greedy_search",
            )
        } else {
            val dir = VoiceModelStore.dir(context)
            OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = File(dir, VoiceModelStore.MODEL_FILE).absolutePath,
                        language = "",
                        useInverseTextNormalization = true,
                    ),
                    tokens = File(dir, VoiceModelStore.TOKENS_FILE).absolutePath,
                    numThreads = 2,
                    provider = "cpu",
                ),
                decodingMethod = "greedy_search",
            )
        }
        val recognizer = runCatching { OfflineRecognizer(config = config) }
            .getOrElse {
                val label = if (xAsr) "X-ASR" else "SenseVoice"
                throw VoiceException("离线 $label 模型加载失败：${it.message?.take(80) ?: "未知错误"}")
            }
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, sampleRate = 16000)
            recognizer.decode(stream)
            val result = recognizer.getResult(stream)
            val text = result.text.trim()
            if (text.isBlank()) throw VoiceException("没有识别到文字")
            val durationMs = pcm.size * 1000 / 32000
            VoiceTranscript(
                text = text,
                segments = VoiceTranscriptSegments.fromOffline(
                    text = text,
                    tokens = result.tokens,
                    timestamps = result.timestamps,
                    durationMs = durationMs,
                ),
                durationMs = durationMs,
            )
        } catch (e: VoiceException) {
            throw e
        } catch (e: Exception) {
            throw VoiceException("离线识别失败：${e.message?.take(80) ?: "未知错误"}")
        } finally {
            stream.release()
            recognizer.release()
        }
    }

    /**
     * 系统语音字幕：录完以后把 PCM 注入系统识别器（Android 13+）。
     * 系统语音服务是否支持 EXTRA_AUDIO_SOURCE 因设备而异；不支持时按错误提示改用 AI / 离线。
     */
    suspend fun transcribeSystem(context: Context, pcm: ByteArray): String {
        if (Build.VERSION.SDK_INT < 33) {
            throw VoiceException("系统语音字幕需要 Android 13 及以上；请改用 AI 或离线字幕")
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            throw VoiceException("当前设备没有可用的系统语音识别服务；请改用 AI 或离线字幕")
        }
        val pipe = ParcelFileDescriptor.createPipe()
        val readEnd = pipe[0]
        val writeEnd = pipe[1]
        var writer: Thread? = null
        try {
            val result = withTimeoutOrNull(30_000) {
                withContext(Dispatchers.Main.immediate) {
                    suspendCancellableCoroutine<String> { cont ->
                        val sr = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
                        if (sr == null) {
                            if (cont.isActive) cont.resumeWithException(VoiceException("系统语音识别服务启动失败；请改用 AI 或离线字幕"))
                            return@suspendCancellableCoroutine
                        }
                        var done = false
                        fun finish(message: String) {
                            if (done) return
                            done = true
                            runCatching { sr.destroy() }
                            if (cont.isActive) cont.resumeWithException(VoiceException(message))
                        }
                        sr.setRecognitionListener(object : RecognitionListener {
                            override fun onReadyForSpeech(params: Bundle?) {}
                            override fun onBeginningOfSpeech() {}
                            override fun onRmsChanged(rmsdB: Float) {}
                            override fun onBufferReceived(buffer: ByteArray?) {}
                            override fun onEndOfSpeech() {}
                            override fun onError(error: Int) {
                                if (done) return
                                finish("系统语音字幕识别失败（$error）；如果系统语音服务不支持从录音识别，请改用 AI 或离线字幕")
                            }

                            override fun onResults(results: Bundle?) {
                                if (done) return
                                done = true
                                val value = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                                runCatching { sr.destroy() }
                                if (cont.isActive) cont.resume(value)
                            }

                            override fun onPartialResults(partialResults: Bundle?) {}
                            override fun onEvent(eventType: Int, params: Bundle?) {}
                        })
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readEnd)
                            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                        }
                        runCatching { sr.startListening(intent) }.onFailure {
                            finish("系统语音字幕识别失败：${it.message ?: "未知错误"}")
                        }
                        if (!done) {
                            writer = Thread {
                                runCatching {
                                    ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { it.write(pcm) }
                                }
                            }.also { it.start() }
                        }
                        cont.invokeOnCancellation {
                            if (!done) {
                                done = true
                                runCatching { sr.destroy() }
                            }
                        }
                    }
                }
            }
            if (result == null) {
                throw VoiceException("系统语音字幕识别超时；系统语音服务可能不支持从录音识别，请改用 AI 或离线字幕")
            }
            if (result.isBlank()) {
                throw VoiceException("系统语音没有返回字幕；请改用 AI 或离线字幕")
            }
            return result
        } finally {
            writer?.interrupt()
            runCatching { readEnd.close() }
            runCatching { writeEnd.close() }
        }
    }

    private fun multipart(
        boundary: String,
        fields: List<Pair<String, String>>,
        wav: ByteArray,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun text(s: String) = out.write(s.toByteArray(Charsets.UTF_8))
        for ((key, value) in fields) {
            text("--$boundary\r\n")
            text("Content-Disposition: form-data; name=\"$key\"\r\n\r\n")
            text("$value\r\n")
        }
        text("--$boundary\r\n")
        text("Content-Disposition: form-data; name=\"file\"; filename=\"voice.wav\"\r\n")
        text("Content-Type: audio/wav\r\n\r\n")
        out.write(wav)
        text("\r\n--$boundary--\r\n")
        return out.toByteArray()
    }
}

/** SenseVoice 离线模型：运行时来自 sherpa-onnx AAR，模型文件由用户点下载。 */
object VoiceModelStore {
    const val MODEL_FILE = "model.int8.onnx"
    const val TOKENS_FILE = "tokens.txt"

    private const val MODEL_NAME = "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17"
    private val MODEL_URLS = listOf(
        "https://hf-mirror.com/csukuangfj/$MODEL_NAME/resolve/main/$MODEL_FILE",
        "https://huggingface.co/csukuangfj/$MODEL_NAME/resolve/main/$MODEL_FILE",
    )
    private val TOKENS_URLS = listOf(
        "https://hf-mirror.com/csukuangfj/$MODEL_NAME/resolve/main/$TOKENS_FILE",
        "https://huggingface.co/csukuangfj/$MODEL_NAME/resolve/main/$TOKENS_FILE",
    )

    var downloading by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var revision by mutableIntStateOf(0)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // 模型接近 240MB，放在 noBackupFilesDir：应用更新后仍在，但不参与系统自动备份。
    fun dir(context: Context): File = File(context.noBackupFilesDir, "voice/sensevoice")

    fun isReady(context: Context): Boolean {
        val d = dir(context)
        return File(d, MODEL_FILE).length() > 100_000_000L && File(d, TOKENS_FILE).length() > 100L
    }

    fun startDownload(context: Context) {
        if (downloading || isReady(context)) return
        val appContext = context.applicationContext
        downloading = true
        progress = 0f
        error = null
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val dir = dir(appContext)
                    dir.mkdirs()
                    downloadFile(appContext, MODEL_FILE, MODEL_URLS, dir) { p ->
                        val value = (p * 0.98f).coerceIn(0f, 0.98f)
                        if (value - progress > 0.004f) scope.launch { progress = value }
                    }
                    downloadFile(appContext, TOKENS_FILE, TOKENS_URLS, dir) { _ -> }
                    if (!isReady(appContext)) throw VoiceException("模型文件不完整，请重试下载")
                }
            }
            downloading = false
            result.onSuccess {
                progress = 1f
                revision++
            }.onFailure { e ->
                error = e.message?.take(120) ?: "模型下载失败"
            }
        }
    }

    internal fun downloadFile(
        context: Context,
        name: String,
        urls: List<String>,
        dir: File,
        onProgress: (Float) -> Unit,
    ) {
        val target = File(dir, name)
        val temp = File(dir, "$name.part")
        var lastError: Throwable? = null
        for (url in urls) {
            runCatching { temp.delete() }
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 20_000
                    readTimeout = 120_000
                    setRequestProperty("User-Agent", "cataimd")
                    setRequestProperty("Referer", "https://hf-mirror.com/")
                }
                conn.connect()
                val code = conn.responseCode
                if (code !in 200..299) throw VoiceException("HTTP $code")
                val total = conn.contentLength.toLong().takeIf { it > 0L }
                var copied = 0L
                var lastReported = -1f
                conn.inputStream.use { input ->
                    temp.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            copied += n
                            if (total != null) {
                                val p = (copied.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                if (p - lastReported > 0.004f) {
                                    lastReported = p
                                    onProgress(p)
                                }
                            }
                        }
                    }
                }
                conn.disconnect()
                if (total != null && copied < total) throw VoiceException("下载不完整")
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) throw VoiceException("无法保存模型文件")
                return
            } catch (e: Throwable) {
                lastError = e
                runCatching { temp.delete() }
            }
        }
        throw VoiceException("下载失败：${lastError?.message?.take(80) ?: "网络错误"}")
    }
}

/** X-ASR 离线模型：sherpa-onnx Zipformer transducer，int8，中英双语带标点。 */
object XAsrModelStore {
    const val ENCODER_FILE = "encoder-epoch-99-avg-1.int8.onnx"
    const val DECODER_FILE = "decoder-epoch-99-avg-1.onnx"
    const val JOINER_FILE = "joiner-epoch-99-avg-1.int8.onnx"
    const val TOKENS_FILE = "tokens.txt"

    private const val MODEL_NAME = "sherpa-onnx-x-asr-zipformer-transducer-zh-en-punct-int8-2026-06-03"
    private const val HF_REPO = "csukuangfj2/$MODEL_NAME"

    private data class ModelFile(val name: String, val expectedBytes: Long)

    private val FILES = listOf(
        ModelFile(ENCODER_FILE, 161_744_450L),
        ModelFile(DECODER_FILE, 11_309_084L),
        ModelFile(JOINER_FILE, 2_581_422L),
        ModelFile(TOKENS_FILE, 58_806L),
    )

    private fun urls(name: String): List<String> = listOf(
        "https://hf-mirror.com/$HF_REPO/resolve/main/$name?download=true",
        "https://hf-mirror.com/$HF_REPO/resolve/main/$name",
        "https://huggingface.co/$HF_REPO/resolve/main/$name?download=true",
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var downloading by mutableStateOf(false)
        private set
    var importing by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var revision by mutableIntStateOf(0)
        private set

    fun dir(context: Context): File = File(context.noBackupFilesDir, "voice/xasr")

    private fun isReadyDir(dir: File): Boolean =
        FILES.all { File(dir, it.name).length() >= it.expectedBytes * 95 / 100 }

    fun isReady(context: Context): Boolean = isReadyDir(dir(context))

    fun startDownload(context: Context) {
        if (downloading || isReady(context)) return
        val appContext = context.applicationContext
        downloading = true
        importing = false
        progress = 0f
        error = null
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val d = dir(appContext)
                    d.mkdirs()
                    val totalBytes = FILES.sumOf { it.expectedBytes }
                    var done = 0L
                    for (file in FILES) {
                        VoiceModelStore.downloadFile(appContext, file.name, urls(file.name), d) { p ->
                            val value = ((done + (file.expectedBytes.toDouble() * p).toLong()).toDouble() /
                                totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
                            if (value - progress > 0.004f) scope.launch { progress = value }
                        }
                        done += file.expectedBytes
                    }
                    if (!isReadyDir(d)) throw VoiceException("模型文件不完整，请重试下载")
                }
            }
            downloading = false
            result.onSuccess {
                progress = 1f
                revision++
            }.onFailure { e ->
                error = e.message?.take(120) ?: "X-ASR 模型下载失败"
            }
        }
    }

    /** 从用户选择的 zip 离线包导入 X-ASR；包内文件可以在根目录，也可以在某个文件夹里。 */
    fun startImport(context: Context, uri: Uri) {
        if (downloading || isReady(context)) return
        val appContext = context.applicationContext
        downloading = true
        importing = true
        progress = 0f
        error = null
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val staging = File(appContext.noBackupFilesDir, "voice/xasr-import")
                    runCatching { staging.deleteRecursively() }
                    staging.mkdirs()
                    val totalBytes = FILES.sumOf { it.expectedBytes }
                    var copiedTotal = 0L
                    try {
                        val input = appContext.contentResolver.openInputStream(uri)
                            ?: throw VoiceException("无法读取离线包")
                        input.use { raw ->
                            ZipInputStream(BufferedInputStream(raw)).use { zip ->
                                var entry = zip.nextEntry
                                while (entry != null) {
                                    val name = entry.name.replace('\\', '/').substringAfterLast('/')
                                    val spec = FILES.firstOrNull { it.name == name }
                                    if (!entry.isDirectory && spec != null) {
                                        val target = File(staging, name)
                                        target.outputStream().use { out ->
                                            val buf = ByteArray(64 * 1024)
                                            while (true) {
                                                val n = zip.read(buf)
                                                if (n < 0) break
                                                out.write(buf, 0, n)
                                                copiedTotal += n
                                                val value = (copiedTotal.toDouble() / totalBytes.toDouble())
                                                    .coerceIn(0.0, 1.0).toFloat()
                                                if (value - progress > 0.004f) scope.launch { progress = value }
                                            }
                                        }
                                        if (target.length() < spec.expectedBytes * 95 / 100) {
                                            throw VoiceException("离线包里的 $name 不完整")
                                        }
                                    }
                                    zip.closeEntry()
                                    entry = zip.nextEntry
                                }
                            }
                        }
                        if (!isReadyDir(staging)) throw VoiceException("离线包缺少 X-ASR 模型文件")
                        val d = dir(appContext)
                        d.mkdirs()
                        for (spec in FILES) {
                            val src = File(staging, spec.name)
                            val dst = File(d, spec.name)
                            if (dst.exists()) dst.delete()
                            if (!src.renameTo(dst)) {
                                src.copyTo(dst, overwrite = true)
                                src.delete()
                            }
                        }
                        if (!isReadyDir(d)) throw VoiceException("X-ASR 模型文件不完整，请重试导入")
                    } finally {
                        runCatching { staging.deleteRecursively() }
                    }
                }
            }
            downloading = false
            importing = false
            result.onSuccess {
                progress = 1f
                revision++
            }.onFailure { e ->
                error = e.message?.take(120) ?: "X-ASR 离线包导入失败"
            }
        }
    }
}

/** 16 kHz 单声道 PCM 录音器，同时给 AI/离线识别和波纹动画提供音量。 */
class VoiceRecorder {
    private var record: AudioRecord? = null
    private var job: Job? = null
    @Volatile
    private var stopping = false

    fun start(
        scope: CoroutineScope,
        maxSeconds: Int = 120,
        onLevel: (Float) -> Unit,
        onDone: (ByteArray?) -> Unit,
    ) {
        stop()
        stopping = false
        job = scope.launch(Dispatchers.IO) {
            var audio: AudioRecord? = null
            val out = ByteArrayOutputStream()
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                )
                if (minBuf <= 0) {
                    withContext(Dispatchers.Main.immediate) { onDone(null) }
                    return@launch
                }
                audio = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf, 4096),
                )
                if (audio.state != AudioRecord.STATE_INITIALIZED) {
                    withContext(Dispatchers.Main.immediate) { onDone(null) }
                    return@launch
                }
                record = audio
                audio.startRecording()
                val buffer = ShortArray(2048)
                val maxSamples = 16000 * maxSeconds
                var total = 0
                var lastLevelAt = 0L
                while (!stopping && total < maxSamples && isActive) {
                    val n = audio.read(buffer, 0, buffer.size)
                    if (n <= 0) continue
                    val bytes = ByteArray(n * 2)
                    var sum = 0.0
                    for (i in 0 until n) {
                        val v = buffer[i].toInt()
                        bytes[i * 2] = (v and 0xFF).toByte()
                        bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                        val f = v.toDouble()
                        sum += f * f
                    }
                    out.write(bytes)
                    total += n
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastLevelAt >= 80) {
                        lastLevelAt = now
                        val rms = sqrt(sum / n) / 32768.0
                        val level = (rms * 6.0).coerceIn(0.0, 1.0).toFloat()
                        withContext(Dispatchers.Main.immediate) { onLevel(level) }
                    }
                }
                val pcm = out.toByteArray()
                withContext(Dispatchers.Main.immediate) { onDone(pcm.takeIf { it.isNotEmpty() }) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                withContext(Dispatchers.Main.immediate) { onDone(null) }
            } finally {
                runCatching { audio?.stop() }
                runCatching { audio?.release() }
                if (record === audio) record = null
            }
        }
    }

    fun stop() {
        stopping = true
        runCatching { record?.stop() }
    }

    fun cancel() {
        stopping = true
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null
        job?.cancel()
        job = null
    }
}
