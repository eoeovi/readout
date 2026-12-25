package com.lj.nce.player

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/**
 * 音频持久化缓存（2026-12-16 新增，docs/14 §8）。
 *
 * ## 为什么需要
 *
 * 原来的逻辑（`ReaderViewModel`）：本地没有 mp3 就直接用 `unit.audioUrl`
 * 在线流式播放，**音频不落盘**。于是：
 *
 * - 「播过的课已经缓存过了」这个假设不成立 —— 重进还是在线流；
 * - 「下载本课」是唯一真正落盘的途径 → 用户感知为「重复下载」；
 * - 在线流上 seek 要发 HTTP Range 请求 + 缓冲 → 点一句要等很久。
 *
 * 接了本缓存后：**播过即缓存**，再次进入直接命中本地，seek 瞬时。
 *
 * ## 与显式下载目录的关系
 *
 * 两个目录刻意分开，互不覆盖：
 *
 * - 本缓存：`filesDir/media_cache/` —— LRU 自动淘汰，播放产生
 * - 显式下载：`filesDir/media/{bookKey}/{idx}.mp3` —— 用户主动下载，不自动删
 *
 * 读的时候优先用显式下载的文件（`ReaderViewModel` 已是这个顺序），
 * 其次是缓存命中，最后才走网络。
 */
object MediaCache {

    /** LRU 上限 512MB —— 约 40~60 课的音频，足够日常使用 */
    private const val MAX_BYTES = 512L * 1024 * 1024

    private const val DIR_NAME = "media_cache"

    @Volatile
    private var instance: SimpleCache? = null

    /**
     * 取全局唯一的缓存实例。
     *
     * `SimpleCache` 对同一目录只允许一个实例（否则会抛
     * `IllegalStateException: Another SimpleCache instance uses the directory`），
     * 所以这里用双重检查锁做单例。
     *
     * 进程内 `PlaybackService` 与降级用的本地 ExoPlayer 共用同一个实例。
     */
    fun get(context: Context): SimpleCache {
        instance?.let { return it }
        synchronized(this) {
            instance?.let { return it }
            val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
            val created = SimpleCache(
                dir,
                LeastRecentlyUsedCacheEvictor(MAX_BYTES),
                StandaloneDatabaseProvider(context)
            )
            instance = created
            return created
        }
    }

    /**
     * 给 ExoPlayer 用的数据源工厂：优先读缓存，未命中则走网络并写入缓存。
     */
    fun dataSourceFactory(context: Context): CacheDataSource.Factory {
        val upstream = DefaultDataSource.Factory(context)
        return CacheDataSource.Factory()
            .setCache(get(context))
            .setUpstreamDataSourceFactory(upstream)
            // FLAG_IGNORE_CACHE_ON_ERROR：缓存读取出错时回退网络，而不是直接失败
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /**
     * 某个 URL 是否已在缓存里（用于 UI 显示「已缓存 · 可离线播放」）。
     *
     * 只做「大致判断」：缓存里有这个 key 的任何 span 就算命中。
     * 完整覆盖判断需要读 CachedContent，代价高且会频繁 IO。
     */
    fun isCached(context: Context, url: String): Boolean {
        val key = cacheKey(url)
        return try {
            get(context).getCachedSpans(key).isNotEmpty()
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 删除某个 URL 的缓存内容。
     *
     * 与显式下载目录的删除配套（CatalogRepository.deleteDownload）：
     * 只删显式下载的文件会让课文页仍显示「已缓存 · 可离线播放」，
     * 状态自相矛盾。
     */
    fun remove(context: Context, url: String) {
        try {
            get(context).removeResource(cacheKey(url))
        } catch (e: Exception) {
            // 缓存未初始化或 key 不存在 —— 删除是尽力而为
        }
    }

    /** 缓存 key：与 `CacheDataSource` 默认行为一致（用 URI 字符串） */
    private fun cacheKey(url: String): String = url
}
