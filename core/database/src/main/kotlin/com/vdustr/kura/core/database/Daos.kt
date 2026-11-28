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
    @androidx.room.Transaction
    suspend fun saveArchive(task: DownloadTaskEntity, items: List<DownloadItemEntity>) {
        upsertTask(task)
        upsertItems(items)
    }

    @Query("SELECT * FROM download_tasks WHERE status IN ('QUEUED', 'DOWNLOADING')")
    fun observeActiveTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks ORDER BY createdAtMs DESC, postKey ASC")
    fun observeAllTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE postKey = :postKey LIMIT 1")
    suspend fun getTask(postKey: String): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE postKey = :postKey")
    fun observeTask(postKey: String): Flow<DownloadTaskEntity?>

    @Query(
        "UPDATE download_tasks SET completedCount = :completed, status = :status, updatedAtMs = :now " +
            "WHERE postKey = :postKey AND status IN ('QUEUED','DOWNLOADING')",
    )
    suspend fun updateProgress(postKey: String, completed: Int, status: String, now: Long)

    @Query("UPDATE download_tasks SET status = 'PAUSED' WHERE postKey = :key AND status IN ('QUEUED','DOWNLOADING')")
    suspend fun pause(key: String): Int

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
    suspend fun updateItemStatus(itemKey: String, status: String, localFileName: String?, errorMessage: String?)

    @Query("DELETE FROM download_items WHERE postKey = :postKey")
    suspend fun deleteItemsForTask(postKey: String)

    @Query("DELETE FROM download_tasks WHERE postKey = :postKey")
    suspend fun deleteTask(postKey: String)
}
