package com.lj.nce.player

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Future

data class PlayerUiState(
    val unitId: String? = null,
    val title: String = "",
    /** 当前句英文原文 —— 悬浮条显示「正在读哪一句」（docs/16 §2） */
    val currentLine: String = "",
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isPlaying: Boolean = false,
    val activeLine: Int = -1,
    val mode: PlayMode = PlayMode.ONE,
    val speed: Float = 1f,
    val waiting: Boolean = false,
    val waitRemainMs: Long = 0,
    val error: String? = null
)

/**
 * 播放控制器。**唯一持有 ExoPlayer 的地方**（docs/02 §3）。
 *
 * 架构要点：后台播放服务（PlaybackService）持有真正的 ExoPlayer + MediaSession，
 * App 侧通过 MediaController 连接它。这样通知栏/锁屏/线控和 App 内播放是**同一个播放器**，
 * 不会出现「App 里播的是 A，通知栏控制的是 B」的问题。
 * 连不上服务时降级为本地 ExoPlayer（无后台播放，但功能可用）。
 *
 * 关键实现点（docs/02 §5）：
 * - ticker 由 `onIsPlayingChanged` 驱动启停，不是 `play()` 里启动 ——
 *   否则缓冲结束/音频焦点恢复后没人再拉起 ticker，高亮会永久停住
 * - 变速用 Media3 内置 Sonic，保音高
 *
 * ## 2026-12-16 的三处关键修正（docs/14）
 *
 * 1. **退出课文页即停**（`release()` 真正停播）
 *    原来 `release()` 只断开 MediaController 连接，服务里的 ExoPlayer 继续播 ——
 *    造成「播放条不跨页、声音却跨页」，用户只能回到那一课才能停。
 *    现在 `release()` 会 `stop()` 播放内容并停服务。
 *
 * 2. **seek 精确落点**（去掉 50ms 提前量）
 *    原来 `seekTo(ms)` 是 `seekTo(ms - 50)`，而 LRC 的 `startMs` 已经减过 300ms 偏移，
 *    两次叠加后落点落在**上一句的尾巴上** → 高亮先闪回上一句（用户说的
 *    「点句子先跳上一句再往下」），单句循环时上一句的声音也会混进来。
 *
 * 3. **单句循环焦点固定**（`endOf` 精确到下一句起点）
 *    播到本句终点立刻回跳本句开头，不越界、不串音。
 */
