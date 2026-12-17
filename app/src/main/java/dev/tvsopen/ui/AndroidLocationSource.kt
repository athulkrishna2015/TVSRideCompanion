// LocationSource over the platform LocationManager: GPS provider, 1 s /
// 1 m, fixes delivered on the main looper. Mock locations arrive through
// the same provider.

package dev.tvsopen.ui

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import dev.tvsopen.nav.maps.LatLon

/** GPS fix interval: one per second, which the engine ticks at too. */
private const val FIX_INTERVAL_MS = 1_000L

internal class AndroidLocationSource(context: Context) : LocationSource {

    private val lm = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private var listener: LocationListener? = null

    @SuppressLint("MissingPermission")
    override fun start(onFix: (LocationFix) -> Unit) {
        stop()
        val l = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                onFix(
                    LocationFix(
                        at = LatLon(location.latitude, location.longitude),
                        speedMps = if (location.hasSpeed()) location.speed else null,
                        bearingDeg = if (location.hasBearing()) location.bearing else null,
                    ),
                )
            }
        }
        // Called on the main thread, so fixes arrive on the main looper.
        // Both providers feed the same listener: whichever the OEM lets
        // through in the background (screen off, pocket) keeps the engine
        // fed; removeUpdates(l) in stop() unregisters both at once.
        //
        // A failure of *one* provider is fine (OEMs disable GPS indoors,
        // say), but swallowing a SecurityException from both made denial
        // invisible: the ViewModel waited for GPS forever instead of
        // showing "permission needed" (rider-reported 2026-12-17, with
        // precise location never obtainable — see PermissionCoordinator).
        // Surface it when nothing registered.
        var registered = false
        var denied: SecurityException? = null
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            runCatching {
                val manager = lm ?: throw IllegalStateException("no LocationManager")
                manager.requestLocationUpdates(provider, FIX_INTERVAL_MS, 1f, l)
                registered = true
            }.onFailure { if (it is SecurityException) denied = it }
        }
        listener = l
        if (!registered) {
            denied?.let { throw it }
            throw IllegalStateException("no location provider available")
        }
    }

    override fun stop() {
        val l = listener ?: return
        listener = null
        runCatching { lm?.removeUpdates(l) }
    }

    @SuppressLint("MissingPermission")
    override fun lastKnown(): LatLon? {
        val last = lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        return last?.let { LatLon(it.latitude, it.longitude) }
    }
}
