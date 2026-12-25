package com.lj.nce.ui.reader

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lj.nce.player.LrcParser
import com.lj.nce.player.PlayMode
import com.lj.nce.player.PlayerUiState
import com.lj.nce.ui.theme.NceColors

/**
 * 课文页。方向二 · 大号主句：
 * 当前句 19px 加粗 + 浅灰底 + 蓝色短下划线，其余降到 14.5px 并降透明度。
 * 层级靠字号与透明度，不靠卡片和边框。
 */
@Composable
fun ReaderScreen(
    lines: List<LrcParser.Line>,
    playerState: PlayerUiState,
    translationMode: String,
    onTapLine: (Int) -> Unit,
    onTogglePlay: () -> Unit,
    onSpeedClick: () -> Unit,
    onModeClick: () -> Unit,
    onToggleTranslation: () -> Unit
) {
    val listState = rememberLazyListState()

    // 高亮跟随：只在 activeLine 变化时滚动，不每帧调 scrollToItem
    LaunchedEffect(playerState.activeLine) {
        val idx = playerState.activeLine
        if (idx >= 0 && idx < lines.size) {
            listState.animateScrollToItem(maxOf(0, idx - 1))
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(NceColors.Bg)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp
            )
        ) {
            itemsIndexed(lines) { i, line ->
                val on = i == playerState.activeLine
                val near = kotlin.math.abs(i - playerState.activeLine) <= 1
                val bg by animateColorAsState(
                    if (on) NceColors.Panel else Color.Transparent,
                    label = "lineBg"
                )
                // 设计稿方向二：当前句 100%，相邻 66%，其余 36%
                val rowAlpha = if (on) 1f else if (near) 0.66f else 0.36f
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(rowAlpha)
                        .padding(
                            top = if (on) 15.dp else 8.dp,
                            bottom = if (on) 17.dp else 0.dp
                        )
                        .clip(RoundedCornerShape(14.dp))
                        .background(bg)
                        .clickable { onTapLine(i) }
                        .padding(horizontal = if (on) 15.dp else 4.dp)
                ) {
                    // 英文恒定显示 —— 只有中文受「中 / 无中」开关控制。
                    // （原来两个条件都写成 != "仅英文"，选「无中」时英文也被隐藏 → 课文区全白）
                    Text(
                        line.en,
                        fontSize = if (on) 19.sp else 14.5.sp,
                        lineHeight = if (on) 28.sp else 22.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        fontFamily = FontFamily.Serif,
                        color = NceColors.Ink,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (translationMode != "仅英文" && line.zh != null) {
                        Text(
                            line.zh,
                            fontSize = if (on) 13.sp else 12.sp,
                            color = if (on) NceColors.Ink2 else NceColors.Ink3,
                            modifier = Modifier.padding(top = if (on) 7.dp else 3.dp)
                        )
                    }
                    if (on) {
                        Box(
                            Modifier
                                .padding(top = 12.dp)
                                .width(44.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(NceColors.Accent)
                        )
                    }
                }
            }
        }

        // 播放条
        PlayBar(
            state = playerState,
            translationMode = translationMode,
            onTogglePlay = onTogglePlay,
            onSpeedClick = onSpeedClick,
            onModeClick = onModeClick,
            onToggleTranslation = onToggleTranslation
        )
    }
}

@Composable
private fun PlayBar(
    state: PlayerUiState,
    translationMode: String,
    onTogglePlay: () -> Unit,
    onSpeedClick: () -> Unit,
    onModeClick: () -> Unit,
    onToggleTranslation: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NceColors.Bg)
    ) {
        // 设计稿：播放条顶部一条 1px 分隔线
        Box(Modifier.fillMaxWidth().height(1.dp).background(NceColors.Rule))
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(NceColors.Rule)
        ) {
            val ratio = if (state.durationMs > 0) {
                (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
            } else 0f
            Box(
                Modifier
                    .fillMaxWidth(ratio)
                    .height(3.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(NceColors.Ink)
            )
        }

        // ── 上行：时间码 ─────────────────────────────────────────────
        // A1 方案（docs/16 §3）：时间码独占一行，右侧留给操作区。
        // 原来「时间码 + 4 个小按钮」挤在一行，视觉上全是小疙瘩。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                formatTime(state.positionMs),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = NceColors.Ink
            )
            Box(Modifier.width(4.dp))
            Text(
                "/ ${formatTime(state.durationMs)}",
                fontSize = 12.sp,
                color = NceColors.Ink3,
                modifier = Modifier.padding(bottom = 1.dp)
            )
        }

        // ── 下行：标签组 + 播放键 ────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            BarButton(state.speed.let { "${it}x" }, onSpeedClick)
            Box(Modifier.width(8.dp))
            BarButton(state.mode.display + " ▾", onModeClick)
            Box(Modifier.width(8.dp))
            // 译文显隐开关（docs/14 §6）：「中」= 显示中文，「无中」= 隐藏中文
            val showZh = translationMode != "仅英文"
            BarButton(
                if (showZh) "中" else "无中",
                onToggleTranslation,
                active = showZh
            )
            Box(Modifier.width(8.dp))
            // 播放键：可见容器 40dp、图标 24dp，热区 48dp（M3 官方）
            PlayKey(state.isPlaying, onTogglePlay)
        }
    }
}

/**
 * 播放/暂停按钮。
 *
 * M3 规范（m3.material.io/components/icon-buttons/guidelines）：
 * - 图标按钮**可见容器 40dp**、图标 24dp
 * - 触摸目标 48dp 是**不可见的热区**，靠透明 padding 扩展
 *
 * 原来这里是 `.size(34.dp)` —— 既小于 40dp 容器，触摸热区也只有 34dp。
 * 注意：**不能**把 48dp 直接做成可见尺寸，那样会变成一个突兀的大黑疙瘩。
 */
@Composable
private fun PlayKey(isPlaying: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)                      // 触摸热区 48dp
            .clip(RoundedCornerShape(24.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)                  // 可见容器 40dp
                .clip(RoundedCornerShape(20.dp))
                .background(NceColors.Ink),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (isPlaying) "❚❚" else "▶",
                fontSize = 13.sp,
                color = Color.White
            )
        }
    }
}

/**
 * 播放条上的标签按钮（倍速 / 模式 / 译文开关）。
 *
 * 容器高 40dp（M3 文字按钮容器最小高），但热区补到 48dp ——
 * Compose 的 `clickable` **不会**自动补热区（Checkbox/Switch 才会），
 * 所以这里显式用 48dp 包裹。
 */
@Composable
private fun BarButton(text: String, onClick: () -> Unit, active: Boolean = false) {
    Box(
        modifier = Modifier
            .size(48.dp)                      // 触摸热区 48dp
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            fontSize = 13.sp,
            color = if (active) NceColors.Accent else NceColors.Ink2,
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(if (active) NceColors.AccentSoft else NceColors.Panel)
                .padding(horizontal = 11.dp, vertical = 7.dp)
        )
    }
}

private fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
