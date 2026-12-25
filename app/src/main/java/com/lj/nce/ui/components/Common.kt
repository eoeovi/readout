package com.lj.nce.ui.components

import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.border

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lj.nce.ui.theme.NceColors

/** 页面标题栏 */
@Composable
fun TopBar(
    title: String,
    sub: String? = null,
    onBack: (() -> Unit)? = null,
    right: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            // 点击区域扩到 44dp（Material 最小可点击尺寸），视觉上仍是 ‹ 符号
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clickable { onBack() },
                contentAlignment = Alignment.Center
            ) {
                Text("‹", fontSize = 26.sp, color = NceColors.Ink2)
            }
        }
        Column(modifier = Modifier.weight(1f).padding(start = if (onBack != null) 8.dp else 0.dp)) {
            Text(
                title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = NceColors.Ink,
                maxLines = 1
            )
            if (sub != null) {
                Text(sub, fontSize = 12.sp, color = NceColors.Ink3, modifier = Modifier.padding(top = 1.dp))
            }
        }
        right?.invoke()
    }
}

/** 双 Tab：课文 / 作业 */
@Composable
fun TwoTabs(
    left: String,
    right: String,
    isRightSelected: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        TabItem(left, !isRightSelected) { onChange(false) }
        TabItem(right, isRightSelected) { onChange(true) }
    }
}

@Composable
private fun TabItem(text: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .focusProperties { canFocus = false }
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text,
            fontSize = 15.sp,
            color = if (selected) NceColors.Ink else NceColors.Ink3,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.padding(bottom = 9.dp)
        )
        // 设计稿：选中项底部 1.5px 靛蓝下划线，不是四边框
        Box(
            Modifier
                .width(28.dp)
                .height(1.5.dp)
                .background(if (selected) NceColors.Accent else Color.Transparent)
        )
    }
}

@Composable
private fun ToggleCell(text: String, active: Boolean, onClick: () -> Unit) {
    Text(
        text,
        fontSize = 13.sp,
        color = if (active) Color.White else NceColors.Ink2,
        modifier = Modifier
            .background(if (active) NceColors.Ink else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 13.dp, vertical = 6.dp)
    )
}

/** 小圆角标签（下载状态等） */
@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = NceColors.Ink2,
    borderColor: Color = NceColors.Rule,
    background: Color = Color.Transparent,
    onClick: (() -> Unit)? = null
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(background)
            .border(1.dp, borderColor, RoundedCornerShape(11.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(text, fontSize = 12.sp, color = color)
    }
}

/** 分段标题 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = NceColors.Ink,
        modifier = modifier
    )
}

/** 空态 */
@Composable
fun EmptyState(
    title: String,
    desc: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, fontSize = 15.sp, color = NceColors.Ink2, fontWeight = FontWeight.Medium)
        Text(
            desc,
            fontSize = 13.sp,
            color = NceColors.Ink3,
            modifier = Modifier.padding(top = 6.dp),
            fontFamily = FontFamily.Default
        )
        if (actionLabel != null && onAction != null) {
            Text(
                actionLabel,
                fontSize = 14.sp,
                color = NceColors.Accent,
                modifier = Modifier
                    .clickable { onAction() }
                    .padding(top = 14.dp)
            )
        }
    }
}

/**
 * 底部三 Tab：书架 / 课程 / 错题。
 * 设计稿 app.src.html 的 BottomTabs —— 书架、课程列表页都有，
 * 不是只有首页才有。
 */
@Composable
fun BottomTabs(
    selected: String,
    onShelf: () -> Unit,
    onUnits: () -> Unit,
    onWrong: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 设计稿：顶部一条 1px 分隔线（不是四边框）
            .drawBehind {
                drawLine(
                    color = NceColors.Rule,
                    start = androidx.compose.ui.geometry.Offset(0f, 0.5f),
                    end = androidx.compose.ui.geometry.Offset(size.width, 0.5f),
                    strokeWidth = 1f
                )
            }
            .background(Color.White)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceAround
    ) {
        BottomTabItem("书架", selected == "shelf", onShelf)
        BottomTabItem("课程", selected == "units", onUnits)
        BottomTabItem("错题", selected == "wrong", onWrong)
    }
}

@Composable
private fun BottomTabItem(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 13.sp,
        color = if (active) NceColors.Accent else NceColors.Ink3,
        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
        modifier = Modifier
            .focusProperties { canFocus = false }
            .clickable { onClick() }
    )
}
