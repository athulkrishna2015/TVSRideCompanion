// External map links → in-app destination. Pure string parsing: no
// network, no Android types, so the whole surface is unit-tested.
//
// Security posture (the activity is exported for VIEW/SEND): only the
// schemes/hosts below are recognised, coordinates are range-checked,
// labels are length-capped, and nothing in the input is ever launched,
// fetched or forwarded — the result is a destination the rider still has
// to start navigation to. Short goo.gl links carry no coordinates and
// resolving them would mean fetching google.com, which the fixed-host
// network rule (OSM/OSRM/Nominatim only) forbids; for those, shared text
// falls back to searching the accompanying place name.

package dev.tvsopen.nav.maps

import java.net.URLDecoder

/** A destination handed in from another app: exact point, or a search. */
sealed interface ExternalDestination {

    /** Exact coordinates with a rider-visible label. */
    data class Point(val label: String, val at: LatLon) : ExternalDestination

    /** No coordinates in the link: search this text in-app instead. */
    data class Search(val label: String) : ExternalDestination
}

object ExternalMapLink {

    /** ACTION_VIEW data (geo: URI or an https maps URL), or null if unusable. */
    fun fromViewData(data: String?): ExternalDestination? {
        val raw = data?.trim().orEmpty()
        return when {
            raw.isEmpty() -> null
            raw.startsWith("geo:", ignoreCase = true) -> parseGeo(raw)
            raw.startsWith("https://", ignoreCase = true) ||
                raw.startsWith("http://", ignoreCase = true) -> parseGoogleUrl(raw)
            else -> null
        }
    }

    /**
     * ACTION_SEND text. A geo: token wins (exact coordinates), then a
     * full google maps URL, then — for short links we cannot resolve —
     * a search for the surrounding text with links stripped.
     */
    fun fromSharedText(text: String?): ExternalDestination? {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val tokens = raw.split(Regex("\\s+"))
        val fromToken = tokens.firstOrNull { it.startsWith("geo:", ignoreCase = true) }
            ?.let { parseGeo(it.trim(',', '.', ';')) }
            ?: tokens.firstOrNull {
                it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
            }?.let { parseGoogleUrl(it.trim(',', '.', ';')) }
        val withoutLinks = tokens
            .filterNot {
                it.startsWith("https://", ignoreCase = true) ||
                    it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("geo:", ignoreCase = true)
            }
            .joinToString(" ")
            .trim()
        return fromToken ?: searchOrNull(withoutLinks)
    }
}

private const val MAX_LABEL_CHARS = 120
private const val MIN_SEARCH_CHARS = 3
private const val MAX_LATITUDE = 90.0
private const val MAX_LONGITUDE = 180.0
private const val PIN_LABEL = "Map pin"

