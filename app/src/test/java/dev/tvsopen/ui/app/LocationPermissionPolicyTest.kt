package dev.tvsopen.ui.app

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The precise/background location rules from
 * [LocationPermissionPolicy], pinned because getting them wrong is
 * silent: a fine-only request is ignored on some Android 12 builds, a
 * batched background request is ignored on Android 11+, and either
 * failure reads as "GPS never arrives" with no error anywhere
 * (rider-reported 2026-12-17).
 */
class LocationPermissionPolicyTest {

    private val fine = Manifest.permission.ACCESS_FINE_LOCATION
    private val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    private val background = Manifest.permission.ACCESS_BACKGROUND_LOCATION

    // ---- precise foreground ----

    @Test
    fun `api 31 and above requests the coarse plus fine pair as a unit`() {
        assertEquals(
            listOf(coarse, fine),
            LocationPermissionPolicy.foregroundRequest(sdkInt = 31, fineGranted = false, coarseGranted = false),
        )
        assertEquals(
            listOf(coarse, fine),
            LocationPermissionPolicy.foregroundRequest(sdkInt = 35, fineGranted = false, coarseGranted = false),
        )
    }

    @Test
    fun `an approximate-only grant re-requests the pair, not fine alone`() {
        // The pair-as-unit rule: filtering the granted coarse half out
        // would leave the fine-only request some Android 12 releases
        // silently ignore.
        assertEquals(
            listOf(coarse, fine),
            LocationPermissionPolicy.foregroundRequest(sdkInt = 31, fineGranted = false, coarseGranted = true),
        )
    }

    @Test
    fun `below api 31 fine alone is the request`() {
        assertEquals(
            listOf(fine),
            LocationPermissionPolicy.foregroundRequest(sdkInt = 30, fineGranted = false, coarseGranted = false),
        )
        assertEquals(
            listOf(fine),
            LocationPermissionPolicy.foregroundRequest(sdkInt = 26, fineGranted = false, coarseGranted = true),
        )
    }

    @Test
    fun `already precise asks for nothing`() {
        assertEquals(
            emptyList<String>(),
            LocationPermissionPolicy.foregroundRequest(sdkInt = 31, fineGranted = true, coarseGranted = false),
        )
        assertEquals(
            emptyList<String>(),
            LocationPermissionPolicy.foregroundRequest(sdkInt = 28, fineGranted = true, coarseGranted = false),
        )
    }

    // ---- background ----

    @Test
    fun `background is askable only after a foreground grant, from api 29`() {
        assertEquals(
            listOf(background),
            LocationPermissionPolicy.backgroundRequest(
                sdkInt = 29, foregroundGranted = true, backgroundGranted = false,
            ),
        )
        assertEquals(
            listOf(background),
            LocationPermissionPolicy.backgroundRequest(
                sdkInt = 34, foregroundGranted = true, backgroundGranted = false,
            ),
        )
    }

    @Test
    fun `background is never batched or asked blind`() {
        // No foreground grant yet: asking would be ignored (API 30+) or
        // burn the one-shot dialog on a grant the feature cannot use.
        assertEquals(
            emptyList<String>(),
            LocationPermissionPolicy.backgroundRequest(
                sdkInt = 34, foregroundGranted = false, backgroundGranted = false,
            ),
        )
        assertEquals(
            emptyList<String>(),
            LocationPermissionPolicy.backgroundRequest(
                sdkInt = 29, foregroundGranted = false, backgroundGranted = false,
            ),
        )
        // Already granted: nothing to ask.
        assertEquals(
            emptyList<String>(),
            LocationPermissionPolicy.backgroundRequest(sdkInt = 34, foregroundGranted = true, backgroundGranted = true),
        )
        // Pre-Q: foreground implies background.
        assertEquals(
            emptyList<String>(),
            LocationPermissionPolicy.backgroundRequest(
                sdkInt = 28, foregroundGranted = true, backgroundGranted = false,
            ),
        )
    }

    // ---- BLE interplay ----

    @Test
    fun `fine location blocks bluetooth only below api 31`() {
        assertTrue(LocationPermissionPolicy.locationBlocksBle(sdkInt = 30))
        assertTrue(LocationPermissionPolicy.locationBlocksBle(sdkInt = 26))
        assertFalse(LocationPermissionPolicy.locationBlocksBle(sdkInt = 31))
        assertFalse(LocationPermissionPolicy.locationBlocksBle(sdkInt = 35))
    }
}
