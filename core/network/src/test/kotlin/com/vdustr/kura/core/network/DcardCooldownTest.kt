package com.vdustr.kura.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DcardCooldownTest {
    @Test
    fun `seconds and HTTP dates extend the same deadline without shortening it`() {
        var time = 0L
        var saved = 0L
        val cooldown = DcardCooldown(0, { saved = it }, { time })
        cooldown.record("10")
        assertEquals(10_000L, saved)
        cooldown.record("Thu, 01 Jan 1970 00:00:30 GMT")
        cooldown.record("1")
        assertEquals(30_000L, saved)
        time = 29_999
        assertTrue(cooldown.message()!!.contains("1 秒"))
        time++
        assertNull(cooldown.message())
    }

    @Test
    fun `invalid or missing headers use a fallback and huge delays never wrap`() {
        for (header in listOf(null, "", "-1", "bad")) assertEquals(61_000L, retryDeadline(header, 1_000L))
        assertEquals(1_000L, retryDeadline("0", 1_000L))
        assertEquals(Long.MAX_VALUE, retryDeadline("9999999999999999999999", 1_000L))
        assertTrue(DcardCooldown.appliesTo("https://www.dcard.tw/f/sex"))
        assertFalse(DcardCooldown.appliesTo("https://dcard.tw.example.org/"))
    }
}
