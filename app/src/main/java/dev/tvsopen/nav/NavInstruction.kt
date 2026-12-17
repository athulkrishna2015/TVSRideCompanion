package dev.tvsopen.nav

import dev.tvsopen.protocol.PictogramId

/** Below this distance the phrase switches from "LFT<- 200M" to "LFT<- NOW". */
private const val NOW_DISTANCE_M = 50

/** Longest action word taken from provider wording (`START`, `MERGE`, …). */
private const val MAX_ACTION_TOKEN_CHARS = 5

private const val METRES_PER_KM = 1000

/** At/above this, the countdown drops the decimal (`8K`, not `8.0K`-style `10.0K`). */
private const val TEN_KM_M = 10 * METRES_PER_KM

/**
 * One turn-by-turn instruction, normalised across map providers.
 */
data class NavInstruction(
    /** "Turn left", "Roundabout, exit 2", … — the maneuver. */
    val title: String,
    /** "Onto NH44" — the street. */
    val street: String,
    /** Metres to the maneuver; -1 when unknown. */
    val distanceMeters: Int,
    val etaMinutes: Int = 0,
    /** Resolved cluster pictogram id, or null when unresolved. */
    val pictogram: Int?,
    val provider: String,
    /** Total route distance remaining, metres; 0 when the provider does not say. */
    val remainingMeters: Int = 0,
) {
    /**
     * Best single line for this cluster's display.
     *
     * The maneuver first, the street second. The provider that is actually in
     * use here (`com.tvsm.connect`) posts the maneuver as the title and trip
     * metrics (`"2.32 km • 3 min • 11:40 AM ETA"`) as the text — preferring the
     * street therefore showed an ETA fragment where the turn instruction
     * belongs, on both lines at once. The Google Maps shape is the mirror:
     * its title is distance-only (`"550 m"`), so [NavParsing] leaves the
     * maneuver empty and this falls through to the street, which is the road.
     *
     * The raw instruction is compressed to short codes ([NavShortCodes]) so a
     * 10/12-character row fits far more, prefixed with an ASCII arrow for
     * glanceability, and rolled ([RollingText]) when it still overflows so the
     * tail scrolls into view instead of being clipped. [tick] advances once
     * per bridge send; pass 0 for a static snapshot.
     *
     * The 17-byte payload is still sent; the bytes beyond the row are
     * zero-padded and the `0xFF` terminator stays at index 19, because that is
     * the frame shape the cluster expects. Only the character count changed.
     */
    fun displayLine(maxChars: Int = RowChars.NTORQ, tick: Int = 0): String {
        val combined = listOf(title, street)
            .firstOrNull { it.isNotBlank() } ?: "Navigating"
        val compressed = NavShortCodes.compress(combined)
        val arrow = NavShortCodes.asciiArrow(pictogram)
        val full = if (arrow.isNotEmpty()) "$arrow $compressed" else compressed
        return RollingText.window(full, maxChars, tick)
    }

    /**
     * The free-text line in the rider's requested phrasing: truncated
     * action word, the arrow that points the way the turn goes, and the
     * countdown distance — `LFT<- 500M`, `RGT-> 200M`, `SHL<< 80M`,
     * `STAY^ 800M`, `LFT<- NOW` inside 50 m; `ARRIVED` at the end.
     * Rebuilt from the live distance on every send, so it needs no
     * rolling window and the tail is never clipped: the longest braced
     * form fits the 12-character line by construction (`LFT<- 1200M`).
     * Distances are plain metres below 10 km — a decimal point would be
     * folded to a space by the wire sanitiser (`1.2K` → `1 2K`).
     *
     * The arrow is [NavShortCodes.asciiArrow] for the resolved pictogram,
     * so sharp turns double it (`SHL<<`) and slight turns single it
     * (`SLG<`); it always corresponds to the action word beside it, never
     * a generic glyph. `UTN` carries no arrow — the token is the shape.
     *
     * The cluster firmware already renders the distance-to-turn integer
     * above this line from the control frame (seen on the console,
     * 2026-12-16); the text line carries the same countdown in words so
     * the instruction reads as one phrase at a glance. This line is only
     * sent inside 1 km of the turn (see `NavTick`); beyond that the
     * street name owns the line and scrolls.
     */
    fun countdownLine(maxChars: Int = RowChars.NTORQ): String {
        val action = actionToken()
        val d = distanceMeters
        val arrow = if (action == "UTN") "" else NavShortCodes.asciiArrow(pictogram)
        val core = action + arrow
        val text = when {
            // -1 is NavParsing's "unknown distance" sentinel; the bridge
            // waits for a real distance, but never invent one here either.
            d < 0 -> action
            action == "DEST" -> if (d < NOW_DISTANCE_M) "ARRIVED" else "DEST ${countdownDistance(d)}"
            action == "STAY" -> if (d < NOW_DISTANCE_M) "STRAIGHT" else "$core ${countdownDistance(d)}"
            d < NOW_DISTANCE_M -> "$core NOW"
            else -> "$core ${countdownDistance(d)}"
        }
        // Widest braced form ("SHL<< 12000M"-class) can still overrun a
        // narrow row: the action+arrow core is the part that must
        // survive, so the distance gives way before truncating the core.
        if (text.length <= maxChars) return text
        val coreOnly = when {
            d < 0 -> action
            action == "DEST" && d >= NOW_DISTANCE_M -> "DEST"
            action == "STAY" && d >= NOW_DISTANCE_M -> core
            d < NOW_DISTANCE_M -> "$core NOW"
            else -> core
        }
        return if (coreOnly.length <= maxChars) coreOnly else coreOnly.take(maxChars)
    }

    /** Short action word (`LFT`, `RGT`, `UTN`, `RND2`, `STAY`, `DEST`); pictogram first. */
    fun actionToken(): String = pictogram?.let { pictogramAction(it) } ?: titleAction()

    private fun pictogramAction(pic: Int): String? = when (pic) {
        PictogramId.TURN_LEFT, PictogramId.TAKE_NEXT_LEFT, PictogramId.LEFT_AT_JUNCTION,
        PictogramId.LEFT_AT_FORK, PictogramId.TAKE_LEFT_AT_JUNCTION,
        PictogramId.LEFT_AFTER_RIGHT_CURVE -> "LFT"
        PictogramId.SHARP_LEFT, PictogramId.SHARP_LEFT_AT_JUNCTION -> "SHL"
        PictogramId.SLIGHT_LEFT, PictogramId.CONTINUE_LEFT -> "SLG"
        PictogramId.TURN_RIGHT, PictogramId.TAKE_NEXT_RIGHT, PictogramId.RIGHT_AT_JUNCTION,
        PictogramId.RIGHT_AT_FORK, PictogramId.TAKE_RIGHT_AT_JUNCTION,
        PictogramId.RIGHT_AFTER_LEFT_CURVE -> "RGT"
        PictogramId.SHARP_RIGHT, PictogramId.SHARP_RIGHT_AT_JUNCTION -> "SHR"
        PictogramId.SLIGHT_RIGHT, PictogramId.CONTINUE_RIGHT -> "SRG"
        PictogramId.U_TURN, PictogramId.U_TURN_LEGACY -> "UTN"
        PictogramId.CONTINUE_STRAIGHT, PictogramId.CONTINUE_STRAIGHT_21 -> "STAY"
        PictogramId.DESTINATION -> "DEST"
        PictogramId.EXIT_HIGHWAY, PictogramId.EXIT_HIGHWAY_34 -> "EXT"
        PictogramId.ENTER_HIGHWAY, PictogramId.ENTER_HIGHWAY_35 -> "MRG"
        PictogramId.HEAD_NORTH -> "N"
        PictogramId.HEAD_NORTHEAST -> "NE"
        PictogramId.HEAD_EAST -> "E"
        PictogramId.HEAD_SOUTHEAST -> "SE"
        PictogramId.HEAD_SOUTH -> "S"
        PictogramId.HEAD_SOUTHWEST -> "SW"
        PictogramId.HEAD_WEST -> "W"
        PictogramId.HEAD_NORTHWEST -> "NW"
        PictogramId.TAKE_FERRY, PictogramId.LEAVE_FERRY -> "FRY"
        else -> roundaboutAction(pic) // null only for ids outside the catalogue
    }

    private fun roundaboutAction(pic: Int): String? = when (pic) {
        PictogramId.ROUNDABOUT_EXIT_45 -> "RND1"
        PictogramId.ROUNDABOUT_EXIT_90 -> "RND2"
        PictogramId.ROUNDABOUT_EXIT_135 -> "RND3"
        // 180° is also the bare-roundabout id upstream, so no number: claiming
        // "exit 4" for a plain "roundabout ahead" would mislead.
        PictogramId.ROUNDABOUT_EXIT_180 -> "RND"
        PictogramId.ROUNDABOUT_EXIT_225 -> "RND5"
        PictogramId.ROUNDABOUT_EXIT_270 -> "RND6"
        PictogramId.ROUNDABOUT_EXIT_315 -> "RND7"
        else -> null
    }

    private fun titleAction(): String {
        val token = NavShortCodes.compress(title).split(' ').firstOrNull().orEmpty()
            .filter { it.isLetterOrDigit() || it == '-' }
            .uppercase()
        return when (token) {
            "CONTINUE", "STRAIGHT", "HEAD" -> "STAY"
            "ARRIVE", "ARRIVED", "ARRIVAL", "DESTINATION", "DEST" -> "DEST"
            "START", "STARTING", "NAVIGATION" -> "GO"
            else -> if (token.any { it.isLetter() }) token.take(MAX_ACTION_TOKEN_CHARS) else "GO"
        }
    }

    /**
     * Countdown distance: plain metres below 10 km (`200M`, `1200M`),
     * whole kilometres above (`12K`). No decimal point — the wire
     * sanitiser folds `.` to a space, which would read as `1 2K`.
     */
    private fun countdownDistance(d: Int): String =
        if (d < TEN_KM_M) "${d}M" else "${d / METRES_PER_KM}K"

    /**
     * The place-name line: the street only, rolling when it overflows.
     *
     * ETA and distance suffixes used to be appended here and pushed the
     * place name out of its own row (field-reported: names cut off). The
     * countdown now lives in [countdownLine] and the control frame, so
     * this line is nothing but the name, read over successive windows.
     */
    fun streetLine(maxChars: Int = RowChars.NTORQ_LINE_2, tick: Int = 0): String {
        val place = NavShortCodes.compress(NavShortCodes.fitStreet(street, maxChars))
        return RollingText.window(place, maxChars, tick)
    }
}
