package com.lj.nce.data.local.entity

import androidx.room.Entity

/**
 * 单元（课）。unitId 规则见 docs/02 §4.1：
 * unitId = "{bookKey}#{idx}"，idx 补零到 3 位，保证字典序 = 播放顺序。
 */
@Entity("unit", primaryKeys = ["bookKey", "idx"])
data class UnitEntity(
    val bookKey: String,
    val idx: Int,                     // 0-based
    val title: String,
    val filename: String,
    val audioUrl: String,
    val lrcUrl: String,
    val durationMs: Long?,
    val sizeBytes: Long?,
    val downloadState: Int,           // 0 未下载 / 1 下载中 / 2 已完成 / 3 失败
    val rawLineCount: Int,            // LRC 原始行数（体检用）
    val parsedLineCount: Int,         // LRC 解析成功句数（体检用）
    val lrcAnomaly: Boolean           // 解析数 < 原始数 → 列表显示「字幕异常」角标
)

fun unitIdOf(bookKey: String, idx: Int): String = "$bookKey#${idx.toString().padStart(3, '0')}"
