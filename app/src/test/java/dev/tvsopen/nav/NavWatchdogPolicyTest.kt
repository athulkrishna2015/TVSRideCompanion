package dev.tvsopen.nav

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The camera/maps-background bug: 60 s of silence with a live route is not an ended route. */
class NavWatchdogPolicyTest {
    private val staleAfter = 60_000L

    @Test
    fun `quiet with a live navigation notification keeps the HUD`() {
        assertFalse(NavWatchdogPolicy.shouldClear(true, 90_000L, staleAfter, navStillLive = true))
    }

    @Test
    fun `quiet with no navigation notification clears the HUD`() {
        assertTrue(NavWatchdogPolicy.shouldClear(true, 61_000L, staleAfter, navStillLive = false))
    }

    @Test
    fun `live route still gets a grace period before clearing`() {
        assertFalse(NavWatchdogPolicy.shouldClear(true, 59_999L, staleAfter, navStillLive = false))
    }

    @Test
    fun `inactive HUD is never cleared again`() {
        assertFalse(NavWatchdogPolicy.shouldClear(false, 600_000L, staleAfter, navStillLive = false))
    }

    @Test
    fun `category navigation counts as live`() {
        assertTrue(NavWatchdogPolicy.isLiveNavNotification(true, "navigation", null, false))
    }

    @Test
    fun `navigation channel id counts as live when category is null`() {
        assertTrue(NavWatchdogPolicy.isLiveNavNotification(true, null, "navigation", false))
        assertTrue(NavWatchdogPolicy.isLiveNavNotification(true, null, "1_foreground_1_NAVIGATION", false))
    }

    @Test
    fun `nav extras count as live`() {
        assertTrue(NavWatchdogPolicy.isLiveNavNotification(true, null, null, true))
    }

    @Test
    fun `ongoing non-nav notification is not live`() {
        assertFalse(NavWatchdogPolicy.isLiveNavNotification(true, null, "traffic", false))
        assertFalse(NavWatchdogPolicy.isLiveNavNotification(false, "navigation", "navigation", true))
    }
}
