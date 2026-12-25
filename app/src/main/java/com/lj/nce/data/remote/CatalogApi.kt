package com.lj.nce.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** data.json 的结构（docs/02 §2.1） */
@Serializable
data class CatalogDto(
    @SerialName("books") val books: List<BookRefDto>
)

@Serializable
data class BookRefDto(
    val key: String,
    val title: String,
    val path: String
)

/** book.json 的结构 */
@Serializable
data class BookMetaDto(
    val name: String = "",
    val level: String = "",
    val cover: String = "",
    val units: List<UnitRefDto> = emptyList()
)

@Serializable
data class UnitRefDto(
    val title: String,
    val filename: String
)

/**
 * 目录 API。源站结构见 docs/02 §2.1。
 * 音频/字幕地址是字符串拼接出来的，文件名含空格、`&`、括号 —— 用 UrlBuilder 转义。
 */
class CatalogApi(
    private val network: NetworkClient,
    private val defaultCatalogUrl: String = "https://nce.ichochy.com/data.json"
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun fetchCatalog(catalogUrl: String = defaultCatalogUrl): List<BookRefDto> {
        val text = network.getText(catalogUrl)
        return json.decodeFromString<CatalogDto>(text).books
    }

    suspend fun fetchBookMeta(path: String): BookMetaDto {
        val url = UrlBuilder.mediaUrl(path, "book", "json")
        val text = network.getText(url)
        return json.decodeFromString<BookMetaDto>(text)
    }
}
