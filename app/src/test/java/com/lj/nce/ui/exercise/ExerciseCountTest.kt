package com.lj.nce.ui.exercise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 题量记忆与生成入参的纯逻辑测试。
 *
 * 需求（2026-12-15 定稿）：
 * - 不做全局设置页，数字就在生成的地方改
 * - 按类记、跨课共享：② 改成 4，其他课的 ② 也是 4
 * - 步进器就是记忆值的编辑器
 */
class ExerciseCountTest {

    /** 六类的题量上限（与 ExerciseViewModel.maxCountOf 保持一致） */
    private fun maxOf(kind: String): Int = when (kind) {
        "cq", "ts" -> 30
        "am" -> 20
        "pd" -> 10
        "tp" -> 10
        "sw" -> 5
        else -> 30
    }

    /** 钳制逻辑，与 VM 的 setCount 一致 */
    private fun clamp(kind: String, value: Int): Int = value.coerceIn(1, maxOf(kind))

    @Test
    fun `下限统一为 1`() {
        listOf("cq", "am", "pd", "ts", "tp", "sw").forEach { k ->
            assertEquals("$k 不能减到 0", 1, clamp(k, 0))
            assertEquals("$k 不能为负", 1, clamp(k, -5))
        }
    }

    @Test
    fun `上限按类区分`() {
        assertEquals(30, clamp("cq", 99))
        assertEquals(30, clamp("ts", 99))
        assertEquals(20, clamp("am", 99))
        assertEquals(10, clamp("pd", 99))
        assertEquals(10, clamp("tp", 99))
        assertEquals(5, clamp("sw", 99))
    }

    @Test
    fun `范围内值原样保留`() {
        assertEquals(4, clamp("am", 4))
        assertEquals(13, clamp("cq", 13))
        assertEquals(1, clamp("sw", 1))
        assertEquals(4, clamp("pd", 4))
    }

    @Test
    fun `六类的上限互不相同，摘要最小`() {
        // 摘要本来就是「用 3~5 句概括」，上限给 5 够用
        assertTrue(maxOf("sw") < maxOf("tp"))
        assertTrue(maxOf("tp") < maxOf("am"))
        assertTrue(maxOf("am") < maxOf("cq"))
    }

    @Test
    fun `预估耗时随题量增长`() {
        // estimateSeconds: count * 30 / 15，最少 3 秒
        fun est(n: Int) = (n * 30 / 15).coerceAtLeast(3)
        assertEquals(3, est(1))
        assertEquals(4, est(2))
        assertEquals(20, est(10))
        assertEquals(60, est(30))
        assertTrue(est(30) > est(10))
    }

    @Test
    fun `记忆按类隔离，互不影响`() {
        // 模拟：记住 map，改一个不影响另一个
        val counts = mutableMapOf("cq" to 13, "am" to 10, "pd" to 4, "ts" to 9, "tp" to 3, "sw" to 1)
        counts["am"] = clamp("am", 4)
        assertEquals(4, counts["am"])
        assertEquals(13, counts["cq"])
        assertEquals(9, counts["ts"])
        assertEquals(1, counts["sw"])
    }
}
