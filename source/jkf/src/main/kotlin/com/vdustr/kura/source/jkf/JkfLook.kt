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
)

@Serializable
private data class LookBoard(val adultConfirmType: Int)

@Serializable
private data class LookAttachment(val fileType: Int)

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
    val site = when (article.boardId) {
        1140 -> SiteId.JKF_CLASSIC_BEAUTY
        234 -> SiteId.JKF_COOL_PHOTO
        else -> return null
    }
    val prefix = if (article.boardConfig.adultConfirmType > 0) "/p" else ""
    val url = "https://jkforum.net$prefix/thread-$id-1-1.html"
    return PostSummary(id, site, article.boardId.toString(), article.title, "", url)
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
