package com.lj.nce.ui.exercise

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lj.nce.data.local.entity.AnswerEntity
import com.lj.nce.data.local.entity.ExerciseEntity
import com.lj.nce.data.local.entity.ExerciseItemEntity
import com.lj.nce.data.repo.Grade

import com.lj.nce.data.remote.LlmExerciseGenerator
import com.lj.nce.data.remote.LlmGrader
import com.lj.nce.data.repo.MdHomeworkParser
import com.lj.nce.data.local.entity.unitIdOf
import com.lj.nce.di.AppContainer
import com.lj.nce.data.voice.AsrEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 六类练习，用 PDF 原名（用户要求） */
data class ExerciseKind(
    val id: String,
    val orderIndex: Int,
    val label: String
)

data class ItemState(
    val item: ExerciseItemEntity,
    val text: String = "",
    val isSpeak: Boolean = false,
    val recording: Boolean = false,
    val recordingPath: String? = null,
    val grade: Grade? = null
)

data class ExerciseUiState(
    val kinds: List<ExerciseKind> = emptyList(),
    val currentKind: String = "cq",
    val itemsByKind: Map<String, List<ItemState>> = emptyMap(),
    val exercises: Map<String, ExerciseEntity> = emptyMap(),
    val loading: Boolean = false,
    val error: String? = null,
    val llmAvailable: Boolean = false,
    val wrongCount: Int = 0,
    val message: String? = null,
    /** 六类的题量记忆值（按类记，跨课共享） */
    val counts: Map<String, Int> = emptyMap(),
    /** 正在生成的类；非空时该类的「生成」按钮变「停止」 */
    val generatingKind: String? = null,
    /** 生成失败的类 + 原因 */
    val genError: Map<String, String> = emptyMap(),
    /** 从错题本跳进来时要定位的题 */
    val focusItemId: String? = null,
    /** 用户当前点选的题（选择性作答，docs/18 §2）—— 与 focusItemId 分开 */
    val selectedItemId: String? = null
)

