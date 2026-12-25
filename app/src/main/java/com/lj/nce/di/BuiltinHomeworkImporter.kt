package com.lj.nce.di

import android.content.Context
import com.lj.nce.data.prefs.PrefsStore
import com.lj.nce.data.repo.HomeworkImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 内置练习数据的首次导入。
 *
 * NCE2 的 96 课练习（3757 道）打包在 assets/nce2_homework.md 里，
 * 首次启动自动导入 —— 用户不用去设置页手动找 md 文件。
 *
 * 只做一次：导入成功后写标记，之后不再重复。
 */
class BuiltinHomeworkImporter(
    private val context: Context,
    private val prefs: PrefsStore,
    private val importer: HomeworkImporter
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 在 App 启动时调用，异步执行，不阻塞首屏 */
    fun ensureImported(bookKey: String = "NCE2", assetName: String = "nce2_homework.md") {
        scope.launch {
            // 已经导入过就不动
            if (prefs.builtinHomeworkImportedOnce()) return@launch

            val text = try {
                context.assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (e: Exception) {
                // assets 缺失不算致命错误，作业页会显示空状态
                return@launch
            }
            if (text.isBlank()) return@launch

            try {
                importer.import(bookKey, text)
                prefs.setBuiltinHomeworkImported(true)
            } catch (e: Exception) {
                // 导入失败也不标记，下次启动会重试
            }
        }
    }
}
