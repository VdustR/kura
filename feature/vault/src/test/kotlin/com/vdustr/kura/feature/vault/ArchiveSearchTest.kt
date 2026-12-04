package com.vdustr.kura.feature.vault

import com.vdustr.kura.core.database.DownloadTaskEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class ArchiveSearchTest {
    private fun task(title: String, site: String = "JKF", state: String = "COMPLETED") =
        DownloadTaskEntity(title, site, "", title, title, "", null, 10, 5, state, 20, 30)

    @Test
    fun openingVaultPrefersCompletedOnlyWhenDownloadsTabIsEmpty() {
        val done = task("Done")
        val queued = task("Waiting", state = "QUEUED")
        val failed = task("Failed", state = "FAILED")
        assertEquals(true, initialCompletedTab(listOf(done), false))
        assertEquals(false, initialCompletedTab(listOf(done, queued), false))
        assertEquals(true, initialCompletedTab(listOf(done, failed), true))
        assertEquals(false, initialCompletedTab(emptyList(), false))
        assertEquals(true, initialCompletedTab(emptyList(), true))
    }

    @Test
    fun rerollOnlyDrawsAnotherMatchingCompletedArchive() {
        val a = task("Match A")
        val b = task("Match B")
        val pool = filterArchive(
            listOf(a, b, task("Other"), task("Match C", "PTT"), task("Match D", state = "PAUSED")),
            "Match",
            "JKF",
            true,
        )
        assertEquals(b, drawArchive(pool, a.postKey))
        assertEquals(a, drawArchive(pool, b.postKey))
        assertEquals(a, drawArchive(listOf(a)))
        assertEquals(null, drawArchive(listOf(a), a.postKey))
        assertEquals(null, drawArchive(emptyList()))
    }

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
