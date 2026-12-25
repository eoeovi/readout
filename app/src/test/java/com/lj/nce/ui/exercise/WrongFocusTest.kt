package com.lj.nce.ui.exercise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 错题本 → 作业页的定位逻辑。
 *
 * itemId 格式：bookKey#lessonNo#kind#idx
 *   - lessonNo 是 1-based（与 ExerciseViewModel 的构造参数一致）
 *   - idx 是题在类内的序号（0-based）
 *
 * 2026-12-16 修：错题本之前 onOpenItem 是空实现，点了没反应。
 */
class WrongFocusTest {

    /** 从 itemId 解析出（册, 课号 0-based, 类） */
    private fun parse(itemId: String): Triple<String, Int, String>? {
        val parts = itemId.split("#")
        if (parts.size < 3) return null
        val bookKey = parts[0]
        val lessonNo = parts[1].toIntOrNull() ?: return null
        val kind = parts[2]
        if (kind.isEmpty()) return null
        return Triple(bookKey, lessonNo - 1, kind)
    }

    @Test
    fun `解析出正确的册与课`() {
        val r = parse("NCE2#003#cq#2")
        assertEquals("NCE2", r!!.first)
        assertEquals(2, r.second)      // lessonNo 3 → idx 2（0-based）
        assertEquals("cq", r.third)
    }

    @Test
    fun `英音册也能解析`() {
        val r = parse("NCE2(85)#001#am#0")
        assertEquals("NCE2(85)", r!!.first)
        assertEquals(0, r.second)
        assertEquals("am", r.third)
    }

    @Test
    fun `六类都能解析出类名`() {
        listOf("cq", "am", "pd", "ts", "tp", "sw").forEach { kind ->
            val r = parse("NCE2#001#$kind#0")
            assertEquals(kind, r!!.third)
        }
    }

    @Test
    fun `格式不对返回 null`() {
        assertEquals(null, parse("NCE2"))
        assertEquals(null, parse("NCE2#003"))
        assertEquals(null, parse("NCE2#abc#cq#0"))
    }

    @Test
    fun `课号从 1 开始所以要减一`() {
        // 第 1 课 → idx 0
        assertEquals(0, parse("NCE2#001#cq#0")!!.second)
        // 第 96 课 → idx 95
        assertEquals(95, parse("NCE2#096#cq#0")!!.second)
    }

    @Test
    fun `同一课不同类的 idx 独立`() {
        val a = parse("NCE2#003#cq#2")
        val b = parse("NCE2#003#am#5")
        assertEquals(a!!.second, b!!.second)   // 同一课
        assertTrue(a.third != b.third)          // 不同类
    }
}
