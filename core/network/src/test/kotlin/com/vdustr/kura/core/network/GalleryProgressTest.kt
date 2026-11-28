package com.vdustr.kura.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryProgressTest {
    @Test fun waitsAcrossEqualCountsAndRetainsPreviouslySeenImages() {
        val progress = GalleryProgress(3)
        assertFalse(progress.observe(listOf("a")))
        assertFalse(progress.observe(listOf("a")))
        assertFalse(progress.observe(listOf("b")))
        assertTrue(progress.observe(listOf("b", "c")))
        assertEquals(listOf("a", "b", "c"), progress.urls)
    }

    @Test fun exposesStableArticleEvenWhenListingOvercounts() {
        val progress = GalleryProgress(78)
        val article = (1..77).map(Int::toString)
        repeat(6) { assertFalse(progress.observe(article)) }
        assertTrue(progress.observe(article))
        assertEquals(article, progress.urls)
    }
}
