// Browser links into openstreetmap.org for the in-app map's OSM actions:
// sign in, open the editor at a place (add/edit POIs there), report a map
// problem as a note, or view a place on the OSM website.
//
// Pure string building so the URLs are pinned by OsmLinksTest. Signing in
// and editing deliberately happen in the rider's browser on osm.org: the
// app never sees or stores OSM credentials, and there is no account in
// this app to keep in sync.

package dev.tvsopen.nav.maps

import java.util.Locale

/** osm.org URLs for the map screen's OpenStreetMap actions. */
object OsmLinks {

    private const val MIN_ZOOM = 1
    private const val MAX_ZOOM = 19

    /** Sign in (or create an account) on openstreetmap.org, in the browser. */
    const val LOGIN_URL = "https://www.openstreetmap.org/login"

    /** The rider's OSM profile/dashboard (redirects to login when signed out). */
    const val ACCOUNT_URL = "https://www.openstreetmap.org/user"

    /**
     * The OSM editor centred on [at]: after signing in in the browser the
     * rider can add a new place (POI) or edit the map right there. Zoom is
     * clamped to what osm.org serves.
     */
    fun editorUrl(at: LatLon, zoom: Int = 18): String =
        "https://www.openstreetmap.org/edit#map=${zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)}/${fmt(at.lat)}/${fmt(at.lon)}"

    /** Start a new map note (report a problem) centred on [at]. */
    fun noteUrl(at: LatLon, zoom: Int = 18): String =
        "https://www.openstreetmap.org/note/new#map=${zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)}/${fmt(at.lat)}/${fmt(at.lon)}"

    /** View [at] on the OSM website, marker dropped. */
    fun placeUrl(at: LatLon, zoom: Int = 18): String =
        "https://www.openstreetmap.org/?mlat=${fmt(at.lat)}&mlon=${fmt(at.lon)}" +
            "#map=${zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)}/${fmt(at.lat)}/${fmt(at.lon)}"

    /** %6f with trailing zeros trimmed, so URLs stay readable ("11.01", not "11.010000"). */
    private fun fmt(value: Double): String =
        String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
}
