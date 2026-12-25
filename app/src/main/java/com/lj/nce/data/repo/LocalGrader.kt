package com.lj.nce.data.repo

import com.lj.nce.data.local.entity.ExerciseItemEntity

/**
 * 判定结果。三态 + advice（只给建议不判定）+ grading（进行中）。
 */
sealed class Grade {
    object Grading : Grade()
    data class Correct(val feedback: String) : Grade()
    data class Partial(val feedback: String) : Grade()
    data class Wrong(val feedback: String) : Grade()
    data class Advice(val feedback: String) : Grade()

    /** 是否进错题本（docs/08 §6.3：答错或部分对都收录） */
    val inWrongBook: Boolean
        get() = this is Partial || this is Wrong

    val verdict: String?
        get() = when (this) {
            is Correct -> "correct"
            is Partial -> "partial"
            is Wrong -> "wrong"
            is Advice -> "advice"
            is Grading -> null
        }
}

/**
 * 本地判分器。有参考答案的题走这里，没 key / 离线时也能用。
 *
 * 评分要求见 docs/08 §3.3：
 * - Comprehension: 语义正确即可，不要求措辞一致
 * - Ask me if: 疑问句结构是否正确（助动词前置、语序）
 * - Pattern drill / Tell the story: 是否用到了本课句型，不要求逐字一致
 * - Topics: 是否有实质内容，不评判观点
 * - Summary: 是否覆盖关键信息
 */
object LocalGrader {

    /**
     * 不改写的语言虚词 —— 判语义时它们不该算命中分。
     *
     * 例：参考答案 "To the theatre."，用户答 "The theatre." 语义完全正确，
     * 但逐词命中只有 2/3 = 0.67（勉强 Partial）。去掉 to/the 后应该是 1/1 = Correct。
     */
    private val FUNCTION_WORDS = setOf(
        "a", "an", "the", "to", "of", "in", "on", "at", "by", "for", "with",
        "from", "about", "into", "over", "under", "and", "or", "but",
        "is", "are", "was", "were", "be", "been", "being", "do", "does", "did",
        "have", "has", "had", "will", "would", "can", "could", "shall", "should",
        "may", "might", "must", "there", "here", "that", "this", "it"
    )

    /**
     * 常见同义改写（docs/15 §6 · 本地批改优化）。
     *
     * 本地判分不是 AI，不可能覆盖所有同义表达；这里只收 NCE 课后题里
     * 最高频的几组，把「明显同义却被判错」的情况挡掉。
     */
    private val SYNONYMS: Map<String, Set<String>> = mapOf(
        "theatre" to setOf("theater", "cinema"),
        "seat" to setOf("chair"),
        "interesting" to setOf("fun", "enjoyable"),
        "play" to setOf("show", "drama"),
        "loudly" to setOf("aloud", "noisily"),
        "angry" to setOf("mad"),
        "answer" to setOf("reply", "respond"),
        "buy" to setOf("purchase", "get"),
        "want" to setOf("wish", "desire"),
        "help" to setOf("assist"),
        "begin" to setOf("start", "commence"),
        "arrive" to setOf("reach", "get"),
        "leave" to setOf("depart", "go"),
        "quickly" to setOf("fast", "rapidly"),
        "slowly" to setOf("gradually"),
        "big" to setOf("large", "huge"),
        "small" to setOf("little", "tiny"),
        "happy" to setOf("glad", "pleased"),
        "sad" to setOf("unhappy", "upset")
    )

    fun normalize(s: String): String =
        s.trim().lowercase()
            .replace(Regex("[.?!？,，]+$"), "")
            .replace('’', '\'')
            .replace(Regex("\\s+"), " ")

    private fun words(s: String) = normalize(s).split(" ").filter { it.isNotBlank() }

    /** 词形归一：去常见复数/过去式后缀，让 "books" 命中 "book" */
    private fun stem(w: String): String = when {
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 4 && w.endsWith("es") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
        w.length > 4 && w.endsWith("ed") -> w.dropLast(2).let { if (it.endsWith("i")) it.dropLast(1) + "y" else it }
        w.length > 4 && w.endsWith("ing") -> w.dropLast(3)
        else -> w
    }

    /**
     * 内容词（去虚词 + 词形归一）。
     *
     * ★ 不在这里展开同义词 —— 展开会把分母撑大
     * （"theatre" 展开成 3 个词，用户答 "theater" 只命中 2 个 → 误判 Partial）。
     * 同义词只在 `sameWord()` 里做一对一匹配用。
     */
    private fun contentWords(s: String): Set<String> =
        words(s)
            .map(::stem)
            .filter { it !in FUNCTION_WORDS && it.length > 1 }
            .toSet()

    /** 两个词是否算"同一个意思"（含词形归一与同义词表） */
    private fun sameWord(a: String, b: String): Boolean {
        if (a == b) return true
        val sa = stem(a)
        val sb = stem(b)
        if (sa == sb) return true
        // 同义词表按「组内任一词 ↔ 组内任一词」匹配，不关心方向
        for ((key, group) in SYNONYMS) {
            val whole = group + key
            if (sa in whole && sb in whole) return true
        }
        return false
    }

    fun grade(kind: String, item: ExerciseItemEntity, userText: String): Grade {
        val u = normalize(userText)
        if (u.isEmpty()) return Grade.Advice("还没写内容")

        return when (kind) {
            "cq" -> gradeComprehension(item, u)
            // 问号判断必须用原始文本 —— normalize 会把末尾的 ? 一并删掉
            "am" -> gradeAskMe(item, userText.trim())
            "pd" -> gradePattern(item, u)
            "ts" -> gradeStory(item, u)
            "tp" -> Grade.Advice("有实质内容；可再举一个具体例子。")
            "sw" -> gradeSummary(item, u)
            else -> Grade.Advice("对照示范再练一遍。")
        }
    }

