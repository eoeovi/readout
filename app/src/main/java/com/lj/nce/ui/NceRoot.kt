package com.lj.nce.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lj.nce.data.local.entity.BookEntity
import com.lj.nce.data.local.entity.UnitEntity
import com.lj.nce.di.AppContainer
import com.lj.nce.player.PlayMode
import com.lj.nce.ui.components.TopBar
import com.lj.nce.ui.components.TwoTabs
import com.lj.nce.ui.exercise.ExerciseScreen
import com.lj.nce.ui.exercise.ExerciseViewModel
import com.lj.nce.ui.reader.ReaderScreen
import com.lj.nce.ui.reader.ReaderViewModel
import com.lj.nce.ui.settings.SettingsScreen
import com.lj.nce.ui.settings.SettingsViewModel
import com.lj.nce.ui.shelf.ShelfScreen
import com.lj.nce.ui.shelf.ShelfViewModel
import com.lj.nce.ui.theme.NceColors
import com.lj.nce.ui.units.UnitsScreen
import com.lj.nce.ui.wrong.WrongScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface Route {
    data object Shelf : Route
    data class Units(val book: BookEntity) : Route
    data class Reader(val bookKey: String, val unit: UnitEntity) : Route
    /** 从错题本跳进来时：直接进作业 Tab 并定位到那道题 */
    data class ReaderToExercise(
        val bookKey: String,
        val unit: UnitEntity,
        val itemId: String
    ) : Route
    data object Wrong : Route
    data object Settings : Route
}

/**
 * 根导航。用一个 Route 栈管理页面层级：
 * - 顶部按钮和系统返回键/手势都走同一个 `pop()`，行为一致
 * - 整棵树加 `systemBars` insets padding，避开状态栏和导航栏（安全区）
 */
