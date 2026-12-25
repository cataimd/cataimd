package com.catnote.notes

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Date
import java.util.Locale
import kotlin.math.sqrt

internal data class VoiceSegment(
    val startMs: Int,
    val endMs: Int,
    val text: String,
)

internal data class VoiceTranscript(
    val text: String,
    val segments: List<VoiceSegment>,
    val durationMs: Int,
)

internal data class VoicePcmPart(
    val pcm: ByteArray,
    val startMs: Int,
    val endMs: Int,
)

internal data class VoiceNoteMeta(
    val durationMs: Int,
    val segments: List<VoiceSegment>,
    val transcript: String,
)

internal data class SavedVoice(
    val audioPath: String,
    val sidecarPath: String,
)

internal enum class VoiceOrganizeKind(val label: String) {
    NOTES("整理成笔记"),
    TODOS("提取待办"),
    SUMMARY("生成摘要"),
}

enum class VoiceNoteAction {
    ORGANIZE_NOTES,
    EXTRACT_TODOS,
    GENERATE_SUMMARY,
    DELETE_KEEP_CAPTIONS,
    DELETE_ALL,
}

internal val VOICE_LINK_LINE = Regex("^\\[🎙[^]]*]\\(([^)]+)\\)\\s*$")

internal object VoiceNoteMarkdown {
    /** 笔记正文里引用到的音频相对路径；用于把对应字幕带进搜索和 AI 检索。 */
    fun audioPaths(text: String): List<String> =
        text.lineSequence()
            .mapNotNull { VOICE_LINK_LINE.matchEntire(it.trim())?.groupValues?.get(1) }
            .distinct()
            .toList()

    fun findAudioLine(text: String, audioRel: String): Int {
        val lines = text.split('\n')
        return lines.indexOfFirst { line ->
            VOICE_LINK_LINE.matchEntire(line.trim())?.groupValues?.get(1) == audioRel
        }
    }

    fun insertAfterAudio(text: String, audioRel: String, block: String): String? {
        val lines = text.split('\n').toMutableList()
        val index = lines.indexOfFirst { line ->
            VOICE_LINK_LINE.matchEntire(line.trim())?.groupValues?.get(1) == audioRel
        }
        if (index < 0) return null
        val blockLines = block.trim().split('\n')
        lines.addAll(index + 1, listOf("") + blockLines + listOf(""))
        return lines.joinToString("\n")
    }

    fun replaceAudioWithCaptions(text: String, audioRel: String, captions: String): String? {
        val lines = text.split('\n').toMutableList()
        val index = lines.indexOfFirst { line ->
            VOICE_LINK_LINE.matchEntire(line.trim())?.groupValues?.get(1) == audioRel
        }
        if (index < 0) return null
        lines[index] = captions.trim()
        return lines.joinToString("\n")
    }

    fun removeAudio(text: String, audioRel: String): String? {
        val lines = text.split('\n').toMutableList()
        val index = lines.indexOfFirst { line ->
            VOICE_LINK_LINE.matchEntire(line.trim())?.groupValues?.get(1) == audioRel
        }
        if (index < 0) return null
        lines.removeAt(index)
        return lines.joinToString("\n")
    }
}

/** 把转写按标点/长度拆成可点击的字幕段，并按字符数估算时间（无 token 时间戳时的兜底）。 */
internal object VoiceTranscriptSegments {
    fun fromOffline(
        text: String,
        tokens: Array<String>,
        timestamps: FloatArray,
        durationMs: Int,
    ): List<VoiceSegment> {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return emptyList()
        if (tokens.isEmpty() || timestamps.size != tokens.size) {
            return byText(cleanText, durationMs)
        }
        val out = mutableListOf<VoiceSegment>()
        var startIndex = 0
        while (startIndex < tokens.size) {
            var endIndex = startIndex
            val sb = StringBuilder()
            while (endIndex < tokens.size) {
                sb.append(tokens[endIndex])
                val token = tokens[endIndex]
                val startMs = (timestamps[startIndex] * 1000f).toInt().coerceIn(0, durationMs.coerceAtLeast(0))
                val nextMs = if (endIndex + 1 < timestamps.size) {
                    (timestamps[endIndex + 1] * 1000f).toInt().coerceIn(0, durationMs.coerceAtLeast(0))
                } else {
                    durationMs
                }
                val boundary = isSentenceBoundary(token) || nextMs - startMs >= 8000
                if (boundary || endIndex == tokens.lastIndex) break
                endIndex++
            }
            val startMs = (timestamps[startIndex] * 1000f).toInt().coerceIn(0, durationMs.coerceAtLeast(0))
            val endMs = if (endIndex + 1 < timestamps.size) {
                (timestamps[endIndex + 1] * 1000f).toInt().coerceIn(startMs, durationMs.coerceAtLeast(startMs))
            } else {
                durationMs.coerceAtLeast(startMs)
            }
            val segmentText = sb.toString().replace(Regex("<\\|[^|]+\\|>"), "").trim()
            if (segmentText.isNotEmpty()) {
                out += VoiceSegment(startMs, endMs.coerceAtLeast(startMs), segmentText)
            }
            startIndex = endIndex + 1
        }
        return out.ifEmpty { byText(cleanText, durationMs) }
    }

