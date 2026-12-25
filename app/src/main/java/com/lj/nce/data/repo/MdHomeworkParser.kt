package com.lj.nce.data.repo

/**
 * 课后练习 md 解析器。逻辑移植自 tools/audit_homework.py（已在 95 课真实数据上验证）。
 *
 * 六个模块对应 PDF 原文标题：
 *   cq = Comprehension questions
 *   am = Asking questions: Ask me if…
 *   pd = Pattern drill
 *   ts = Tell the story
 *   tp = Topics for discussion
 *   sw = Key to Summary writing
 */
object MdHomeworkParser {

    /** 六类练习的顺序 = 内化阶梯顺序 */
    data class KindMeta(
        val id: String,
        val orderIndex: Int,
        val pdfTitle: String
    )

    val KINDS = listOf(
        KindMeta("cq", 1, "Comprehension questions"),
        KindMeta("am", 2, "Asking questions: Ask me if…"),
        KindMeta("pd", 3, "Pattern drill"),
        KindMeta("ts", 4, "Tell the story"),
        KindMeta("tp", 5, "Topics for discussion"),
        KindMeta("sw", 6, "Key to Summary writing")
    )

    /** PDF 标题 → kind id。用 startsWith 匹配，容忍原文里的省略号与空格差异。 */
    private fun kindOf(head: String): String? = when {
        head.startsWith("Comprehension questions") -> "cq"
        head.startsWith("Asking questions") -> "am"
        head.startsWith("Pattern drill") -> "pd"
        head.startsWith("Tell the story") -> "ts"
        head.startsWith("Topics for discussion") -> "tp"
        head.startsWith("Key to Summary writing") -> "sw"
        else -> null
    }

    data class ParsedLesson(
        val lessonNo: Int,
        val title: String,
        val sections: Map<String, String>   // kind id → 原文 body
    )

    data class ParsedItem(
        val idx: Int,
        val prompt: String,
        val answer: String?,
        val hint: String?,
        val demoLines: String?,
        val refQuestion: String?
    )

    data class ParsedGroup(
        val no: Int,
        val demo: List<String>,
        val drills: List<String>
    )

    data class ParsedLessonFull(
        val lessonNo: Int,
        val title: String,
        val cq: List<ParsedItem>,
        val am: List<ParsedItem>,
        val amDemoT: List<String>,
        val amDemoS: List<String>,
        val pd: List<ParsedGroup>,
        val ts: List<ParsedItem>,
        val tp: List<ParsedItem>,
        val sw: List<String>
    )

    // ── 切分 ─────────────────────────────────────────────────────────────

    /** 按 "# Lesson N Title" 切课；再按 "## " 切六个模块。 */
    fun splitLessons(text: String): List<ParsedLesson> {
        val chunks = Regex("(?m)^# Lesson ").split(text).drop(1)
        return chunks.mapNotNull { chunk ->
            val lines = chunk.lines()
            val head = lines.firstOrNull()?.trim().orEmpty()
            val lessonNo = head.substringBefore(' ').trim().toIntOrNull() ?: return@mapNotNull null
            val title = head.substringAfter(' ', head).trim()
            val body = lines.drop(1).joinToString("\n")
            val sections = mutableMapOf<String, String>()
            for (part in Regex("(?m)^## ").split(body).drop(1)) {
                val headText = part.substringBefore('\n').trim()
                val content = part.substringAfter('\n', "")
                val k = kindOf(headText) ?: continue
                sections[k] = content.trim()
            }
            ParsedLesson(lessonNo, title, sections)
        }
    }

    // ── 六类解析 ─────────────────────────────────────────────────────────

    /** 1 问题 (答案.) → 题目 + 参考答案 */
    fun parseComprehension(body: String): List<ParsedItem> =
        Regex("(?m)^(\\d+)\\s+(.+?)\\s*\\((.+?)\\)\\s*$")
            .findAll(body)
            .map { m ->
                ParsedItem(
                    idx = m.groupValues[1].toInt(),
                    prompt = m.groupValues[2].trim(),
                    answer = m.groupValues[3].trim(),
                    hint = null, demoLines = null, refQuestion = null
                )
            }.toList()

