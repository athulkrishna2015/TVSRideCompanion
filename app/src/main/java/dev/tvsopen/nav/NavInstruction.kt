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
 * Pictogram id -> (token, arrow) for the cluster text line. The full
 * table (every id in `Pictograms.ALL`, provider phrasings mapped onto
 * the same families) is documented in `docs/NAVIGATION.md` and pinned
 * by `ShortCodeCoverageTest`. Arrows always correspond to the token:
 * sharp doubles, slight singles, roundabouts share `<>` (the exit
 * number is in the token; exit-angle direction varies by country).
 * Deviation from the provider table: id 68 (180°) stays bare `RND`
 * because it is also the bare-roundabout id the resolver emits —
 * claiming "exit 4" for a plain "roundabout ahead" would mislead.
 */
private val PICTOGRAM_CODES: Map<Int, Pair<String, String>> = mapOf(
    PictogramId.TURN_LEFT to ("LFT" to "<-"),
    PictogramId.SHARP_LEFT to ("SHL" to "<<"),
    PictogramId.SLIGHT_LEFT to ("SLL" to "<"),
    PictogramId.TURN_RIGHT to ("RGT" to "->"),
    PictogramId.SHARP_RIGHT to ("SHR" to ">>"),
    PictogramId.SLIGHT_RIGHT to ("SLR" to ">"),
    PictogramId.U_TURN to ("UTN" to "^V"),
    PictogramId.U_TURN_LEGACY to ("UTN" to "^V"),
    PictogramId.CONTINUE_STRAIGHT to ("STR" to "^"),
    PictogramId.CONTINUE_STRAIGHT_21 to ("STR" to "^"),
    PictogramId.DESTINATION to ("DST" to ""),
    PictogramId.EXIT_HIGHWAY to ("EXT" to ""),
    PictogramId.EXIT_HIGHWAY_34 to ("EXT" to ""),
    PictogramId.ENTER_HIGHWAY to ("MRG" to "^"),
    PictogramId.ENTER_HIGHWAY_35 to ("MRG" to "^"),
    PictogramId.TAKE_NEXT_LEFT to ("NXL" to "<-"),
    PictogramId.TAKE_NEXT_RIGHT to ("NXR" to "->"),
    PictogramId.LEFT_AT_JUNCTION to ("JCL" to "<-"),
    PictogramId.RIGHT_AT_JUNCTION to ("JCR" to "->"),
    PictogramId.LEFT_AT_FORK to ("FKL" to "<"),
    PictogramId.RIGHT_AT_FORK to ("FKR" to ">"),
    PictogramId.SHARP_LEFT_AT_JUNCTION to ("SHL" to "<<"),
    PictogramId.SHARP_RIGHT_AT_JUNCTION to ("SHR" to ">>"),
    PictogramId.TAKE_LEFT_AT_JUNCTION to ("JCL" to "<-"),
    PictogramId.TAKE_RIGHT_AT_JUNCTION to ("JCR" to "->"),
    PictogramId.CONTINUE_LEFT to ("CVL" to "<-"),
    PictogramId.LEFT_AFTER_RIGHT_CURVE to ("CVL" to "<-"),
    PictogramId.CONTINUE_RIGHT to ("CVR" to "->"),
    PictogramId.RIGHT_AFTER_LEFT_CURVE to ("CVR" to "->"),
    PictogramId.TAKE_FERRY to ("FRY" to ""),
    PictogramId.LEAVE_FERRY to ("FEX" to ""),
    PictogramId.HEAD_NORTH to ("HDN" to "^"),
    PictogramId.HEAD_NORTHEAST to ("HDNE" to "^>"),
    PictogramId.HEAD_EAST to ("HDE" to ">"),
    PictogramId.HEAD_SOUTHEAST to ("HDSE" to "V>"),
    PictogramId.HEAD_SOUTH to ("HDS" to "V"),
    PictogramId.HEAD_SOUTHWEST to ("HDSW" to "<V"),
    PictogramId.HEAD_WEST to ("HDW" to "<"),
    PictogramId.HEAD_NORTHWEST to ("HDNW" to "<^"),
    PictogramId.ROUNDABOUT_EXIT_45 to ("RND1" to "<>"),
    PictogramId.ROUNDABOUT_EXIT_90 to ("RND2" to "<>"),
    PictogramId.ROUNDABOUT_EXIT_135 to ("RND3" to "<>"),
    PictogramId.ROUNDABOUT_EXIT_180 to ("RND" to "<>"),
    PictogramId.ROUNDABOUT_EXIT_225 to ("RND5" to "<>"),
    PictogramId.ROUNDABOUT_EXIT_270 to ("RND6" to "<>"),
    PictogramId.ROUNDABOUT_EXIT_315 to ("RND7" to "<>"),
)

