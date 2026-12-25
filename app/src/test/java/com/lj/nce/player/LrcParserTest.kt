package com.lj.nce.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * LRC 容错解析器测试。样本全部取自 tools/audit_lrc.py 的真实审计结果
 * （lrc_audit.json）。
 */
class LrcParserTest {

    @Test
    fun `标准形态正常解析`() {
        val r = LrcParser.parse("[00:01.50]Excuse me! | 打扰一下！")
        assertEquals(1, r.lines.size)
        assertEquals(1500 - 300, r.lines[0].startMs)   // TIME_OFFSET 0.3s
        assertEquals("Excuse me!", r.lines[0].en)
        assertEquals("打扰一下！", r.lines[0].zh)
        assertTrue(!r.lines[0].repaired)
    }

    @Test
    fun `缺冒号的畸形时间戳被还原`() {
        // 真实样本：NCE1 115&116.Knock, Knock
        val r = LrcParser.parse("[0007.820]Hello, Helen. | 你好，海伦。")
        assertEquals(1, r.lines.size)
        assertEquals(7820 - 300, r.lines[0].startMs)
        assertTrue(r.lines[0].repaired)
    }

    @Test
    fun `分钟三位以上的畸形时间戳被还原`() {
        // 真实样本：[000:53.22]
        val r = LrcParser.parse("[000:53.22]Hello, Helen. | 你好，海伦。")
        assertEquals(1, r.lines.size)
        assertEquals(53220 - 300, r.lines[0].startMs)
        // 分钟位数异常仍走标准正则分支，不算「修复」——与 audit_lrc.py 口径一致
        assertTrue(!r.lines[0].repaired)
    }

    @Test
    fun `秒三位被还原`() {
        val r = LrcParser.parse("[00:013.202]Test line | 测试")
        assertEquals(1, r.lines.size)
        assertEquals(13202 - 300, r.lines[0].startMs)
    }

    @Test
    fun `小数一位被补齐`() {
        val r = LrcParser.parse("[00:21.0]Test line | 测试")
        assertEquals(1, r.lines.size)
        assertEquals(21000 - 300, r.lines[0].startMs)
    }

    @Test
    fun `只有时间戳没有文本的行被正确丢弃`() {
        // 真实样本：NCE3(85) 26. Wanted: A Large Biscuit Tin
        val r = LrcParser.parse("[02:31.781]")
        assertEquals(0, r.lines.size)
        assertEquals(1, r.rawLineCount)
    }

    @Test
    fun `元数据标签被跳过`() {
        val r = LrcParser.parse(
            """
            [ti:Title]
            [ar:Artist]
            [al:Album]
            [00:01.00]Real line | 真句子
            """.trimIndent()
        )
        assertEquals(1, r.lines.size)
        assertEquals("Real line", r.lines[0].en)
    }

    @Test
    fun `无中文的行 zh 为 null`() {
        val r = LrcParser.parse("[00:01.00]No Chinese here")
        assertEquals(1, r.lines.size)
        assertNull(r.lines[0].zh)
    }

    @Test
    fun `首句为负时被 clamp 到 0`() {
        // 0.1s 减去 0.3s 偏移后为负
        val r = LrcParser.parse("[00:00.10]First line")
        assertEquals(0, r.lines[0].startMs)
    }

    @Test
    fun `乱序时间戳被排序`() {
        // 时间戳 5s / 1s / 3s，减 0.3s 偏移后仍是 4.7 / 0.7 / 2.7 → 排序后 First Third Second
        val r = LrcParser.parse(
            """
            [00:05.00]Second
            [00:01.00]First
            [00:03.00]Third
            """.trimIndent()
        )
        assertEquals(listOf("First", "Third", "Second"), r.lines.map { it.en })
    }

    @Test
    fun `句长下限保护`() {
        val lines = listOf(
            LrcParser.Line(1000, "A", null, "[00:01.00]", false),
            LrcParser.Line(1000, "B", null, "[00:01.00]", false)   // 时间戳完全相同
        )
        val end = LrcParser.endOf(lines, 0, durationMs = 5000)
        assertTrue("句长必须 > 0", end > lines[0].startMs)
        assertEquals(1000 + LrcParser.MIN_SENTENCE_MS, end)
        // 单句循环用 endOf 做回跳边界：end > start 才不会「立刻回跳」死循环
        assertTrue("单句循环边界必须严格大于起点", end > lines[0].startMs)
    }

