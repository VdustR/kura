package com.vdustr.kura.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryProgressTest {
    @Test fun waitsAcrossEqualCountsAndRetainsPreviouslySeenImages() {
        val progress = GalleryProgress()
        assertFalse(progress.observe(listOf("a"), true))
        assertFalse(progress.observe(listOf("a"), true))
        assertFalse(progress.observe(listOf("b"), true))
        assertFalse(progress.observe(listOf("b", "c"), true))
        assertEquals(listOf("a", "b", "c"), progress.urls)
    }

    @Test fun exposesStableArticleEvenWhenListingOvercounts() {
        val progress = GalleryProgress()
        val article = (1..77).map(Int::toString)
        repeat(8) { assertFalse(progress.observe(article, false)) }
        repeat(5) { assertFalse(progress.observe(article, true)) }
        assertTrue(progress.observe(article, true))
        assertEquals(article, progress.urls)
    }
}
