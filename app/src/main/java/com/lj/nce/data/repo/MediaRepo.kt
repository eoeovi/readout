package com.lj.nce.data.repo

import com.lj.nce.data.local.AppDatabase
import com.lj.nce.data.local.entity.LineEntity
import com.lj.nce.data.local.entity.unitIdOf
import com.lj.nce.player.LrcParser
import java.io.File

/**
 * 课文仓库。规则见 docs/02 §4.3：
 * - .lrc 文件是权威副本（离线可用的保证），line 表只是解析缓存
 * - 按需解析：首次打开该课时解析 LRC 写入，之后秒开；LRC 变更时重解析覆盖
 */
class MediaRepo(
    private val db: AppDatabase,
    private val catalogRepo: CatalogRepository
) {

    data class UnitContent(
        val unitId: String,
        val title: String,
        val lines: List<LrcParser.Line>,
        val fromCache: Boolean,
        val anomaly: Boolean
    )

    /**
     * 取一课的课文。优先读本地 .lrc 文件；没有本地文件则尝试从网络拉并落盘。
     */
    suspend fun loadUnit(
        context: android.content.Context,
        bookKey: String,
        idx: Int,
        allowNetwork: Boolean = true
    ): UnitContent {
        val unitId = unitIdOf(bookKey, idx)
        val lrcFile = catalogRepo.mediaFile(context, bookKey, idx, "lrc")

        // 1) 已有本地 lrc → 解析（带缓存判定）
        if (lrcFile.exists() && lrcFile.length() > 0) {
            val cached = db.lineDao().byUnit(unitId)
            if (cached.isNotEmpty()) {
                val lines = cached.map { LrcParser.Line(it.startMs, it.en, it.zh, "", it.repaired) }
                return UnitContent(unitId, "", lines, fromCache = true, anomaly = false)
            }
            val parsed = parseAndStore(lrcFile, unitId)
            return UnitContent(unitId, "", parsed.lines, fromCache = false, anomaly = parsed.anomaly)
        }

        // 2) 没有本地文件 → 网络拉
        if (!allowNetwork) {
            val cached = db.lineDao().byUnit(unitId)
            val lines = cached.map { LrcParser.Line(it.startMs, it.en, it.zh, "", it.repaired) }
            return UnitContent(unitId, "", lines, fromCache = true, anomaly = false)
        }
        return UnitContent(unitId, "", emptyList(), fromCache = false, anomaly = false)
    }

    /** 解析 LRC 文件并写入 line 表（缓存） */
    suspend fun parseAndStore(lrcFile: File, unitId: String): ParseOutcome {
        val text = lrcFile.readText(Charsets.UTF_8)
        val result = LrcParser.parse(text)
        val lines = result.lines
        if (lines.isNotEmpty()) {
            val durationMs = (lines.last().startMs + LrcParser.MIN_SENTENCE_MS).toLong()
            val entities = lines.mapIndexed { i, l ->
                LineEntity(
                    unitId = unitId,
                    idx = i,
                    startMs = l.startMs,
                    endMs = LrcParser.endOf(lines, i, durationMs),
                    en = l.en,
                    zh = l.zh,
                    repaired = l.repaired
                )
            }
            db.lineDao().upsertAll(entities)
        }
        val anomaly = result.malformedCount > 0 || result.rawLineCount != result.lines.size
        return ParseOutcome(lines, anomaly, result.rawLineCount, result.lines.size)
    }

    data class ParseOutcome(
        val lines: List<LrcParser.Line>,
        val anomaly: Boolean,
        val rawLineCount: Int,
        val parsedLineCount: Int
    )
}
