package com.catnote.notes

import android.content.Context

/** 全局搜索 / AI 检索共用的笔记文本：正文 + 笔记里引用的语音字幕。 */
internal object NoteSearch {
    fun withVoiceCaptions(context: Context, markdown: String): String {
        val captions = VoiceNoteMarkdown.audioPaths(markdown)
            .mapNotNull { path ->
                VoiceNoteStore.read(context, path)?.transcript
                    ?.trim()
                    ?.takeIf { it.isNotBlank() && !markdown.contains(it) }
            }
            .distinct()
        if (captions.isEmpty()) return markdown
        return buildString {
            append("【语音字幕】\n")
            captions.forEach { append(it).append("\n\n") }
            append(markdown)
        }
    }

    fun text(context: Context, uri: String): String =
        withVoiceCaptions(
            context,
            runCatching { NoteRepository.read(context, uri) }.getOrDefault(""),
        )

    fun matches(context: Context, note: Note, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        if (note.title.contains(q, ignoreCase = true)) return true
        return text(context, note.uri).contains(q, ignoreCase = true)
    }

    /** 搜索命中语音字幕时，结果行显示字幕片段，而不是只显示正文第一行。 */
    fun preview(context: Context, uri: String, query: String): String? {
        val q = query.trim()
        if (q.isNotBlank()) {
            val full = text(context, uri)
            val hit = full.lineSequence()
                .map { it.trim() }
                .firstOrNull { line ->
                    line.isNotEmpty() &&
                        line != "【语音字幕】" &&
                        VOICE_LINK_LINE.matchEntire(line) == null &&
                        line.contains(q, ignoreCase = true)
                }
            if (hit != null) return excerpt(hit, q)
        }
        return runCatching { NoteRepository.readPreview(context, uri) }
            .getOrDefault("")
            .takeIf { it.isNotBlank() }
    }

    private fun excerpt(line: String, query: String, maxChars: Int = 72): String {
        val hit = line.indexOf(query, ignoreCase = true).coerceAtLeast(0)
        val start = (hit - 16).coerceAtLeast(0)
        val end = (start + maxChars).coerceAtMost(line.length)
        return buildString {
            if (start > 0) append("…")
            append(line.substring(start, end))
            if (end < line.length) append("…")
        }
    }
}