private val AT_COORDS = Regex("""@(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")
private val PLACE_NAME = Regex("""/place/([^/]+)""")
private val GOOGLE_HOST = Regex("google\\.[a-z.]+$")

// ---- geo: ------------------------------------------------------------------

private fun parseGeo(raw: String): ExternalDestination? {
    val rest = raw.substringAfter(':')
    val coordsPart = rest.substringBefore('?').substringBefore(';')
    val params = parseParams(rest.substringAfter('?', ""))
    val q = params["q"]
    val point = q?.let(::parseCoordPair) ?: parseCoordPair(coordsPart)
    return if (point != null) {
        ExternalDestination.Point(geoLabel(q), point)
    } else {
        q?.let(::searchOrNull)
    }
}

/** geo: q=lat,lon(label) labels the point; any other q is shown as-is. */
private fun geoLabel(q: String?): String {
    val inParens = q?.substringAfter("(", "")?.substringBefore(")")?.takeIf { q.contains('(') }
    val plain = q?.takeIf { parseCoordPair(it) == null }
    return cleanLabel(inParens ?: plain ?: PIN_LABEL)
}

// ---- google https ----------------------------------------------------------

private fun parseGoogleUrl(raw: String): ExternalDestination? {
    val afterScheme = raw.substringAfter("://")
    val host = afterScheme.substringBefore("/").substringBefore("?").lowercase()
    val pathAndQuery = "/" + afterScheme.substringAfter("/", "")
    val path = pathAndQuery.substringBefore("?")
    val params = parseParams(pathAndQuery.substringAfter('?', ""))
    if (host == "maps.app.goo.gl" || host == "goo.gl") return null
    if (!isGoogleMapsHost(host) || !path.startsWith("/maps")) return null
    return googleDestination(params)
        ?: googleCoordsDestination(path, params)
        ?: googleSearchDestination(path, params)
}

private fun isGoogleMapsHost(host: String): Boolean {
    val bare = host.removePrefix("www.")
    return host == "maps.google.com" || GOOGLE_HOST.containsMatchIn(bare)
}

private fun googleDestination(params: Map<String, String>): ExternalDestination? {
    val dest = params["destination"] ?: return null
    val at = parseCoordPair(dest) ?: return searchOrNull(dest)
    val label = if ('(' in dest) {
        cleanLabel(dest.substringAfter("(", "").substringBefore(")"))
    } else {
        "Destination"
    }
    return ExternalDestination.Point(label, at)
}

private fun googleCoordsDestination(path: String, params: Map<String, String>): ExternalDestination? {
    val placeName = PLACE_NAME.find(path)?.groupValues?.get(1)?.let(::cleanLabel)
    val fromPath = AT_COORDS.find(path)
        ?.let { m -> coordPair(m.groupValues[1], m.groupValues[2]) }
        ?.let { ExternalDestination.Point(placeName ?: PIN_LABEL, it) }
    val fromQuery = (params["q"] ?: params["query"])?.let { q ->
        parseCoordPair(q)?.let { at ->
            val label = if ('(' in q) {
                cleanLabel(q.substringAfter("(", "").substringBefore(")"))
            } else {
                PIN_LABEL
            }
            ExternalDestination.Point(label, at)
        }
    }
    return fromPath ?: fromQuery
}

private fun googleSearchDestination(path: String, params: Map<String, String>): ExternalDestination? {
    (params["q"] ?: params["query"])?.let { q ->
        if (parseCoordPair(q) == null) return searchOrNull(q)
    }
    val placeName = PLACE_NAME.find(path)?.groupValues?.get(1)?.let(::cleanLabel)
    return placeName?.let(::searchOrNull)
}

// ---- helpers ---------------------------------------------------------------

/** "lat,lon" (optionally followed by "(label)") → point, range-checked. */
private fun parseCoordPair(text: String): LatLon? {
    val head = text.trim().substringBefore("(").substringBefore(" ").trim(',')
    val parts = head.split(",")
    return if (parts.size == 2) coordPair(parts[0], parts[1]) else null
}

private fun coordPair(latText: String, lonText: String): LatLon? {
    val lat = latText.toDoubleOrNull()
    val lon = lonText.toDoubleOrNull()
    return if (lat != null && lon != null && lat in -MAX_LATITUDE..MAX_LATITUDE && lon in -MAX_LONGITUDE..MAX_LONGITUDE) {
        LatLon(lat, lon)
    } else {
        null
    }
}

private fun parseParams(query: String): Map<String, String> =
    query.split('&').mapNotNull { part ->
        val key = part.substringBefore("=", "")
        if (key.isEmpty()) null else key to decode(part.substringAfter("=", ""))
    }.toMap()

private fun decode(value: String): String =
    runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

private fun cleanLabel(text: String): String =
    text.trim().replace(Regex("\\s+"), " ").take(MAX_LABEL_CHARS).ifBlank { PIN_LABEL }

private fun searchOrNull(text: String): ExternalDestination.Search? {
    val cleaned = text.trim().replace(Regex("\\s+"), " ").take(MAX_LABEL_CHARS)
    return if (cleaned.length >= MIN_SEARCH_CHARS) ExternalDestination.Search(cleaned) else null
}
