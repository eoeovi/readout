package com.lj.nce.ui.exercise

import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lj.nce.data.repo.Grade
import com.lj.nce.ui.components.EmptyState
import com.lj.nce.ui.theme.NceColors

/**
 * 作业页（B 版 · 清单 + 就地批改）。
 *
 * 四类反馈形态按 PDF 六模块分化（docs/07 §1）：
 *   ① Comprehension questions → 与参考答案对照
 *   ② Asking questions: Ask me if… → 与参考问法对照
 *   ③ Pattern drill → 示范 + 判句型结构
 *   ④ Tell the story → 线索 + 覆盖计数
 *   ⑤ Topics for discussion → 只给建议，不评判观点
 *   ⑥ Key to Summary writing → 课本答案并排对照
 *
 * 层级：当前题灰底 18px 最大，已答 75% 透明，未答 42% 只留题干。
 */
@Composable
fun ExerciseScreen(
    state: ExerciseUiState,
    onSelectKind: (String) -> Unit,
    onSetText: (String, String, String) -> Unit,
    onSetMode: (String, String, Boolean) -> Unit,
    onSubmit: (String, String) -> Unit,
    onRecord: (String, String) -> Unit,
    onSetCount: (String, Int) -> Unit,
    onGenerate: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onFocusItem: (String) -> Unit,
    maxCount: Int
) {
    if (state.error != null) {
        EmptyState(
            title = state.error!!,
            // 内置 NCE2 练习在首次启动时自动导入（BuiltinHomeworkImporter）。
            // 原来的文案让用户去「设置 → 练习数据」找入口 —— 那个入口已删除，
            // 按提示走会扑空。这里如实说明数据来自内置，让用户重启或检查内置资源。
            desc = "本课练习数据未就绪。NCE2 练习在首次启动时自动导入，请重启 App 重试"
        )
        return
    }
    if (state.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("加载中…", fontSize = 13.sp, color = NceColors.Ink3)
        }
        return
    }

    val kind = state.currentKind
    val items = state.itemsByKind[kind].orEmpty()
    val exercise = state.exercises[kind]
    val listState = rememberLazyListState()

    // 从错题本跳进来 → 滚到那道题并高亮（带「← 这道题」标记）
    val focusId = state.focusItemId
    // 用户点选的题（选择性作答，无标记）
    val selectedId = state.selectedItemId
    LaunchedEffect(focusId, kind, items.size) {
        if (focusId == null) return@LaunchedEffect
        val target = items.indexOfFirst { it.item.id == focusId }
        if (target >= 0) {
            // ts 类顶部有一个线索面板，占掉 index 0
            val offset = if (kind == "ts") 1 else 0
            listState.animateScrollToItem(target + offset)
        }
    }

    Column(Modifier.fillMaxSize().background(NceColors.Bg)) {
        // ★ 作业本模式提示（docs/18 §1）
        // 没有 LLM key 时，这一模块只当作业本用：存答案、不判分。
        // 如实说明状态，而不是让用户点提交后发现没反应。
        if (!state.llmAvailable) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 6.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(NceColors.AccentSoft)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "作业本模式",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NceColors.Accent
                )
                Text(
                    " · 未配置 AI，只保存答案不判分。点任意题即可作答。",
                    fontSize = 12.sp,
                    color = NceColors.Ink2,
                    lineHeight = 17.sp
                )
            }
        }
        // 运行时提示（转写失败等）—— 不阻塞做题
        if (state.message != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(NceColors.WarnSoft)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(state.message.orEmpty(), fontSize = 12.sp, color = NceColors.Warn, lineHeight = 17.sp)
            }
        }

        // 六层阶梯：横向滚动（手机放不下六项）
        // 底色区分状态：淡蓝=已生成，空底+描边=还没生成
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp
            )
        ) {
            items(state.kinds) { k ->
                val active = k.id == kind
                val generated = state.itemsByKind[k.id].orEmpty().isNotEmpty()
                val bg = when {
                    active -> NceColors.Accent
                    generated -> NceColors.AccentSoft
                    else -> Color.Transparent
                }
                val fg = when {
                    active -> Color.White
                    generated -> NceColors.Accent
                    else -> NceColors.Ink2
                }
                Text(
                    "${ordinal(k.orderIndex)} ${k.label}",
                    fontSize = 13.sp,
                    color = fg,
                    modifier = Modifier
                        .clip(RoundedCornerShape(13.dp))
                        .background(bg)
                        .border(
                            1.dp,
                            if (active) NceColors.Accent else NceColors.Rule,
                            RoundedCornerShape(13.dp)
                        )
                        .clickable { onSelectKind(k.id) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // 本类说明 + 批改提示
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 9.dp)
        ) {
            Text(
                introOf(kind),
                fontSize = 11.5.sp,
                color = NceColors.Ink3,
                lineHeight = 17.sp,
                modifier = Modifier.weight(1f)
            )
        }

        // ★ 焦点题 = 用户点选的那道题（docs/18 §2）
        // 优先级：错题本定位 > 用户点选 > 第一个未判定的题
        val focusIdx = focusId?.let { fid -> items.indexOfFirst { it.item.id == fid } } ?: -1
        val selIdx = selectedId?.let { sid -> items.indexOfFirst { it.item.id == sid } } ?: -1
        val curIdx = when {
            focusIdx >= 0 -> focusIdx
            selIdx >= 0 -> selIdx
            else -> items.indexOfFirst { it.grade == null || it.grade is Grade.Grading }
                .let { if (it == -1) items.size else it }
        }

        // 已完成判定的类别数
        val doneKinds = state.kinds.count { k ->
            state.itemsByKind[k.id].orEmpty().any { it.grade?.verdict != null && it.grade !is Grade.Grading }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp
            )
        ) {
            // 当前类还没有题目 → 空状态：调题量 + 生成
            if (items.isEmpty()) {
                item {
                    EmptyKindState(
                        kindLabel = state.kinds.firstOrNull { it.id == kind }?.label.orEmpty(),
                        count = state.counts[kind] ?: 0,
                        maxCount = maxCount,
                        isGenerating = state.generatingKind == kind,
                        hasKey = state.llmAvailable,
                        error = state.genError[kind],
                        onCountChange = { onSetCount(kind, it) },
                        onGenerate = { onGenerate(kind) },
                        onOpenSettings = onOpenSettings
                    )
                }
            }

            if (kind == "ts" && items.isNotEmpty()) {
                item {
                    // ④ Tell the story：线索面板
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(NceColors.Panel)
                            .padding(horizontal = 14.dp, vertical = 13.dp)
                    ) {
                        items.firstOrNull()?.item?.prompt?.let { prompt ->
                            prompt.split("\n").forEach { cue ->
                                Text(
                                    cue,
                                    fontSize = 14.sp,
                                    fontFamily = FontFamily.Serif,
                                    color = NceColors.Ink,
                                    modifier = Modifier.padding(vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }

            items.forEachIndexed { index, itemState ->
                item(key = itemState.item.id) {
                    ExerciseItemRow(
                        state = itemState,
                        kind = kind,
                        isCurrent = index == curIdx,
                        isFuture = false,
                        isFocused = itemState.item.id == focusId,
                        llmAvailable = state.llmAvailable,
                        onSetText = { onSetText(kind, itemState.item.id, it) },
                        onSetMode = { onSetMode(kind, itemState.item.id, it) },
                        onSubmit = { onSubmit(kind, itemState.item.id) },
                        onRecord = { onRecord(kind, itemState.item.id) },
                        onFocus = { onFocusItem(itemState.item.id) }
                    )
                }
            }

            if (kind == "sw") {
                // ⑥ Key to Summary writing：课本答案并排对照
                item {
                    Column(Modifier.padding(top = 14.dp, start = 4.dp)) {
                        Text(
                            "课本答案 · 并排对照，自己判断差异",
                            fontSize = 12.sp,
                            color = NceColors.Ink3,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        exercise?.rawBody?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                it,
                                fontSize = 14.5.sp,
                                fontFamily = FontFamily.Serif,
                                lineHeight = 25.sp,
                                color = NceColors.Ink2,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(NceColors.Panel)
                                    .padding(13.dp)
                            )
                        }
                    }
                }
            }
        }

        // 底部进度
        Column(
            Modifier
                .fillMaxWidth()
                .background(NceColors.Bg)
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(NceColors.Rule)
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(doneKinds / state.kinds.size.coerceAtLeast(1).toFloat())
                        .height(3.dp)
                        .background(NceColors.Accent)
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val curDone = items.count { it.grade?.verdict != null && it.grade !is Grade.Grading }
                Text(
                    "${state.kinds.find { it.id == kind }?.label.orEmpty()} $curDone/${items.size} · 本课 ${doneKinds}/6 类",
                    fontSize = 12.sp,
                    color = NceColors.Ink3
                )
                Text(
                    "错题 ${state.wrongCount} · △✗ 自动收录",
                    fontSize = 12.sp,
                    color = NceColors.Ink3
                )
            }
        }
    }
}

@Composable
private fun ExerciseItemRow(
    state: ItemState,
    kind: String,
    isCurrent: Boolean,
    isFuture: Boolean,
    isFocused: Boolean = false,
    /** 无 LLM → 作业本模式：只保存不批改 */
    llmAvailable: Boolean,
    onSetText: (String) -> Unit,
    onSetMode: (Boolean) -> Unit,
    onSubmit: () -> Unit,
    onRecord: () -> Unit,
    onFocus: () -> Unit
) {
    val done = state.grade?.verdict != null && state.grade !is Grade.Grading
    val answered = state.text.isNotBlank()

    // ★ 不再锁死后续题目（docs/18 §2）
    // 原来 isFuture 的题只显示题干、不能作答，必须按顺序推进。
    // 现在：未点开的题只显示题干（保持一屏清爽），点一下就展开作答区。
    val expanded = isCurrent || isFocused || answered

    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 13.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    isFocused -> NceColors.AccentSoft
                    isCurrent -> NceColors.Panel
                    else -> Color.Transparent
                }
            )
            .then(
                if (!expanded) Modifier.clickable { onFocus() } else Modifier
            )
            .padding(if (isCurrent || isFocused) 14.dp else 0.dp)
    ) {
        // 从错题本跳进来时，标出「就是这道题」
        if (isFocused) {
            Text(
                "← 这道题",
                fontSize = 11.sp,
                color = NceColors.Accent,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }
        // 题干
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (!expanded) Modifier.clickable { onFocus() } else Modifier)
        ) {
            Text(
                "${state.item.idx + 1}",
                fontSize = 13.sp,
                color = NceColors.Accent,
                modifier = Modifier.padding(end = 9.dp)
            )
            Text(
                state.item.prompt,
                fontSize = if (expanded) 18.sp else 14.5.sp,
                fontFamily = FontFamily.Serif,
                fontWeight = if (expanded) FontWeight.SemiBold else FontWeight.Normal,
                lineHeight = if (expanded) 26.sp else 21.sp,
                color = NceColors.Ink,
                modifier = Modifier.weight(1f)
            )
            state.item.hint?.let {
                Text(
                    it,
                    fontSize = 12.sp,
                    color = NceColors.Ink2,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (expanded) NceColors.PanelHi else NceColors.Panel)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }

        // 未展开且未作答 → 提示可以点开
        if (!expanded) {
            Text(
                if (kind == "pd") "点这题开始作答" else "点这题作答",
                fontSize = 11.5.sp,
                color = NceColors.Ink3,
                modifier = Modifier.padding(top = 5.dp)
            )
            return@Column
        }

        // ③ Pattern drill：示范
        if (kind == "pd") {
            state.item.demoLines?.takeIf { it.isNotBlank() }?.let { demo ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(NceColors.Bg)
                        .border(1.dp, NceColors.Rule, RoundedCornerShape(9.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text("示范", fontSize = 11.sp, color = NceColors.Ink3, modifier = Modifier.padding(bottom = 4.dp))
                    demo.lines().forEach {
                        Text(
                            it,
                            fontSize = 13.5.sp,
                            fontFamily = FontFamily.Serif,
                            lineHeight = 24.sp,
                            color = NceColors.Ink
                        )
                    }
                }
            }
        }

        // 写/说切换
        Row(
            Modifier.fillMaxWidth().padding(top = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WriteSpeakToggleSmall(state.isSpeak, onSetMode)
            if (state.isSpeak && state.recordingPath != null) {
                Text(
                    "▶ 回放 · ↺ 重录",
                    fontSize = 12.sp,
                    color = NceColors.Ink3,
                    modifier = Modifier.padding(start = 10.dp)
                )
            }
        }

        // 作答框
        if (state.isSpeak) {
            // 说模式：转写文字进同一个输入框，可编辑
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(NceColors.Bg)
                    .border(1.dp, NceColors.Rule, RoundedCornerShape(9.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                BasicTextField(
                    value = state.text,
                    onValueChange = onSetText,
                    textStyle = TextStyle(
                        fontSize = 14.sp,
                        lineHeight = 23.sp,
                        fontFamily = FontFamily.Serif,
                        color = NceColors.Ink
                    ),
                    cursorBrush = SolidColor(NceColors.Accent),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    decorationBox = { inner ->
                        Column {
                            if (state.text.isEmpty()) {
                                Text(
                                    if (state.recording) "录音中…" else "语音转写会显示在这里，可直接编辑",
                                    fontSize = 13.sp,
                                    color = NceColors.Ink3
                                )
                            }
                            inner()
                        }
                    }
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (state.recording) "● 录音中" else "● 录下你的回答",
                        fontSize = 13.sp,
                        color = if (state.recording) Color.White else NceColors.Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (state.recording) NceColors.Bad else NceColors.AccentSoft)
                            .clickable { onRecord() }
                            .padding(horizontal = 13.dp, vertical = 8.dp)
                    )
                    if (state.recordingPath != null) {
                        Text(
                            "录音已保留 · 可回放",
                            fontSize = 11.sp,
                            color = NceColors.Ink3,
                            modifier = Modifier.padding(start = 9.dp)
                        )
                    }
                }
            }
        } else {
            val multiline = kind == "tp" || kind == "ts" || kind == "sw"
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(NceColors.Bg)
                    .border(1.dp, NceColors.Rule, RoundedCornerShape(9.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                BasicTextField(
                    value = state.text,
                    onValueChange = onSetText,
                    textStyle = TextStyle(
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        fontFamily = FontFamily.Serif,
                        color = NceColors.Ink
                    ),
                    cursorBrush = SolidColor(NceColors.Accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (multiline) 76.dp else 40.dp),
                    decorationBox = { inner ->
                        Column {
                            if (state.text.isEmpty()) {
                                Text(
                                    when (kind) {
                                        "tp" -> "写下你的想法…"
                                        "ts" -> "看着线索，把故事讲出来…"
                                        "sw" -> "用 3~5 句话概括这个故事…"
                                        "am" -> "改写为疑问句…"
                                        else -> "作答…"
                                    },
                                    fontSize = 13.sp,
                                    color = NceColors.Ink3
                                )
                            }
                            inner()
                        }
                    }
                )
            }
        }

        // 提交
        Row(
            Modifier.fillMaxWidth().padding(top = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // ★ 无 LLM → 作业本模式：只保存，不批改（docs/18 §1）
            val submitLabel = if (llmAvailable) "提交批改" else "保存答案"
            Text(
                submitLabel,
                fontSize = 13.sp,
                color = if (state.text.isNotBlank()) Color.White else NceColors.Ink3,
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (state.text.isNotBlank()) NceColors.Ink else NceColors.Rule)
                    .clickable(enabled = state.text.isNotBlank()) { onSubmit() }
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
            if (state.grade == null) {
                Text(
                    when {
                        !llmAvailable -> "作业本模式：只保存，不判分"
                        state.isSpeak -> "转写与手写走同一套批改"
                        else -> "提交后 AI 批改（~1s）"
                    },
                    fontSize = 11.5.sp,
                    color = NceColors.Ink3,
                    modifier = Modifier.padding(start = 10.dp)
                )
            }
        }

        // 批改结果（只有 LLM 判定才显示）
        if (llmAvailable) {
            GradeCard(state.grade)
        } else if (answered) {
            Text(
                "已保存",
                fontSize = 11.5.sp,
                color = NceColors.Ink3,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
private fun GradeCard(grade: Grade?) {
    if (grade == null) return
    if (grade is Grade.Grading) {
        Text(
            "批改中…　约 1 秒 · 未配置 AI 或离线时改为显示参考答案",
            fontSize = 12.5.sp,
            color = NceColors.Ink2,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 9.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(NceColors.Panel)
                .padding(horizontal = 12.dp, vertical = 9.dp)
        )
        return
    }
    val (label, color, bg) = when (grade) {
        is Grade.Correct -> Triple("✓ 正确", NceColors.Good, NceColors.GoodSoft)
        is Grade.Partial -> Triple("△ 部分对 · 已进错题本", NceColors.Warn, NceColors.WarnSoft)
        is Grade.Wrong -> Triple("✗ 待重做 · 已进错题本", NceColors.Bad, NceColors.BadSoft)
        is Grade.Advice -> Triple("● AI 建议", NceColors.Accent, NceColors.AccentSoft)
        else -> Triple("", NceColors.Ink2, NceColors.Panel)
    }
    val feedback = when (grade) {
        is Grade.Correct -> grade.feedback
        is Grade.Partial -> grade.feedback
        is Grade.Wrong -> grade.feedback
        is Grade.Advice -> grade.feedback
        else -> ""
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 9.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color)
        Text(
            " · $feedback",
            fontSize = 13.sp,
            color = NceColors.Ink2,
            lineHeight = 20.sp,
            modifier = Modifier.weight(1f)
        )
        Text("LLM", fontSize = 10.5.sp, color = NceColors.Ink3)
    }
}

/**
 * 某一类还没有题目时的空状态。
 *
 * 三态：
 * - 没有 LLM key → 如实说明为什么生成不了 + 去配置按钮
 * - 正在生成 → 按钮变「停止」
 * - 可以生成 → 步进器调题量 + 生成按钮
 */
@Composable
private fun EmptyKindState(
    kindLabel: String,
    count: Int,
    maxCount: Int,
    isGenerating: Boolean,
    hasKey: Boolean,
    error: String?,
    onCountChange: (Int) -> Unit,
    onGenerate: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (hasKey) NceColors.Panel else Color.White)
            .border(1.dp, if (hasKey) Color.Transparent else NceColors.Rule, RoundedCornerShape(12.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            kindLabel,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
            color = NceColors.Ink
        )

        if (!hasKey) {
            // 如实说明：为什么生成不了、怎么才能用上
            Text(
                "这一册的题目需要 AI 按课文现场生成。\n" +
                    "当前还没有配置 API key，所以生成不了。\n" +
                    "配置后即可生成，之后离线也能做。",
                fontSize = 11.5.sp,
                color = NceColors.Ink3,
                lineHeight = 21.sp,
                modifier = Modifier.padding(top = 9.dp)
            )
            Text(
                "去配置 API key",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                // 底是 Accent 蓝，字必须用白 —— 原来字也是 Accent 蓝，
                // 整个按钮变成一个纯色块，白底上完全看不见字
                color = Color.White,
                modifier = Modifier
                    .padding(top = 14.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(NceColors.Accent)
                    .clickable { onOpenSettings() }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
            return@Column
        }

        Text(
            "这一类还没有题目",
            fontSize = 11.5.sp,
            color = NceColors.Ink3,
            modifier = Modifier.padding(top = 5.dp)
        )

        if (isGenerating) {
            Text(
                "正在生成…",
                fontSize = 12.sp,
                color = NceColors.Accent,
                modifier = Modifier.padding(top = 16.dp)
            )
            Text(
                "停止",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = NceColors.Accent,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .border(1.dp, NceColors.Accent, RoundedCornerShape(9.dp))
                    .clickable { onGenerate() }
                    .padding(horizontal = 18.dp, vertical = 9.dp)
            )
            return@Column
        }

        // 题量步进器 —— 改的就是记忆值，立即落盘、跨课共享
        CountStepper(
            value = count,
            max = maxCount,
            onChange = onCountChange
        )
        Text(
            "出 $count 题 · 约 ${estimateSeconds(count)} 秒",
            fontSize = 11.sp,
            color = NceColors.Ink3,
            modifier = Modifier.padding(top = 8.dp)
        )

        Text(
            "生成这一类",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            modifier = Modifier
                .padding(top = 13.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(NceColors.Accent)
                .clickable { onGenerate() }
                .padding(horizontal = 18.dp, vertical = 10.dp)
        )

        Text(
            "改动会记住，其他课也是 $count",
            fontSize = 11.sp,
            color = NceColors.Ink3,
            modifier = Modifier.padding(top = 8.dp)
        )

        if (error != null) {
            Text(
                error,
                fontSize = 11.sp,
                color = NceColors.Bad,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

/**
 * 题量步进器。
 *
 * 触控区按 Material 要求做到 44dp（视觉 34dp），手机上才按得准。
 */
@Composable
private fun CountStepper(value: Int, max: Int, onChange: (Int) -> Unit) {
    Row(
        Modifier
            .padding(top = 13.dp)
            .clip(RoundedCornerShape(9.dp))
            .border(1.dp, NceColors.Rule, RoundedCornerShape(9.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clickable(enabled = value > 1) { onChange(value - 1) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                "−",
                fontSize = 17.sp,
                color = if (value > 1) NceColors.Accent else NceColors.Ink3.copy(alpha = 0.4f)
            )
        }
        Text(
            "$value",
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = NceColors.Ink,
            modifier = Modifier
                .widthIn(min = 44.dp)
                // 左右各一条竖分隔线（不是四边框）
                .drawBehind {
                    val x = 0.5f
                    drawLine(
                        color = NceColors.Rule,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1f
                    )
                    val xr = size.width - 0.5f
                    drawLine(
                        color = NceColors.Rule,
                        start = Offset(xr, 0f),
                        end = Offset(xr, size.height),
                        strokeWidth = 1f
                    )
                }
                .padding(vertical = 8.dp),
            textAlign = TextAlign.Center
        )
        Box(
            Modifier
                .size(44.dp)
                .clickable(enabled = value < max) { onChange(value + 1) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                "＋",
                fontSize = 17.sp,
                color = if (value < max) NceColors.Accent else NceColors.Ink3.copy(alpha = 0.4f)
            )
        }
    }
}

/**
 * 预估耗时。按 15 token/s 输出速度、单题约 30 token 粗估。
 * 只用于给用户一个量级预期，不是精确计时。
 */
private fun estimateSeconds(count: Int): Int = (count * 30 / 15).coerceAtLeast(3)

@Composable
private fun WriteSpeakToggleSmall(isSpeak: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(13.dp))
            .border(1.dp, NceColors.Rule, RoundedCornerShape(13.dp))
    ) {
        Text(
            "写",
            fontSize = 12.sp,
            color = if (!isSpeak) Color.White else NceColors.Ink2,
            modifier = Modifier
                .background(if (!isSpeak) NceColors.Accent else Color.Transparent)
                .clickable { onChange(false) }
                .padding(horizontal = 11.dp, vertical = 4.dp)
        )
        Text(
            "说",
            fontSize = 12.sp,
            color = if (isSpeak) Color.White else NceColors.Ink2,
            modifier = Modifier
                .background(if (isSpeak) NceColors.Accent else Color.Transparent)
                .clickable { onChange(true) }
                .padding(horizontal = 11.dp, vertical = 4.dp)
        )
    }
}

private fun ordinal(n: Int): String = listOf("①", "②", "③", "④", "⑤", "⑥")
    .getOrElse(n - 1) { "·" }

private fun introOf(kind: String): String = when (kind) {
    "cq" -> "简单回答，检验读懂没有。写或说都行，说完会转成文字。"
    "am" -> "把陈述句改写成疑问句。提交后与参考问法对照，标出差异。"
    "pd" -> "本课句型操练。听示范 → 自己造句，AI 判断句型结构用对没有。"
    "ts" -> "看线索复述整篇课文。AI 数线索覆盖了多少，漏了哪一环。"
    "tp" -> "更难的开放应用。AI 只给建议，不评判你的观点。"
    "sw" -> "整课综合输出。写完与课本答案并排对照，AI 给覆盖建议。"
    else -> ""
}
