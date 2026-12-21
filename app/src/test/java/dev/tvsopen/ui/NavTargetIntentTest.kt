package dev.tvsopen.ui

import android.content.Intent
import dev.tvsopen.nav.maps.ExternalDestination
import dev.tvsopen.nav.maps.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NavTargetIntentTest {

    @Test
    fun `readAndClear rejects out-of-range coordinates and null island`() {
        val outOfRange = Intent(NavTargetIntent.ACTION).apply {
            putExtra("nav_target_kind", "point")
            putExtra("nav_target_label", "Bad")
            putExtra("nav_target_lat", 999.0)
            putExtra("nav_target_lon", 77.5)
        }
        assertNull(NavTargetIntent.readAndClear(outOfRange))

        val nullIsland = Intent(NavTargetIntent.ACTION).apply {
            putExtra("nav_target_kind", "point")
            putExtra("nav_target_label", "Zero")
            putExtra("nav_target_lat", 0.0)
            putExtra("nav_target_lon", 0.0)
        }
        assertNull(NavTargetIntent.readAndClear(nullIsland))
    }

    @Test
    fun `readAndClear sanitizes and caps point and search labels and clears extras`() {
        val pointIntent = Intent(NavTargetIntent.ACTION).apply {
            putExtra("nav_target_kind", "point")
            putExtra("nav_target_label", "Exampletown\u0001" + "x".repeat(200))
            putExtra("nav_target_lat", 51.5074)
            putExtra("nav_target_lon", -0.1278)
        }
        val point = NavTargetIntent.readAndClear(pointIntent) as ExternalDestination.Point
        assertEquals(120, point.label.length)
        assertEquals(LatLon(51.5074, -0.1278), point.at)
        assertNull(NavTargetIntent.readAndClear(pointIntent))

        val tooShort = Intent(NavTargetIntent.ACTION).apply {
            putExtra("nav_target_kind", "search")
            putExtra("nav_target_label", "hi")
        }
        assertNull(NavTargetIntent.readAndClear(tooShort))
    }

    @Test
    fun `readAndClear rejects a redelivered event id on a fresh intent copy`() {
        fun handoff() = Intent(NavTargetIntent.ACTION).apply {
            putExtra("nav_target_kind", "search")
            putExtra("nav_target_label", "Example Beach")
            putExtra("nav_target_event_id", "event-1")
        }
        assertEquals(
            ExternalDestination.Search("Example Beach"),
            NavTargetIntent.readAndClear(handoff()) { false },
        )
        // Process-death redelivery arrives as a new Intent with the same
        // extras; the persisted-id predicate is what rejects the replay.
        assertNull(NavTargetIntent.readAndClear(handoff()) { it == "event-1" })
    }

    @Test
    fun `DeepLinkActivity accepts text-plain shares with charset parameter`() {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain; charset=utf-8"
            putExtra(Intent.EXTRA_TEXT, "Example Beach https://maps.app.goo.gl/abc123")
        }
        val controller = Robolectric.buildActivity(DeepLinkActivity::class.java, share).create()
        val launched = shadowOf(controller.get()).nextStartedActivity
        assertEquals(
            ExternalDestination.Search("Example Beach"),
            NavTargetIntent.readAndClear(launched),
        )
    }
}