    fun byText(text: String, durationMs: Int): List<VoiceSegment> {
        val raw = text.trim()
        if (raw.isEmpty()) return emptyList()
        val duration = durationMs.coerceAtLeast(0)
        val parts = mutableListOf<String>()
        val sb = StringBuilder()
        for (ch in raw) {
            sb.append(ch)
            if (ch in "。！？!?；;\n" || sb.length >= 90) {
                val s = sb.toString().trim()
                if (s.isNotEmpty()) parts += s
                sb.clear()
            }
        }
        val tail = sb.toString().trim()
        if (tail.isNotEmpty()) parts += tail
        if (parts.isEmpty()) return listOf(VoiceSegment(0, duration, raw))
        val total = parts.sumOf { it.length }.coerceAtLeast(1)
        var acc = 0
        val out = mutableListOf<VoiceSegment>()
        parts.forEachIndexed { index, part ->
            val start = duration * acc / total
            acc += part.length
            val end = if (index == parts.lastIndex) duration else duration * acc / total
            out += VoiceSegment(start, end.coerceAtLeast(start), part)
        }
        return out
    }

    private fun isSentenceBoundary(token: String): Boolean {
        val last = token.trimEnd().lastOrNull()
        return last != null && last in "。！？!?；;"
    }
}

/** 本地停顿切句：AI 字幕（DeepSeek 等没有时间戳）和系统字幕都用它来给字幕段定位。 */
internal object VoicePauseSplitter {
    fun split(pcm: ByteArray, sampleRate: Int = 16000): List<VoicePcmPart> {
        val totalSamples = pcm.size / 2
        if (totalSamples <= 0) return emptyList()
        val durationMs = totalSamples * 1000 / sampleRate
        val whole = listOf(VoicePcmPart(pcm, 0, durationMs))
        val frame = sampleRate / 50
        val frameCount = totalSamples / frame
        if (frameCount < 3) return whole

        val levels = FloatArray(frameCount)
        for (f in 0 until frameCount) {
            var sum = 0.0
            val start = f * frame
            for (i in 0 until frame) {
                val lo = pcm[(start + i) * 2].toInt() and 0xFF
                val hi = pcm[(start + i) * 2 + 1].toInt() and 0xFF
                val sample = ((hi shl 8) or lo).toShort().toInt()
                sum += sample.toDouble() * sample
            }
            levels[f] = (sqrt(sum / frame) / 32768.0).toFloat()
        }

        val sorted = levels.copyOf()
        Arrays.sort(sorted)
        val noise = sorted[(sorted.size * 0.2f).toInt().coerceIn(0, sorted.size - 1)]
        val threshold = maxOf(0.010f, noise * 2.5f).coerceAtMost(0.12f)
        val speech = BooleanArray(frameCount) { levels[it] > threshold }
        if (speech.count { it } < 2) return whole

        val parts = mutableListOf<VoicePcmPart>()
        var i = 0
        var minStart = 0
        while (i < frameCount) {
            if (!speech[i] || i + 1 >= frameCount || !speech[i + 1]) {
                i++
                continue
            }
            val startFrame = maxOf(minStart, i - 6)
            var j = i
            var lastSpeech = i
            var silence = 0
            while (j < frameCount) {
                if (speech[j]) {
                    lastSpeech = j
                    silence = 0
                } else {
                    silence++
                    if (silence >= 30) break
                }
                if ((j - startFrame) * 20 >= 15_000) break
                j++
            }
            val endFrame = minOf(frameCount, lastSpeech + 2)
            val startSample = startFrame * frame
            val endSample = minOf(totalSamples, endFrame * frame)
            if (endSample - startSample >= sampleRate * 35 / 100) {
                val part = VoicePcmPart(
                    pcm = pcm.copyOfRange(startSample * 2, endSample * 2),
                    startMs = startSample * 1000 / sampleRate,
                    endMs = endSample * 1000 / sampleRate,
                )
                parts += part
            }
            i = maxOf(endFrame, j)
            minStart = endFrame
        }
        return parts.ifEmpty { whole }
    }
}

