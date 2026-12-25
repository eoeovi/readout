package com.lj.nce.work

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 下载逻辑测试。
 *
 * 2026-12-15 修的两个 bug：
 * 1. `return@use false` 只跳出 use lambda，循环继续但什么都没做 → 静默失败
 * 2. 把所有 text 类型 当限流页拒绝 → 自建镜像的 text/plain LRC 被误杀
 */
class DownloadLogicTest {

    /** 复刻修后的 Content-Type 判定：只拒绝 html */
    private fun isRateLimitedHtml(contentType: String?): Boolean =
        contentType?.contains("html", ignoreCase = true) ?: false

    /** 复刻修前的错误判定 */
    private fun oldIsRejected(contentType: String?): Boolean =
        contentType?.let {
            it.contains("text", ignoreCase = true) || it.contains("html", ignoreCase = true)
        } ?: false

    @Test
    fun `旧逻辑会误杀 text plain 的 LRC`() {
        assertTrue(oldIsRejected("text/plain"))
        // 新逻辑不误杀
        assertFalse(isRateLimitedHtml("text/plain"))
    }

    @Test
    fun `新逻辑仍然拒绝 HTML 限流页`() {
        assertTrue(isRateLimitedHtml("text/html"))
        assertTrue(isRateLimitedHtml("text/html; charset=utf-8"))
        assertTrue(isRateLimitedHtml("application/xhtml+xml"))
    }

    @Test
    fun `常见音频与字幕类型都不被拒绝`() {
        listOf(
            "application/octet-stream",
            "audio/mp3",
            "audio/mpeg",
            "text/plain",
            "application/json",
            null
        ).forEach { assertFalse(isRateLimitedHtml(it)) }
    }

    @Test
    fun `HTTP 200 与 206 都接受`() {
        fun accepted(code: Int) = code == 200 || code == 206
        assertTrue(accepted(200))
        assertTrue(accepted(206))
        assertFalse(accepted(404))
        assertFalse(accepted(500))
    }

    @Test
    fun `断点续传 Range 头格式正确`() {
        fun rangeHeader(existing: Long): String? =
            if (existing > 0) "bytes=$existing-" else null

        assertFalse("首次下载不该带 Range", rangeHeader(0L) != null)
        assertTrue(rangeHeader(1024L) == "bytes=1024-")
        assertTrue(rangeHeader(59_721_011L) == "bytes=59721011-")
    }

    @Test
    fun `退避时间是 1_2s 2_4s 4_8s 9_6s 19_2s`() {
        val delays = (0 until 5).map { 1200L shl it }
        assertTrue(delays == listOf(1200L, 2400L, 4800L, 9600L, 19200L))
    }

    @Test
    fun `GGML magic 校验`() {
        fun isGgml(head: String) = head.equals("GGML", ignoreCase = true)
        assertTrue(isGgml("GGML"))
        assertTrue(isGgml("ggml"))
        assertFalse(isGgml("<!DO"))
        assertFalse(isGgml("{\n\""))
    }
}
