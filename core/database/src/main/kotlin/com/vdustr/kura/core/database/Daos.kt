package com.vdustr.kura.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE postKey = :postKey")
    suspend fun delete(postKey: String)
}

@Dao
interface ReadHistoryDao {
    @Query("SELECT * FROM read_history ORDER BY readAtMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<ReadHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ReadHistoryEntity)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download_tasks ORDER BY updatedAtMs DESC")
    fun observeAllTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE postKey = :postKey LIMIT 1")
    suspend fun getTask(postKey: String): DownloadTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: DownloadTaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<DownloadItemEntity>)

    @Query("SELECT * FROM download_items WHERE postKey = :postKey ORDER BY itemIndex ASC")
    suspend fun getItemsForTask(postKey: String): List<DownloadItemEntity>

    @Query("SELECT * FROM download_items WHERE postKey = :postKey ORDER BY itemIndex ASC")
    fun observeItemsForTask(postKey: String): Flow<List<DownloadItemEntity>>

    @Query(
        "UPDATE download_items SET status = :status, localFileName = :localFileName, errorMessage = :errorMessage WHERE itemKey = :itemKey",
    )
    suspend fun updateItemStatus(
        itemKey: String,
        status: String,
        localFileName: String?,
        errorMessage: String?,
    )

    @Query("DELETE FROM download_items WHERE postKey = :postKey")
    suspend fun deleteItemsForTask(postKey: String)

    @Query("DELETE FROM download_tasks WHERE postKey = :postKey")
    suspend fun deleteTask(postKey: String)
}
