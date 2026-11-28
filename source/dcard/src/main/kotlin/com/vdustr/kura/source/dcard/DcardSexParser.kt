package com.vdustr.kura.source.dcard

import com.vdustr.kura.core.media.MediaResolver
import com.vdustr.kura.core.model.MediaItem
import com.vdustr.kura.core.model.PostDetail
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.PostPage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class DcardPostDto(
    val id: Long,
    val title: String = "",
    val content: String = "",
    val createdAt: String? = null,
    val mediaMeta: List<DcardMediaMetaDto> = emptyList(),
)

@Serializable
internal data class DcardMediaMetaDto(
    val url: String = "",
    val thumbnail: String? = null,
    val width: Int? = null,
    val height: Int? = null,
)

internal object DcardSexParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parsePostList(rawJson: String, boardKey: String, baseUrl: String): PostPage {
        val dtos = json.decodeFromString<List<DcardPostDto>>(rawJson)
        val nextCursor = dtos.lastOrNull()?.id?.toString()
        val items =
            dtos
                .filter { dto -> dto.mediaMeta.any { it.url.isNotBlank() } }
                .map { dto ->
                    val firstImage = dto.mediaMeta.first { it.url.isNotBlank() }
                    val thumbnail = firstImage.thumbnail?.takeIf { it.startsWith("https://") }
                    PostSummary(
                        id = dto.id.toString(),
                        siteId = SiteId.DCARD_SEX,
                        boardKey = boardKey,
                        title = dto.title,
                        author = "匿名",
                        url = "${baseUrl.trimEnd('/')}/f/$boardKey/p/${dto.id}",
                        coverUrl = thumbnail ?: firstImage.url,
                        coverFetchViaBrowser = true,
                        imageCountHint = dto.mediaMeta.count { it.url.isNotBlank() }.takeIf { it > 0 },
                        publishedAtLabel = dto.createdAt?.take(10),
                    )
                }
        return PostPage(items = items, nextCursor = nextCursor)
    }

    suspend fun parsePostDetail(rawJson: String, summary: PostSummary, mediaResolver: MediaResolver): PostDetail {
        val dto = json.decodeFromString<DcardPostDto>(rawJson)
        val seen = LinkedHashSet<String>()
        val mediaItems = mutableListOf<MediaItem>()

        for ((idx, meta) in dto.mediaMeta.withIndex()) {
            if (meta.url.isBlank()) continue
            val resolved = mediaResolver.resolve(meta.url, idx) ?: continue
            if (seen.add(resolved.url)) {
                mediaItems.add(
                    resolved.copy(
                        id = "${summary.id}-${mediaItems.size}",
                        thumbnailUrl = meta.thumbnail,
                        fetchViaBrowser = true,
                        width = meta.width,
                        height = meta.height,
                    ),
                )
            }
        }

        return PostDetail(
            summary = summary.withFallbackCover(mediaItems.firstOrNull()).copy(
                imageCountHint = mediaItems.size,
            ),
            bodyText = dto.content.trim(),
            mediaItems = mediaItems,
        )
    }
}