@Composable
fun NceRoot(container: AppContainer) {
    val backStack = remember { mutableStateListOf<Route>(Route.Shelf) }
    val current = backStack.last()
    val scope = rememberCoroutineScope()

    fun push(route: Route) {
        // 同一页面不重复入栈
        if (backStack.last() != route) backStack.add(route)
    }

    fun pop() {
        // 栈底是书架，不允许把书架弹掉
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    // 系统返回键 + 手势返回（Android 10+ 手势导航最终也会走 OnBackPressed）
    BackHandler(enabled = backStack.size > 1) { pop() }

    // ── 全局播放器状态（docs/16 §2 · 方案 1B）─────────────────────
    // 播放器是 App 级单例：离开课文页继续播，由悬浮条接管控制。
    val playerState by container.playback.state.collectAsStateWithLifecycle()

    // 只有带底部 Tab 栏的页面才显示悬浮条。
    // 课文页已有完整播放条（两个播放条会打架），设置页是低频操作页。
    val showMiniBar = when (current) {
        is Route.Shelf, is Route.Units, is Route.Wrong -> true
        else -> false
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(NceColors.Bg)
            // ★ 安全区：top 避状态栏，bottom 避导航栏
            .windowInsetsPadding(WindowInsets.systemBars)
    ) {
    Column(Modifier.fillMaxSize()) {
        when (val r = current) {
            is Route.Shelf -> ShelfRoute(
                container,
                onOpenBook = { push(Route.Units(it)) },
                onOpenWrong = { push(Route.Wrong) },
                onOpenSettings = { push(Route.Settings) },
                onContinue = { book, unit -> push(Route.Reader(book.key, unit)) },
                onGoUnits = { push(Route.Units(kotlinx.coroutines.runBlocking { container.database.bookDao().all().firstOrNull() } ?: return@ShelfRoute)) }
            )
            is Route.Units -> UnitsRoute(
                container, r.book,
                onOpenUnit = { push(Route.Reader(r.book.key, it)) },
                onBack = { pop() },
                onGoShelf = { pop() },
                onGoWrong = { push(Route.Wrong) }
            )
            is Route.Reader -> ReaderRoute(
                container, r.bookKey, r.unit,
                onBack = { pop() },
                onOpenSettings = { push(Route.Settings) },
                onNextUnit = { next ->
                    // 全书循环：替换栈顶，不堆栈
                    if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                    backStack.add(Route.Reader(r.bookKey, next))
                }
            )
            is Route.ReaderToExercise -> ReaderRoute(
                container, r.bookKey, r.unit,
                onBack = { pop() },
                onOpenSettings = { push(Route.Settings) },
                initialExerciseTab = true,
                focusItemId = r.itemId
            )
            is Route.Wrong -> WrongRoute(
                container,
                onBack = { pop() },
                onGoShelf = { pop() },
                onGoUnits = {
                    // 错题页 → 课程：回到上一页或推第一册
                    if (backStack.size > 1) pop()
                    else push(Route.Units(kotlinx.coroutines.runBlocking { container.database.bookDao().all().firstOrNull() } ?: return@WrongRoute))
                },
                onOpenItem = { itemId ->
                    // itemId = "bookKey#lessonNo#kind#idx"；lessonNo 是 1-based
                    val parts = itemId.split("#")
                    if (parts.size >= 2) {
                        val bookKey = parts[0]
                        val lessonNo = parts[1].toIntOrNull()
                        val idx = if (lessonNo != null) lessonNo - 1 else null
                        if (idx != null) {
                            // byIdx 是 suspend，挂到页面作用域的协程上
                            scope.launch {
                                val unit = container.database.unitDao().byIdx(bookKey, idx)
                                if (unit != null) {
                                    push(Route.ReaderToExercise(bookKey, unit, itemId))
                                }
                            }
                        }
                    }
                }
            )
            is Route.Settings -> SettingsRoute(
                container,
                onBack = { pop() }
            )
        }
    }

        // ── 全局悬浮播放条 ─────────────────────────────────────────
        // 浮在底部 Tab 栏上方（Tab 栏高约 44dp + 系统导航条已由 insets 处理）。
        if (showMiniBar && playerState.unitId != null) {
            com.lj.nce.ui.components.MiniPlayerBar(
                state = playerState,
                onTogglePlay = { container.playback.toggle() },
                onOpen = {
                    // 点主体回到正在播放的那一课（unitId = "bookKey#idx"）
                    val parts = playerState.unitId?.split("#")
                    val bookKey = parts?.getOrNull(0)
                    val idx = parts?.getOrNull(1)?.toIntOrNull()
                    if (bookKey != null && idx != null) {
                        scope.launch {
                            val unit = container.database.unitDao().byIdx(bookKey, idx)
                            if (unit != null) push(Route.Reader(bookKey, unit))
                        }
                    }
                },
                onClose = {
                    // 关闭 = 停止播放并收起（docs/16 §4）
                    container.playback.stop()
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 52.dp)
            )
        }
    }
}

@Composable
private fun ShelfRoute(
    container: AppContainer,
    onOpenBook: (BookEntity) -> Unit,
    onOpenWrong: () -> Unit,
    onOpenSettings: () -> Unit,
    onGoUnits: () -> Unit,
    onContinue: (BookEntity, UnitEntity) -> Unit
) {
    val vm: ShelfViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ShelfViewModel(requireNotNull(container.app), container) }
        }
    )
    val state by vm.state.collectAsStateWithLifecycle()
    ShelfScreen(
        state = state,
        onOpenBook = onOpenBook,
        onOpenWrong = onOpenWrong,
        onOpenSettings = onOpenSettings,
        onRetry = { vm.syncCatalog() },
        onContinue = onContinue,
        bottomBar = {
            com.lj.nce.ui.components.BottomTabs(
                selected = "shelf",
                onShelf = {},
                onUnits = onGoUnits,
                onWrong = onOpenWrong
            )
        }
    )
}

@Composable
private fun UnitsRoute(
    container: AppContainer,
    book: BookEntity,
    onOpenUnit: (UnitEntity) -> Unit,
    onBack: () -> Unit,
    onGoShelf: () -> Unit,
    onGoWrong: () -> Unit
) {
    var units by remember { mutableStateOf<List<UnitEntity>>(emptyList()) }
    LaunchedEffect(book.key) {
        units = container.database.unitDao().byBook(book.key)
    }
    UnitsScreen(
        bookTitle = book.title,
        bookLevel = when {
            book.level.contains("2nd", ignoreCase = true) -> "Practice and Progress"
            book.level.contains("1st", ignoreCase = true) -> "First and Second"
            book.level.contains("3rd", ignoreCase = true) -> "Developing Skills"
            book.level.contains("4th", ignoreCase = true) -> "Fluency in English"
            else -> book.level
        },
        units = units,
        onOpenUnit = onOpenUnit,
        onBack = onBack,
        bottomBar = {
            com.lj.nce.ui.components.BottomTabs(
                selected = "units",
                onShelf = onGoShelf,
                onUnits = {},
                onWrong = onGoWrong
            )
        }
    )
}

