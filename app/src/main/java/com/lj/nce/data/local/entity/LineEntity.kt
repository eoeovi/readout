package com.lj.nce.data.local.entity

import androidx.room.Entity

/** 课文句子。line 表是解析缓存，权威副本是落盘的 .lrc 文件（docs/02 §4.3）。 */
@Entity("line", primaryKeys = ["unitId", "idx"])
data class LineEntity(
    val unitId: String,
    val idx: Int,
    val startMs: Int,
    val endMs: Int,
    val en: String,
    val zh: String?,
    val repaired: Boolean             // 是否由畸形时间戳还原而来
)
