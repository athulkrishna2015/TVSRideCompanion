package dev.tvsopen.ui.app

import android.Manifest
import android.os.Build

/**
 * Which location permissions to ask for, as a pure function of SDK level
 * and what is already granted. [PermissionCoordinator] stays Android-bound
 * glue (launchers, intents); every rule about *what* to request lives here
 * so it is pinned by a JVM test.
 *
 * Two platform rules shaped this (rider-reported 2026-12-17: precise and
 * background location were never obtained, and screen-off in-app
 * navigation froze):
 *
 * 1. **Precise needs the pair.** On Android 12+ (API 31) requesting
 *    `ACCESS_FINE_LOCATION` alone is ignored on some releases
 *    ("must be requested with ACCESS_COARSE_LOCATION"), and the dialog's
 *    Precise/Approximate choice only appears when both are requested.
 *    The pair is therefore requested as a unit whenever fine is missing
 *    on API 31+, even if coarse is already granted (the Approximate
 *    state) — filtering the granted half out would recreate the
 *    fine-only request the platform drops.
 * 2. **Background is a separate, later ask.** Android 11+ (API 30)
 *    ignores a combined foreground+background request, and pre-29
 *    background was implied by foreground. Background is only ever
 *    requested once a foreground grant exists.
 */
internal object LocationPermissionPolicy {

    /**
     * Foreground (while-in-use) location request for the current grants.
     * [coarseGranted] is deliberately not branched on: on API 31+ the pair
     * is requested as a unit even when coarse is already granted (see the
     * type KDoc) — the parameter keeps call sites stating the full grant
     * picture, and the tests pin both coarse states to the same request.
     */
    @Suppress("UnusedParameter")
    fun foregroundRequest(sdkInt: Int, fineGranted: Boolean, coarseGranted: Boolean): List<String> =
        when {
            fineGranted -> emptyList()
            sdkInt >= Build.VERSION_CODES.S -> listOf(
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
            else -> listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    /** Background ("allow all the time") request; empty when not askable yet. */
    fun backgroundRequest(sdkInt: Int, foregroundGranted: Boolean, backgroundGranted: Boolean): List<String> =
        when {
            // Pre-Q: a foreground grant already implies background.
            sdkInt < Build.VERSION_CODES.Q -> emptyList()
            !foregroundGranted -> emptyList()
            backgroundGranted -> emptyList()
            else -> listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }

    /**
     * Whether denying fine location also blocks Bluetooth. Only pre-S,
     * where BLE scanning required fine location; on S+ the BLE permissions
     * stand alone and an Approximate choice (coarse granted) must not be
     * misread as a Bluetooth denial.
     */
    fun locationBlocksBle(sdkInt: Int): Boolean = sdkInt < Build.VERSION_CODES.S
}
