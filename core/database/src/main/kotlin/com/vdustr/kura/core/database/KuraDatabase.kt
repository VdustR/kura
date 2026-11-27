package com.vdustr.kura.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        BookmarkEntity::class,
        ReadHistoryEntity::class,
        DownloadTaskEntity::class,
        DownloadItemEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class KuraDatabase : RoomDatabase() {
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun readHistoryDao(): ReadHistoryDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        fun build(context: Context): KuraDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                KuraDatabase::class.java,
                "kura.db",
            ).build()
        }
    }
}
