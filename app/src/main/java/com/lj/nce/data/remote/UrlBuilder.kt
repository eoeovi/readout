package com.lj.nce.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * 资源地址拼接。源站文件名含空格、`&`、括号、中文序号变体
 * （如 `001&002.Excuse Me`、`NCE3(1985 British accent)_11`），
 * 必须用 addPathSegment 自动转义，不能手动 URLEncoder（空格会被编成 `+`，路径里是错的）。
 */
object UrlBuilder {

    fun mediaUrl(base: String, filename: String, ext: String): String =
        base.toHttpUrl().newBuilder()
            .addPathSegment("$filename.$ext")
            .build()
            .toString()

    fun coverUrl(base: String, cover: String): String =
        base.toHttpUrl().newBuilder()
            .addPathSegment(cover)
            .build()
            .toString()

    /** 英音册的 key 含 "(85)" */
    fun accentOf(bookKey: String): String = if (bookKey.contains("(85)")) "UK" else "US"
}
