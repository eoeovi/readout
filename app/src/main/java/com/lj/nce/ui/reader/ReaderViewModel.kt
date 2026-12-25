package com.lj.nce.ui.reader

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lj.nce.data.local.entity.UnitEntity
import com.lj.nce.data.remote.NetworkClient
import com.lj.nce.di.AppContainer
import com.lj.nce.player.LrcParser
import com.lj.nce.player.PlayMode
import com.lj.nce.player.PlaybackController
import com.lj.nce.player.PlaybackService
import com.lj.nce.player.PlayerUiState
import com.lj.nce.work.DownloadScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

data class ReaderUiState(
    val lines: List<LrcParser.Line> = emptyList(),
    val player: PlayerUiState = PlayerUiState(),
    /** 译文显示模式：双语 / 仅英文 / 仅中文 / 关闭 */
    val translationMode: String = "双语",
    val showSpeedPanel: Boolean = false,
    val showModePanel: Boolean = false,
    val loading: Boolean = true,
    val error: String? = null,
    /** 本地文件不全 → 顶部提示下载，但不阻塞使用 */
    val downloadHint: Boolean = false,
    /** 是否正在下载本课 */
    val downloading: Boolean = false,
    /**
     * 这一课能否离线播放（docs/14 §9）。
     *
     * 三种状态：
     * - true：已下载到本地（显式下载）→ 一定能离线播
     * - false：未下载 → 只能在线播（但播过会进缓存，下次秒开）
     */
    val offlineReady: Boolean = false,
    /** 音频是否已在持久化缓存里（播过即缓存） */
    val cached: Boolean = false
)

/**
 * 课文页 ViewModel。
 *
 * 加载策略（之前这里就是 bug：本地没文件直接 needsDownload=true 卡死页面）：
 * 1. 本地 .lrc 存在 → 解析本地，音频本地优先、无本地则在线 URL
 * 2. 本地没有 → 在线拉 .lrc 解析，音频直接用在线 URL（立即可用）
 * 3. 拉取失败 → 显示错误 + 重试按钮，不显示空白页
 *
 * 无论哪种情况都能进入课文页；下载只是「离线可用」的增强，不是前置条件。
 */
