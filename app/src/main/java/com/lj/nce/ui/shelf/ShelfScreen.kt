package com.lj.nce.ui.shelf

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.lj.nce.data.local.entity.BookEntity
import com.lj.nce.data.local.entity.UnitEntity
import com.lj.nce.ui.components.EmptyState
import com.lj.nce.ui.components.TopBar
import com.lj.nce.ui.theme.NceColors

@Composable
fun ShelfScreen(
    state: ShelfUiState,
    onOpenBook: (BookEntity) -> Unit,
    onOpenWrong: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
    /** 继续学习：跳到最近学的那一课 */
    onContinue: (BookEntity, UnitEntity) -> Unit,
    bottomBar: @Composable () -> Unit = {}
) {
    Column(
        modifier = Modifier.fillMaxSize().background(NceColors.Bg)
    ) {
        TopBar(
            title = "新概念英语",
            right = {
                Text(
                    "⚙",
                    fontSize = 17.sp,
                    color = NceColors.Ink2,
                    modifier = Modifier.clickable { onOpenSettings() }.padding(4.dp)
                )
            }
        )

        if (state.needNetwork && state.books.isEmpty()) {
            Column(Modifier.fillMaxSize()) {
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                    EmptyState(
                        title = "需要联网一次以获取课程列表",
                        desc = "连网后会自动同步 8 册课本目录",
                        actionLabel = "重试",
                        onAction = onRetry
                    )
                }
                bottomBar()
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)
        ) {
            if (state.syncError != null) {
                item {
                    Text(
                        state.syncError,
                        fontSize = 12.sp,
                        color = NceColors.Warn,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                }
            }

            // 错题卡（N=0 时不显示）
            if (state.wrongCount > 0) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(NceColors.Panel)
                            .clickable { onOpenWrong() }
                            .padding(horizontal = 15.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(NceColors.Accent)
                        )
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(
                                "错题 ${state.wrongCount}",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = NceColors.Ink
                            )
                            Text(
                                "做错和只做对的都在这",
                                fontSize = 12.sp,
                                color = NceColors.Ink3,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        Text("›", fontSize = 14.sp, color = NceColors.Ink3)
                    }
                }
            }

            // 继续学习
            item {
                // 有进度 → 显示那一课；没有 → 从第一册开始
                val recent = state.continueUnit
                val recentBook = recent?.let { p ->
                    state.books.firstOrNull { it.key == p.unitId.substringBefore('#') }
                }
                val recentUnit = recent?.let { p ->
                    state.continueUnitOf?.let { it }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 11.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(NceColors.Panel)
                        .clickable {
                            if (recentBook != null && recentUnit != null) {
                                onContinue(recentBook, recentUnit)
                            } else {
                                state.books.firstOrNull()?.let { onOpenBook(it) }
                            }
                        }
                        .padding(17.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(NceColors.Accent)
                        )
                        Text(
                            "继续学习",
                            fontSize = 13.sp,
                            color = NceColors.Ink2,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = 7.dp)
                        )
                    }
                    Text(
                        recentUnit?.let { "第 ${it.idx + 1} 课 · ${it.title}" } ?: "从第一册开始",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = NceColors.Ink,
                        letterSpacing = (-0.4).sp,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    // 副标题：有进度就显示那一册的真实标题；没有进度才显示汇总百分比。
                    // 原来这里写死「第二册」+ 分母 96 —— 用户在第一册（144 课）时百分比是错的。
                    val total = state.continueBookUnitCount
                    val done = state.startedInBook
                    val summary = if (total > 0) {
                        "${done * 100 / total}% · 已学 $done / $total 课"
                    } else {
                        "尚无学习记录"
                    }
                    Text(
                        recentBook?.title ?: summary,
                        fontSize = 13.sp,
                        color = NceColors.Ink2,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    if (recentBook != null) {
                        Text(
                            if (total > 0) "已学 $done / $total 课（${done * 100 / total}%）" else "开始你的第一课",
                            fontSize = 11.5.sp,
                            color = NceColors.Ink3,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 13.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(NceColors.Rule)
                    ) {
                        val fraction = if (total > 0) done.toFloat() / total else 0f
                        Box(
                            Modifier
                                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(NceColors.Accent)
                        )
                    }
                }
            }

            // 册分组
            val us = state.books.filter { it.accent == "US" }
            val uk = state.books.filter { it.accent == "UK" }
            if (us.isNotEmpty()) {
                item { Text("美音", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = NceColors.Ink, modifier = Modifier.padding(top = 22.dp, bottom = 11.dp)) }
                item { BookGrid(us, onOpenBook) }
            }
            if (uk.isNotEmpty()) {
                item { Text("英音 · 1985 版", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = NceColors.Ink, modifier = Modifier.padding(top = 22.dp, bottom = 11.dp)) }
                item { BookGrid(uk, onOpenBook) }
            }

            // 统计
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 22.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(NceColors.Panel)
                        .padding(horizontal = 15.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    StatCell("已学", "${state.startedLessons} 课")
                    StatCell("已下载", "${state.downloadedLessons} 课")
                    StatCell("已做题", "${state.doneExercises} 道")
                }
            }
        }
        bottomBar()
    }
}

@Composable
private fun BookGrid(books: List<BookEntity>, onOpen: (BookEntity) -> Unit) {
    // 原型是 4 列网格（app.html 的 gridTemplateColumns: repeat(4,1fr)）。
    // 用手写网格而不是 LazyVerticalGrid：册数最多 8 本，高度要能自适应，
    // 写死 height(260.dp) 在册数变化时会裁掉内容。
    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        books.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                row.forEach { b ->
                    BookCell(b, Modifier.weight(1f), onOpen)
                }
                // 补齐空位，保持最后一行也是 4 列对齐
                repeat(4 - row.size) {
                    Box(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun BookCell(b: BookEntity, modifier: Modifier, onOpen: (BookEntity) -> Unit) {
    Column(
        modifier = modifier.clickable { onOpen(b) }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(13.dp))
                .background(NceColors.Panel)
                .padding(8.dp)
        ) {
            AsyncImage(
                model = b.coverUrl,
                contentDescription = b.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
            )
        }
        Text(
            b.title.substringBefore(" ").replace("English", "").replace("Book", "") + " " + b.level.replace(" Level", ""),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = NceColors.Ink,
            modifier = Modifier.padding(top = 7.dp),
            maxLines = 1
        )
        Text(
            "${b.unitCount} 课",
            fontSize = 12.sp,
            color = NceColors.Ink3,
            modifier = Modifier.padding(top = 1.dp)
        )
    }
}

@Composable
private fun StatCell(label: String, value: String) {
    Column {
        Text(label, fontSize = 12.sp, color = NceColors.Ink3)
        Text(value, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = NceColors.Ink, modifier = Modifier.padding(top = 3.dp))
    }
}
