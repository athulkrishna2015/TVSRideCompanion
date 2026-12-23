// Place search (Nominatim) and routing (OSRM) for in-app navigation, as
// suspend functions over the HttpGet seam. URLs and query parameters are
// pinned byte-for-byte by NavRepositoryTest.

package dev.tvsopen.nav.maps

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * Why a search or a route fetch failed. `message` is what the UI appends
 * to "Search failed: " / "Routing failed: " / "Reroute failed: ".
 */
sealed class NavException(message: String?, cause: Throwable?) : Exception(message, cause) {

    /**
     * The request did not produce a usable HTTP answer. [statusCode] is the
     * HTTP status for a non-2xx answer, null for a transport failure (no
     * connectivity, DNS, timeout).
     */
    class Network(val statusCode: Int?, message: String?, cause: Throwable) :
        NavException(message, cause)

    /**
     * OSRM answered, with a `code` other than `Ok` (e.g. `NoRoute`,
     * `NoSegment`). [osrmMessage] is OSRM's own `message`, "" when absent.
     * [statusCode] is the HTTP status when OSRM sent the error with a
     * non-2xx status (its usual behaviour), null otherwise.
     *
     * The UI-facing message is the existing "no route" wording.
     */
    class Osrm(val code: String, val osrmMessage: String, val statusCode: Int? = null) :
        NavException(NO_ROUTES_MESSAGE, null)

    /** The body was not the JSON shape expected. */
    class Malformed(message: String?, cause: Throwable) : NavException(message, cause)
}

