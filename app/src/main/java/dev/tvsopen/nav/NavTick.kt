// One tick of the navigation loop, as a decision with no side effects.
//
// NavigationBridge used to build and write its frames inline inside the
// coroutine loop, which made "what goes on the wire for this instruction"
// answerable only by connecting a cluster. Everything that decides the bytes
// now lives here: instruction + driver + carried state in, frames out. The
// bridge keeps the parts that need a link: the writes, their order, the retry,
// the delays, and what a failed write does to the carried state.

package dev.tvsopen.nav

import dev.tvsopen.protocol.DashState
import dev.tvsopen.protocol.NavStep
import dev.tvsopen.protocol.Pictograms
import dev.tvsopen.protocol.ProtocolDriver

/**
 * What the loop carries from one tick to the next.
 *
 * Rolling offset for overflowing text. Advances once per send so a line
 * wider than the row scrolls instead of clipping its tail. Reset whenever
 * the instruction changes so a new turn starts at its head, not mid-scroll.
 * Two independent windows: Maps reposts the same turn every second with
 * a smaller distance, so one shared key reset scrolling on every update
 * and the tail of a long street name was never shown.
 */
internal data class NavTickState(
    val maneuverTick: Int = 0,
    val streetTick: Int = 0,
    val lastManeuverKey: String? = null,
    val lastStreetKey: String? = null,
    /** Label of the last pictogram frame that was actually written. */
    val lastPictogramName: String? = null,
)

private val NUMBER_RUN = Regex("\\d[\\d.,]*")
private val SPACE_RUN = Regex("\\s+")

/**
 * The countdown phrase ("LFT<- 500M") owns the text line only inside this
 * distance to the turn. At or beyond it the street name takes the line and
 * scrolls: the firmware line already shows the distance integer beside the
 * pictogram, so repeating a kilometre-plus countdown in words adds nothing
 * (rider-reported 2026-12-17: "only say in 500m turn left like that for
 * less than 1000m", after a photo showing "IN 1035M RGT" dominating the
 * line while the street name was clipped behind it).
 */
private const val IN_PHRASE_MAX_M = 1000

/**
 * Identity of one rolling line, stable across provider reposts of the
 * same instruction. Providers embed fresh numbers in the strings
 * themselves (Maps titles carry the countdown distance; street fields
 * carry ETA/clock suffixes), so keying on the raw text reset the
 * window every tick and long names froze at the head window, cut off
 * on the cluster (field-reported 2026-12-15: calls/messages scrolled,
 * navigation did not). Collapsing every number run keeps the key on
 * the words, which is what actually changes between instructions.
 * Display text is untouched — this only feeds the reset decision.
 */
private fun stableLineKey(text: String): String =
    NUMBER_RUN.replace(text, "#").replace(SPACE_RUN, " ").trim()

/** What one tick of the navigation loop should do. */
internal sealed interface NavTick {

    /** No instruction is set. Nothing is sent. */
    object Idle : NavTick

    /**
     * "Starting navigation…" carries no distance. The control frame has no
     * "unknown" value, so sending one would invent 0m on the cluster. Nothing
     * is sent; the loop waits one control interval for a real step.
     */
    object AwaitingDistance : NavTick

    /**
     * The frames for this tick, in the order the loop writes them:
     * [control], [pictogram], [primaryText], [secondaryText]. A null frame is
     * not written.
     */
    @Suppress("LongParameterList") // one documented field per frame the loop writes
    class Send(
        /**
         * The carried state with this tick's key resets applied. The tick
         * counters and [NavTickState.lastPictogramName] still have to be
         * advanced by the loop, because that depends on which writes succeed.
         */
        val state: NavTickState,
        /** Both text rows go out together; otherwise one row alternates. */
        val twoRows: Boolean,
        /** `0x5A 0x4E`, with the row count set from [twoRows]. */
        val control: ByteArray?,
        val pictogramName: String,
        /** Null when the glyph is unchanged or the driver has no such channel. */
        val pictogram: ByteArray?,
        /**
         * `0x5B 0x4F`, the one free-text line: the countdown phrase, or
         * (at/over [IN_PHRASE_MAX_M] metres, one-row only) the rolling
         * street window. Which line went out decides which rolling
         * counter the loop advances, so the street window moves on
         * every street send instead of every other tick.
         */
        val primaryText: ByteArray?,
        /** `0x5B 0x50`, the street line. Only built when [twoRows]. */
        val secondaryText: ByteArray?,
        /** One-row only: the primary line carried the street, not the phrase. */
        val primaryIsStreet: Boolean = false,
    ) : NavTick
}

/**
 * Decide one tick.
 *
 * Which line the one free-text row carries is decided here from the live
 * distance: inside [IN_PHRASE_MAX_M] the countdown phrase, at/over it the
 * rolling street window. (This used to alternate by a loop-owned flip flag,
 * which put the street on half the slots at every distance — including
 * metres from the turn — and advanced the street window once per two
 * ticks, so a long place name scrolled at 1 char per 6 s and read as
 * clipped on the cluster.)
 */
// Every input is a parameter on purpose: the planner is pure, so a test can
// state the whole situation of one tick without a link or a loop.
@Suppress("LongParameterList")
internal fun planNavTick(
    step: NavInstruction?,
    state: NavTickState,
    driver: ProtocolDriver,
    firstRowChars: Int,
    secondRowChars: Int,
): NavTick = when {
    step == null -> NavTick.Idle
    step.distanceMeters < 0 -> NavTick.AwaitingDistance
    else -> planSend(step, state, driver, firstRowChars, secondRowChars)
}