class ExerciseViewModel(
    app: Application,
    private val container: AppContainer,
    private val bookKey: String,
    private val lessonNo: Int
) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(ExerciseUiState())
    val state: StateFlow<ExerciseUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            try {
                val exercises = container.database.exerciseDao().byLesson(bookKey, lessonNo)

                // 六类始终以「教材原名」列出（PDF 原文），与库里有没有数据无关。
                // 库里没有的类，Tab 显示空底 = 还没生成。
                val kinds = MdHomeworkParser.KINDS.map {
                    ExerciseKind(it.id, it.orderIndex, it.pdfTitle)
                }.sortedBy { it.orderIndex }

                val itemsByKind = mutableMapOf<String, List<ItemState>>()
                val exMap = mutableMapOf<String, ExerciseEntity>()
                for (e in exercises) {
                    exMap[e.kind] = e
                    val raw = container.database.exerciseItemDao().byExercise(e.id)
                    val answers = container.database.answerDao().byItems(raw.map { it.id })
                    val answerMap = answers.associateBy { it.itemId }
                    itemsByKind[e.kind] = raw.map { r ->
                        val a = answerMap[r.id]
                        ItemState(
                            item = r,
                            text = a?.text.orEmpty(),
                            isSpeak = a?.mode == "speak",
                            recordingPath = a?.recordingPath,
                            grade = a?.verdict?.let { v ->
                                val fb = a.feedback.orEmpty()
                                when (v) {
                                    "correct" -> Grade.Correct(fb)
                                    "partial" -> Grade.Partial(fb)
                                    "wrong" -> Grade.Wrong(fb)
                                    "advice" -> Grade.Advice(fb)
                                    else -> null
                                }
                            }
                        )
                    }
                }

                val hasKey = !container.prefsStore.llmKeyOnce().isNullOrBlank()

                // 读六类的题量记忆值
                val counts = mutableMapOf<String, Int>()
                for (k in kinds) {
                    counts[k.id] = container.prefsStore.exerciseCountOnce(k.id)
                }

                _state.value = _state.value.copy(
                    kinds = kinds,
                    currentKind = kinds.firstOrNull()?.id ?: "cq",
                    itemsByKind = itemsByKind,
                    exercises = exMap,
                    counts = counts,
                    loading = false,
                    llmAvailable = hasKey,
                    wrongCount = container.database.exerciseItemDao().wrongItems().first().size
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = e.message)
            }
        }
    }

    fun selectKind(kind: String) {
        // 切类时清掉聚焦题 —— 否则焦点还留在上一类那道题上
        _state.value = _state.value.copy(
            currentKind = kind,
            focusItemId = null,
            selectedItemId = null
        )
    }

    /**
     * 从错题本跳进来时定位到指定的那道题。
     *
     * itemId 形如 "NCE2#003#cq#2"：书#课#类#序号。
     * 定位 = 切到对应类 + 记下目标题，UI 滚过去。
     */
    fun focusItem(itemId: String) {
        val parts = itemId.split("#")
        if (parts.size < 3) return
        val kind = parts[2]
        _state.value = _state.value.copy(
            currentKind = kind,
            focusItemId = itemId
        )
    }

    /**
     * 选中某道题（docs/18 §2 · 选择性作答）。
     *
     * 和 `focusItem` 的区别：那个是「从错题本跳进来」（要切类 + 滚动定位 + 显示「← 这道题」标记），
     * 这个是「用户在当前类里点哪题做哪题」（不切类、无标记）。
     *
     * ★ 必须用独立字段 —— 之前两者共用 focusItemId，导致普通点题也冒出「← 这道题」。
     */
    fun selectItem(itemId: String) {
        _state.value = _state.value.copy(selectedItemId = itemId)
    }

    /**
     * 调整某一类的题量。
     *
     * 步进器就是记忆值的编辑器 —— 改完立即落盘，其他课的同类同步生效。
     */
    fun setCount(kind: String, value: Int) {
        val clamped = value.coerceIn(1, maxCountOf(kind))
        viewModelScope.launch {
            container.prefsStore.setExerciseCount(kind, clamped)
            _state.value = _state.value.copy(
                counts = _state.value.counts + (kind to clamped)
            )
        }
    }

    /** 某一类的题量上限。句型是「组」，其余是「题」。 */
    fun maxCountOf(kind: String): Int = when (kind) {
        "cq", "ts" -> 30
        "am" -> 20
        "pd" -> 10
        "tp" -> 10
        "sw" -> 5
        else -> 30
    }

    /**
     * 生成某一类的练习。
     *
     * 已存在则替换（语义与「重复导入自动覆盖」一致）。
     * 生成中该类的按钮变「停止」，重复点会取消。
     */
    fun generateKind(kind: String) {
        // 已经在生成 → 视为停止
        if (_state.value.generatingKind == kind) {
            _state.value = _state.value.copy(generatingKind = null)
            return
        }

        val count = _state.value.counts[kind] ?: return
        viewModelScope.launch {
            _state.value = _state.value.copy(
                generatingKind = kind,
                genError = _state.value.genError - kind
            )
            try {
                // 出题要依据课文内容，取本课已解析的句子
                val lines = container.database.lineDao()
                    .byUnit(unitIdOf(bookKey, lessonNo - 1))
                    .map { it.en }
                    .filter { it.isNotBlank() }
                val title = container.database.unitDao()
                    .byIdx(bookKey, lessonNo - 1)?.title.orEmpty()

                val result = container.llmExerciseGenerator.generate(
                    kind = kind,
                    count = count,
                    lessonTitle = title,
                    lessonLines = lines
                )

                when (result) {
                    is LlmExerciseGenerator.Result.NoKey -> {
                        _state.value = _state.value.copy(
                            generatingKind = null,
                            genError = _state.value.genError + (kind to "还没有配置 API key，生成不了")
                        )
                    }
                    is LlmExerciseGenerator.Result.Failed -> {
                        _state.value = _state.value.copy(
                            generatingKind = null,
                            genError = _state.value.genError + (kind to result.message)
                        )
                    }
                    is LlmExerciseGenerator.Result.Ok -> {
                        container.homeworkImporter.saveGenerated(
                            bookKey, lessonNo, kind, result.exercise.items
                        )
                        _state.value = _state.value.copy(generatingKind = null)
                        load()   // 重新载入，新题立即可做
                    }
                }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    generatingKind = null,
                    genError = _state.value.genError + (kind to (e.message ?: "生成失败"))
                )
            }
        }
    }

    fun setText(kind: String, itemId: String, text: String) {
        _state.value = _state.value.copy(
            itemsByKind = _state.value.itemsByKind.mapValues { (k, list) ->
                if (k != kind) list else list.map {
                    if (it.item.id == itemId) it.copy(text = text) else it
                }
            }
        )
    }

    fun setMode(kind: String, itemId: String, isSpeak: Boolean) {
        _state.value = _state.value.copy(
            itemsByKind = _state.value.itemsByKind.mapValues { (k, list) ->
                if (k != kind) list else list.map {
                    if (it.item.id == itemId) it.copy(isSpeak = isSpeak) else it
                }
            }
        )
    }

    /**
     * 录音 → 本地 ASR 转写 → 文字进同一个输入框（可编辑）。
     * 转写与手写走同一套批改（docs/08 §1.1）。
     * 识别失败保留录音，提示手动输入，不阻塞学习。
     */
    fun toggleRecord(kind: String, itemId: String) {
        val current = _state.value.itemsByKind[kind]?.firstOrNull { it.item.id == itemId }
        if (current == null) return

        if (current.recording) {
            // 停止录音 → 转写
            val path = container.recorder.stop()
            if (path == null) {
                setRecording(kind, itemId, false, current.recordingPath)
                return
            }
            setRecording(kind, itemId, false, path)
            transcribe(kind, itemId, File(path))
        } else {
            // 开始录音
            val file = container.recorder.start(itemId)
            setRecording(kind, itemId, true, file.absolutePath)
        }
    }

    private fun transcribe(kind: String, itemId: String, audio: File) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                container.asrEngine.transcribe(audio, hotwords = emptyList())
            }
            when (result) {
                is AsrEngine.Result.Success -> {
                    setText(kind, itemId, result.text)
                }
                is AsrEngine.Result.ModelMissing -> {
                    // 首次点「说」才下载模型（docs/08 §2.4）
                    val ok = container.asrEngine.downloadModel { _, _ -> }
                    if (ok) {
                        val retry = withContext(Dispatchers.IO) {
                            container.asrEngine.transcribe(audio, hotwords = emptyList())
                        }
                        if (retry is AsrEngine.Result.Success) {
                            setText(kind, itemId, retry.text)
                            container.prefsStore.setAsrDownloaded(true)
                        } else {
                            setNotice("模型已下载，但识别失败，请手动输入")
                        }
                    } else {
                        setNotice("首次使用语音作答需下载 60MB 模型，请检查网络或在设置页换模型源")
                    }
                }
                is AsrEngine.Result.Failed -> {
                    setNotice("识别失败，请手动输入（录音已保留）")
                }
            }
        }
    }

    /** 运行时错误（转写失败等）—— 用 message 字段，不占用 error（error 专指"没导入数据"） */
    private fun setNotice(msg: String) {
        _state.value = _state.value.copy(message = msg)
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    fun setRecording(kind: String, itemId: String, recording: Boolean, path: String?) {
        _state.value = _state.value.copy(
            itemsByKind = _state.value.itemsByKind.mapValues { (k, list) ->
                if (k != kind) list else list.map {
                    if (it.item.id == itemId) it.copy(recording = recording, recordingPath = path ?: it.recordingPath) else it
                }
            }
        )
    }

    /**
     * 提交批改。链路见 docs/08 §3.3：
     * 提交 → grading 中间态 → 判定 + ≤30 字建议 → partial/wrong 进错题本。
     * 有 key 且联网 → LLM 批改；否则降级为本地判分（显示参考答案）。
     */
    fun submit(kind: String, itemId: String) {
        val item = _state.value.itemsByKind[kind]?.firstOrNull { it.item.id == itemId } ?: return
        val text = item.text.trim()
        if (text.isEmpty()) return

        viewModelScope.launch {
            // ★ 没有 LLM → 作业模块退化为「作业本」（docs/18 §1）
            // 只保存答案，不判分、不显示判定、不进错题本。
            // 之前这里会降级到 LocalGrader 做启发式判分 —— 那不是真正的批改，
            // 机械规则误判率反而误导用户。用户定位：没配 key 就当笔记本用。
            if (!_state.value.llmAvailable) {
                persistAnswerOnly(kind, item, text)
                _state.value = _state.value.copy(message = "已保存。没有配置 API key，暂不批改")
                return@launch
            }

            setGrade(kind, itemId, Grade.Grading)

            val result = container.llmGrader.grade(
                kind = kind,
                prompt = item.item.prompt,
                referenceAnswer = item.item.answer,
                userAnswer = text
            )

            val grade = when (result) {
                is LlmGrader.Result.Ok -> result.grade
                // LLM 失败 → 只保存不判，不做本地启发式
                is LlmGrader.Result.NoKey -> {
                    persistAnswerOnly(kind, item, text)
                    _state.value = _state.value.copy(message = "已保存（未配置 API key，暂不批改）")
                    return@launch
                }
                is LlmGrader.Result.Failed -> {
                    persistAnswerOnly(kind, item, text)
                    _state.value = _state.value.copy(message = "批改失败：${result.message}，答案已保存")
                    return@launch
                }
            }
            setGrade(kind, itemId, grade)
            persistAnswer(kind, item, text, grade)
        }
    }

    /** 只保存答案，不写判定（作业本模式） */
    private suspend fun persistAnswerOnly(kind: String, item: ItemState, text: String) {
        container.database.answerDao().upsert(
            AnswerEntity(
                itemId = item.item.id,
                mode = if (item.isSpeak) "speak" else "write",
                text = text,
                recordingPath = item.recordingPath,
                verdict = null,
                feedback = null,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private fun setGrade(kind: String, itemId: String, grade: Grade) {
        _state.value = _state.value.copy(
            itemsByKind = _state.value.itemsByKind.mapValues { (k, list) ->
                if (k != kind) list else list.map {
                    if (it.item.id == itemId) it.copy(grade = grade) else it
                }
            }
        )
    }

    private suspend fun persistAnswer(kind: String, item: ItemState, text: String, grade: Grade) {
        container.database.answerDao().upsert(
            AnswerEntity(
                itemId = item.item.id,
                mode = if (item.isSpeak) "speak" else "write",
                text = text,
                recordingPath = item.recordingPath,
                verdict = grade.verdict,
                feedback = when (grade) {
                    is Grade.Correct -> grade.feedback
                    is Grade.Partial -> grade.feedback
                    is Grade.Wrong -> grade.feedback
                    is Grade.Advice -> grade.feedback
                    is Grade.Grading -> null
                },
                updatedAt = System.currentTimeMillis()
            )
        )
        if (grade.inWrongBook) {
            _state.value = _state.value.copy(
                wrongCount = container.database.exerciseItemDao().wrongItems().first().size
            )
        }
    }
}