class PlaybackController(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private var tickerJob: Job? = null

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var lines: List<LrcParser.Line> = emptyList()

    /**
     * 单句循环的焦点句索引。
     *
     * ≥ 0 时表示「只循环这一句」，播放到句尾立刻回到这一句开头。
     * 这就是用户要的「焦点固定在当前这一句，不该有上一句或下一句的声音混进来」。
     */
    private var lockedIdx: Int = -1
    private var currentUnitId: String? = null
    private var onLineChanged: ((LrcParser.Line) -> Unit)? = null
    private var onProgressTick: ((Long) -> Unit)? = null

    /** 全书循环：当前课播完，请求上层换到下一课 */
    var onBookNextRequested: (() -> Unit)? = null

    /** MediaController 连接任务 */
    private var controllerFuture: Future<MediaController>? = null
    private var mediaController: MediaController? = null

    /** 本地降级用的 player（连不上服务时） */
    private var localPlayer: ExoPlayer? = null

    /** 当前生效的播放器 */
    private val player: Player
        get() = mediaController ?: localPlayer!!

    init {
        connect()
    }

    private fun connect(attempt: Int = 0) {
        // 不手动 startForegroundService ——
        // 用了就必须紧接着调 startForeground()，否则系统会杀掉服务
        // （日志实测：Context.startForegroundService() did not then call Service.startForeground()）。
        // MediaController 的 bind 会自行启动 MediaSessionService，
        // 前台通知由 Media3 在真正播放时自己管理。

        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        // ★ Guava 的 addListener(Runnable, Executor) —— 第二个参数是 Executor，不是错误回调！
        // 之前写成了 `{ error -> ... }`，那个 lambda 被当成 Executor，真实异常被吞掉了，
        // 只看到一个看不懂的 `ExternalSyntheticLambda0`。错误要从 future.get() 里取。
        future.addListener({
            try {
                mediaController = future.get()
                mediaController?.addListener(playerListener)
                _state.value = _state.value.copy(error = null)
                // 如果之前已经 load 过，需要把内容交给 service
                pendingLoad?.let { pl ->
                    pendingLoad = null
                    doLoad(pl.unitId, pl.title, pl.audioSource, pl.lines, pl.startPositionMs)
                }
            } catch (e: Exception) {
                // 连不上服务 → 降级为本地 player
                ensureLocalPlayer()
                // 延迟重连：服务可能只是还没起来（首次启动竞争）
                if (attempt < 3) {
                    scope.launch {
                        delay(1200L * (attempt + 1))
                        if (mediaController == null) connect(attempt + 1)
                    }
                }
            }
        }, java.util.concurrent.Executor { it.run() })
    }

    private data class PendingLoad(
        val unitId: String,
        val title: String,
        val audioSource: String,
        val lines: List<LrcParser.Line>,
        val startPositionMs: Long
    )

    private var pendingLoad: PendingLoad? = null

    private fun ensureLocalPlayer() {
        if (localPlayer != null) return
        localPlayer = ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            // ★ 播过即缓存：未命中时走网络并写入持久化缓存（docs/14 §8）
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(MediaCache.dataSourceFactory(context))
            )
            .build()
            .also { it.addListener(playerListener) }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.value = _state.value.copy(isPlaying = isPlaying)
            if (isPlaying) startTicker() else stopTicker()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                _state.value = _state.value.copy(durationMs = player.duration, error = null)
            }
            if (playbackState == Player.STATE_ENDED) {
                when (_state.value.mode) {
                    PlayMode.LESSON -> {
                        // 本课循环：回到本课开头继续播
                        player.seekTo(0)
                        player.play()
                    }
                    PlayMode.BOOK -> {
                        // 全书循环要换到下一课，交给上层决定
                        onBookNextRequested?.invoke()
                    }
                    PlayMode.ONE -> {
                        // 单句循环：最后一句播完 → 回到该句开头继续
                        val last = lines.lastIndex
                        if (last >= 0) {
                            lockedIdx = last
                            player.seekTo(lines[last].startMs.toLong())
                            player.play()
                        }
                    }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.value = _state.value.copy(error = error.errorCodeName)
        }
    }

    // ── 装载 ─────────────────────────────────────────────────────────────

    fun load(
        unitId: String,
        title: String,
        audioSource: String,     // 本地文件路径或 http URL
        newLines: List<LrcParser.Line>,
        startPositionMs: Long = 0
    ) {
        lines = newLines
        currentUnitId = unitId
        lockedIdx = -1

        if (mediaController == null) {
            pendingLoad = PendingLoad(unitId, title, audioSource, newLines, startPositionMs)
            ensureLocalPlayer()
            doLoad(unitId, title, audioSource, newLines, startPositionMs)
            return
        }
        doLoad(unitId, title, audioSource, newLines, startPositionMs)
    }

    private fun doLoad(
        unitId: String,
        title: String,
        audioSource: String,
        newLines: List<LrcParser.Line>,
        startPositionMs: Long
    ) {
        val p = player
        val item = if (audioSource.startsWith("http")) {
            MediaItem.fromUri(audioSource)
        } else {
            MediaItem.fromUri(File(audioSource).toUri())
        }
        p.setMediaItem(item)
        p.prepare()
        if (startPositionMs > 0) {
            p.seekTo(startPositionMs)
        }
        // 重建状态时保留播放态与当前句 —— 切页面/重新 load 时悬浮条不能闪空。
        // 原来这里直接 new 一个 PlayerUiState，isPlaying=false、currentLine=""，
        // 导致正在播放的课一进页面就显示成「暂停 + 无句子」。
        val wasPlaying = _state.value.isPlaying
        _state.value = PlayerUiState(
            unitId = unitId,
            title = title,
            durationMs = newLines.lastOrNull()?.startMs?.toLong() ?: 0L,
            isPlaying = wasPlaying,
            mode = _state.value.mode,
            speed = _state.value.speed
        )
    }

    /**
     * 注册「切句」回调。
     *
     * 传 null 表示解绑 —— 页面销毁时必须解绑，否则旧页面的 lambda
     * 会被继续调用（页面级 ViewModel 已销毁，持有它会泄漏）。
     */
    fun setOnLineChanged(cb: ((LrcParser.Line) -> Unit)?) { onLineChanged = cb }
    fun setOnProgressTick(cb: ((Long) -> Unit)?) { onProgressTick = cb }

    // ── 控制 ─────────────────────────────────────────────────────────────

    fun play() {
        _state.value = _state.value.copy(waiting = false, waitRemainMs = 0)
        player.play()
    }

    fun pause() {
        player.pause()
        onProgressTick?.invoke(player.currentPosition)
    }

    fun toggle() {
        if (player.isPlaying) pause() else play()
    }

    /**
     * 精确定位到某个毫秒位置。
     *
     * **不再减 50ms 提前量**（docs/14 §2）：
     * LRC 的 `startMs` 已经减过 300ms 整体偏移，再减 50ms 会落到上一句尾巴上，
     * 造成高亮闪回上一句 + 单句循环串音。
     *
     * MP3 帧粒度带来的几十毫秒误差，由 `LrcParser.indexAtWithTolerance()`
     * 在高亮判定侧吸收。
     */
    fun seekTo(ms: Long) {
        player.seekTo(ms.coerceAtLeast(0L))
    }

    /**
     * 点某一句 → 定位到该句开头并播放。
     *
     * 同时把这句设为单句循环的焦点（这样在单句循环模式下点哪句就循环哪句）。
     */
    fun seekToLine(idx: Int) {
        val line = lines.getOrNull(idx) ?: return
        lockedIdx = idx
        seekTo(line.startMs.toLong())
        _state.value = _state.value.copy(activeLine = idx, currentLine = line.en)
        onLineChanged?.invoke(line)
        play()
    }

    fun setSpeed(speed: Float) {
        // 变速保音高（Media3 内置 Sonic）
        player.playbackParameters = PlaybackParameters(speed)
        _state.value = _state.value.copy(speed = speed)
    }

    fun setMode(mode: PlayMode) {
        val cur = activeIndex()
        // 只有单句循环需要锁定焦点；本课/全书循环从头到尾连续播
        lockedIdx = if (mode == PlayMode.ONE) cur else -1
        _state.value = _state.value.copy(mode = mode, waiting = false, waitRemainMs = 0)
        // 切到单句循环时，把播放位置对齐到当前句开头
        if (mode == PlayMode.ONE) {
            lines.getOrNull(cur)?.let { seekTo(it.startMs.toLong()) }
        }
    }

    // ── ticker ───────────────────────────────────────────────────────────

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive && player.isPlaying) {
                onTick(player.currentPosition)
                delay(80)   // 80ms ≈ 12.5fps，切句足够跟手
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    /**
     * 当前所在的句子索引。
     *
     * 用带容差版本：精确 seek 到句首后，解码帧粒度会让 position 短暂
     * 小于句首几十毫秒 —— 严格二分会把高亮判给上一句。
     */
    private fun activeIndex(): Int = LrcParser.indexAtWithTolerance(lines, player.currentPosition.toInt())

    private fun onTick(pos: Long) {
        val mode = _state.value.mode

        // 单句循环：焦点固定，播到句尾立刻回跳句首，不越界、不串音
        if (mode == PlayMode.ONE) {
            val target = if (lockedIdx < 0) activeIndex() else lockedIdx
            val line = lines.getOrNull(target)
            if (line != null) {
                val end = LrcParser.endOf(lines, target, player.duration)
                if (pos >= end) {
                    // 回跳到本句精确开头 —— 不带任何提前量
                    seekTo(line.startMs.toLong())
                    lockedIdx = target
                    _state.value = _state.value.copy(activeLine = target)
                    onLineChanged?.invoke(line)
                }
            }
        }

        val i = activeIndex()
        if (i != _state.value.activeLine) {
            val line = lines.getOrNull(i)
            _state.value = _state.value.copy(
                activeLine = i,
                currentLine = line?.en ?: _state.value.currentLine
            )
            line?.let { onLineChanged?.invoke(it) }
        }
        _state.value = _state.value.copy(positionMs = pos)
        onProgressTick?.invoke(pos)
    }

    /**
 * 暂停播放但**保留当前内容**。
     *
     * 用在「切到作业 Tab」：用户还在课文页内，只是去做题了，
     * 回来后应该能接着播 —— 所以不清内容、不清当前句。
     */
    fun pausePlayback() {
        try {
            player.pause()
        } catch (e: Exception) {
        }
        onProgressTick?.invoke(player.currentPosition)
        _state.value = _state.value.copy(isPlaying = false)
    }

    /**
     * 停止播放并释放内容。
     *
     * 用在「点悬浮条的关闭键」：用户主动结束，悬浮条收起、内容清空。
     */
    fun stop() {
        try {
            player.pause()
            player.stop()
            player.clearMediaItems()
        } catch (e: Exception) {
            // 播放器可能已经失效，忽略
        }
        // ★ 必须清 unitId —— 悬浮条的显示条件是 unitId != null，
        // 只清 currentLine 会让「关闭」后悬浮条还杵在那儿（真机实测发现）。
        _state.value = _state.value.copy(
            isPlaying = false,
            activeLine = -1,
            positionMs = 0,
            currentLine = "",
            unitId = null,
            title = ""
        )
    }

    /**
 * 释放播放器。
     *
     * ★ 现在只在 App 进程结束时调用（不再由页面 onCleared 触发）——
     * 播放器是 App 级单例，页面销毁不能动它，否则「退出课文页声音还在响」
     * 就变成了「退出课文页声音断掉但界面没跟上」。
     */
    fun release() {
        stopTicker()
        stop()
        localPlayer?.release()
        localPlayer = null
        controllerFuture?.let {
            MediaController.releaseFuture(it)
        }
        mediaController = null
        lockedIdx = -1
        lines = emptyList()
    }
}
