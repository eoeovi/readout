package com.lj.nce.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lj.nce.player.PlayerUiState
import com.lj.nce.ui.theme.NceColors

/**
 * 全局悬浮播放条（docs/16 §2 · 方案 1B）。
 *
 * ## 为什么需要它
 *
 * 原来播放条只在课文页底部。退出课文页后：
 * - 声音停了（PlayerViewModel.onCleared 里 release）→ 用户觉得「退出没停」是反过来的抱怨
 * - 或者声音没停但没有任何界面能控制 → 用户不知道去哪停
 *
 * 改成「退出课文页不停止」后，必须有一个跨页面的控制入口，
 * 否则用户离开了课文页就失去了对播放的控制权。
 *
 * ## 出现范围
 *
 * 只有**带底部 Tab 栏**的三个页面：书架 / 课程列表 / 错题本。
 * 课文页已有完整播放条，不再叠加（两个播放条会打架）；
 * 设置页是低频操作页，不放。
 *
 * ## 形态依据
 *
 * Material 3 明确：standard bottom sheet 可放音乐播放器，供用户在浏览时控制
 * （m3.material.io/components/bottom-sheets/overview）。本组件就是这个形态的轻量版。
 *
 * ## 尺寸依据（M3 官方）
 *
 * - 图标按钮可见容器 40dp、图标 24dp
 * - 触摸目标 48dp —— 是**不可见的热区**，靠透明 padding 扩展，
 *   不能直接长成按钮大小（那会变成一个突兀的大疙瘩）
 */
@Composable
fun MiniPlayerBar(
    state: PlayerUiState,
    onTogglePlay: () -> Unit,
    /** 点主体回课文页（不停止播放） */
    onOpen: () -> Unit,
    /** 点关闭：停止播放并收起 */
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.unitId == null) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .shadow(6.dp, RoundedCornerShape(13.dp))
            .clip(RoundedCornerShape(13.dp))
            .background(Color.White)
    ) {
        // 顶部进度线：3dp 可见，只读不可拖 —— 拖动由回课文页点句完成
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(NceColors.Rule)
        ) {
            val ratio = if (state.durationMs > 0) {
                (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
            } else 0f
            Box(
                Modifier
                    .fillMaxWidth(ratio)
                    .height(3.dp)
                    .background(NceColors.Accent)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpen() }
                .padding(start = 13.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    state.title.ifBlank { "正在播放" },
                    fontSize = 11.sp,
                    color = NceColors.Ink3,
                    maxLines = 1
                )
                Text(
                    state.currentLine.ifBlank { "…" },
                    fontSize = 13.sp,
                    color = NceColors.Ink,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Serif,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }

            // 播放/暂停：可见容器 40dp、图标 24dp、热区 48dp
            MiniIconButton(
                onClick = onTogglePlay,
                filled = true,
                contentDescription = if (state.isPlaying) "暂停" else "播放"
            ) {
                Text(
                    if (state.isPlaying) "❚❚" else "▶",
                    fontSize = 13.sp,
                    color = Color.White
                )
            }

            // 关闭：停止播放并收起
            MiniIconButton(
                onClick = onClose,
                filled = false,
                contentDescription = "关闭"
            ) {
                Text("✕", fontSize = 15.sp, color = NceColors.Ink3)
            }
        }
    }
}

/**
 * 悬浮条里的图标按钮。
 *
 * 可见容器 40dp（filled 时是实心圆，standard 时只有 24dp 图标），
 * 但通过 `minimumInteractiveComponentSize` 把触摸热区撑到 48dp ——
 * 这是 M3 的标准做法：**视觉 40dp，热区 48dp**。
 */
@Composable
private fun MiniIconButton(
    onClick: () -> Unit,
    filled: Boolean,
    contentDescription: String,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            // 触摸热区 48dp（M3 最小触摸目标）。
            // ★ 必须显式写 width(48.dp)：只写 size() 时，
            // 同一 Row 里左侧文本列占满剩余空间后，这个 Box 会被压扁成椭圆。
            .width(48.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                // 可见容器 40dp —— 正圆（圆角 20dp = 直径的一半）
                .size(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(if (filled) NceColors.Ink else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}
