package com.lj.nce.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** 播放进度。写入时机见 docs/02 §5.5：播放中每 5s / 暂停 / 切课 / onStop。 */
@Entity("progress")
data class ProgressEntity(
    @PrimaryKey val unitId: String,
    val positionMs: Long,
    val updatedAt: Long
)
