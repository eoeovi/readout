package com.lj.nce.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.google.common.collect.ImmutableList

/**
 * 锁屏通知 Provider：标题显示**当前句**英文。
 *
 * 为什么必须自己实现（docs/02 §6）：
 * - MediaMetadata 绑在 MediaItem 上，Media3 1.5 的 `player.mediaMetadata` 是只读 getter，
 *   唯一的更新方式是 `setMediaItem(...)` —— 每次切句都重新 prepare，播放会顿一下。
 * - `DefaultMediaNotificationProvider` 是 final 类，虽有 protected 的
 *   `getNotificationContentTitle` 但无法继承覆写。
 * → 只能自己实现 `MediaNotification.Provider`，动态渲染通知标题。
 *
 * 播放按钮用 MediaSession 的 ActionFactory 生成，行为与系统通知一致；
 * MediaStyle 用 Media3 自带的 `MediaStyleNotificationHelper.MediaStyle`（不需要 media-app 依赖）。
 */
@UnstableApi
class NceNotificationProvider(
    private val context: Context
) : MediaNotification.Provider {

    override fun createNotification(
        mediaSession: MediaSession,
        customLayout: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback
    ): MediaNotification {
        val line = PlaybackService.sharedCurrentLine
        val title = line?.takeIf { it.isNotBlank() }
            ?: mediaSession.player.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() }
            ?: "课文播放"
        val subtitle = mediaSession.player.mediaMetadata.artist?.toString().orEmpty()

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setStyle(MediaStyleNotificationHelper.MediaStyle(mediaSession))

        // 播放控制按钮
        val player = mediaSession.player
        val actions = mutableListOf<NotificationCompat.Action>()

        if (player.isPlaying) {
            actions.add(
                actionFactory.createMediaAction(
                    mediaSession,
                    IconCompat.createWithResource(context, android.R.drawable.ic_media_pause),
                    "暂停",
                    Player.COMMAND_PLAY_PAUSE
                )
            )
        } else {
            actions.add(
                actionFactory.createMediaAction(
                    mediaSession,
                    IconCompat.createWithResource(context, android.R.drawable.ic_media_play),
                    "播放",
                    Player.COMMAND_PLAY_PAUSE
                )
            )
        }
        actions.add(
            actionFactory.createMediaAction(
                mediaSession,
                IconCompat.createWithResource(context, android.R.drawable.ic_media_next),
                "下一句",
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            )
        )
        actions.add(
            actionFactory.createMediaAction(
                mediaSession,
                IconCompat.createWithResource(context, android.R.drawable.ic_media_previous),
                "上一句",
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
            )
        )
        actions.forEach { builder.addAction(it) }

        return MediaNotification(
            NOTIFICATION_ID,
            builder.build()
        )
    }

    override fun handleCustomCommand(
        mediaSession: MediaSession,
        action: String,
        extras: Bundle
    ): Boolean = false

    companion object {
        const val CHANNEL_ID = "nce_playback"
        private const val NOTIFICATION_ID = 1001

        /**
         * ★ 必须创建通知渠道，否则 `startForeground()` 会抛
         * `CannotPostForegroundServiceNotificationException: Bad notification for startForeground`，
         * 直接把整个 App 进程打崩（真机实测：播放即崩）。
         *
         * 用 CHANNEL_ID 之外的 id 建渠道 → 系统找不到对应渠道 → 通知无效 → 崩溃。
         */
        fun ensureChannel(context: Context) {
            if (context.getSystemService(NotificationManager::class.java)
                    .getNotificationChannel(CHANNEL_ID) != null
            ) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "课文播放",
                NotificationManager.IMPORTANCE_LOW      // 播放中通知不打扰
            ).apply {
                description = "显示当前朗读的句子与播放控制"
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }
}
