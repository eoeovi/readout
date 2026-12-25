package com.lj.nce.data.repo

import com.lj.nce.data.local.entity.ExerciseItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本地判分器测试。规则见 docs/08 §3.3。
 */
class LocalGraderTest {

    private fun cqItem(no: Int, prompt: String, answer: String?) =
        ExerciseItemEntity(
            id = "NCE2#003#cq#$no",
            exerciseId = "NCE2#003#cq",
            idx = no - 1,
            prompt = prompt,
            answer = answer,
            hint = null,
            demoLines = null,
            refQuestion = null
        )

    @Test
    fun `完全一致判正确`() {
        val g = LocalGrader.grade("cq", cqItem(1, "Where did you go?", "Italy."), "Italy.")
        assertTrue(g is Grade.Correct)
    }

    @Test
    fun `忽略大小写与末尾标点`() {
        val g = LocalGrader.grade("cq", cqItem(1, "Where did you go?", "Italy."), "italy")
        assertTrue(g is Grade.Correct)
    }

    @Test
    fun `关键词部分匹配判部分对`() {
        val g = LocalGrader.grade("cq", cqItem(1, "What?", "In public gardens."), "in public garden")
        // 词形归一后 gardens == garden，全部内容词命中 → Correct（docs/15 §6 优化）
        assertTrue(g is Grade.Correct)
    }

    @Test
    fun `去掉冠词介词后语义相同判正确`() {
        // 参考答案有 "To the"，用户只答 "The theatre." —— 语义完全一样。
        // 旧逻辑逐词命中 2/3 只判 Partial，新逻辑去虚词后 1/1 判 Correct。
        val g = LocalGrader.grade(
            "cq", cqItem(1, "Where did you go?", "To the theatre."), "The theatre."
        )
        assertTrue("期望 Correct，实际 $g", g is Grade.Correct)
    }

    @Test
    fun `同义改写判正确`() {
        // theater 是 theatre 的美式拼写，属于同义词表
        val g = LocalGrader.grade(
            "cq", cqItem(1, "Where did you go?", "To the theatre."), "To the theater."
        )
        assertTrue("期望 Correct，实际 $g", g is Grade.Correct)
    }

    @Test
    fun `复数与过去式归一`() {
        val g = LocalGrader.grade(
            "cq", cqItem(1, "What did he buy?", "He bought two books."),
            "he buy two book"
        )
        assertTrue("期望 Correct（bought/buy 无法归一，但 books/book 可以）", g is Grade.Partial || g is Grade.Correct)
    }

    @Test
    fun `完全不对判错并给参考答案`() {
        val g = LocalGrader.grade("cq", cqItem(1, "What?", "Italy."), "France")
        assertTrue(g is Grade.Wrong)
        assertTrue((g as Grade.Wrong).feedback.contains("Italy"))
    }

    @Test
    fun `空答案不判`() {
        val g = LocalGrader.grade("cq", cqItem(1, "What?", "Italy."), "   ")
        assertTrue(g is Grade.Advice)
    }

    @Test
    fun `partial 与 wrong 都进错题本`() {
        assertTrue(Grade.Partial("x").inWrongBook)
        assertTrue(Grade.Wrong("x").inWrongBook)
        assertTrue(!Grade.Correct("x").inWrongBook)
        assertTrue(!Grade.Advice("x").inWrongBook)
    }

    @Test
    fun `Topics 只给建议不判对错`() {
        val item = cqItem(1, "How did you spend your holidays?", null)
        val g = LocalGrader.grade("tp", item, "I went to Italy with my friends last summer.")
        assertTrue(g is Grade.Advice)
        assertTrue(!g.inWrongBook)
    }

    @Test
    fun `Summary 覆盖足够判正确`() {
        val item = ExerciseItemEntity(
            id = "NCE2#003#sw#1",
            exerciseId = "NCE2#003#sw",
            idx = 0,
            prompt = "用 3~5 句话概括这个故事",
            answer = "Postcards always spoil the writer's holidays. He spent his holidays in Italy last summer.",
            hint = null, demoLines = null, refQuestion = null
        )
        val g = LocalGrader.grade(
            "sw", item,
            "Postcards always spoil the writer's holidays. He spent his holidays in Italy last summer."
        )
        assertTrue(g is Grade.Correct)
    }

    @Test
    fun `Ask me if 需要疑问句`() {
        val item = ExerciseItemEntity(
            id = "NCE2#003#am#1",
            exerciseId = "NCE2#003#am",
            idx = 0,
            prompt = "I went to Italy for my summer holidays. (Where)",
            answer = null,
            hint = "Where",
            demoLines = null,
            refQuestion = "Where did you go for your summer holidays?"
        )
        // 陈述句 → 错
        assertTrue(LocalGrader.grade("am", item, "I went to Italy") is Grade.Wrong)
        // 疑问句 + 助动词前置 → 对
        assertTrue(LocalGrader.grade("am", item, "Did you go to Italy?") is Grade.Correct)
        // 结构对但漏问号 → 部分对
        assertTrue(LocalGrader.grade("am", item, "Did you go to Italy") is Grade.Partial)
        // 疑问词前置 → 对
        assertTrue(LocalGrader.grade("am", item, "Where did you go to Italy?") is Grade.Correct)
    }

    @Test
    fun `Pattern drill 判句型关键词`() {
        val item = ExerciseItemEntity(
            id = "NCE2#003#pd#1",
            exerciseId = "NCE2#003#pd",
            idx = 0,
            prompt = "go out/play cards -during the week",
            answer = null,
            hint = null,
            demoLines = "T: go abroad -in term-time\nS1: Do you ever go abroad in term-time?\nS2: Yes, I went abroad last term.",
            refQuestion = null
        )
        val g = LocalGrader.grade("pd", item, "Do you ever go abroad in term-time? Yes, I went abroad last term.")
        assertTrue(g is Grade.Correct)
    }

    @Test
    fun `Tell the story 数线索覆盖`() {
        val item = ExerciseItemEntity(
            id = "NCE2#003#ts#1",
            exerciseId = "NCE2#003#ts",
            idx = 0,
            prompt = "Postcards -spoil -holidays\nsummer -Italy\nnever -early -Sundays",
            answer = null,
            hint = null, demoLines = null, refQuestion = null
        )
        val full = LocalGrader.grade(
            "ts", item,
            "Postcards always spoil my holidays. I spent the summer in Italy. I never get up early on Sundays."
        )
        assertTrue(full is Grade.Correct)
    }

    @Test
    fun `verdict 映射正确`() {
        assertEquals("correct", Grade.Correct("").verdict)
        assertEquals("partial", Grade.Partial("").verdict)
        assertEquals("wrong", Grade.Wrong("").verdict)
        assertEquals("advice", Grade.Advice("").verdict)
        assertEquals(null, Grade.Grading.verdict)
    }
}
