package com.lj.nce.ui.shelf

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lj.nce.data.local.entity.BookEntity
import com.lj.nce.data.local.entity.ProgressEntity
import com.lj.nce.data.local.entity.UnitEntity
import com.lj.nce.data.repo.CatalogRepository
import com.lj.nce.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ShelfUiState(
    val books: List<BookEntity> = emptyList(),
    /** 最近有进度的那一课（progress 表） */
    val continueUnit: ProgressEntity? = null,
    /** continueUnit 对应的 unit 实体，用来显示课名并跳转 */
    val continueUnitOf: UnitEntity? = null,
    val wrongCount: Int = 0,
    val startedLessons: Int = 0,
    val downloadedLessons: Int = 0,
    val doneExercises: Int = 0,
    val syncing: Boolean = false,
    val syncError: String? = null,
    val fromCache: Boolean = false,
    val needNetwork: Boolean = false,
    /**
     * 「继续学习」卡片里那一册的**真实课数**（docs/15 §4）。
     *
     * 原来进度条分母写死 96（NCE2 的课数），但用户在 NCE1（144 课）时
     * 百分比就是错的 —— 已学 10 课显示 10/96 而不是 10/144。
     */
    val continueBookUnitCount: Int = 0,
    /** 「继续学习」卡片里那一册已开始学的课数（全库 startedLessons 不能用于分册百分比） */
    val startedInBook: Int = 0
)

class ShelfViewModel(app: Application, private val container: AppContainer) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(ShelfUiState())
    val state: StateFlow<ShelfUiState> = _state.asStateFlow()

    init {
        refresh()
        syncCatalog()
    }

    fun refresh() {
        viewModelScope.launch {
            val books = container.database.bookDao().all()
            val wrong = container.database.exerciseItemDao().wrongItems().first()
            val downloaded = container.database.unitDao().downloadedCount().first()
            val started = container.database.progressDao().startedCount().first()
            // 继续学习：最近有进度的那一课（ProgressRepo.mostRecent 已就绪，此前没人调用）
            val recent = container.progressRepo.mostRecent()
            // progress.unitId = "bookKey#idx"（idx 0-based）
            val recentUnit = recent?.let { p ->
                val key = p.unitId.substringBefore('#')
                val idx = p.unitId.substringAfter('#').toIntOrNull()
                if (idx != null) container.database.unitDao().byIdx(key, idx) else null
            }
            // 已做题：有作答记录的题数
            val answered = container.database.answerDao().answeredCount()
            // 「继续学习」卡片：那一册的真实课数 + 该册已学课数（docs/15 §4）
            val recentBookKey = recent?.unitId?.substringBefore('#')
            val continueBook = recentBookKey?.let { key -> books.firstOrNull { it.key == key } }
            val bookUnitCount = continueBook?.unitCount ?: 0
            val startedInBook = recentBookKey?.let { key ->
                container.database.progressDao().startedCountInBook(key).first()
            } ?: 0
            _state.value = _state.value.copy(
                books = books,
                wrongCount = wrong.size,
                downloadedLessons = downloaded,
                startedLessons = started,
                continueUnit = recent,
                continueUnitOf = recentUnit,
                doneExercises = answered,
                needNetwork = books.isEmpty(),
                continueBookUnitCount = bookUnitCount,
                startedInBook = startedInBook
            )
        }
    }

    fun syncCatalog() {
        viewModelScope.launch {
            _state.value = _state.value.copy(syncing = true, syncError = null)
            when (val r = container.catalogRepository.sync(container.prefsStore.catalogUrlOnce())) {
                is CatalogRepository.SyncResult.Success -> {
                    _state.value = _state.value.copy(
                        syncing = false,
                        fromCache = r.fromCache,
                        syncError = null
                    )
                    refresh()
                }
                is CatalogRepository.SyncResult.Failed -> {
                    _state.value = _state.value.copy(
                        syncing = false,
                        syncError = if (r.hasCache) {
                            "目录更新失败，显示的是上次同步的内容"
                        } else {
                            "需要联网一次以获取课程列表"
                        },
                        needNetwork = !r.hasCache
                    )
                }
            }
        }
    }
}
