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

    private const val MAX_LABEL_CHARS = 120
    private const val MIN_SEARCH_CHARS = 3

    /** ACTION_VIEW data (geo: URI or an https maps URL), or null if unusable. */
    fun fromViewData(data: String?): ExternalDestination? {
        val raw = data?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return when {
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
        tokens.firstOrNull { it.startsWith("geo:", ignoreCase = true) }
            ?.let { token -> parseGeo(token.trim(',', '.', ';'))?.let { return it } }
        tokens.firstOrNull {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        }?.let { token -> parseGoogleUrl(token.trim(',', '.', ';'))?.let { return it } }
        val withoutLinks = tokens
            .filterNot {
                it.startsWith("https://", ignoreCase = true) ||
                    it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("geo:", ignoreCase = true)
            }
            .joinToString(" ")
            .trim()
        return searchOrNull(withoutLinks)
    }

    // ---- geo: ------------------------------------------------------------

    private fun parseGeo(raw: String): ExternalDestination? {
        val rest = raw.substringAfter(':')
        val coordsPart = rest.substringBefore('?').substringBefore(';')
        val params = parseParams(rest.substringAfter('?', ""))
        val q = params["q"]
        // geo:lat,lon?q=lat,lon(label) and geo:0,0?q=... are common forms.
        val fromQ = q?.let { parseCoordPair(it) }
        val fromHead = parseCoordPair(coordsPart)
        val point = fromQ ?: fromHead
        if (point != null) {
            // geo: q=lat,lon(label) labels the point; any other q is a
            // place name to show; bare coordinates stay a plain pin.
            val label = q?.substringAfter("(", "")?.substringBefore(")")?.takeIf { '(' in q }
                ?.let(::cleanLabel)
                ?: q?.takeIf { parseCoordPair(it) == null }?.let(::cleanLabel)
                ?: "Map pin"
            return ExternalDestination.Point(label, point)
        }
        return q?.let(::searchOrNull)
    }

    // ---- google https ------------------------------------------------------

    private fun parseGoogleUrl(raw: String): ExternalDestination? {
        val afterScheme = raw.substringAfter("://")
        val host = afterScheme.substringBefore("/").substringBefore("?").lowercase()
        val pathAndQuery = "/" + afterScheme.substringAfter("/", "")
        val path = pathAndQuery.substringBefore("?")
        val params = parseParams(pathAndQuery.substringAfter('?', ""))
        if (host == "maps.app.goo.gl" || host == "goo.gl") return null
        if (!isGoogleMapsHost(host) || !path.startsWith("/maps")) return null

        params["destination"]?.let { dest ->
            parseCoordPair(dest)?.let { at ->
                val label = if ('(' in dest) {
                    cleanLabel(dest.substringAfter("(", "").substringBefore(")"))
                } else {
                    "Destination"
                }
                return ExternalDestination.Point(label, at)
            }
            return searchOrNull(dest)
        }
        val atCoords = AT_COORDS.find(path)?.let { m ->
            coordPair(m.groupValues[1], m.groupValues[2])
        }
        val placeName = PLACE_NAME.find(path)?.groupValues?.get(1)?.let(::cleanLabel)
        if (atCoords != null) {
            return ExternalDestination.Point(placeName ?: "Map pin", atCoords)
        }
        (params["q"] ?: params["query"])?.let { q ->
            parseCoordPair(q)?.let { at ->
                val label = if ('(' in q) {
                    cleanLabel(q.substringAfter("(", "").substringBefore(")"))
                } else {
                    "Map pin"
                }
                return ExternalDestination.Point(label, at)
            }
            return searchOrNull(q)
        }
        return placeName?.let(::searchOrNull)
    }

    private fun isGoogleMapsHost(host: String): Boolean {
        val googleSuffix = Regex("google\\.[a-z.]+$")
        return host == "maps.google.com" ||
            host == "google.com" ||
            (host.startsWith("www.") && googleSuffix.containsMatchIn(host.removePrefix("www."))) ||
            googleSuffix.containsMatchIn(host)
    }

    // ---- helpers -----------------------------------------------------------

    private val AT_COORDS = Regex("""@(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)""")
    private val PLACE_NAME = Regex("""/place/([^/]+)""")

    /** "lat,lon" (optionally followed by "(label)") → point, range-checked. */
    private fun parseCoordPair(text: String): LatLon? {
        val head = text.trim().substringBefore("(").substringBefore(" ").trim(',')
        val parts = head.split(",")
        if (parts.size != 2) return null
        return coordPair(parts[0], parts[1])
    }

    private fun coordPair(latText: String, lonText: String): LatLon? {
        val lat = latText.toDoubleOrNull() ?: return null
        val lon = lonText.toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return LatLon(lat, lon)
    }

    private fun parseParams(query: String): Map<String, String> =
        query.split('&').mapNotNull { part ->
            val key = part.substringBefore("=", "")
            if (key.isEmpty()) null else key to decode(part.substringAfter("=", ""))
        }.toMap()

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value.replace('+', ' '), "UTF-8") }.getOrDefault(value)

    private fun cleanLabel(text: String): String =
        text.trim().replace(Regex("\\s+"), " ").take(MAX_LABEL_CHARS).ifBlank { "Map pin" }

    private fun searchOrNull(text: String): ExternalDestination.Search? {
        val cleaned = text.trim().replace(Regex("\\s+"), " ").take(MAX_LABEL_CHARS)
        return if (cleaned.length >= MIN_SEARCH_CHARS) ExternalDestination.Search(cleaned) else null
    }
}
