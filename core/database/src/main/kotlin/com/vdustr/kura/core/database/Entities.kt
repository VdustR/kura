package com.vdustr.kura.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    PAUSED,
    PARTIAL_FAILED,
    FAILED,
}

@kotlinx.serialization.Serializable
@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val postKey: String,
    val siteId: String,
    val boardKey: String,
    val postId: String,
    val title: String,
    val url: String,
    val coverUrl: String? = null,
    val createdAtMs: Long,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "read_history")
data class ReadHistoryEntity(
    @PrimaryKey val postKey: String,
    val siteId: String,
    val boardKey: String,
    val postId: String,
    val title: String,
    val lastFocusedIndex: Int,
    val readAtMs: Long,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey val postKey: String,
    val siteId: String,
    val boardKey: String,
    val postId: String,
    val title: String,
    val sourceUrl: String,
    val coverUrl: String? = null,
    val totalCount: Int,
    val completedCount: Int,
    val status: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val coverFetchViaBrowser: Boolean? = null,
    val failureReason: String? = null,
)

@kotlinx.serialization.Serializable
@Entity(
    tableName = "download_items",
    indices = [Index(value = ["postKey"])],
)
data class DownloadItemEntity(
    @PrimaryKey val itemKey: String,
    val postKey: String,
    val mediaId: String,
    val itemIndex: Int,
    val url: String,
    val refererPolicy: String,
    val fetchViaBrowser: Boolean? = null,
    val localFileName: String? = null,
    val status: String,
    val errorMessage: String? = null,
)

@kotlinx.serialization.Serializable
@Entity(tableName = "excluded_images", primaryKeys = ["postKey", "url"])
data class ExcludedImageEntity(val postKey: String, val url: String)
