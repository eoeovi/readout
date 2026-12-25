package com.lj.nce.ui.wrong

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lj.nce.data.local.entity.AnswerEntity
import com.lj.nce.data.local.entity.ExerciseItemEntity
import com.lj.nce.ui.components.EmptyState
import com.lj.nce.ui.components.TopBar
import com.lj.nce.ui.theme.NceColors

/**
 * 错题本。一个页面聚合所有错题，**不分组、不筛选、不提醒、不做复习机制**
 * （docs/08 §6.3 已定）。点一条跳回原题重做。
 */
@Composable
fun WrongScreen(
    items: List<Pair<ExerciseItemEntity, AnswerEntity?>>,
    onBack: () -> Unit,
    onOpenItem: (ExerciseItemEntity) -> Unit,
    bottomBar: @Composable () -> Unit = {}
) {
    Column(Modifier.fillMaxSize().background(NceColors.Bg)) {
        TopBar(title = "错题 ${items.size}", onBack = onBack)
        if (items.isEmpty()) {
            EmptyState(title = "还没有错题", desc = "答错或只做对的题会自动收集到这里")
            return@Column
        }
        LazyColumn(Modifier.weight(1f)) {
            items(items) { (item, answer) ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOpenItem(item) }
                        .padding(horizontal = 16.dp, vertical = 15.dp)
                        .drawBehind {
                            // 设计稿：底部一条 1px 分隔线（不是四边框）
                            val y = size.height - 0.5f
                            drawLine(
                                color = NceColors.Rule,
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1f
                            )
                        }
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        val lessonNo = item.id.split("#").getOrNull(1)?.toIntOrNull()
                        Text(
                            lessonNo?.let { "Lesson $it" } ?: "错题",
                            fontSize = 12.sp,
                            color = NceColors.Ink3,
                            modifier = Modifier.padding(end = 9.dp)
                        )
                        Text(
                            item.prompt.lines().firstOrNull().orEmpty(),
                            fontSize = 14.5.sp,
                            fontFamily = FontFamily.Serif,
                            lineHeight = 22.sp,
                            color = NceColors.Ink,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    val myAnswer = answer?.text?.takeIf { it.isNotBlank() }
                    if (myAnswer != null) {
                        Text(
                            "我的答案与参考不符：$myAnswer",
                            fontSize = 13.sp,
                            color = NceColors.Ink3,
                            modifier = Modifier.padding(top = 5.dp)
                        )
                    } else {
                        Text(
                            "未作答",
                            fontSize = 13.sp,
                            color = NceColors.Ink3,
                            modifier = Modifier.padding(top = 5.dp)
                        )
                    }
                }
            }
        }
        bottomBar()
    }
}
