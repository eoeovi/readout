package com.lj.nce.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * HTTP 客户端。源站会限流并伪装成 404（返回 GitHub Pages 的 HTML 页面），
 * 所以拉文本必须检测 HTML 开头并重试，不能盲信状态码。
 */
class NetworkClient {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun getText(url: String, maxRetries: Int = 5): String = withContext(Dispatchers.IO) {
        var lastError: Exception? = null
        repeat(maxRetries) { attempt ->
            try {
                val request = Request.Builder().url(url).build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: $url")
                    val body = resp.body?.string().orEmpty()
                    // 限流伪装：返回的是 HTML 错误页而不是真实内容
                    if (looksLikeHtml(body)) throw IOException("源站限流，返回 HTML 而非内容：$url")
                    return@withContext body
                }
            } catch (e: Exception) {
                lastError = e
                // 指数退避 1.2s → 2.4s → 4.8s（docs/02 §2.2 第 2 条）
                val backoff = 1200L shl attempt
                kotlinx.coroutines.delay(backoff)
            }
        }
        throw lastError ?: IOException("拉取失败：$url")
    }

    suspend fun getBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: $url")
            resp.body?.bytes() ?: throw IOException("空响应体：$url")
        }
    }

    private fun looksLikeHtml(body: String): Boolean {
        val head = body.take(200).trimStart().lowercase()
        return head.startsWith("<!doctype html") || head.startsWith("<html")
    }
}
