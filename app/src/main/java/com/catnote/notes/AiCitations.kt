package com.catnote.notes

/**
 * AI 回答的可验证来源记录：
 * - 笔记 / 中转站 / 联网结果 / 上传文件 / 图片都会得到 N1、I1、W1、F1 这样的来源编号；
 * - 模型被要求在用到来源的句子末尾写编号，回答入库前解析并去掉编号，标记 used；
 * - 只展示真实进入上下文且模型真的引用到的来源由来源面板决定。
 * 没有引用笔记/网络时，模型可以用 [K] 标明自身知识，面板会单独列出。
 */
internal data class AiCitationContext(
    val sources: List<ChatSource>,
    val idToIndex: Map<String, Int>,
    val promptSection: String,
)

internal fun buildAiCitationContext(
    notes: List<AiNote>,
    inbox: List<AiNote>,
    webResults: List<WebResult>,
    files: List<ChatAttachment>,
    images: List<ChatAttachment>,
): AiCitationContext {
    val sources = mutableListOf<ChatSource>()
    val ids = mutableListOf<String>()
    val prompt = mutableListOf<String>()

    fun add(id: String, source: ChatSource) {
        ids.add(id)
        sources.add(source)
        prompt.add("$id = ${sourceTitleForPrompt(source)}")
    }

    notes.forEachIndexed { index, note ->
        val title = note.title.ifBlank { "未命名" }
        add("N${index + 1}", ChatSource("note", title, uri = note.uri, detail = note.folder))
    }
    inbox.forEachIndexed { index, note ->
        val title = note.title.ifBlank { "未命名" }
        add("I${index + 1}", ChatSource("inbox", title, uri = note.uri, detail = "中转站"))
    }
    webResults.forEachIndexed { index, result ->
        add(
            "W${index + 1}",
            ChatSource("web", result.title.ifBlank { "网络结果 ${index + 1}" }, url = result.url, detail = "联网搜索"),
        )
    }
    var fileNo = 0
    files.forEach { file ->
        fileNo++
        add("F$fileNo", ChatSource("file", file.name.ifBlank { "文件 $fileNo" }, detail = "上传文件"))
    }
    images.forEach { image ->
        fileNo++
        add("F$fileNo", ChatSource("image", image.name.ifBlank { "图片" }, detail = "图片附件"))
    }

    val promptSection = if (prompt.isEmpty()) {
        ""
    } else {
        buildString {
            append("【来源编号】回答里如果用到下列来源，请在用到它的句子末尾标注方括号编号，例如 [N1]、[W1]；")
            append("只标注真实存在且确实用到的编号，不要编造编号。App 会在回答末尾展示来源，正文里不用另写来源清单。\n")
            append("如果没有用到任何笔记、网页、上传文件或图片，而是依据你自己的训练知识回答，请在相关句子末尾标注 [K]。\n")
            prompt.forEach { append(it).append("\n") }
        }
    }
    return AiCitationContext(
        sources = sources,
        idToIndex = ids.withIndex().associate { it.value to it.index },
        promptSection = promptSection,
    )
}

private fun sourceTitleForPrompt(source: ChatSource): String = when (source.kind) {
    "note" -> "笔记《${source.title}》" + source.detail.takeIf { it.isNotBlank() }?.let { "（分类：$it）" }.orEmpty()
    "inbox" -> "中转站《${source.title}》"
    "web" -> "联网结果《${source.title}》"
    "file" -> "文件《${source.title}》"
    "image" -> "图片《${source.title}》"
    else -> "《${source.title}》"
}

/**
 * 把回答里的 [N1] / [I1] / [W1] / [F1] / [K] 标记去掉，并把对应来源标成已引用。
 * 无效编号也只去掉，不会伪造来源；[K] 会生成一条“模型自身知识”来源。
 */
internal fun applyAiCitations(raw: String, context: AiCitationContext): Pair<String, List<ChatSource>> {
    val usedIndexes = mutableSetOf<Int>()
    var usedModelKnowledge = false
    val refRe = Regex("""\[(N|I|W|F)(\d+)]""", RegexOption.IGNORE_CASE)
    var text = refRe.replace(raw) { match ->
        val id = (match.groupValues[1] + match.groupValues[2]).uppercase()
        context.idToIndex[id]?.let { usedIndexes.add(it) }
        ""
    }
    val kRe = Regex("""\[K]""", RegexOption.IGNORE_CASE)
    if (kRe.containsMatchIn(text)) {
        usedModelKnowledge = true
        text = kRe.replace(text, "")
    }
    val sources = context.sources.mapIndexed { index, source ->
        source.copy(used = index in usedIndexes)
    }.toMutableList()
    if (usedModelKnowledge) {
        sources.add(ChatSource("model", "模型自身知识", detail = "未经联网核实", used = true))
    }
    return text.trim() to sources
}