    /**
     * NCE3(85) 45 课真实样本：两句时间戳完全相同。
     * 这是退化保护的唯一真实样本，必须保证解析后 endOf 仍能推进。
     */
    @Test
    fun `时间戳完全相同的真实样本不会卡住单句循环`() {
        val r = LrcParser.parse(
            """
            [00:10.00]First sentence | 第一句
            [00:10.00]Second sentence | 第二句
            [00:15.00]Third sentence | 第三句
            """.trimIndent()
        )
        assertEquals(3, r.lines.size)
        assertEquals(r.lines[0].startMs, r.lines[1].startMs)   // 确认样本确实是重复时间戳
        // 两句的回跳边界都必须 > 起点
        assertTrue(LrcParser.endOf(r.lines, 0, 20_000) > r.lines[0].startMs)
        assertTrue(LrcParser.endOf(r.lines, 1, 20_000) > r.lines[1].startMs)
    }

    @Test
    fun `indexAt 定位所在句`() {
        val lines = listOf(
            LrcParser.Line(1000, "A", null, "", false),
            LrcParser.Line(3000, "B", null, "", false),
            LrcParser.Line(5000, "C", null, "", false)
        )
        assertEquals(-1, LrcParser.indexAt(lines, 500))
        assertEquals(0, LrcParser.indexAt(lines, 1000))
        assertEquals(0, LrcParser.indexAt(lines, 2999))
        assertEquals(1, LrcParser.indexAt(lines, 3000))
        assertEquals(2, LrcParser.indexAt(lines, 9999))
    }

    @Test
    fun `endOf 最后一句用音频时长兜底`() {
        val lines = listOf(LrcParser.Line(1000, "A", null, "", false))
        assertEquals(9000, LrcParser.endOf(lines, 0, durationMs = 9000))
    }

    @Test
    fun `英文原文取第一个竖线前的内容`() {
        val r = LrcParser.parse("[00:01.00]English part | 中文部分")
        assertEquals("English part", r.lines[0].en)
        assertEquals("中文部分", r.lines[0].zh)
    }

    @Test
    fun `rawTs 保留原始时间戳串`() {
        val r = LrcParser.parse("[000:53.22]Hello | 你好")
        assertNotNull(r.lines[0].rawTs)
        assertTrue(r.lines[0].rawTs.startsWith("["))
    }

    // ── 2026-12-16 新增：单句循环与 seek 精度相关（docs/14 §2） ─────────

    /**
     * 句子终点 = 下一句起点（不再取 maxOf(next, cur+150)）。
     *
     * 这是「单句循环不串音」的前提：回跳边界必须精确落在下一句开头，
     * 否则本句尾部会被截断或下一句开头会漏进来。
     */
    @Test
    fun `endOf 精确取下一句起点`() {
        val lines = listOf(
            LrcParser.Line(1000, "A", null, "", false),
            LrcParser.Line(1200, "B", null, "", false),   // 挨得很近
            LrcParser.Line(5000, "C", null, "", false)
        )
        assertEquals(1200, LrcParser.endOf(lines, 0, durationMs = 9000))
        assertEquals(5000, LrcParser.endOf(lines, 1, durationMs = 9000))
    }

    /**
     * seek 到句首后，解码帧粒度会让 position 短暂落在句首之前几十毫秒。
     * 带容差的高亮判定必须仍判为这一句 —— 否则用户会看到
     * 「点句子先跳到上一句一下，然后再往下」。
     */
    @Test
    fun `带容差判定在句首前几十毫秒仍判为本句`() {
        val lines = listOf(
            LrcParser.Line(1000, "A", null, "", false),
            LrcParser.Line(3000, "B", null, "", false),
            LrcParser.Line(5000, "C", null, "", false)
        )
        // 精确落在句首 → 判为本句
        assertEquals(1, LrcParser.indexAtWithTolerance(lines, 3000))
        // 帧误差：落在句首前 40ms → 仍判为本句
        assertEquals(1, LrcParser.indexAtWithTolerance(lines, 2960))
        // 超出容差窗口 → 判为上一句
        assertEquals(0, LrcParser.indexAtWithTolerance(lines, 2800))
    }

    @Test
    fun `带容差判定在第一句之前也能正确落位`() {
        val lines = listOf(
            LrcParser.Line(1000, "A", null, "", false),
            LrcParser.Line(3000, "B", null, "", false)
        )
        assertEquals(0, LrcParser.indexAtWithTolerance(lines, 960))
        assertEquals(-1, LrcParser.indexAtWithTolerance(lines, 500))
    }

    /** 两句挨得近时，精确命中本句就不该提前跳到下一句 */
    @Test
    fun `带容差判定在两句相邻时不会提前跳句`() {
        val lines = listOf(
            LrcParser.Line(1000, "A", null, "", false),
            LrcParser.Line(1100, "B", null, "", false)
        )
        // 正好落在 A 的句首 → 判 A
        assertEquals(0, LrcParser.indexAtWithTolerance(lines, 1000))
        // 落在 A 内但距 B 只有 50ms → 仍判 A（因为离 A 更近）
        assertEquals(0, LrcParser.indexAtWithTolerance(lines, 1050))
        // 落在 B 的句首 → 判 B
        assertEquals(1, LrcParser.indexAtWithTolerance(lines, 1100))
    }
}