@Composable
private fun ReaderRoute(
    container: AppContainer,
    bookKey: String,
    unit: UnitEntity,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    /** 初始 Tab：false=课文，true=作业（从错题本跳进来时直接进作业） */
    initialExerciseTab: Boolean = false,
    /** 初始要定位的题（从错题本跳进来） */
    focusItemId: String? = null,
    /** 全书循环：本课播完请求切下一课 */
    onNextUnit: (UnitEntity) -> Unit = {}
) {
    val vm: ReaderViewModel = viewModel(
        key = "reader-$bookKey-${unit.idx}",
        factory = viewModelFactory {
            initializer {
                ReaderViewModel(requireNotNull(container.app), container, bookKey, unit)
            }
        }
    )
    LaunchedEffect(Unit) { vm.observePlayback() }
    // 全书循环 → 切下一课
    LaunchedEffect(Unit) { vm.onNextUnitRequested = onNextUnit }
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by remember { mutableStateOf(initialExerciseTab) }

    Column(Modifier.fillMaxSize().background(NceColors.Bg)) {
        TopBar(title = unit.title, sub = "第 ${unit.idx + 1} 课", onBack = onBack)
        TwoTabs("课文", "作业", tab) {
            // ★ 离开课文页即停（docs/14 §1）：切到作业 Tab 时停掉课文播放
            if (it) vm.stopPlayback()
            tab = it
        }
        // 下载提示条：作为独立行占据布局空间，不覆盖第一句
        // ★ 只告诉用户「这课能不能离线播」（docs/14 §9）
        if (!tab && !state.loading && state.error == null && state.downloadHint) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(NceColors.WarnSoft)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    when {
                        state.downloading -> "正在下载…"
                        state.offlineReady -> "已下载 · 可离线播放"
                        state.cached -> "已缓存 · 可离线播放"
                        else -> "仅在线播放 · 下载后可离线使用"
                    },
                    fontSize = 12.sp,
                    color = NceColors.Warn,
                    modifier = Modifier.weight(1f)
                )
                if (!state.downloading) {
                    Text(
                        "下载本课",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = NceColors.Accent,
                        modifier = Modifier.clickable { vm.downloadThisLesson() }
                    )
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("加载中…", fontSize = 13.sp, color = NceColors.Ink3)
                }
                state.error != null -> com.lj.nce.ui.components.EmptyState(
                    title = state.error.orEmpty(),
                    desc = "检查网络后重试",
                    actionLabel = "重试",
                    onAction = { vm.retry() }
                )
                else -> if (!tab) {
                    Box(Modifier.fillMaxSize()) {
                        ReaderScreen(
                            lines = state.lines,
                            playerState = state.player,
                            translationMode = state.translationMode,
                            onTapLine = vm::tapLine,
                            onTogglePlay = vm::togglePlay,
                            onSpeedClick = vm::toggleSpeedPanel,
                            onModeClick = vm::toggleModePanel,
                            onToggleTranslation = vm::toggleTranslation
                        )
                        if (state.showSpeedPanel) {
                            Box(
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                    .background(NceColors.Bg).padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    com.lj.nce.player.SPEEDS.forEach { s ->
                                        Text(
                                            "${s}x", fontSize = 13.sp,
                                            color = if (s == state.player.speed) NceColors.Accent else NceColors.Ink2,
                                            modifier = Modifier.clip(RoundedCornerShape(9.dp))
                                                .background(if (s == state.player.speed) NceColors.AccentSoft else NceColors.Panel)
                                                .clickable { vm.setSpeed(s) }
                                                .padding(horizontal = 11.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }
                        }
                        if (state.showModePanel) {
                            // ★ 点屏幕任意空白处即收起（docs/14 §7）
                            // 全屏透明 scrim 铺在最底层，面板叠在它上面。
                            Box(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxSize()
                                    .background(Color.Transparent)
                                    .clickable(
                                        // 面板本身不穿透：面板的 clickable 会先消费事件
                                        indication = null,
                                        interactionSource = remember { MutableInteractionSource() }
                                    ) { vm.closeModePanel() }
                            ) {
                                Column(
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .background(NceColors.Bg)
                                        .padding(vertical = 8.dp)
                                ) {
                                    PlayMode.entries.forEach { m ->
                                        Row(
                                            Modifier.fillMaxWidth().clickable { vm.setMode(m) }
                                                .padding(horizontal = 16.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                m.display, fontSize = 14.sp,
                                                fontWeight = if (m == state.player.mode) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (m == state.player.mode) NceColors.Accent else NceColors.Ink,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(m.desc, fontSize = 12.sp, color = NceColors.Ink3)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    ExerciseRoute(
                        container, bookKey, unit,
                        onOpenSettings = onOpenSettings,
                        focusItemId = focusItemId
                    )
                }
            }
        }
    }
}

@Composable
private fun ExerciseRoute(
    container: AppContainer,
    bookKey: String,
    unit: UnitEntity,
    onOpenSettings: () -> Unit,
    focusItemId: String? = null
) {
    val vm: ExerciseViewModel = viewModel(
        key = "exercise-${bookKey}-${unit.idx}",
        factory = viewModelFactory {
            initializer { ExerciseViewModel(requireNotNull(container.app), container, bookKey, unit.idx + 1) }
        }
    )
    // 从错题本跳进来 → 定位到那道题
    LaunchedEffect(focusItemId) {
        if (focusItemId != null) vm.focusItem(focusItemId)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    ExerciseScreen(
        state = state,
        onSelectKind = vm::selectKind,
        onSetText = { k, id, t -> vm.setText(k, id, t) },
        onSetMode = { k, id, m -> vm.setMode(k, id, m) },
        onSubmit = { k, id -> vm.submit(k, id) },
        onRecord = { k, id -> vm.toggleRecord(k, id) },
        onSetCount = { k, v -> vm.setCount(k, v) },
        onGenerate = { k -> vm.generateKind(k) },
        onOpenSettings = onOpenSettings,
        onFocusItem = { id -> vm.selectItem(id) },
        maxCount = vm.maxCountOf(state.currentKind)
    )
}

@Composable
private fun WrongRoute(
    container: AppContainer,
    onBack: () -> Unit,
    onGoShelf: () -> Unit,
    onGoUnits: () -> Unit,
    onOpenItem: (String) -> Unit
) {
    var list by remember {
        mutableStateOf<List<Pair<com.lj.nce.data.local.entity.ExerciseItemEntity, com.lj.nce.data.local.entity.AnswerEntity?>>>(emptyList())
    }
    LaunchedEffect(Unit) {
        val items = container.database.exerciseItemDao().wrongItems().first()
        val answers = container.database.answerDao().byItems(items.map { it.id }).associateBy { it.itemId }
        list = items.map { it to answers[it.id] }
    }
    WrongScreen(
        items = list,
        onBack = onBack,
        onOpenItem = { item -> onOpenItem(item.id) },
        bottomBar = {
            com.lj.nce.ui.components.BottomTabs(
                selected = "wrong",
                onShelf = onGoShelf,
                onUnits = onGoUnits,
                onWrong = {}
            )
        }
    )
}

@Composable
private fun SettingsRoute(
    container: AppContainer,
    onBack: () -> Unit
) {
    val vm: SettingsViewModel = viewModel(
        factory = viewModelFactory {
            initializer { SettingsViewModel(requireNotNull(container.app), container) }
        }
    )
    val state by vm.state.collectAsStateWithLifecycle()

    SettingsScreen(
        state = state,
        onBack = onBack,
        onOpenAsr = { vm.downloadAsr() },
        onOpenLlm = { },
        onClearRecordings = { vm.clearRecordings() },
        onSetCatalogUrl = { vm.setCatalogUrl(it) },
        onSaveLlm = { key, baseUrl, model -> vm.saveLlmKey(key, baseUrl, model) },
        onSetAsrModelUrl = { vm.setAsrModelUrl(it) },
        onImportAsrFromFile = { vm.importAsrFromDownload() }
    )
}
