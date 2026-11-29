package com.vdustr.kura

import androidx.test.platform.app.InstrumentationRegistry
import com.vdustr.kura.core.database.DownloadTaskEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ArchivePauseTest {
    @Test
    fun pausedArchiveRetainsProgressAndIgnoresLateWorkerUpdates() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as KuraApplication
        val dao = app.database.downloadDao()
        val task = DownloadTaskEntity(
            "PTT_BEAUTY:pause-test", "PTT_BEAUTY", "Beauty", "pause-test", "Pause", "https://www.ptt.cc/",
            null, 10, 3, "DOWNLOADING", 1, 2,
        )
        dao.upsertTask(task)
        try {
            app.postDownloadManager.pause(task.postKey)
            dao.updateProgress(task.postKey, 4, "DOWNLOADING", 3)
            dao.finishAttempt(task.postKey, "late failure")
            assertEquals(task.copy(status = "PAUSED"), dao.getTask(task.postKey))
            assertFalse(dao.observeActiveTasks().first().any { it.postKey == task.postKey })
        } finally {
            dao.deleteTask(task.postKey)
        }
    }
}
