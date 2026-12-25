package com.lj.nce.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * 后台播放服务。锁屏 / 通知栏 / 蓝牙 / 线控都走 Media3 的标准通道。
 *
 * 关键点（docs/02 §6）：
 * - Android 14+ 必须声明 foregroundServiceType="mediaPlayback"，否则直接崩
 * - AudioAttributes 必须与 PlaybackController 一致，不能用 DEFAULT
 * - WAKE_MODE_LOCAL：本地音源用 LOCAL，NETWORK 会一直持 WifiLock
 *
 * 锁屏显示当前句：Media3 1.4+ 支持 `player.mediaMetadata` setter，
 * 单独更新元数据而不重新 prepare（比 setMediaItem 方案不打断播放）。
 */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    /** 当前句文本，由 PlaybackController 在切句时写入 */
    @Volatile
    private var currentLine: String? = null

    @Volatile
    private var lessonTitle: String = ""

    companion object {
        /**
         * 进程内共享的当前句 —— 通知 Provider 直接读。
         * 这样 App 内播放与通知栏/锁屏显示的是同一句话，
         * 不需要把 Service 实例传给 UI 层。
         */
        @Volatile
        var sharedCurrentLine: String? = null

        @Volatile
        var sharedLessonTitle: String = ""
    }

    fun setLessonTitle(title: String) {
        lessonTitle = title
        sharedLessonTitle = title
    }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    MediaCache.dataSourceFactory(this)
                )
            )
            .build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true
            )
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
        }
        session = MediaSession.Builder(this, player)
            .setSessionActivity(pendingIntentToReader())
            .build()
        // 锁屏显示当前句：自定义 Provider 覆写 getNotificationContentTitle
        // ★ 先建通知渠道 —— 没有渠道 startForeground 会抛异常把进程打崩
        NceNotificationProvider.ensureChannel(this)
        setMediaNotificationProvider(NceNotificationProvider(this))
    }

    /** 切句时更新锁屏标题（不触碰播放状态） */
    fun updateCurrentLine(line: String?) {
        currentLine = line
        sharedCurrentLine = line
        // 通知内容由 Provider 在重建时读取，这里触发一次刷新。
        // ⚠️ 不能用 setMediaItem 改 MediaMetadata —— 每次切句都重新 prepare，播放会顿一下。
        session?.let { onUpdateNotification(it) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /**
     * 停止播放。
     *
     * ★ 不再 `stopSelf()`（docs/16 §2 · 方案 1B：退出课文页不停止）。
     * 原来这里是 docs/14「退出即停」的实现 —— 停掉服务后 App 侧的
     * MediaController 会断开，导致悬浮条拿不到状态、后续控制全部失效。
     */
    fun stopPlayback() {
        try {
            session?.player?.pause()
            session?.player?.stop()
            session?.player?.clearMediaItems()
        } catch (e: Exception) {
            // 播放器可能已失效
        }
        sharedCurrentLine = null
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // ★ 不再因「划掉任务」停服务（docs/16 §2 · 方案 1B）
        // 原来这里 stopSelf()，会连带断开 App 侧的 MediaController ——
        // 用户从最近任务划掉 App 再回来，播放器状态就丢了。
        // 现在只在确实没在播时才停。
        val player = session?.player
        if (player?.isPlaying != true && player?.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private fun pendingIntentToReader(): PendingIntent {
        val intent = Intent(this, com.lj.nce.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}
