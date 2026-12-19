// User-configurable link cadences: the reference values worth knowing
// (defaults and the official app's cadence) and the sane bounds a stored
// value is clamped into. The settings screen is free-form numeric entry.
//
// Pure JVM on purpose (no Android types): the clamp and preset rules are
// pinned by CadencePolicyTest, and RidePrefs/RideService just apply them.

package dev.tvsopen.prefs

/**
 * Frame cadences the rider can pick in More → Connection.
 *
 * The nav tick drives both the navigation control frame and, on the
 * one-row path, how fast the rolling street window advances (one
 * character per tick). 80 ms is the official app's flood cadence —
 * offered for fidelity experiments, not the default: the cluster has
 * accepted 750–1500 ms on hardware (live rides, 2026-12), and a flood
 * mostly buys stack-busy drops and battery drain.
 */
object CadencePolicy {

    /** Default nav tick: street window scrolls ~1 char per tick. */
    const val DEFAULT_NAV_MS = 750L

    /** Default keepalive period, as originally proven on hardware. */
    const val DEFAULT_KEEPALIVE_MS = 2000L

    /** Default caller-row repeat period: the TVS Connect capture cadence. */
    const val DEFAULT_CALL_REPEAT_MS = 80L

    /** Nav tick presets offered in settings, slowest first. */
    val NAV_PRESETS_MS: List<Long> = listOf(1500L, 750L, 375L, 80L)

    /** Keepalive presets offered in settings, fastest first. */
    val KEEPALIVE_PRESETS_MS: List<Long> = listOf(1000L, 2000L, 5000L)

    /** Caller-repeat presets offered in settings, fastest (official) first. */
    val CALL_REPEAT_PRESETS_MS: List<Long> = listOf(80L, 160L, 320L)

    /** Fastest sane nav tick (the official flood cadence). */
    const val MIN_NAV_MS = 80L

    /** Slowest sane nav tick. */
    const val MAX_NAV_MS = 5000L

    /** Fastest sane keepalive period. */
    const val MIN_KEEPALIVE_MS = 500L

    /** Slowest sane keepalive period. */
    const val MAX_KEEPALIVE_MS = 15_000L

    /** Fastest sane caller-repeat period. */
    const val MIN_CALL_REPEAT_MS = 50L

    /** Slowest sane caller-repeat period. */
    const val MAX_CALL_REPEAT_MS = 1000L

    /** Clamp a stored nav tick into the range the loops can run sanely. */
    fun clampNavMs(ms: Long): Long = ms.coerceIn(MIN_NAV_MS, MAX_NAV_MS)

    /** Clamp a stored keepalive period into the range the loops can run sanely. */
    fun clampKeepaliveMs(ms: Long): Long = ms.coerceIn(MIN_KEEPALIVE_MS, MAX_KEEPALIVE_MS)

    /** Clamp a stored caller-repeat period into the range the loop can run sanely. */
    fun clampCallRepeatMs(ms: Long): Long = ms.coerceIn(MIN_CALL_REPEAT_MS, MAX_CALL_REPEAT_MS)

    /**
     * Parse a rider-typed custom cadence. Null when the text is not a plain
     * number; the result is unclamped — callers pass it through the clamp
     * for their setting so the saved value is always in range.
     */
    fun parseMsInput(text: String): Long? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_INPUT_DIGITS) return null
        return trimmed.toLongOrNull()
    }

    /** Longest custom entry accepted before clamping (15000 needs five). */
    const val MAX_INPUT_DIGITS = 6
}
