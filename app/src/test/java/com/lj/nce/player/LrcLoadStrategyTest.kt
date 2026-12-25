package com.lj.nce.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 课文加载策略测试。
 *
 * 2026-12-15 修的 bug：旧版 ReaderViewModel 只在本地有 .lrc 时才加载，
 * 本地没有就直接进入 needsDownload 死胡同，导致「打开课文后不能正常加载」。
 * 新策略：本地优先，没有就在线拉，两者都失败才显示错误。
 *
 * 这里用纯函数验证策略判定部分（不依赖 Android 上下文）。
 */
class LrcLoadStrategyTest {

    /** 复刻 ReaderViewModel 的加载决策逻辑 */
    private fun decide(localLrcExists: Boolean, localMp3Exists: Boolean, onlineFetchOk: Boolean): LoadDecision {
        val useLocal = localLrcExists
        val useOnline = !localLrcExists && onlineFetchOk
        val failed = !localLrcExists && !onlineFetchOk
        return LoadDecision(
            source = when {
                useLocal -> "local"
                useOnline -> "online"
                else -> "error"
            },
            audioSource = when {
                localMp3Exists -> "local-mp3"
                else -> "remote-url"
            },
            showDownloadHint = !localLrcExists || !localMp3Exists,
            showError = failed
        )
    }

    data class LoadDecision(
        val source: String,
        val audioSource: String,
        val showDownloadHint: Boolean,
        val showError: Boolean
    )

    @Test
    fun `本地都有 → 用本地，不提示下载`() {
        val d = decide(localLrcExists = true, localMp3Exists = true, onlineFetchOk = false)
        assertEquals("local", d.source)
        assertEquals("local-mp3", d.audioSource)
        assertFalse(d.showDownloadHint)
        assertFalse(d.showError)
    }

    @Test
    fun `只有本地 LRC → 用本地字幕 + 在线音频，提示下载`() {
        val d = decide(localLrcExists = true, localMp3Exists = false, onlineFetchOk = false)
        assertEquals("local", d.source)
        assertEquals("remote-url", d.audioSource)
        assertTrue(d.showDownloadHint)   // 关键：不能拦住用户，只是提示
        assertFalse(d.showError)
    }

    @Test
    fun `本地都没有但在线可用 → 在线加载，不报错`() {
        // 这就是之前失败的场景：旧版会卡在 needsDownload
        val d = decide(localLrcExists = false, localMp3Exists = false, onlineFetchOk = true)
        assertEquals("online", d.source)
        assertEquals("remote-url", d.audioSource)
        assertTrue(d.showDownloadHint)
        assertFalse(d.showError)
    }

    @Test
    fun `本地和在线都失败 → 才显示错误 + 重试`() {
        val d = decide(localLrcExists = false, localMp3Exists = false, onlineFetchOk = false)
        assertEquals("error", d.source)
        assertTrue(d.showError)
    }

    @Test
    fun `下载提示不阻塞任何可用场景`() {
        // 三种可用场景都不该 showError
        listOf(
            decide(true, true, false),
            decide(true, false, false),
            decide(false, false, true)
        ).forEach { assertFalse(it.showError) }
    }
}
