// External map links → in-app destination. Pure string parsing: no
// network, no Android types, so the whole surface is unit-tested.
//
// Security posture (the trampoline activity is exported for VIEW/SEND):
// only the schemes/hosts below are recognised, userinfo and spoofed
// hosts are rejected, coordinates are range-checked (Null Island
// included), labels are length-capped and control-stripped, and nothing
// in the input is ever launched, fetched or forwarded — the result is a
// destination the rider still has to start navigation to. Short goo.gl
// links carry no coordinates and resolving them would mean fetching
// google.com, which the fixed-host network rule (OSM/OSRM/Nominatim
// only) forbids; for those, shared text falls back to searching the
// accompanying place name.

package dev.tvsopen.nav.maps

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
        val raw = data?.take(MAX_INPUT_CHARS)?.trim().orEmpty()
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
        val raw = text?.take(MAX_INPUT_CHARS)?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val tokens = raw.split(WHITESPACE)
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

private fun parseGoogleUrl(raw: String): ExternalDestination? {
    val afterScheme = raw.substringAfter("://")
    val authority = afterScheme.substringBefore("/").substringBefore("?")
    val host = authority.lowercase()
    val pathAndQuery = "/" + afterScheme.substringAfter("/", "")
    val path = pathAndQuery.substringBefore("?")
    val params = parseParams(pathAndQuery.substringAfter('?', ""))
    val hostOk = GOOGLE_HOST.matches(host) && path.startsWith("/maps")
    val usable = '@' !in authority && host !in SHORT_LINK_HOSTS && hostOk
    return if (usable) {
        googleDestination(params)
            ?: googleDirDestination(path)
            ?: googleCoordsDestination(raw, path, params)
            ?: googleSearchDestination(path, params)
    } else {
        null
    }
}

private fun googleDestination(params: Map<String, String>): ExternalDestination? {
    val dest = params["destination"] ?: params["daddr"]
    val at = dest?.let(::parseCoordPair)
    return when {
        dest == null -> null
        at != null -> ExternalDestination.Point(parenLabel(dest, "Destination"), at)
        else -> searchOrNull(dest)
    }
}

private fun googleCoordsDestination(
    raw: String,
    path: String,
    params: Map<String, String>,
): ExternalDestination? {
    val placeName = PLACE_NAME.find(path)?.groupValues?.get(1)?.let { cleanLabel(decode(it)) }
    val pinned = PIN_COORDS.find(raw)
        ?.let { coordPair(it.groupValues[1], it.groupValues[2]) }
        ?.let { ExternalDestination.Point(placeName ?: PIN_LABEL, it) }
    val fromViewport = AT_COORDS.find(path)
        ?.let { coordPair(it.groupValues[1], it.groupValues[2]) }
        ?.let { ExternalDestination.Point(placeName ?: PIN_LABEL, it) }
    val fromQuery = (params["q"] ?: params["query"] ?: params["ll"])?.let { q ->
        parseCoordPair(q)?.let { at -> ExternalDestination.Point(parenLabel(q, PIN_LABEL), at) }
    }
    return pinned ?: fromQuery ?: fromViewport
}

/** Legacy /maps/dir/<origin>/<destination>/ — last segment is the target. */
private fun googleDirDestination(path: String): ExternalDestination? {
    val segment = DIR_PATH.find(path)?.groupValues?.get(1)
        ?.split('/')?.lastOrNull { it.isNotBlank() && !it.startsWith("data=") }
        ?: return null
    val decoded = decode(segment)
    val at = parseCoordPair(decoded)
    return if (at != null) {
        ExternalDestination.Point(parenLabel(decoded, "Destination"), at)
    } else {
        searchOrNull(decoded)
    }
}

private fun googleSearchDestination(path: String, params: Map<String, String>): ExternalDestination? {
    val fromParams = (params["q"] ?: params["query"])?.takeIf { parseCoordPair(it) == null }
    val fromDirPath = DIR_PATH.find(path)?.groupValues?.get(1)
        ?.split('/')?.lastOrNull { it.isNotBlank() && !it.startsWith("data=") }
        ?.let(::decode)
        ?.takeIf { parseCoordPair(it) == null }
    val placeName = PLACE_NAME.find(path)?.groupValues?.get(1)?.let { cleanLabel(decode(it)) }
    return (fromParams ?: fromDirPath)?.let(::searchOrNull) ?: placeName?.let(::searchOrNull)
}

private fun parenLabel(text: String, fallback: String): String =
    if ('(' in text) {
        cleanLabel(text.substringAfter("(", "").substringBefore(")"))
    } else {
        fallback
    }
