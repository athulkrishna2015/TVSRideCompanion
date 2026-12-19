package dev.tvsopen.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CadencePolicyTest {

    @Test
    fun `defaults are the proven cadences and are among the presets`() {
        assertEquals(750L, CadencePolicy.DEFAULT_NAV_MS)
        assertEquals(2000L, CadencePolicy.DEFAULT_KEEPALIVE_MS)
        assertEquals(80L, CadencePolicy.DEFAULT_CALL_REPEAT_MS)
        assertTrue(CadencePolicy.DEFAULT_NAV_MS in CadencePolicy.NAV_PRESETS_MS)
        assertTrue(CadencePolicy.DEFAULT_KEEPALIVE_MS in CadencePolicy.KEEPALIVE_PRESETS_MS)
        assertTrue(CadencePolicy.DEFAULT_CALL_REPEAT_MS in CadencePolicy.CALL_REPEAT_PRESETS_MS)
    }

    @Test
    fun `caller repeat presets start at the official cadence`() {
        assertEquals(listOf(80L, 160L, 320L), CadencePolicy.CALL_REPEAT_PRESETS_MS)
    }

    @Test
    fun `nav presets span slow to the official flood cadence`() {
        assertEquals(listOf(1500L, 750L, 375L, 80L), CadencePolicy.NAV_PRESETS_MS)
    }

    @Test
    fun `keepalive presets stay in the proven neighbourhood`() {
        assertEquals(listOf(1000L, 2000L, 5000L), CadencePolicy.KEEPALIVE_PRESETS_MS)
    }

    @Test
    fun `custom input parses plain numbers and rejects the rest`() {
        assertEquals(750L, CadencePolicy.parseMsInput("750"))
        assertEquals(2000L, CadencePolicy.parseMsInput(" 2000 "))
        assertEquals(-5L, CadencePolicy.parseMsInput("-5"))
        assertNull(CadencePolicy.parseMsInput(""))
        assertNull(CadencePolicy.parseMsInput("abc"))
        assertNull(CadencePolicy.parseMsInput("1 500"))
        assertNull(CadencePolicy.parseMsInput("1234567"))
    }

    @Test
    fun `stored values clamp into sane loop ranges`() {
        assertEquals(80L, CadencePolicy.clampNavMs(0L))
        assertEquals(80L, CadencePolicy.clampNavMs(-500L))
        assertEquals(5000L, CadencePolicy.clampNavMs(60_000L))
        assertEquals(750L, CadencePolicy.clampNavMs(750L))
        assertEquals(500L, CadencePolicy.clampKeepaliveMs(0L))
        assertEquals(15_000L, CadencePolicy.clampKeepaliveMs(60_000L))
        assertEquals(2000L, CadencePolicy.clampKeepaliveMs(2000L))
        assertEquals(50L, CadencePolicy.clampCallRepeatMs(0L))
        assertEquals(1000L, CadencePolicy.clampCallRepeatMs(60_000L))
        assertEquals(80L, CadencePolicy.clampCallRepeatMs(80L))
    }
}