class ReaderViewModel(
    app: Application,
    private val container: AppContainer,
    private val bookKey: String,
    private val unit: UnitEntity
) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    /**
     * 全局播放器（docs/16 §2 · 方案 1B）。
     *
     * 原来这里 `PlaybackController(getApplication(), viewModelScope)` 是页面级的，
     * 页面一销毁就 release → 声音停了但界面没跟上。
     * 现在挂在 AppContainer 上，离开课文页继续播，由悬浮条接管控制。
     */
    val playback: PlaybackController get() = container.playback
    private val downloadScheduler = DownloadScheduler(getApplication())
    private val network = NetworkClient()

    private val unitId: String =
        "${bookKey}#${unit.idx.toString().padStart(3, '0')}"
    private val baseName: String
        get() = unit.idx.toString().padStart(3, '0')

    init {
        playback.setOnLineChanged { line ->
            PlaybackService.sharedCurrentLine = line.en
            PlaybackService.sharedLessonTitle = unit.title
        }
        playback.setOnProgressTick { pos ->
            if (pos % 5000 < 100) {
                viewModelScope.launch { container.progressRepo.save(unitId, pos) }
            }
        }
        // 全书循环：本课播完 → 请求切到下一课
        playback.onBookNextRequested = {
            viewModelScope.launch {
                val next = container.database.unitDao()
                    .byBook(bookKey)
                    .firstOrNull { it.idx == unit.idx + 1 }
                if (next != null) onNextUnitRequested?.invoke(next)
            }
        }
        load()
    }

    /** 全书循环时请求切到下一课（由导航层处理） */
    var onNextUnitRequested: ((UnitEntity) -> Unit)? = null

    fun retry() {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            // 译文显示模式从偏好读（设置页 → 播放偏好 写入）
            _state.value = _state.value.copy(
                translationMode = container.prefsStore.translationMode.first()
            )
            try {
                val context = getApplication<Application>()
                val mediaDir = File(context.filesDir, "media/$bookKey").apply { mkdirs() }
                val localLrc = File(mediaDir, "$baseName.lrc")
                val localMp3 = File(mediaDir, "$baseName.mp3")

                val lines: List<LrcParser.Line>
                val hasLocalLrc = localLrc.exists() && localLrc.length() > 0

                if (hasLocalLrc) {
                    lines = container.mediaRepo.loadUnit(
                        context, bookKey, unit.idx, allowNetwork = false
                    ).lines
                } else {
                    // 在线拉 LRC —— 不阻塞页面
                    val text = withContext(Dispatchers.IO) {
                        network.getText(unit.lrcUrl, maxRetries = 2)
                    }
                    val parsed = LrcParser.parse(text)
                    lines = parsed.lines
                    // 顺手落盘，下次离线可用（音频还没下来，只落 LRC 无害）
                    if (lines.isNotEmpty()) {
                        withContext(Dispatchers.IO) { localLrc.writeText(text, Charsets.UTF_8) }
                    }
                }

                if (lines.isEmpty()) {
                    _state.value = _state.value.copy(
                        loading = false,
                        error = "这一课的字幕暂时解析不出来"
                    )
                    return@launch
                }

                // 音频：显式下载的本地文件优先，否则在线 URL（立即能播）
                val hasLocalMp3 = localMp3.exists() && localMp3.length() > 0
                val audioSource = if (hasLocalMp3) {
                    localMp3.absolutePath
                } else {
                    unit.audioUrl
                }

                // 是否已在持久化缓存里（播过即缓存，docs/14 §8）
                val cached = !hasLocalMp3 && com.lj.nce.player.MediaCache.isCached(context, unit.audioUrl)

                startPlayback(audioSource, lines)
                _state.value = _state.value.copy(
                    loading = false,
                    error = null,
                    // ★ 关键：解析结果必须写回 state，否则 UI 永远拿到空列表
                    lines = lines,
                    // 提示条只在「既没下载、也没缓存」时出现
                    downloadHint = !hasLocalLrc || !hasLocalMp3,
                    offlineReady = hasLocalMp3,
                    cached = cached
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    error = e.message?.takeIf { it.isNotBlank() } ?: "加载失败"
                )
            }
        }
    }

    /** 触发本课下载（后台，不阻塞播放） */
    fun downloadThisLesson() {
        downloadScheduler.enqueue(bookKey, unit)
        // 已触发下载，立即收起提示条；完成后由 WorkManager 落盘
        _state.value = _state.value.copy(downloading = true, downloadHint = false)
    }

    private fun startPlayback(audioSource: String, lines: List<LrcParser.Line>) {
        viewModelScope.launch {
            val startPos = container.progressRepo.get(unitId)
            playback.load(unitId, unit.title, audioSource, lines, startPos)
            val modeName = container.prefsStore.playModeOnce()
            val speed = container.prefsStore.speedOnce()
            playback.setMode(PlayMode.entries.firstOrNull { it.display == modeName } ?: PlayMode.ONE)
            playback.setSpeed(speed)
            playback.play()
        }
    }

    fun togglePlay() = playback.toggle()
    fun tapLine(idx: Int) = playback.seekToLine(idx)

    fun setSpeed(speed: Float) {
        playback.setSpeed(speed)
        viewModelScope.launch { container.prefsStore.setSpeed(speed) }
        _state.value = _state.value.copy(showSpeedPanel = false)
    }

    fun setMode(mode: PlayMode) {
        playback.setMode(mode)
        viewModelScope.launch { container.prefsStore.setPlayMode(mode.display) }
        _state.value = _state.value.copy(showModePanel = false)
    }

    fun toggleSpeedPanel() {
        _state.value = _state.value.copy(
            showSpeedPanel = !_state.value.showSpeedPanel,
            showModePanel = false
        )
    }

    fun toggleModePanel() {
        _state.value = _state.value.copy(
            showModePanel = !_state.value.showModePanel,
            showSpeedPanel = false
        )
    }

    /** 点屏幕空白处收起模式面板（docs/14 §7） */
    fun closeModePanel() {
        _state.value = _state.value.copy(showModePanel = false)
    }

    /**
     * 切到「作业」Tab：停止课文播放。
     *
     * 切 Tab 仍在课文页内，但用户在做题 —— 耳边有课文声会干扰答题。
     * 真正「离开课文页」（回书架/课程列表/错题本）才继续播，由悬浮条接管。
     */
    fun stopPlayback() {
        playback.pausePlayback()
    }

    /**
     * 播放条上的「中」按钮：显示/隐藏中文译文二态切换（docs/14 §6）。
     *
     * 原来是四档（双语/仅英文/仅中文/关闭）藏在设置页的「播放偏好」里，
     * 而那个设置项已随本次整改删除 —— 四档收敛为二态。
     */
    fun toggleTranslation() {
        val cur = _state.value.translationMode
        val next = if (cur == "仅英文") "双语" else "仅英文"
        _state.value = _state.value.copy(translationMode = next)
        viewModelScope.launch { container.prefsStore.setTranslationMode(next) }
    }

    fun observePlayback() {
        viewModelScope.launch {
            playback.state.collect { p ->
                _state.value = _state.value.copy(player = p)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        viewModelScope.launch { container.progressRepo.save(unitId, playback.state.value.positionMs) }
        // ★ 不再停播（docs/16 §2 · 方案 1B：退出课文页不停止）
        // 播放器是 App 级单例，离开课文页继续播，由悬浮条控制。
        // 这里只解绑本页面注册的回调，避免旧页面的 lambda 继续被调用。
        playback.setOnLineChanged(null)
        playback.setOnProgressTick(null)
        // 全书循环的回调也指向本页面（会 push 下一课），必须一起解绑，
        // 否则在书架页听书时播完会自动跳进一个已销毁页面的导航逻辑。
        playback.onBookNextRequested = null
    }
}