class NavRepository(
    private val http: HttpGet,
    private val userAgent: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val retryDelayMs: Long = NOMINATIM_RETRY_DELAY_MS,
) {

    /**
     * Search OpenStreetMap Nominatim for [query]; up to [limit] hits, possibly none.
     *
     * [near] adds a soft viewbox bias around the rider (bounded=0: nearby
     * fuzzy matches rank first, nothing is excluded), which is what makes
     * a misspelled or partial place name find the intended spot instead
     * of a same-named place across the state.
     */
    suspend fun searchPlaces(query: String, limit: Int = 8, near: LatLon? = null): List<PlaceResult> {
        val url = searchUrl(query, limit, near)
        return call(url) { body -> parsePlacesJson(body, query) }
    }

    /**
     * [searchPlaces] with loosened retries: only when a query finds
     * nothing do we spend extra requests, first on the punctuation-free
     * form (live typing leaves trailing partial words Nominatim tokenises
     * poorly), then on all but the last word. At most three requests per
     * search, and only on the empty path — Nominatim's courtesy limit is
     * still respected because typing is debounced upstream.
     */
    suspend fun searchPlacesFuzzy(query: String, limit: Int = 8, near: LatLon? = null): List<PlaceResult> {
        var hits = searchPlaces(query, limit, near)
        for (variant in loosenQueryVariants(query)) {
            if (hits.isEmpty()) {
                // Nominatim allows at most ~1 request/second per app:
                // space the loosened retries out instead of bursting.
                if (retryDelayMs > 0L) delay(retryDelayMs)
                hits = searchPlaces(variant, limit, near)
            }
        }
        return hits
    }

    /** Single-destination route; see the waypoint overload. */
    suspend fun fetchRoutes(from: LatLon, to: LatLon): List<RouteData> =
        fetchRoutes(from, listOf(to))

    /**
     * Driving route through [waypoints] in order (intermediate stops first,
     * final destination last), alternatives fastest first as OSRM returns
     * them. Never empty: a response with no routes is a failure, not an
     * empty list.
     */
    suspend fun fetchRoutes(from: LatLon, waypoints: List<LatLon>): List<RouteData> {
        require(waypoints.isNotEmpty()) { "route needs at least one waypoint" }
        val url = routeUrl(from, waypoints)
        return try {
            call(url, ::parseRoutesJson)
        } catch (e: NavException.Network) {
            // OSRM reports NoRoute and friends with HTTP 400 and a JSON
            // body; prefer what it said over the bare status.
            val body = (e.cause as? HttpStatusException)?.body
            throw body?.let { osrmErrorIn(it, e.statusCode) } ?: e
        }
    }

    /**
     * GET [url] and [parse] the body on [io], mapping failures to
     * [NavException].
     *
     * Cancelling the caller interrupts the blocked thread. Whether the
     * socket call notices the interrupt is up to the platform, so the
     * request may run on until its timeout; what is guaranteed is that
     * the caller sees CancellationException and never the late result.
     */
    private suspend fun <T> call(url: String, parse: (String) -> T): T {
        val result = try {
            runInterruptible(io) { parse(http.get(url, userAgent)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NavException) {
            fail(e)
        } catch (e: HttpStatusException) {
            fail(NavException.Network(e.status, e.message, e))
        } catch (e: IOException) {
            fail(NavException.Network(null, e.message, e))
        } catch (e: JSONException) {
            fail(NavException.Malformed(e.message, e))
        } catch (e: IllegalArgumentException) {
            fail(NavException.Malformed(e.message, e))
        }
        currentCoroutineContext().ensureActive()
        return result
    }

    /**
     * Throw [e], unless the failure is really our own cancellation: an
     * interrupted socket surfaces as an IOException, and the caller should
     * see the cancellation instead.
     */
    private suspend fun fail(e: NavException): Nothing {
        currentCoroutineContext().ensureActive()
        throw e
    }
}

/** One OSRM route URL through [waypoints] in order; pinned by NavRepositoryTest. */
internal fun routeUrl(from: LatLon, waypoints: List<LatLon>): String {
    val coords = (listOf(from) + waypoints).joinToString(";") { "${it.lon},${it.lat}" }
    return "https://router.project-osrm.org/route/v1/driving/$coords" +
        "?overview=full&geometries=geojson&steps=true&alternatives=true"
}

/** One Nominatim search URL; pinned byte-for-byte by NavRepositoryTest. */
internal fun searchUrl(query: String, limit: Int, near: LatLon?): String {
    val q = URLEncoder.encode(query.trim(), "UTF-8")
    val url = StringBuilder("https://nominatim.openstreetmap.org/search?format=json&limit=$limit&dedupe=1")
    if (near != null) {
        // Soft bias box (~±0.5 degrees, roughly 50 km): left,top,right,bottom.
        val left = near.lon - VIEWBOX_HALF_DEGREES
        val right = near.lon + VIEWBOX_HALF_DEGREES
        val top = near.lat + VIEWBOX_HALF_DEGREES
        val bottom = near.lat - VIEWBOX_HALF_DEGREES
        url.append("&viewbox=$left,$top,$right,$bottom&bounded=0")
    }
    return url.append("&q=$q").toString()
}

private const val VIEWBOX_HALF_DEGREES = 0.5

/** Spacing between fuzzy retries, respecting Nominatim's 1 req/s policy. */
private const val NOMINATIM_RETRY_DELAY_MS = 1_100L

/**
 * Loosened forms of [query] to retry after an empty search, in order:
 * punctuation stripped with whitespace collapsed, then that form without
 * its last word (a half-typed final word). Duplicates and the original
 * query are excluded; empty results are never returned.
 */
internal fun loosenQueryVariants(query: String): List<String> {
    val stripped = query.replace(Regex("[^\\p{L}\\p{N} ]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
    val variants = mutableListOf<String>()
    if (stripped.isNotEmpty() && stripped != query.trim()) variants += stripped
    val words = stripped.split(" ").filter { it.isNotEmpty() }
    if (words.size > 1) {
        val dropped = words.dropLast(1).joinToString(" ")
        if (dropped.isNotEmpty() && dropped !in variants && dropped != query.trim()) {
            variants += dropped
        }
    }
    return variants
}

/** Nominatim search body → hits. Entries without numeric lat/lon are skipped. */
internal fun parsePlacesJson(body: String, query: String): List<PlaceResult> {
    val arr = JSONArray(body)
    return (0 until arr.length()).mapNotNull { i ->
        val hit = arr.optJSONObject(i) ?: return@mapNotNull null
        val lat = hit.optString("lat").toDoubleOrNull() ?: return@mapNotNull null
        val lon = hit.optString("lon").toDoubleOrNull() ?: return@mapNotNull null
        val label = hit.optString("display_name", query).substringBefore(",")
        PlaceResult(label, LatLon(lat, lon))
    }
}

/** The OSRM error in [body], or null when it is not a JSON object carrying one. */
private fun osrmErrorIn(body: String, statusCode: Int?): NavException.Osrm? {
    val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
    return osrmErrorOrNull(root, statusCode)
}

/**
 * OSRM's own error for a response whose `code` is present and not `Ok`,
 * or null. A response with no `code` at all is not treated as an error.
 */
internal fun osrmErrorOrNull(root: JSONObject, statusCode: Int? = null): NavException.Osrm? {
    val code = root.optString("code", "Ok")
    if (code == "Ok") return null
    return NavException.Osrm(code, root.optString("message", ""), statusCode)
}