    private fun gradeComprehension(item: ExerciseItemEntity, u: String): Grade {
        val a = normalize(item.answer ?: "")
        if (a.isEmpty()) return Grade.Advice("对照课本答案自己判断。")
        if (u == a) return Grade.Correct("语义正确，时态一致。")

        // ★ 用内容词比对，不再逐词严格命中（docs/15 §6）
        // 去掉 to/the/a 这类虚词，再做词形归一 + 同义词匹配。
        // 这样 "The theatre." 对 "To the theatre." 是 Correct，而不是 0.67 的 Partial。
        val answerWords = contentWords(a)
        val userWords = contentWords(u)
        if (answerWords.isEmpty()) return Grade.Advice("对照课本答案自己判断。")

        val hit = answerWords.count { aw -> userWords.any { uw -> sameWord(aw, uw) } }
        val ratio = hit.toDouble() / answerWords.size
        val extra = userWords.count { uw -> answerWords.none { aw -> sameWord(aw, uw) } }
        return when {
            // 参考答案的内容词全中，且没有明显多余内容 → 视作同义改写，判对
            hit == answerWords.size && extra <= 1 ->
                Grade.Correct("语义正确，表达可以更自然。")
            ratio >= 0.6 -> Grade.Partial("关键词对了，答案再补完整。")
            else -> Grade.Wrong("参考答案：${item.answer}")
        }
    }

    private fun gradeAskMe(item: ExerciseItemEntity, rawText: String): Grade {
        // 判的是**用户答案**是不是疑问句，不是题干（题干本来就是陈述句）
        val hasQuestionMark = rawText.endsWith("?") || rawText.endsWith("？")
        // 疑问词前置检查：句首应是助动词或疑问词
        val first = normalize(rawText).split(" ").firstOrNull().orEmpty()
        val whWords = setOf("who", "what", "where", "when", "why", "how", "which", "whose")
        val auxWords = setOf(
            "did", "do", "does", "is", "are", "was", "were",
            "has", "have", "had", "can", "could", "will", "would", "should", "must"
        )
        val structureOk = first in whWords || first in auxWords

        return when {
            hasQuestionMark && structureOk ->
                Grade.Correct("疑问句结构正确，助动词前置。")
            // 结构对但漏了问号 —— 部分对，指出小问题
            !hasQuestionMark && structureOk ->
                Grade.Partial("疑问句结构对，末尾漏了问号")
            hasQuestionMark ->
                Grade.Partial("疑问词没前置，参考问法：${item.refQuestion ?: "见示范"}")
            else ->
                Grade.Wrong("这不是疑问句，参考问法：${item.refQuestion ?: "见示范"}")
        }
    }

    private fun gradePattern(item: ExerciseItemEntity, u: String): Grade {
        // demoLines 形如 "T: ...\nS1: ...\nS2: ..."
        val demo = item.demoLines.orEmpty()
        val keyWords = extractKeyWords(demo)
        if (keyWords.isEmpty()) return Grade.Advice("对照示范句再练一遍。")
        val hit = keyWords.count { u.contains(it, ignoreCase = true) }
        return when {
            hit >= keyWords.size -> Grade.Correct("句型用对了，结构正确。")
            hit >= 1 -> Grade.Partial("结构对一半，检查助动词位置。")
            else -> Grade.Wrong("对照示范句，再试一遍。")
        }
    }

    private fun gradeStory(item: ExerciseItemEntity, u: String): Grade {
        val cues = item.prompt.split(Regex("[\\s\\-]+")).filter { it.length > 2 }
        if (cues.isEmpty()) return Grade.Advice("看线索再讲一遍。")
        val hit = cues.count { u.contains(it, ignoreCase = true) }
        val ratio = hit.toDouble() / cues.size
        return when {
            ratio >= 0.8 -> Grade.Correct("线索覆盖 $hit/${cues.size}，复述完整。")
            ratio >= 0.4 -> Grade.Partial("覆盖 $hit/${cues.size}，还有线索没讲到。")
            else -> Grade.Wrong("只覆盖 $hit/${cues.size}，看线索重讲。")
        }
    }

    private fun gradeSummary(item: ExerciseItemEntity, u: String): Grade {
        val ref = normalize(item.answer.orEmpty())
        if (ref.isEmpty()) return Grade.Advice("对照课本答案自己判断。")
        val refWords = ref.split(" ").filter { it.length > 4 }
        val hit = refWords.count { u.contains(it, ignoreCase = true) }
        val ratio = hit.toDouble() / maxOf(1, refWords.size)
        return when {
            ratio >= 0.5 -> Grade.Correct("覆盖了主要情节。")
            ratio >= 0.2 -> Grade.Partial("覆盖了一部分，可再补关键信息。")
            else -> Grade.Advice("对照课本答案，看看漏了哪一环。")
        }
    }

    /** 从示范句里抽关键词（去掉人称代词和虚词） */
    private fun extractKeyWords(demo: String): List<String> {
        val stop = setOf(
            "the", "a", "an", "will", "be", "is", "are", "was", "were", "been",
            "to", "of", "in", "on", "at", "it", "he", "she", "they", "we", "you", "i"
        )
        return demo.lines()
            .flatMap { it.substringAfter(":").split(Regex("[\\s\\-,.?!']+")) }
            .map { it.lowercase() }
            .filter { it.length > 3 && it !in stop }
            .distinct()
            .take(4)
    }
}
