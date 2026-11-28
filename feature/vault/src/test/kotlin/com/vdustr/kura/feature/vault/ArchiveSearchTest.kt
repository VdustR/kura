package com.vdustr.kura.feature.vault

import com.vdustr.kura.core.database.DownloadTaskEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class ArchiveSearchTest {
    private fun task(title: String, site: String = "JKF", state: String = "COMPLETED") =
        DownloadTaskEntity(title, site, "", title, title, "", null, 10, 5, state, 20, 30)

    @Test
    fun ranksNormalizedSubsequencesWithinSelectedSourceAndStatus() {
        val loose = task("A photo of B")
        val exact = task("ＡＢ")
        val tasks = listOf(loose, task("AB", "PTT"), exact, task("AB", state = "FAILED"), task("BA"))
        assertEquals(listOf(exact, loose), filterArchive(tasks, " a b ", "JKF", true))
        assertEquals(listOf(loose, exact, tasks.last()), filterArchive(tasks, "", "JKF", true))
        assertEquals(listOf(tasks[3]), filterArchive(tasks, "ab", "JKF", false))
    }
}
