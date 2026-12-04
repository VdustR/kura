package com.vdustr.kura.source.jkf

import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.SiteId
import com.vdustr.kura.source.api.useResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

@Serializable
private data class LookResponse(val content: LookArticle? = null)

@Serializable
private data class LookArticle(
    val id: Long,
    val boardId: Int,
    val boardConfig: LookBoard,
    val coverType: Int,
    val attachments: List<LookAttachment>,
    val title: String,
    val content: String = "",
    val price: Int? = null,
    val readPermission: Int? = null,
    val mediaPresentationMode: Int? = null,
)

@Serializable
private data class LookBoard(val adultConfirmType: Int)

@Serializable
private data class LookAttachment(
    val fileType: Int,
    val source: String? = null,
    val status: Int? = null,
    val state: Int? = null,
)

private val lookJson = Json { ignoreUnknownKeys = true }

internal fun lookArticle(body: String, id: String): PostSummary? {
    val article = lookJson.decodeFromString<LookResponse>(body).content ?: return null
    if (article.id.toString() != id ||
        article.coverType != 1 ||
        article.attachments.any { it.fileType == 2 } ||
        article.content.contains("[video", ignoreCase = true)
    ) {
        return null
    }
    val site =
        SiteId.entries.firstOrNull { it.jkfBoardId == article.boardId.toString() && it != SiteId.JKF_BEAUTY_WALL }
            ?: return null
    val prefix = if (article.boardConfig.adultConfirmType > 0) "/p" else ""
    val url = "https://jkforum.net$prefix/thread-$id-1-1.html"
    return PostSummary(id, site, article.boardId.toString(), article.title, "", url)
}

private val attachmentTag = Regex("""\[img]([0-9]+)\[/img]""", RegexOption.IGNORE_CASE)

internal data class PublicGallery(val ids: List<String>, val text: String = "")

internal fun parsePublicGallery(body: String, summary: PostSummary): PublicGallery? {
    val article = lookJson.decodeFromString<LookResponse>(body).content ?: return PublicGallery(emptyList())
    if (article.id.toString() != summary.id ||
        article.boardId.toString() != summary.boardKey ||
        article.boardConfig.adultConfirmType != 0 ||
        article.price != 0 ||
        article.readPermission != 0 ||
        article.content.contains("[hide", ignoreCase = true) ||
        article.content.contains("[price", ignoreCase = true)
    ) {
        return PublicGallery(emptyList())
    }
    if (article.mediaPresentationMode != 1) return null
    val available = article.attachments.filter { it.fileType == 1 && it.status == 1 && it.state == 0 }
        .mapNotNull { it.source }.toSet()
    val ids = attachmentTag.findAll(article.content).map {
        it.groupValues[1]
    }.filter { it in available }.distinct().toList()
    return PublicGallery(ids, attachmentTag.replace(article.content, "").trim())
}

suspend fun resolveJkfLook(client: OkHttpClient, id: String): PostSummary? = withContext(Dispatchers.IO) {
    if (!id.matches(Regex("[0-9]+"))) return@withContext null
    val request = Request.Builder().url("https://jkforum.net/api/jkf-forum/v1/ArticleThread/$id")
        .header("Accept", "application/json").build()
    try {
        client.newCall(request).useResponse { response ->
            if (response.isSuccessful) lookArticle(response.body?.string().orEmpty(), id) else null
        }
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    }
}
