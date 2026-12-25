package com.lj.nce.data.repo

import com.lj.nce.data.local.AppDatabase
import com.lj.nce.data.local.entity.ProgressEntity

/**
 * 进度仓库。写入时机见 docs/02 §5.5：
 * 播放中每 5 秒 / 暂停时 / 切课时 / onStop。
 */
class ProgressRepo(private val db: AppDatabase) {

    suspend fun get(unitId: String): Long = db.progressDao().byUnit(unitId)?.positionMs ?: 0L

    suspend fun save(unitId: String, positionMs: Long) {
        db.progressDao().upsert(
            ProgressEntity(unitId = unitId, positionMs = positionMs, updatedAt = System.currentTimeMillis())
        )
    }

    /** 书架「继续学习」用：最近有进度的一课 */
    suspend fun mostRecent(): ProgressEntity? = db.progressDao().mostRecent()

    fun startedCount() = db.progressDao().startedCount()
}
