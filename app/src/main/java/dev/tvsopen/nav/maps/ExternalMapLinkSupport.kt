// Shared primitives for ExternalMapLink, split out so each file stays
// under the function-count limit. Pure string work only.

package dev.tvsopen.nav.maps

import java.net.URLDecoder

internal const val MAX_INPUT_CHARS = 2048
internal const val PIN_LABEL = "Map pin"

private const val MAX_LABEL_CHARS = 120
private const val MIN_SEARCH_CHARS = 3
private const val MAX_LATITUDE = 90.0
private const val MAX_LONGITUDE = 180.0

internal val SHORT_LINK_HOSTS = setOf("maps.app.goo.gl", "goo.gl")
internal val GOOGLE_HOST = Regex("""^(www\.|maps\.)?google\.(com|co\.[a-z]{2}|com\.[a-z]{2}|[a-z]{2})$""")
internal val WHITESPACE = Regex("\\s+")
internal val AT_COORDS = Regex("""@(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")
internal val PIN_COORDS = Regex("""!3d(-?\d+(?:\.\d+)?)!4d(-?\d+(?:\.\d+)?)""")
internal val PLACE_NAME = Regex("""/maps/place/([^/@?]+)""")
internal val DIR_PATH = Regex("""/maps/dir/([^@?]+)""")

private val CONTROL_CHARS = Regex("\\p{Cntrl}+")

/** "lat,lon" (optionally followed by "(label)") → point, range-checked. */
internal fun parseCoordPair(text: String): LatLon? {
    val head = text.trim().substringBefore("(").substringBefore(" ").trim(',')
    val parts = head.split(",")
    return if (parts.size == 2) coordPair(parts[0], parts[1]) else null
}

internal fun coordPair(latText: String, lonText: String): LatLon? =
    finitePair(latText, lonText)?.let { (lat, lon) -> inRange(lat, lon) }

private fun finitePair(latText: String, lonText: String): Pair<Double, Double>? =
    latText.toDoubleOrNull()?.takeIf(Double::isFinite)?.let { lat ->
        lonText.toDoubleOrNull()?.takeIf(Double::isFinite)?.let { lon -> lat to lon }
    }

internal fun inRange(lat: Double, lon: Double): LatLon? {
    val rangesOk = lat in -MAX_LATITUDE..MAX_LATITUDE && lon in -MAX_LONGITUDE..MAX_LONGITUDE
    val finite = lat.isFinite() && lon.isFinite()
    val nullIsland = kotlin.math.abs(lat) < NULL_ISLAND_EPSILON && kotlin.math.abs(lon) < NULL_ISLAND_EPSILON
    return if (rangesOk && finite && !nullIsland) LatLon(lat, lon) else null
}

private const val NULL_ISLAND_EPSILON = 1e-6

internal fun parseParams(query: String): Map<String, String> =
    query.split('&').mapNotNull { part ->
        val key = part.substringBefore("=", "")
        if (key.isEmpty()) null else key to decode(part.substringAfter("=", ""))
    }.toMap()

internal fun decode(value: String): String =
    runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

internal fun cleanLabel(text: String): String =
    text.replace(CONTROL_CHARS, " ")
        .replace(WHITESPACE, " ")
        .trim()
        .take(MAX_LABEL_CHARS)
        .ifBlank { PIN_LABEL }

internal fun searchOrNull(text: String): ExternalDestination.Search? {
    val cleaned = text.replace(CONTROL_CHARS, " ").replace(WHITESPACE, " ").trim().take(MAX_LABEL_CHARS)
    return if (cleaned.length >= MIN_SEARCH_CHARS) ExternalDestination.Search(cleaned) else null
}
