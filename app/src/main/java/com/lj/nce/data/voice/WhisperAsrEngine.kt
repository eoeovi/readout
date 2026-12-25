package com.lj.nce.data.voice

import android.content.Context
import com.lj.nce.data.voice.whisper.WhisperNative
import com.lj.nce.data.voice.whisper.AudioConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * whisper.cpp + Whisper base.en 的 ASR 实现。
 *
 * 修复记录（2026-12-15）：
 * - 旧版只从 huggingface.co 下，国内无代理必失败且没有任何可见反馈
 * - 现在：多源依次尝试 + 断点续传 + GGML magic 校验 + 支持从本地文件导入模型
 */
class WhisperAsrEngine(private val context: Context) : AsrEngine {

    private var currentModel: String = "base.en"

    /** 用户可覆盖的模型下载地址（设置页输入） */
    @Volatile
    var customModelUrl: String? = null

    private fun modelFile(model: String): File {
        val dir = File(context.filesDir, "asr").apply { mkdirs() }
        return File(dir, "ggml-$model-q5_1.bin")
    }

    override suspend fun isReady(): Boolean = withContext(Dispatchers.IO) {
        modelFile(currentModel).let { it.exists() && it.length() > 1_000_000 } &&
            WhisperNative.isLoaded
    }

    override suspend fun modelBytes(): Long = withContext(Dispatchers.IO) {
        modelFile(currentModel).let { if (it.exists()) it.length() else 0L }
    }

    /** 候选源：自定义 → HF 镜像 → 官方 */
    private fun candidateUrls(model: String): List<String> {
        val name = "ggml-$model-q5_1.bin"
        return listOfNotNull(
            customModelUrl?.takeIf { it.isNotBlank() },
            "https://hf-mirror.com/ggerganov/whisper.cpp/resolve/main/$name",
            "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$name"
        ).distinct()
    }

    override suspend fun downloadModel(onProgress: (Long, Long) -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            val target = modelFile(currentModel)
            if (target.exists() && target.length() > 1_000_000) {
                return@withContext WhisperNative.load(target.absolutePath)
            }

            val client = OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()

            for (url in candidateUrls(currentModel)) {
                try {
                    val part = File(target.parentFile, target.name + ".part")
                    val existing = if (part.exists()) part.length() else 0L
                    val builder = Request.Builder().url(url)
                    if (existing > 0) builder.header("Range", "bytes=$existing-")

                    client.newCall(builder.build()).execute().use { resp ->
                        if (resp.code != 200 && resp.code != 206) {
                            throw IllegalStateException("HTTP ${resp.code}")
                        }
                        val body = resp.body ?: throw IllegalStateException("空响应体")
                        val ct = body.contentType()?.toString().orEmpty()
                        if (ct.contains("html", ignoreCase = true)) {
                            throw IllegalStateException("源站返回 HTML")
                        }

                        java.io.RandomAccessFile(part, "rw").use { raf ->
                            raf.seek(existing)
                            body.byteStream().use { input ->
                                val buf = ByteArray(64 * 1024)
                                var n: Int
                                while (input.read(buf).also { n = it } > 0) {
                                    raf.write(buf, 0, n)
                                    onProgress(raf.length(), body.contentLength())
                                }
                            }
                        }
                    }

                    // 完整性校验：模型必须 > 1MB 且头部是 GGML magic
                    if (part.exists() && part.length() > 1_000_000 && looksLikeGgml(part)) {
                        part.renameTo(target)
                        return@withContext WhisperNative.load(target.absolutePath)
                    }
                    part.delete()
                } catch (e: Exception) {
                    // 换下一个源重试
                }
            }
            false
        }

    /**
     * 校验 GGML magic。
     *
     * ★ 实测模型头前 4 字节是 `6c 6d 67 67` = ASCII "lmgg"（小端序 0x67676d6c），
     * 不是 "GGML"。之前按 "GGML" 校验，导致下载/导入永远失败 ——
     * 明明文件下完了，校验不通过就被删掉，提示「三个源都下载失败」。
     *
     * 同时接受 GGUF（"GGUF"），便于以后换成新格式模型。
     */
    private fun looksLikeGgml(f: File): Boolean = try {
        f.inputStream().use {
            val b = ByteArray(4)
            if (it.read(b) < 4) return false
            val magic = String(b, Charsets.US_ASCII)
            magic.equals("lmgg", ignoreCase = true) ||
                magic.equals("ggml", ignoreCase = true) ||
                magic.equals("gguf", ignoreCase = true)
        }
    } catch (e: Exception) {
        false
    }

    /** 从本地文件导入模型（设置页入口） */
    suspend fun importModelFrom(source: File): Boolean = withContext(Dispatchers.IO) {
        if (!source.exists() || source.length() < 1_000_000 || !looksLikeGgml(source)) {
            return@withContext false
        }
        val target = modelFile(currentModel)
        source.copyTo(target, overwrite = true)
        WhisperNative.load(target.absolutePath)
    }

    override suspend fun transcribe(audioFile: File, hotwords: List<String>): AsrEngine.Result =
        withContext(Dispatchers.IO) {
            if (!WhisperNative.isLoaded) {
                val loaded = WhisperNative.load(modelFile(currentModel).absolutePath)
                if (!loaded) return@withContext AsrEngine.Result.ModelMissing
            }
            val pcm = AudioConverter.toPcm16k(context, audioFile)
                ?: return@withContext AsrEngine.Result.Failed("音频解码失败")

            val text = WhisperNative.transcribe(pcm, hotwords.joinToString(", "))
            val cleaned = text.trim().replace(Regex("\\s+"), " ")
            if (cleaned.isEmpty()) {
                AsrEngine.Result.Failed("识别为空，请手动输入")
            } else {
                AsrEngine.Result.Success(cleaned)
            }
        }

    override suspend fun setModel(model: String) {
        if (model == currentModel) return
        WhisperNative.release()
        currentModel = model
    }
}
