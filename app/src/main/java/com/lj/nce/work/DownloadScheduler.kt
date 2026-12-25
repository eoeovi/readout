package com.lj.nce.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.lj.nce.data.local.entity.UnitEntity

/** 下载调度。并发 ≤ 3（源站限流），断点续传由 DownloadWorker 处理。 */
class DownloadScheduler(private val context: Context) {

    fun enqueue(bookKey: String, unit: UnitEntity) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(constraints)
            .setInputData(
                Data.Builder()
                    .putString(DownloadWorker.KEY_BOOK, bookKey)
                    .putInt(DownloadWorker.KEY_IDX, unit.idx)
                    .build()
            )
            .addTag(DownloadWorker.WORK_PREFIX + bookKey)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            "${DownloadWorker.WORK_PREFIX}${bookKey}#${unit.idx}",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun enqueueBook(bookKey: String, units: List<UnitEntity>) {
        units.forEach { enqueue(bookKey, it) }
    }

    fun cancel(bookKey: String) {
        WorkManager.getInstance(context).cancelAllWorkByTag(DownloadWorker.WORK_PREFIX + bookKey)
    }

    fun cancelAll() {
        WorkManager.getInstance(context).cancelAllWorkByTag(DownloadWorker.WORK_PREFIX)
    }
}