private val TITLE_DIRECTION_OVERRIDES: List<Pair<Regex, Pair<String, String>>> = listOf(
    Regex("destination.*left|left.*destination", RegexOption.IGNORE_CASE) to ("DSL" to "<-"),
    Regex("destination.*right|right.*destination", RegexOption.IGNORE_CASE) to ("DSR" to "->"),
    Regex("merge.*left", RegexOption.IGNORE_CASE) to ("MGL" to "<^"),
    Regex("merge.*right", RegexOption.IGNORE_CASE) to ("MGR" to "^>"),
    Regex("exit\\s+on.*left", RegexOption.IGNORE_CASE) to ("EXL" to "<"),
    Regex("exit\\s+on.*right", RegexOption.IGNORE_CASE) to ("EXR" to ">"),
    Regex("^(?!.*(?:left|right)).*\\bfork\\b", RegexOption.IGNORE_CASE) to ("FRK" to "^"),
    Regex("lane.*left|left.*lane", RegexOption.IGNORE_CASE) to ("LNL" to "<"),
    Regex("lane.*right|right.*lane", RegexOption.IGNORE_CASE) to ("LNR" to ">"),
    Regex("lane.*(?:center|centre|middle)|(?:center|centre|middle).*lane", RegexOption.IGNORE_CASE) to
        ("LNC" to "^"),
)

private val DEPARTURE_TITLE = Regex("\\b(?:start(?:ing)?|depart|head\\s+out)\\b", RegexOption.IGNORE_CASE)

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
     * `STR^ 800M`, `LFT<- NOW` inside 50 m; `DST NOW` at the destination.
     * Rebuilt from the live distance on every send, so it needs no
     * rolling window and the tail is never clipped: the longest braced
     * form fits the 12-character line by construction (`LFT<- 1200M`).
     * Distances are plain metres below 10 km — a decimal point would be
     * folded to a space by the wire sanitiser (`1.2K` → `1 2K`).
     *
     * The (token, arrow) pair comes from [directionCode] — the pictogram
     * table in `docs/NAVIGATION.md`, with title-tier overrides for the
     * splits the pictogram set cannot express. Sharp turns double the
     * arrow (`SHL<<`), slight turns single it (`SLL<`); it always
     * corresponds to the action word beside it, never a generic glyph.
     *
     * The cluster firmware already renders the distance-to-turn integer
     * above this line from the control frame (seen on the console,
     * 2026-12-16); the text line carries the same countdown in words so
     * the instruction reads as one phrase at a glance. This line is only
     * sent inside 1 km of the turn (see `NavTick`); beyond that the
     * street name owns the line and scrolls.
     */
    fun countdownLine(maxChars: Int = RowChars.NTORQ): String {
        val (token, arrow) = directionCode()
        val d = distanceMeters
        val core = token + arrow
        val text = when {
            // -1 is NavParsing's "unknown distance" sentinel; the bridge
            // waits for a real distance, but never invent one here either.
            d < 0 -> token
            d < NOW_DISTANCE_M -> "$core NOW"
            else -> "$core ${countdownDistance(d)}"
        }
        // Widest braced form ("HDNE^> 1200M"-class) can still overrun a
        // narrow row: the token+arrow core must survive, so the distance
        // gives way before truncating the core.
        if (text.length <= maxChars) return text
        val coreOnly = if (d in 0 until NOW_DISTANCE_M) "$core NOW" else core
        return if (coreOnly.length <= maxChars) coreOnly else coreOnly.take(maxChars)
    }

    /**
     * The (token, arrow) pair for this manoeuvre. Title-tier overrides
     * first (merge/exit/destination sides, bare fork, lane use — the
     * pictogram set has no ids for those splits), then the pictogram
     * table ([PICTOGRAM_CODES]), then the title words. A resolved
     * straight whose title is a departure ("Starting navigation…")
     * reads as DEP^ instead of STR^.
     */
    fun directionCode(): Pair<String, String> {
        val fromTitle = titleDirectionCode()
        val coded = pictogram?.let { PICTOGRAM_CODES[it] }
        val isDeparture = DEPARTURE_TITLE.containsMatchIn(title)
        return when {
            fromTitle != null -> fromTitle
            coded?.first == "STR" && isDeparture -> "DEP" to "^"
            coded != null -> coded
            else -> titleAction() to NavShortCodes.asciiArrow(pictogram)
        }
    }

    /** Short action word (`LFT`, `RGT`, `UTN`, `RND2`, `STR`, `DST`). */
    fun actionToken(): String = directionCode().first

    /**
     * Splits the TVS pictogram set cannot express, from the title words:
     * which side a merge/exit/destination is on, a fork with no side,
     * and lane-use instructions. Each rule is a top-level regex matched in
     * order so the check stays table-driven instead of a long branch chain.
     */
    private fun titleDirectionCode(): Pair<String, String>? {
        val t = title
        return TITLE_DIRECTION_OVERRIDES.firstOrNull { (re, _) -> re.containsMatchIn(t) }?.second
    }

    private fun titleAction(): String {
        val token = NavShortCodes.compress(title).split(' ').firstOrNull().orEmpty()
            .filter { it.isLetterOrDigit() || it == '-' }
            .uppercase()
        return when (token) {
            "CONTINUE", "STRAIGHT", "HEAD" -> "STR"
            "ARRIVE", "ARRIVED", "ARRIVAL", "DESTINATION", "DEST" -> "DST"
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
