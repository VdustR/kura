package com.vdustr.kura.feature.feed

import com.vdustr.kura.core.model.SiteId
import org.junit.Assert.assertEquals
import org.junit.Test

class SiteOrderUtilsTest {
    @Test
    fun `resolveOrderedSites preserves valid saved order deduplicates and appends missing`() {
        val defaults = listOf(SiteId.PTT_BEAUTY, SiteId.EVERIA, SiteId.BUONDUA, SiteId.V2PH)
        val result =
            resolveOrderedSites(
                savedNames = listOf("V2PH", "INVALID_SITE", "EVERIA", "V2PH"),
                defaultOrder = defaults,
            )
        assertEquals(
            listOf(SiteId.V2PH, SiteId.EVERIA, SiteId.PTT_BEAUTY, SiteId.BUONDUA),
            result,
        )
    }

    @Test
    fun `moveSite swaps adjacent sites and ignores out-of-bounds`() {
        val initial = listOf(SiteId.PTT_BEAUTY, SiteId.EVERIA, SiteId.BUONDUA)
        assertEquals(
            listOf(SiteId.EVERIA, SiteId.PTT_BEAUTY, SiteId.BUONDUA),
            moveSite(initial, 1, 0),
        )
        assertEquals(initial, moveSite(initial, 0, -1))
        assertEquals(initial, moveSite(initial, 2, 3))
    }
}
