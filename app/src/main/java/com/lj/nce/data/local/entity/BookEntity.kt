package com.lj.nce.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 课本目录。字段取值规则见 docs/02 §2.1：
 * - title 用 data.json.title（美音册的 book.json.name 全是 "NCE"，不可用）
 * - accent 由 key 是否含 "(85)" 推断（数据源无口音字段）
 */
@Entity("book")
data class BookEntity(
    @PrimaryKey val key: String,      // "NCE2" / "NCE2(85)"
    val title: String,
    val level: String,                // "2nd Level"
    val accent: String,               // "US" / "UK"
    val coverUrl: String?,
    val source: String,               // 资源根地址
    val unitCount: Int,
    val orderIndex: Int
)