@Suppress("LongParameterList") // the same inputs as planNavTick, minus the early cases
private fun planSend(
    step: NavInstruction,
    state: NavTickState,
    driver: ProtocolDriver,
    firstRowChars: Int,
    secondRowChars: Int,
): NavTick.Send {
    var maneuverTick = state.maneuverTick
    var streetTick = state.streetTick
    var lastManeuverKey = state.lastManeuverKey
    var lastStreetKey = state.lastStreetKey

    val maneuverKey = "${stableLineKey(step.title)}|${step.pictogram}"
    if (maneuverKey != lastManeuverKey) {
        lastManeuverKey = maneuverKey
        maneuverTick = 0
    }
    // ETA/distance live in the sub-text or metrics and change
    // constantly; key the street window on the place itself.
    val streetBase = step.street.substringBefore("ETA ").trim()
    val streetKey = "${stableLineKey(streetBase)}|${step.provider}"
    if (streetKey != lastStreetKey) {
        lastStreetKey = streetKey
        streetTick = 0
    }
    val nav = step.toNavStep()
    // What the cluster actually shows (live console capture, 2026-12-16):
    // line 1 is firmware-rendered from the control frame — the distance
    // to the turn next to the pictogram glyph — and only ONE line of free
    // text remains, the 12-character line 2 fed by `0x5B 0x4F`. The second
    // channel `0x5B 0x50` was never observed rendering on the Ntorq 125
    // Race; it is still sent for clusters that do render it. So the
    // primary text must carry a complete instruction on its own: the
    // official-style countdown phrase ("LFT<- 200M" … "LFT<- NOW"), rebuilt
    // from the live distance each tick.
    //
    // Place names share that one line only while the turn is far away:
    // at/over [IN_PHRASE_MAX_M] the primary alternates phrase / street
    // window (two rows) or carries the street outright (one row), so a
    // long name scrolls into view across successive sends instead of
    // being clipped behind an arrow and an ETA suffix. Inside that
    // distance the phrase always wins — it is the half the rider acts on,
    // and the firmware distance integer beside it covers the far field.
    val phrase = step.countdownLine(firstRowChars)
    val street = step.streetLine(secondRowChars, streetTick)
    val twoRows = driver.buildNavTextSecondary(nav.copy(streetName = phrase)) != null &&
        phrase.isNotBlank() && street.isNotBlank()

    val control = nav.copy(rows = if (twoRows) 2 else 1)

    // Jupiter carries the arrow on its own channel: a
    // pictogram-by-name frame (0x5B 0x50, 21 bytes). Drivers
    // without that channel return null here and keep using
    // the pictogram byte in the control frame, as the Ntorq
    // does. Send only on change; the cluster holds the glyph.
    val pictogramName = Pictograms.label(nav.pictogram)
    val pictogram = if (pictogramName != state.lastPictogramName) {
        driver.buildPictogram(pictogramName)
    } else {
        null
    }

    val primaryText: ByteArray?
    val secondaryText: ByteArray?
    var primaryIsStreet = false
    if (twoRows) {
        // Two ticks of phrase, two of street, while far from the turn.
        // maneuverTick advances once per sent primary frame; a reset
        // (new instruction) restarts on the phrase, which is what a new
        // turn should lead with.
        val streetSlot = step.distanceMeters >= IN_PHRASE_MAX_M &&
            (maneuverTick / 2) % 2 == 1
        val primaryLine = if (streetSlot) street else phrase
        primaryText = driver.buildNavText(nav.copy(streetName = primaryLine))
        secondaryText = driver.buildNavTextSecondary(nav.copy(streetName = street))
    } else {
        // One row (production Ntorq): at/over the phrase limit the street
        // window owns the line and advances every tick; a blank street
        // falls back to the phrase rather than blanking the cluster.
        primaryIsStreet = step.distanceMeters >= IN_PHRASE_MAX_M && street.isNotBlank()
        val line = if (primaryIsStreet) street else phrase
        primaryText = driver.buildNavText(nav.copy(streetName = line))
        secondaryText = null
    }

    return NavTick.Send(
        state = state.copy(
            maneuverTick = maneuverTick,
            streetTick = streetTick,
            lastManeuverKey = lastManeuverKey,
            lastStreetKey = lastStreetKey,
        ),
        twoRows = twoRows,
        control = driver.buildNavControl(control),
        pictogramName = pictogramName,
        pictogram = pictogram,
        primaryText = primaryText,
        secondaryText = secondaryText,
        primaryIsStreet = primaryIsStreet,
    )
}

/**
 * The keepalive frame for one ping: the phone-side dash state with the
 * find-my-scooter flag toggled in.
 */
internal fun keepaliveFrame(driver: ProtocolDriver, dash: DashState, findMy: Boolean): ByteArray? =
    driver.buildPing(dash.copy(findMyScooter = findMy))

private fun NavInstruction.toNavStep() = NavStep(
    distanceToTurnMeters = distanceMeters.coerceIn(0, 0xFFFF),
    etaMinutes = etaMinutes,
    // 0 reuses the distance-to-turn in the builder; a provider that knows
    // the trip total (in-app engine) sends it, like the official app.
    remainingDistanceMeters = remainingMeters.coerceAtLeast(0),
    // Tier 2 of the pictogram resolver: when the provider gives no usable
    // icon and the words do not resolve, send straight-ahead. Named, not a
    // bare 7, so the value stays checkable against the table above.
    pictogram = pictogram ?: Pictograms.STRAIGHT,
    streetName = street,
)
