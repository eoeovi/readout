package com.lj.nce.data.repo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 解析器测试。用项目里的真实 md（95 课）跑，验证与 Python 版口径一致。
 * 真实 md 在项目根目录，测试时按相对路径读取。
 */
class MdHomeworkParserTest {

    private fun realMd(): String {
        val candidates = listOf(
            File("../新概念英语2 课后练习.md"),
            File("../../新概念英语2 课后练习.md"),
            File("../../../新概念英语2 课后练习.md")
        )
        val f = candidates.firstOrNull { it.exists() }
            ?: error("找不到真实 md，候选：${candidates.map { it.absolutePath }}")
        return f.readText(Charsets.UTF_8)
    }

    @Test
    fun `切分出 96 课`() {
        // 注意：旧脚本 tools/audit_homework.py 用 "\n# Lesson " 切分，漏掉了文件开头的第 1 课，
        // 所以 docs/07 §5.3 记的「95 课 / 1202 题」是漏了第 1 课的统计。
        // 本解析器用行首锚点切分，96 课全部解析到。
        val lessons = MdHomeworkParser.splitLessons(realMd())
        assertEquals(96, lessons.size)
        assertEquals(1, lessons.first().lessonNo)
        assertEquals(96, lessons.last().lessonNo)
    }

    @Test
    fun `每课都有六个模块`() {
        val lessons = MdHomeworkParser.splitLessons(realMd())
        val missing = lessons.filter { it.sections.keys.size != 6 }
        assertTrue("缺模块的课：${missing.map { it.lessonNo }}", missing.isEmpty())
    }

    @Test
    fun `第 3 课理解题 14 道且都带参考答案`() {
        val l3 = MdHomeworkParser.parseAll(realMd()).first { it.lessonNo == 3 }
        assertEquals(14, l3.cq.size)
        assertTrue(l3.cq.all { !it.answer.isNullOrBlank() })
        assertEquals("What always spoils your holidays?", l3.cq[0].prompt)
        assertEquals("Postcards do.", l3.cq[0].answer)
    }

    @Test
    fun `第 3 课 ask me if 8 条操练项带提示词`() {
        val l3 = MdHomeworkParser.parseAll(realMd()).first { it.lessonNo == 3 }
        assertEquals(8, l3.am.size)
        assertEquals("When", l3.am[0].hint)
        assertTrue(l3.amDemoT.isNotEmpty())
        assertTrue(l3.amDemoS.isNotEmpty())
    }

    @Test
    fun `pattern drill 分组带示范`() {
        val l3 = MdHomeworkParser.parseAll(realMd()).first { it.lessonNo == 3 }
        assertEquals("第 3 课实际是 3 组", 3, l3.pd.size)
        assertTrue(l3.pd.all { it.demo.isNotEmpty() })
        assertTrue(l3.pd.first().demo.any { it.startsWith("T:") })
    }

    @Test
    fun `story 与 topics 解析`() {
        val l3 = MdHomeworkParser.parseAll(realMd()).first { it.lessonNo == 3 }
        assertEquals(10, l3.ts.size)
        assertEquals(3, l3.tp.size)
        assertTrue(l3.ts.first().prompt.contains("spoil"))
    }

    @Test
    fun `summary 段落非空`() {
        val l3 = MdHomeworkParser.parseAll(realMd()).first { it.lessonNo == 3 }
        assertEquals(1, l3.sw.size)
        assertTrue(l3.sw.first().contains("Postcards always spoil"))
    }

    @Test
    fun `全量统计与 Python 版一致`() {
        val all = MdHomeworkParser.parseAll(realMd())
        val cq = all.sumOf { it.cq.size }
        val am = all.sumOf { it.am.size }
        val pd = all.sumOf { it.pd.size }
        val ts = all.sumOf { it.ts.size }
        val tp = all.sumOf { it.tp.size }
        val sw = all.sumOf { it.sw.size }
        // 用行首锚点正确切分 96 课后的实测值。
        // （旧脚本漏第 1 课的统计是 1202/920/377/838/280/122）
        assertEquals(1217, cq)
        assertEquals(928, am)
        assertEquals(381, pd)
        assertEquals(848, ts)
        assertEquals(283, tp)
        assertEquals(123, sw)
    }
}
