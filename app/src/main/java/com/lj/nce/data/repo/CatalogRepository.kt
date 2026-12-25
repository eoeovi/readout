package com.lj.nce.data.repo

import com.lj.nce.data.local.AppDatabase
import com.lj.nce.data.local.entity.BookEntity
import com.lj.nce.data.local.entity.UnitEntity
import com.lj.nce.data.local.entity.unitIdOf
import com.lj.nce.data.remote.CatalogApi
import com.lj.nce.data.remote.UrlBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 目录仓库。规则见 docs/02 §2.4.1：
 * - catalog 必须缓存 + 容错：拉取失败用缓存数据，提示「目录更新失败，显示的是上次同步的内容」，不阻塞启动
 * - 未知 key 兜底：用户选中的册刷新后消失 → 保留本地数据 + 提示「该册已下架」
 * - 首启体验：没网也能进 App 看到书架；首次装机没缓存时提示「需要联网一次」但不卡死
 */
class CatalogRepository(
    private val db: AppDatabase,
    private val api: CatalogApi
) {

    sealed class SyncResult {
        data class Success(val books: Int, val units: Int, val fromCache: Boolean) : SyncResult()
        data class Failed(val message: String, val hasCache: Boolean) : SyncResult()
    }

    /** 拉目录 → 逐册拉 book.json → 入库 */
    suspend fun sync(catalogUrl: String): SyncResult = withContext(Dispatchers.IO) {
        try {
            val refs = api.fetchCatalog(catalogUrl)
            var totalUnits = 0

            refs.forEachIndexed { orderIndex, ref ->
                val meta = runCatching { api.fetchBookMeta(ref.path) }.getOrNull()
                if (meta == null) return@forEachIndexed

                db.bookDao().upsertAll(
                    listOf(
                        BookEntity(
                            key = ref.key,
                            title = ref.title,                 // 用 data.json.title，美音册的 book.json.name 全是 "NCE"
                            level = meta.level,
                            accent = UrlBuilder.accentOf(ref.key),
                            coverUrl = UrlBuilder.coverUrl(ref.path, meta.cover),
                            source = ref.path,
                            unitCount = meta.units.size,
                            orderIndex = orderIndex
                        )
                    )
                )

                // 保留本地下载状态：只更新元信息，不覆盖 downloadState
                val existing = db.unitDao().byBook(ref.key)
                val stateMap = existing.associateBy { it.idx }

                db.unitDao().upsertAll(
                    meta.units.mapIndexed { idx, u ->
                        val prev = stateMap[idx]
                        UnitEntity(
                            bookKey = ref.key,
                            idx = idx,
                            title = u.title,
                            filename = u.filename,
                            audioUrl = UrlBuilder.mediaUrl(ref.path, u.filename, "mp3"),
                            lrcUrl = UrlBuilder.mediaUrl(ref.path, u.filename, "lrc"),
                            durationMs = prev?.durationMs,
                            sizeBytes = prev?.sizeBytes,
                            downloadState = prev?.downloadState ?: 0,
                            rawLineCount = prev?.rawLineCount ?: 0,
                            parsedLineCount = prev?.parsedLineCount ?: 0,
                            lrcAnomaly = prev?.lrcAnomaly ?: false
                        )
                    }
                )
                totalUnits += meta.units.size
            }

            val bookCount = db.bookDao().all().size
            SyncResult.Success(bookCount, totalUnits, fromCache = false)
        } catch (e: Exception) {
            val cached = db.bookDao().all()
            SyncResult.Failed(e.message ?: "未知错误", cached.isNotEmpty())
        }
    }

    /** 本地媒体目录：files/media/{bookKey}/{idx}.mp3 + 同名 .lrc */
    fun mediaDir(context: android.content.Context, bookKey: String): File =
        File(File(context.filesDir, "media"), bookKey).apply { mkdirs() }

    fun mediaFile(context: android.content.Context, bookKey: String, idx: Int, ext: String): File {
        val dir = mediaDir(context, bookKey)
        return File(dir, "${idx.toString().padStart(3, '0')}.$ext")
    }

    /**
     * 删除一课的下载内容。
     * mp3 + lrc 一起删，清 line 缓存表，下载状态归零，但保留 progress（以后重下还能续）。
     */
    suspend fun deleteDownload(
        context: android.content.Context,
        bookKey: String,
        idx: Int
    ) {
        mediaFile(context, bookKey, idx, "mp3").delete()
        mediaFile(context, bookKey, idx, "lrc").delete()
        File(mediaDir(context, bookKey), "${idx.toString().padStart(3, '0')}.mp3.part").delete()
        File(mediaDir(context, bookKey), "${idx.toString().padStart(3, '0')}.lrc.part").delete()
        // ★ 播过即缓存后，缓存里可能还有这一课的音频。
        // 不一起删的话，课文页仍显示「已缓存 · 可离线播放」—— 状态自相矛盾。
        // audioUrl 从库里取：本方法只有 bookKey + idx，没有 UnitEntity 参数。
        db.unitDao().byIdx(bookKey, idx)?.let { unit ->
            com.lj.nce.player.MediaCache.remove(context, unit.audioUrl)
        }
        db.lineDao().deleteByUnit(unitIdOf(bookKey, idx))
        db.unitDao().setDownloadState(bookKey, idx, 0)
    }

    /** 已下载课程占用字节数 */
    fun downloadedBytes(context: android.content.Context): Long {
        val root = File(context.filesDir, "media")
        return root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** 单元是否已下载（mp3 与 lrc 都在才算） */
    suspend fun isDownloaded(context: android.content.Context, bookKey: String, idx: Int): Boolean {
        val mp3 = mediaFile(context, bookKey, idx, "mp3")
        val lrc = mediaFile(context, bookKey, idx, "lrc")
        return mp3.exists() && mp3.length() > 0 && lrc.exists() && lrc.length() > 0
    }
}
