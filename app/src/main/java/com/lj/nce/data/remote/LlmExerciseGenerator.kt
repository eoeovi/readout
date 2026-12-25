package com.lj.nce.data.remote

import com.lj.nce.data.repo.Grade
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * LLM 出题客户端。
 *
 * 与 [LlmGrader] 共用同一个 LLM 配置（key / baseUrl / model）——
 * 用户在设置页配一次，出题和批改都能用。
 *
 * 输出严格 JSON，按六类各自的形态组织。题目必须入库才能显示
 * （要过格式校验、要能打分），所以**不能流式上屏**，只能缓冲后一次性展示。
 */
class LlmExerciseGenerator(
    private val keyProvider: suspend () -> String?,
    private val baseUrlProvider: suspend () -> String,
    private val modelProvider: suspend () -> String
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 单类练习的生成结果 */
    data class GeneratedExercise(
        val kind: String,
        val items: List<GeneratedItem>
    )

    /** 一道题。答案可空（开放题不给参考答案） */
    data class GeneratedItem(
        val prompt: String,
        val answer: String? = null,
        val hint: String? = null,
        val demoLines: String? = null
    )

    sealed class Result {
        data class Ok(val exercise: GeneratedExercise) : Result()
        object NoKey : Result()
        data class Failed(val message: String) : Result()
    }

    private companion object {
        const val SYSTEM_PROMPT =
            "你是《新概念英语》课后练习出题助手。只输出 JSON，不要任何解释文字。"

        /** 各类的出题要求与单位说明 */
        fun specFor(kind: String, count: Int): String = when (kind) {
            "cq" -> """
                出「理解题」：读课文后能直接回答的问题。
                每题格式：{"prompt":"问题","answer":"参考答案"}
                answer 必须是课文里能推出的简短答案，不要写长句。
                出 $count 题。
            """.trimIndent()
            "am" -> """
                出「改写提问」：把课文中的一句陈述改成疑问句。
                每题格式：{"prompt":"要改写的陈述句","hint":"改写后的问法"}
                hint 是参考问法（供学生看），不要放进 answer。
                陈述句要取自本课课文，出 $count 题。
            """.trimIndent()
            "pd" -> """
                出「句型操练」：本课重点句型的替换练习。
                每组格式：{"prompt":"替换项1 替换项2 ...","demoLines":"T: 原型\\nS1: 问句\\nS2: 答句"}
                demoLines 必须是三行 T/S1/S2 结构。
                出 $count 组，不要出散题。
            """.trimIndent()
            "ts" -> """
                出「复述」：给线索让学生复述整篇课文。
                每题格式：{"prompt":"线索1 | 线索2 | 线索3"}，线索用 | 分隔，3~6 个。
                只给线索，不要给答案。出 $count 题。
            """.trimIndent()
            "tp" -> """
                出「讨论话题」：开放性话题，能引发讨论。
                每题格式：{"prompt":"话题"}，只给话题，不要给答案。
                出 $count 题。
            """.trimIndent()
            "sw" -> """
                出「摘要写作」：让学生用几句话概括课文。
                每题格式：{"prompt":"用 3~5 句话概括这个故事","answer":"参考概括"}
                answer 给一段 3~5 句的参考概括。出 $count 题。
            """.trimIndent()
            else -> "出 $count 题，每题格式 {\"prompt\":\"...\"}"
        }
    }

    private val client = okhttp3.OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)   // 出题比批改慢，给足超时
        .build()

    /**
     * 为某一类生成题目。
     *
     * @param kind 六类 id
     * @param count 题量（句型是组数）
     * @param lessonTitle 课文标题
     * @param lessonLines 课文句子（英文），作为出题依据
     */
    suspend fun generate(
        kind: String,
        count: Int,
        lessonTitle: String,
        lessonLines: List<String>
    ): Result = withContext(Dispatchers.IO) {
        val key = keyProvider()?.trim().orEmpty()
        if (key.isEmpty()) return@withContext Result.NoKey

        val base = baseUrlProvider().trimEnd('/')
        val model = modelProvider()
        val body = buildPrompt(kind, count, lessonTitle, lessonLines)

        val payload = buildString {
            append("{")
            append("\"model\":").append(escapeJson(model)).append(",")
            append("\"messages\":[")
            append("{\"role\":\"system\",\"content\":").append(escapeJson(SYSTEM_PROMPT)).append("},")
            append("{\"role\":\"user\",\"content\":").append(escapeJson(body)).append("}")
            append("],")
            append("\"temperature\":0.4}")   // 出题要多样，温度比批改高一点
        }

        val request = Request.Builder()
            .url("$base/chat/completions")
            .addHeader("Authorization", "Bearer $key")
            .addHeader("Content-Type", "application/json")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        var lastError: Result = Result.Failed("请求失败")
        // 最多两次：首次 + 一次重试（docs/08 §8）
        repeat(2) { attempt ->
            try {
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        // HTTP 错误重试无意义（除非是 429/5xx），直接返回
                        return@withContext Result.Failed("HTTP ${resp.code}")
                    }
                    val text = resp.body?.string().orEmpty()
                    val parsed = parse(kind, text)
                    if (parsed is Result.Ok) return@withContext parsed
                    lastError = parsed
                }
            } catch (e: Exception) {
                lastError = Result.Failed(e.message ?: "请求失败")
            }
            if (attempt == 0) {
                kotlinx.coroutines.delay(800)
            }
        }
        lastError
    }

    private fun parse(kind: String, raw: String): Result {
        return try {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return Result.Failed("返回格式异常")
            val obj = json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject
            val arr = obj["items"]?.jsonArray ?: return Result.Failed("缺少 items")

            val items = arr.mapNotNull { el ->
                val o = el.jsonObject
                val prompt = o["prompt"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (prompt.isEmpty()) return@mapNotNull null
                GeneratedItem(
                    prompt = prompt,
                    answer = o["answer"]?.jsonPrimitive?.content?.trim()?.ifEmpty { null },
                    hint = o["hint"]?.jsonPrimitive?.content?.trim()?.ifEmpty { null },
                    demoLines = o["demoLines"]?.jsonPrimitive?.content?.trim()?.ifEmpty { null }
                )
            }

            if (items.isEmpty()) return Result.Failed("没解析出题目")
            Result.Ok(GeneratedExercise(kind, items))
        } catch (e: Exception) {
            Result.Failed("解析失败：${e.message}")
        }
    }

    private fun buildPrompt(
        kind: String,
        count: Int,
        lessonTitle: String,
        lessonLines: List<String>
    ): String = buildString {
        appendLine("课文：$lessonTitle")
        appendLine()
        appendLine("课文内容：")
        // 课文太长会挤占输出预算，截前 40 句够出题用了
        lessonLines.take(40).forEach { appendLine("- $it") }
        appendLine()
        appendLine(specFor(kind, count))
        appendLine()
        append("""输出 JSON：{"items":[{"prompt":"...","answer":"..."}]}""")
    }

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
}
