package com.vdustr.kura.source.jkf

import kotlinx.serialization.Serializable

@Serializable
internal data class JkfListResponse(val content: JkfListContent? = null)

@Serializable
internal data class JkfListContent(val articles: List<JkfArticleDto> = emptyList())

@Serializable
internal data class JkfDetailResponse(val content: JkfDetailContent? = null)

@Serializable
internal data class JkfDetailContent(val article: JkfArticleDto? = null)

@Serializable
internal data class JkfArticleDto(
    val id: Long,
    val boardId: Int? = null,
    val title: String = "",
    val content: String = "",
    val imageCount: Int? = null,
    val cover: Long? = null,
    val coverType: Int? = null,
    val creatorName: String = "",
    val publishDate: String? = null,
    val medias: List<JkfMediaDto> = emptyList(),
)

@Serializable
internal data class JkfMediaDto(val source: String = "", val type: Int = 1)