internal object VoiceRecognition {
    suspend fun transcribe(context: Context, pcm: ByteArray, mode: VoiceMode): VoiceTranscript =
        withContext(Dispatchers.IO) {
            val durationMs = pcm.size * 1000 / 32000
            when (mode) {
                VoiceMode.OFFLINE -> VoiceApi.transcribeOfflineTranscript(context, pcm)
                VoiceMode.XASR -> VoiceApi.transcribeOfflineTranscript(context, pcm, xAsr = true)
                VoiceMode.AI -> transcribeParts(context, pcm, durationMs) { part ->
                    VoiceApi.transcribeOnline(context, part.pcm)
                }
                VoiceMode.SYSTEM -> transcribeParts(context, pcm, durationMs) { part ->
                    VoiceApi.transcribeSystem(context, part.pcm)
                }
            }
        }

    private suspend fun transcribeParts(
        context: Context,
        pcm: ByteArray,
        durationMs: Int,
        recognize: suspend (VoicePcmPart) -> String,
    ): VoiceTranscript {
        val parts = VoicePauseSplitter.split(pcm)
        val segments = mutableListOf<VoiceSegment>()
        for (part in parts) {
            val text = recognize(part).trim()
            if (text.isNotEmpty()) {
                segments += VoiceSegment(part.startMs, part.endMs, text)
            }
        }
        if (segments.isEmpty()) throw VoiceException("没有识别到文字")
        return VoiceTranscript(
            text = segments.joinToString("\n") { it.text },
            segments = segments,
            durationMs = durationMs,
        )
    }
}

internal object VoiceNoteStore {
    fun sidecarPath(audioRel: String): String {
        val dot = audioRel.lastIndexOf('.')
        val slash = audioRel.lastIndexOf('/')
        return if (dot > slash) audioRel.substring(0, dot) + ".voice.json" else "$audioRel.voice.json"
    }

    fun formatDuration(durationMs: Int): String {
        val seconds = (durationMs.coerceAtLeast(0) / 1000)
        return "%02d:%02d".format(Locale.US, seconds / 60, seconds % 60)
    }

    fun audioMarkdown(audioRel: String, durationMs: Int): String =
        "[🎙 录音 ${formatDuration(durationMs)}]($audioRel)"

    fun aiBlock(text: String): String = "\n\n---\n\n**AI 整理**\n\n${text.trim()}\n"

    fun captionsText(meta: VoiceNoteMeta): String {
        if (meta.segments.isNotEmpty()) return meta.segments.joinToString("\n\n") { it.text }
        return meta.transcript.trim()
    }

    private fun metaJson(
        durationMs: Int,
        segments: List<VoiceSegment>,
        transcript: String,
    ): String = JSONObject()
        .put("v", 1)
        .put("durationMs", durationMs)
        .put("transcript", transcript)
        .put(
            "segments",
            JSONArray().apply {
                segments.forEach { segment ->
                    put(
                        JSONObject()
                            .put("startMs", segment.startMs)
                            .put("endMs", segment.endMs)
                            .put("text", segment.text),
                    )
                }
            },
        ).toString()

    suspend fun save(
        context: Context,
        folder: String?,
        pcm: ByteArray,
        durationMs: Int,
        segments: List<VoiceSegment>,
        transcript: String,
    ): SavedVoice? = withContext(Dispatchers.IO) {
        val wav = VoiceAudio.pcmToWav(pcm)
        val meta = metaJson(durationMs, segments, transcript)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val saved = NoteRepository.saveVoiceAttachment(
            ctx = context,
            folder = folder,
            baseName = "voice-$stamp",
            wavBytes = wav,
            metaJson = meta,
        ) ?: return@withContext null
        SavedVoice(saved.first, saved.second)
    }

    /**
     * 只改字幕文字，保留原始 duration 和每句 startMs/endMs；写回 sidecar，不碰音频文件。
     * 返回新的元数据，失败返回 null。调用方可以在保存后直接用返回值刷新界面。
     */
    suspend fun updateCaptions(
        context: Context,
        audioRel: String,
        segments: List<VoiceSegment>,
    ): VoiceNoteMeta? = withContext(Dispatchers.IO) {
        if (segments.isEmpty() || segments.any { it.text.isBlank() }) return@withContext null
        val sidecar = sidecarPath(audioRel)
        val uri = NoteRepository.resolvePath(context, sidecar) ?: return@withContext null
        val raw = runCatching { NoteRepository.read(context, uri) }.getOrNull() ?: return@withContext null
        val old = runCatching { JSONObject(raw) }.getOrNull() ?: return@withContext null
        val duration = old.optInt("durationMs", segments.lastOrNull()?.endMs ?: 0).coerceAtLeast(0)
        val transcript = segments.joinToString("\n") { it.text.trim() }
        val json = metaJson(duration, segments, transcript)
        if (!NoteRepository.write(context, uri, json)) return@withContext null
        VoiceNoteMeta(durationMs = duration, segments = segments, transcript = transcript)
    }

