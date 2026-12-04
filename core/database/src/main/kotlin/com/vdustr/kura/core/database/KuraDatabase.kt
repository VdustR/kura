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
        ExcludedImageEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class KuraDatabase : RoomDatabase() {
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun readHistoryDao(): ReadHistoryDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        fun build(context: Context, name: String = "kura.db"): KuraDatabase = Room.databaseBuilder(
            context.applicationContext,
            KuraDatabase::class.java,
            name,
        ).addMigrations(
            object : androidx.room.migration.Migration(1, 2) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE download_tasks ADD COLUMN coverFetchViaBrowser INTEGER")
                    db.execSQL("ALTER TABLE download_items ADD COLUMN fetchViaBrowser INTEGER")
                }
            },
            object : androidx.room.migration.Migration(2, 3) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE download_tasks ADD COLUMN failureReason TEXT")
                }
            },
            object : androidx.room.migration.Migration(3, 4) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE excluded_images (postKey TEXT NOT NULL, url TEXT NOT NULL, PRIMARY KEY(postKey, url))",
                    )
                }
            },
        ).build()
    }
}
