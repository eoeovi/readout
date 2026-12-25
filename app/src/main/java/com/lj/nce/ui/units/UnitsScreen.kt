package com.lj.nce.ui.units

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lj.nce.data.local.entity.UnitEntity
import com.lj.nce.ui.components.TopBar
import com.lj.nce.ui.theme.NceColors

@Composable
fun UnitsScreen(
    bookTitle: String,
    bookLevel: String,
    units: List<UnitEntity>,
    onOpenUnit: (UnitEntity) -> Unit,
    onBack: () -> Unit,
    bottomBar: @Composable () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    val filtered = units.filter { it.title.contains(query, ignoreCase = true) }

    Column(
        modifier = Modifier.fillMaxSize().background(NceColors.Bg)
    ) {
        TopBar(
            title = bookTitle,
            sub = "$bookLevel · ${units.size} 课",
            onBack = onBack
        )

        // 搜索框
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(NceColors.Panel)
                .padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("⌕", fontSize = 14.sp, color = NceColors.Ink3)
            androidx.compose.foundation.text.BasicTextField(
                value = query,
                onValueChange = { query = it },
                textStyle = androidx.compose.ui.text.TextStyle(
                    fontSize = 14.sp, color = NceColors.Ink
                ),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(NceColors.Accent),
                modifier = Modifier.weight(1f).padding(start = 8.dp),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text("搜索课程", fontSize = 14.sp, color = NceColors.Ink3)
                    }
                    inner()
                }
            )
        }

        LazyColumn(Modifier.weight(1f)) {
            items(filtered) { u ->
                UnitRow(u, onOpenUnit)
            }
        }
        bottomBar()
    }
}

@Composable
private fun UnitRow(u: UnitEntity, onOpen: (UnitEntity) -> Unit) {
    // 下载状态：0 未下载 / 1 下载中 / 2 已完成 / 3 失败
    val (mark, color) = when (u.downloadState) {
        1 -> "▶ 下载中" to NceColors.Accent
        2 -> "✓ 已下载" to NceColors.Ink3
        3 -> "✗ 失败" to NceColors.Bad
        else -> "↓ 未下载" to NceColors.Ink3
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(u) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "${u.idx + 1}",
            fontSize = 12.sp,
            color = NceColors.Ink3,
            modifier = Modifier.width(20.dp)
        )
        Text(
            u.title,
            fontSize = 14.5.sp,
            color = NceColors.Ink,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        if (u.lrcAnomaly) {
            Text(
                "字幕异常",
                fontSize = 11.sp,
                color = NceColors.Warn,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
        Text(mark, fontSize = 12.sp, color = color)
    }
}
