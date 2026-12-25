package com.lj.nce.data.remote

import com.lj.nce.data.repo.Grade
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * LLM 批改客户端。
 *
 * 关键约定（docs/08 §3.3、§3.5）：
 * - 输出严格 JSON：{"verdict": "correct|partial|wrong", "feedback": "≤30字"}
 * - **不打分** —— 分数会让学习变成应试
 * - 没 key / 离线 → 降级为显示参考答案，功能不卡死
 */
class LlmGrader(
    private val network: NetworkClient,
    private val keyProvider: suspend () -> String?,
    private val baseUrlProvider: suspend () -> String,
    private val modelProvider: suspend () -> String
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun escapeJson(s: String): String = buildString {
        append('"')
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }

    private companion object {
        const val SYSTEM_PROMPT = "你是《新概念英语》第二册的作业批改助手。输出严格 JSON，不要任何额外文字。"
    }

    private val client = okhttp3.OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    sealed class Result {
        data class Ok(val grade: Grade) : Result()
        object NoKey : Result()
        data class Failed(val message: String) : Result()
    }

    /**
     * 批改。解析失败会**重试一次**（docs/08 §8 的承诺，之前漏了）。
     *
     * LLM 经常在 JSON 外面裹一层 ```json 代码块或加一句解释，
     * 第一次解析失败不代表这次请求没价值 —— 再来一次通常就好了。
     */
    suspend fun grade(
        kind: String,
        prompt: String,
        referenceAnswer: String?,
        userAnswer: String
    ): Result = withContext(Dispatchers.IO) {
        val key = keyProvider()?.trim().orEmpty()
        if (key.isEmpty()) return@withContext Result.NoKey

        val base = baseUrlProvider().trimEnd('/')
        val model = modelProvider()
        val body = buildPrompt(kind, prompt, referenceAnswer, userAnswer)

        val payload = buildString {
            append("{")
            append("\"model\":").append(escapeJson(model)).append(",")
            append("\"messages\":[")
            append("{\"role\":\"system\",\"content\":").append(escapeJson(SYSTEM_PROMPT)).append("},")
            append("{\"role\":\"user\",\"content\":").append(escapeJson(body)).append("}")
            append("],")
            append("\"temperature\":0.2}")
        }

        val request = Request.Builder()
            .url("$base/chat/completions")
            .addHeader("Authorization", "Bearer $key")
            .addHeader("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        var lastError: Result = Result.Failed("请求失败")
        // 最多两次：首次 + 一次重试
        repeat(2) { attempt ->
            try {
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        // HTTP 错误重试无意义（除非是 429/5xx），直接返回
                        return@withContext Result.Failed("HTTP ${resp.code}")
                    }
                    val text = resp.body?.string().orEmpty()
                    val parsed = parseVerdict(text)
                    if (parsed is Result.Ok) return@withContext parsed
                    lastError = parsed
                }
            } catch (e: Exception) {
                lastError = Result.Failed(e.message ?: "请求失败")
            }
            if (attempt == 0) {
                // 退避一下再试
                kotlinx.coroutines.delay(600)
            }
        }
        lastError
    }

    private fun parseVerdict(raw: String): Result {
        return try {
            // 从可能带 markdown 包裹的回复里抠出 JSON
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return Result.Failed("返回格式异常")
            val obj: JsonObject = json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject
            val verdict = obj["verdict"]?.jsonPrimitive?.content ?: return Result.Failed("缺少 verdict")
            val feedback = obj["feedback"]?.jsonPrimitive?.content?.take(40) ?: ""
            val g = when (verdict) {
                "correct" -> Grade.Correct(feedback)
                "partial" -> Grade.Partial(feedback)
                "wrong" -> Grade.Wrong(feedback)
                else -> Grade.Advice(feedback)
            }
            Result.Ok(g)
        } catch (e: Exception) {
            Result.Failed("解析失败：${e.message}")
        }
    }

    /** 每类题给不同的评分标准，不让 LLM 自由发挥 */
    private fun buildPrompt(
        kind: String,
        prompt: String,
        referenceAnswer: String?,
        userAnswer: String
    ): String {
        val criteria = when (kind) {
            "cq" -> "语义正确即可，不要求措辞一致"
            "am" -> "疑问句结构是否正确（助动词前置、语序）"
            "pd" -> "是否用到了本课句型，不要求逐字一致"
            "ts" -> "是否覆盖了关键信息，不要求逐字一致"
            "tp" -> "是否有实质内容，不评判观点"
            "sw" -> "是否覆盖关键信息"
            else -> "是否切题"
        }
        return buildString {
            appendLine("题目类型：$kind")
            appendLine("题目：$prompt")
            appendLine("参考答案：${referenceAnswer ?: "（无）"}")
            appendLine("学生答案：$userAnswer")
            appendLine()
            appendLine("评分要求：")
            appendLine("- $criteria")
            appendLine("- feedback 不超过 30 字，要具体可执行")
            appendLine("- 不打分")
            appendLine()
            append("""输出 JSON：{"verdict":"correct|partial|wrong","feedback":"一句具体的建议，不超过30字"}""")
        }
    }
}
