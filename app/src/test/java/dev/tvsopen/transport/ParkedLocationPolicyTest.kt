package dev.tvsopen.transport

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParkedLocationPolicyTest {
    @Test
    fun `accepts a fix no older than thirty minutes`() {
        val now = 10_000_000L
        assertTrue(ParkedLocationPolicy.isRecent(now, now))
        assertTrue(ParkedLocationPolicy.isRecent(now - ParkedLocationPolicy.MAX_AGE_MS, now))
        assertFalse(ParkedLocationPolicy.isRecent(now - ParkedLocationPolicy.MAX_AGE_MS - 1, now))
    }

    @Test
    fun `rejects missing future and pre-epoch timestamps`() {
        assertFalse(ParkedLocationPolicy.isRecent(0L, 10_000L))
        assertFalse(ParkedLocationPolicy.isRecent(-1L, 10_000L))
        assertFalse(ParkedLocationPolicy.isRecent(10_001L, 10_000L))
    }
}