    /** 示范 T:/S: + 编号操练项（带提示词括号） */
    fun parseAskMe(body: String): Triple<List<ParsedItem>, List<String>, List<String>> {
        val demoT = Regex("(?m)^T:\\s*(.+)$").findAll(body).map { it.groupValues[1].trim() }.toList()
        val demoS = Regex("(?m)^S:\\s*(.+)$").findAll(body).map { it.groupValues[1].trim() }.toList()
        val items = mutableListOf<ParsedItem>()
        Regex("(?m)^(\\d+)\\s+(.+?)\\s*(\\([^)]*\\))?\\s*$").findAll(body).forEach { m ->
            val no = m.groupValues[1].toInt()
            if (no > 20) return@forEach
            items.add(
                ParsedItem(
                    idx = no,
                    prompt = m.groupValues[2].trim(),
                    answer = null,
                    hint = m.groupValues[3].trim().removePrefix("(").removeSuffix(")").trim().ifEmpty { null },
                    demoLines = null,
                    refQuestion = null
                )
            )
        }
        return Triple(items, demoT, demoS)
    }

    /** 4 组，每组：编号 → T:/S1:/S2: 示范 → 无编号的待操练项 */
    fun parsePattern(body: String): List<ParsedGroup> {
        val groups = mutableListOf<ParsedGroup>()
        var curNo: Int? = null
        var demo = mutableListOf<String>()
        var drills = mutableListOf<String>()
        fun flush() {
            curNo?.let { groups.add(ParsedGroup(it, demo.toList(), drills.toList())) }
            demo = mutableListOf()
            drills = mutableListOf()
        }
        for (raw in body.lines()) {
            val s = raw.trim()
            if (s.isEmpty()) continue
            if (s.matches(Regex("^\\d+$"))) {
                flush()
                curNo = s.toInt()
                continue
            }
            if (curNo == null) continue
            if (s.startsWith("T:") || s.startsWith("S1:") || s.startsWith("S2:")) demo.add(s)
            else drills.add(s)
        }
        flush()
        return groups
    }

    /** 关键词线索 */
    fun parseStory(body: String): List<ParsedItem> =
        Regex("(?m)^(\\d+)\\s+(.+)$").findAll(body).map {
            ParsedItem(it.groupValues[1].toInt(), it.groupValues[2].trim(), null, null, null, null)
        }.toList()

    /** 开放话题 */
    fun parseTopics(body: String): List<ParsedItem> =
        Regex("(?m)^(\\d+)\\s+(.+)$").findAll(body).map {
            ParsedItem(it.groupValues[1].toInt(), it.groupValues[2].trim(), null, null, null, null)
        }.toList()

    /** 摘要段落 */
    fun parseSummary(body: String): List<String> =
        Regex("\\n\\s*\\n").split(body).map { it.trim() }.filter { it.isNotEmpty() }

    // ── 汇总 ─────────────────────────────────────────────────────────────

    fun parseLessonFull(lesson: ParsedLesson): ParsedLessonFull {
        val (amItems, demoT, demoS) = parseAskMe(lesson.sections["am"].orEmpty())
        return ParsedLessonFull(
            lessonNo = lesson.lessonNo,
            title = lesson.title,
            cq = parseComprehension(lesson.sections["cq"].orEmpty()),
            am = amItems,
            amDemoT = demoT,
            amDemoS = demoS,
            pd = parsePattern(lesson.sections["pd"].orEmpty()),
            ts = parseStory(lesson.sections["ts"].orEmpty()),
            tp = parseTopics(lesson.sections["tp"].orEmpty()),
            sw = parseSummary(lesson.sections["sw"].orEmpty())
        )
    }

    fun parseAll(text: String): List<ParsedLessonFull> =
        splitLessons(text).map { parseLessonFull(it) }
}