    fun read(context: Context, audioRel: String): VoiceNoteMeta? {
        val sidecar = sidecarPath(audioRel)
        val uri = NoteRepository.resolvePath(context, sidecar) ?: return null
        val raw = runCatching { NoteRepository.read(context, uri) }.getOrNull() ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val segments = mutableListOf<VoiceSegment>()
            obj.optJSONArray("segments")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val text = item.optString("text").trim()
                    if (text.isEmpty()) continue
                    val start = item.optInt("startMs", 0).coerceAtLeast(0)
                    val end = item.optInt("endMs", start).coerceAtLeast(start)
                    segments += VoiceSegment(start, end, text)
                }
            }
            val transcript = obj.optString("transcript").trim().ifBlank {
                segments.joinToString("\n") { it.text }
            }
            val duration = obj.optInt("durationMs", segments.lastOrNull()?.endMs ?: 0)
            val finalSegments = if (segments.isEmpty() && transcript.isNotBlank()) {
                VoiceTranscriptSegments.byText(transcript, duration)
            } else {
                segments
            }
            VoiceNoteMeta(
                durationMs = duration,
                segments = finalSegments,
                transcript = transcript,
            )
        }.getOrNull()
    }

    fun deleteFiles(context: Context, audioRel: String): Boolean {
        val a = NoteRepository.deleteRelative(context, audioRel)
        val b = NoteRepository.deleteRelative(context, sidecarPath(audioRel))
        return a || b
    }
}

internal object VoiceOrganizer {
    suspend fun organize(
        context: Context,
        transcript: String,
        kind: VoiceOrganizeKind,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (transcript.isBlank()) {
            return@withContext Result.failure(IllegalStateException("没有可整理的字幕"))
        }
        val config = AiClient.currentConfig(context)
        if (config.baseUrl.isBlank() || config.apiKey.isBlank() || config.model.isBlank()) {
            return@withContext Result.failure(IllegalStateException("还没有配置 AI 服务。请到「设置 → AI 服务」配置"))
        }
        val system = when (kind) {
            VoiceOrganizeKind.NOTES ->
                "你是 cataimd 的语音笔记整理助手。把用户提供的语音转写整理成清晰、忠实的中文 Markdown 笔记。可以修正明显的同音错字、补标点、去掉口头语，但不要编造事实，不要添加原文没有的信息。保留数字、专有名词和关键细节。需要时用简短标题、分段和列表。只输出整理后的 Markdown，不要解释，不要用代码围栏。"
            VoiceOrganizeKind.TODOS ->
                "从用户提供的语音转写中提取明确的待办事项，用 Markdown 任务列表 `- [ ]` 输出。只列用户真的打算做的事，不要编造截止时间、负责人或原文没有的事项。没有明确待办时只输出「没有明确待办。」。只输出列表。"
            VoiceOrganizeKind.SUMMARY ->
                "用简洁的中文总结用户提供的语音转写，保留关键事实、决定和数字，不要编造。最多 5 个要点，只输出摘要。"
        }
        val result = AiClient.chat(config, system, "语音转写：\n\n${transcript.trim()}")
        result.fold(
            onSuccess = { raw ->
                val text = stripCodeFence(raw)
                if (text.isBlank()) {
                    Result.failure(IllegalStateException("AI 没有返回内容"))
                } else {
                    Result.success(text)
                }
            },
            onFailure = { e ->
                Result.failure(IllegalStateException("AI 整理失败：${e.message?.take(120) ?: "未知错误"}"))
            },
        )
    }

    private fun stripCodeFence(text: String): String {
        var s = text.trim()
        if (s.startsWith("```") && s.endsWith("```")) {
            s = s.removePrefix("```").removePrefix("markdown").removePrefix("md").trim()
            s = s.removeSuffix("```").trim()
        }
        return s
    }
}

/** 同一时间只让一张音频卡播放；新的播放会让旧的先 pause。 */
internal object VoicePlaybackGate {
    private var owner: Any? = null
    private var pauseOther: (() -> Unit)? = null

    fun claim(owner: Any, pause: () -> Unit) {
        if (this.owner !== owner) pauseOther?.invoke()
        this.owner = owner
        pauseOther = pause
    }

    fun release(owner: Any) {
        if (this.owner === owner) {
            this.owner = null
            pauseOther = null
        }
    }
}
