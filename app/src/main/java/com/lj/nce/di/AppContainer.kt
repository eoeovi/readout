package com.lj.nce.di

import android.app.Application
import android.content.Context
import com.lj.nce.data.local.AppDatabase
import com.lj.nce.data.prefs.PrefsStore
import com.lj.nce.data.remote.CatalogApi
import com.lj.nce.data.remote.LlmExerciseGenerator
import com.lj.nce.data.remote.LlmGrader
import com.lj.nce.data.remote.NetworkClient
import com.lj.nce.data.repo.CatalogRepository
import com.lj.nce.data.repo.HomeworkImporter
import com.lj.nce.data.repo.MediaRepo
import com.lj.nce.data.repo.ProgressRepo
import com.lj.nce.data.voice.Recorder
import com.lj.nce.data.voice.WhisperAsrEngine
import com.lj.nce.player.PlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first

/**
 * 手写依赖容器。不用 Hilt —— 单人自用、单模块 App，构造函数注入就够了，
 * 省掉 Hilt + KSP 的版本对齐成本（docs/02 §1）。
 */
class AppContainer(val app: Application) {
    private val context: Context get() = app
    val database: AppDatabase by lazy { AppDatabase.get(context) }
    val prefsStore: PrefsStore by lazy { PrefsStore(context) }
    val network: NetworkClient by lazy { NetworkClient() }
    val catalogApi: CatalogApi by lazy { CatalogApi(network) }
    val catalogRepository: CatalogRepository by lazy { CatalogRepository(database, catalogApi) }
    val homeworkImporter: HomeworkImporter by lazy { HomeworkImporter(database) }
    val mediaRepo: MediaRepo by lazy { MediaRepo(database, catalogRepository) }
    val progressRepo: ProgressRepo by lazy { ProgressRepo(database) }
    val recorder: Recorder by lazy { Recorder(context) }
    val asrEngine: WhisperAsrEngine by lazy { WhisperAsrEngine(context) }

    /**
     * App 级协程作用域 —— 生命周期与进程一致，不随页面销毁。
     * 播放器用它跑 ticker，才能在离开课文页后继续推进播放位置。
     */
    val appScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    /**
     * 全局播放器（docs/16 §2 · 方案 1B：退出课文页不停止）。
     *
     * **为什么提到 App 级**：原来它挂在 ReaderViewModel 上，页面销毁就 release，
     * 于是「退出课文页声音还在响，但没有任何界面能控制它」——
     * 这正是用户遇到的「退出也没停」现象的另一半。
     *
     * 现在它是进程单例：谁都能读状态、都能控制，书架/课程列表/错题本
     * 用 `MiniPlayerBar` 显示悬浮条。
     */
    val playback: PlaybackController by lazy { PlaybackController(context, appScope) }

    val llmGrader: LlmGrader by lazy {
        LlmGrader(
            network = network,
            keyProvider = { prefsStore.llmKeyOnce() },
            baseUrlProvider = { prefsStore.llmBaseUrlOnce() },
            modelProvider = { prefsStore.llmModelOnce() }
        )
    }

    /** 出题与批改共用同一个 LLM 配置 —— key 配一次两处都能用 */
    val llmExerciseGenerator: LlmExerciseGenerator by lazy {
        LlmExerciseGenerator(
            keyProvider = { prefsStore.llmKeyOnce() },
            baseUrlProvider = { prefsStore.llmBaseUrlOnce() },
            modelProvider = { prefsStore.llmModelOnce() }
        )
    }

    /** 内置 md 首次导入器 */
    val builtinHomeworkImporter: BuiltinHomeworkImporter by lazy {
        BuiltinHomeworkImporter(app, prefsStore, homeworkImporter)
    }
}
