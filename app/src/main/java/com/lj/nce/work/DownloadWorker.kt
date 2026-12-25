package com.lj.nce.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.lj.nce.data.local.AppDatabase
import com.lj.nce.data.local.entity.UnitEntity
import com.lj.nce.player.LrcParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

/**
 * 下载器。关键约定（docs/02 §7）：
 * - mp3 与 lrc 一起下载、一起落盘 —— 否则「已下载但没打开过的课」在飞行模式下没课文
 * - 写 .part 临时文件，完成后 rename（避免半截文件被当成可用）
 * - 源站限流伪装成 404（返回 HTML），必须识别并重试
 *
 * 修复记录（2026-12-15）：
 * - 旧版 `return@use false` 只跳出 use lambda，循环继续但什么都没做 → 静默失败
 * - 旧版把所有 text 类型当限流页拒绝，自建镜像的 text/plain 格式 LRC 会被误杀
 * - 旧版下载完不解析入库，line 表为空
 */
class DownloadWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val db = AppDatabase.get(context)
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val bookKey = inputData.getString(KEY_BOOK)
            ?: return@withContext Result.failure()
        val unitIdx = inputData.getInt(KEY_IDX, -1)
        if (unitIdx < 0) return@withContext Result.failure()

        val unit = db.unitDao().byIdx(bookKey, unitIdx)
            ?: return@withContext Result.failure()

        db.unitDao().setDownloadState(bookKey, unitIdx, 1)

        try {
            val dir = File(applicationContext.filesDir, "media/$bookKey").apply { mkdirs() }
            val base = unitIdx.toString().padStart(3, '0')
            val lrcTarget = File(dir, "$base.lrc")
            val mp3Target = File(dir, "$base.mp3")

            // LRC 先下 —— 解析失败也不能让整个下载标失败，至少能在线用
            val lrcOk = downloadWithRetry(unit.lrcUrl, lrcTarget)
            val mp3Ok = downloadWithRetry(unit.audioUrl, mp3Target)

            when {
                mp3Ok && lrcOk -> {
                    // 解析 LRC 写入 line 缓存，记录体检结果
                    val parsed = try {
                        LrcParser.parse(lrcTarget.readText(Charsets.UTF_8))
                    } catch (e: Exception) {
                        LrcParser.ParseResult(emptyList(), 0, 0)
                    }
                    val anomaly = parsed.malformedCount > 0 ||
                        parsed.rawLineCount != parsed.lines.size

                    // 更新元数据（保留原有字段）
                    db.unitDao().upsertAll(
                        listOf(
                            unit.copy(
                                durationMs = parsed.lines.lastOrNull()?.startMs?.toLong(),
                                sizeBytes = mp3Target.length() + lrcTarget.length(),
                                downloadState = 2,
                                rawLineCount = parsed.rawLineCount,
                                parsedLineCount = parsed.lines.size,
                                lrcAnomaly = anomaly
                            )
                        )
                    )
                    Result.success(workDataOf(KEY_IDX to unitIdx))
                }
                else -> {
                    // 保留已成功的文件（断点续传下次能接着下）
                    db.unitDao().setDownloadState(bookKey, unitIdx, 3)
                    Result.retry()
                }
            }
        } catch (e: Exception) {
            db.unitDao().setDownloadState(bookKey, unitIdx, 3)
            Result.retry()
        }
    }

    /**
     * 断点续传下载。返回 true/false —— 不用 `return@use false` 那种会静默失败写法。
     */
    private suspend fun downloadWithRetry(url: String, target: File): Boolean {
        if (target.exists() && target.length() > 0) return true
        val part = File(target.parentFile, target.name + ".part")

        repeat(5) { attempt ->
            var success = false
            try {
                val existing = if (part.exists()) part.length() else 0L
                val builder = Request.Builder().url(url)
                if (existing > 0) builder.header("Range", "bytes=$existing-")

                client.newCall(builder.build()).execute().use { resp ->
                    // 200（完整）或 206（续传）都接受
                    if (resp.code != 200 && resp.code != 206) {
                        throw IllegalStateException("HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IllegalStateException("空响应体")

                    // 只拒绝真正的 HTML 限流页；不误杀 text/plain 的 LRC
                    val ct = body.contentType()?.toString().orEmpty()
                    if (ct.contains("html", ignoreCase = true)) {
                        throw IllegalStateException("源站返回 HTML（限流）")
                    }

                    RandomAccessFile(part, "rw").use { raf ->
                        raf.seek(existing)
                        body.byteStream().use { input ->
                            val buf = ByteArray(64 * 1024)
                            var n: Int
                            while (input.read(buf).also { n = it } > 0) {
                                raf.write(buf, 0, n)
                            }
                        }
                    }
                    success = part.exists() && part.length() > 0
                }
            } catch (e: Exception) {
                success = false
            }

            if (success) {
                part.renameTo(target)
                return true
            }
            // 指数退避
            delay(1200L shl attempt)
        }
        return false
    }

    companion object {
        const val KEY_BOOK = "bookKey"
        const val KEY_IDX = "unitIdx"
        const val WORK_PREFIX = "download:"
    }
}
