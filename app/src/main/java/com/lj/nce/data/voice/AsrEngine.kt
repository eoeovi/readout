package com.lj.nce.data.voice

import android.content.Context
import java.io.File

/**
 * 语音识别引擎接口。
 *
 * 实现是 whisper.cpp + Whisper base.en（量化 60MB），完全离线。
 * 选型依据见 docs/08 §2.2：
 * - 英文专用权重比多语版在同语言上更准
 * - q5_0 量化后 60MB，比 SenseVoice 量化版 80MB 还小
 * - WER 4.3%，对作业转写足够
 * - MIT 许可，分发无顾虑
 *
 * 关键约束（docs/08 §2.5）：
 * - VAD 分段：长录音切成 15~30 秒片段，避免内存暴涨
 * - 热词表：注入本课生词提升专名识别
 * - 不用流式，整段识别即可
 */
interface AsrEngine {

    sealed class Result {
        data class Success(val text: String) : Result()
        object ModelMissing : Result()
        data class Failed(val message: String) : Result()
    }

    /** 模型是否已就绪 */
    suspend fun isReady(): Boolean

    /** 模型文件大小（字节），未下载返回 0 */
    suspend fun modelBytes(): Long

    /** 模型下载进度回调，返回是否成功 */
    suspend fun downloadModel(onProgress: (Long, Long) -> Unit): Boolean

    /** 识别一段录音 */
    suspend fun transcribe(audioFile: File, hotwords: List<String> = emptyList()): Result

    /** 低端机可切 tiny.en（30MB） */
    suspend fun setModel(model: String)
}

/**
 * 未安装 whisper.cpp 时的降级实现。
 * 转写失败时保留录音，提示手动输入（docs/09 §2.10）——不阻塞学习。
 */
class UnavailableAsrEngine : AsrEngine {
    override suspend fun isReady() = false
    override suspend fun modelBytes() = 0L
    override suspend fun downloadModel(onProgress: (Long, Long) -> Unit) = false
    override suspend fun transcribe(audioFile: File, hotwords: List<String>): AsrEngine.Result =
        AsrEngine.Result.Failed("语音识别引擎未安装")
    override suspend fun setModel(model: String) {}
}
