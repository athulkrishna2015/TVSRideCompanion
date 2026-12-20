// The bridge: one nav instruction in, cluster frames out.
//
// This is the piece that makes the app provider-agnostic and account-free.
// Nothing here talks to TVS or to a maps SDK.

package dev.tvsopen.nav

import dev.tvsopen.log.Log
import dev.tvsopen.protocol.DashState
import dev.tvsopen.protocol.FrameWriter
import dev.tvsopen.protocol.OutboundId
import dev.tvsopen.protocol.ProtocolDriver
import dev.tvsopen.protocol.VehicleModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the cluster is currently showing, for the UI and for diagnostics. */
data class HudState(
    val active: Boolean = false,
    val instruction: NavInstruction? = null,
    val framesSent: Int = 0,
    val lastError: String? = null,
    /** Which navigation data id is in use — 0x4E or 0x49, or null if disabled. */
    val navigationDataId: Int? = null,
)

/**
 * Forwards navigation to the cluster.
 *
 * ## Cadence
 *
 * The cluster treats the navigation control frame as a *liveness* signal, not
 * a one-shot: stopping mid-route makes the HUD close. The official app
 * re-sends control+text at ~80 ms intervals while navigating (captured
 * 2026-12-16, write-response-bound); ours runs at [controlIntervalMs],
 * which the hardware has accepted since the first live rides and which
 * keeps the stack out of the busy-drop regime the official flood invites.
 *
 * ## Text cycling
 *
 * The cluster firmware renders the distance-to-turn integer itself on line 1
 * next to the arrow (live console capture, 2026-12-16). Only one line of
 * free text remains — 12 characters on the Ntorq, 17 on the Jupiter — so
 * that line carries the countdown phrase inside 1 km of the turn and the
 * rolling street name beyond it ([planNavTick] decides per tick), instead
 * of both competing at once. The street window advances on every street
 * send at the control cadence, so a long place name scrolls at roughly
 * a character per 0.75 s (rider-requested doubling, 2026-12-19; the
 * 1.5 s cadence still let a long name read as clipped, and the 6 s the
 * old phrase/street alternation gave it never arrived before the turn).
 */
// Three of the seven parameters are loop intervals with production defaults,
// there only so a test can run the loops without real time.
@Suppress("LongParameterList")
class NavigationBridge(
    private val ble: FrameWriter,
    private val scope: CoroutineScope,
    private val driver: ProtocolDriver,
    /** 0x4E or 0x49; whichever the cluster accepts. Default 0x4E. */
    val navigationDataId: Int = OutboundId.NAVIGATION_CONTROL,
    // The three intervals are parameters so a test can run the loops without
    // waiting on the protocol's real cadence. Production passes none of them:
    // the defaults are the values on the wire and must not change.
    val controlIntervalMs: Long = 750,
    // One-row text cadence. Production was 3000 ms when the one line
    // alternated phrase/street; the street window now owns its ticks
    // outright beyond 1 km, so the text cadence matches the control
    // cadence and the rolling window advances every 0.75 s.
    val textSwapIntervalMs: Long = 750,
    val pingIntervalMs: Long = 2000,
) {

    private val _hud = MutableStateFlow(HudState())
    val hud: StateFlow<HudState> = _hud.asStateFlow()

    private var controlJob: Job? = null
    private var pingJob: Job? = null

    /**
     * Line 1 width on this cluster. The Ntorq has 10 chars on line 1 and
     * 12 on line 2; this property is retained for the legacy one-line path.
     */
    var textRowChars: Int = RowChars.NTORQ

    /** Ntorq second-line width, which is where the street/distance row goes. */
    var secondTextRowChars: Int = RowChars.NTORQ_LINE_2

    /**
     * Primary free-text line width. Line 1 is firmware-rendered (distance
     * + pictogram from the control frame), so the app's text line is the
     * 12-character line 2 on the Ntorq.
     */
    var firstTextRowChars: Int = RowChars.NTORQ_LINE_2

    init {
        // Row widths are a property of the cluster, not the protocol. The
        // Jupiter rows take the full 17 characters; leaving the Ntorq
        // defaults in place truncated every Jupiter line to 10/12.
        val rows = rowCharsFor(driver.model)
        firstTextRowChars = rows.first
        secondTextRowChars = rows.second
    }

    // Written by setFindMyScooter (service thread), read by the ping loop.
    @Volatile
    private var findMy = false

    // The nav loop's carried state (see NavTickState) lives in loop locals
    // inside startNavigation: single-threaded by construction, and a fresh
    // start re-initialises it instead of needing a reset path here.

    /**
     * Start the keepalive. The cluster drops the link if the presence packet
     * stops, so this runs for the whole session, ride or not.
     */
    // The broad catch is the point: any failure in one ping (dash state,
    // build, or write) must not end the loop that carries the cluster clock.
    @Suppress("TooGenericExceptionCaught")
    fun startKeepalive(dash: () -> DashState) {
        if (pingJob?.isActive == true) return
        pingJob = scope.launch {
            while (isActive) {
                try {
                    keepaliveFrame(driver, dash(), findMy)?.let { ble.write(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A dead keepalive loop freezes the cluster clock at the
                    // last ping sent: telemetry still flows inbound and the
                    // app still reads Connected, so nothing looks broken
                    // (rider-reported 2026-12-19: dash time a full ride
                    // behind). One failed write must never end this loop.
                    Log.w(TAG, "keepalive ping failed: ${e.message}")
                }
                delay(pingIntervalMs)
            }
        }
    }

    fun stopKeepalive() {
        pingJob?.cancel()
        pingJob = null
    }

    /** Flash the indicators and beep. Toggled into the keepalive packet. */
    fun setFindMyScooter(enabled: Boolean) {
        findMy = enabled
        Log.i(TAG, "find-my-scooter -> $enabled")
    }

    /** Begin mirroring navigation. No-op when the driver has no nav support. */
    fun startNavigation() {
        if (!driver.capabilities.navigationHud) {
            Log.w(TAG, "${driver.model.displayName} nav not enabled for this driver")
            return
        }
        if (controlJob?.isActive == true) return
        // The control frame is a liveness signal the cluster expects at
        // least every 1.5 s; production ticks at 0.75 s so the street
        // window scrolls twice as fast. The two-row path holds the
        // control cadence; the one-row path holds the text cadence.
        var lastTwoRows = false
        // True while the cluster may still be showing a step we sent, so the
        // end-of-route frames go out once when the instruction clears.
        var showing = false

        controlJob = scope.launch {
            var maneuverTick = 0
            var streetTick = 0
            var lastManeuverKey: String? = null
            var lastStreetKey: String? = null
            var lastPictogramName: String? = null
            _hud.update { it.copy(active = true, navigationDataId = navigationDataId) }
            while (isActive) {
                // What to send is decided in planNavTick; this loop owns the
                // writes, their order, and what a failed write leaves behind.
                val step = _hud.value.instruction
                // The end-of-route frames go out once, when the instruction
                // clears after a step was shown.
                if (step == null && showing) {
                    showing = false
                    driver.buildNavEnd().forEach { ble.write(it) }
                }
                if (step != null && step.distanceMeters >= 0) showing = true
                val tick = planNavTick(
                    step = step,
                    state = NavTickState(
                        maneuverTick = maneuverTick,
                        streetTick = streetTick,
                        lastManeuverKey = lastManeuverKey,
                        lastStreetKey = lastStreetKey,
                        lastPictogramName = lastPictogramName,
                    ),
                    driver = driver,
                    firstRowChars = firstTextRowChars,
                    secondRowChars = secondTextRowChars,
                )
                when (tick) {
                    NavTick.Idle -> Unit
                    NavTick.AwaitingDistance -> {
                        delay(controlIntervalMs)
                        continue
                    }
                    is NavTick.Send -> {
                        // A changed maneuver or street restarts its window.
                        lastManeuverKey = tick.state.lastManeuverKey
                        maneuverTick = tick.state.maneuverTick
                        lastStreetKey = tick.state.lastStreetKey
                        streetTick = tick.state.streetTick

                        tick.control?.let { frame ->
                            if (sendWithRetry(frame)) {
                                _hud.update { it.copy(framesSent = it.framesSent + 1, lastError = null) }
                            } else {
                                _hud.update { it.copy(lastError = "nav frame not written") }
                            }
                        }

                        tick.pictogram?.let { frame ->
                            // Only poison the sent-name cache on success: a
                            // failed write (brief disconnect) must retry on
                            // the next tick, not stick on the previous glyph
                            // for the whole leg.
                            if (ble.write(frame)) {
                                lastPictogramName = tick.pictogramName
                                Log.i(TAG, "pictogram -> ${tick.pictogramName}")
                            } else {
                                _hud.update { it.copy(lastError = "pictogram frame not written") }
                            }
                        }

                        if (tick.twoRows) {
                            val sentManeuver = tick.primaryText?.let { ble.write(it) } == true
                            val sentMetricsFrame = tick.secondaryText?.let { ble.write(it) } == true
                            // Advance a line's rolling window only when its frame
                            // actually went out; a dropped write must not skip a
                            // window on the cluster.
                            if (sentManeuver) maneuverTick++
                            if (sentMetricsFrame) streetTick++
                            if (!sentManeuver || !sentMetricsFrame) {
                                _hud.update { it.copy(lastError = "nav text frame not written") }
                            }
                        } else {
                            val sent = tick.primaryText?.let { ble.write(it) } == true
                            if (sent) {
                                // Advance the window whose line went out: the
                                // street window moves on every street send, so
                                // past 1 km a long place name scrolls each tick
                                // instead of every other one.
                                if (tick.primaryIsStreet) streetTick++ else maneuverTick++
                            } else {
                                _hud.update { it.copy(lastError = "nav text frame not written") }
                            }
                        }
                        lastTwoRows = tick.twoRows
                    }
                }
                delay(if (lastTwoRows) controlIntervalMs else textSwapIntervalMs)
            }
        }
    }

    /** One retry for a transient GATT write failure; keepalive/pings do not
     *  need it, but losing a nav control frame blanks the HUD until the next
     *  0.75 s tick. */
    private suspend fun sendWithRetry(bytes: ByteArray?): Boolean {
        if (bytes == null) return false
        if (ble.write(bytes)) return true
        delay(80)
        return ble.write(bytes)
    }

    /**
     * Stop the loop. [sendEndFrames] (explicit rider stop only — the link
     * is still up) also sends the driver's end-of-route frames so the
     * cluster clears its nav screen at once instead of holding the last
     * step; on disconnect it stays false because writes would go nowhere.
     */
    fun stopNavigation(sendEndFrames: Boolean = false) {
        val wasActive = controlJob?.isActive == true
        controlJob?.cancel()
        controlJob = null
        _hud.value = HudState(active = false)
        if (sendEndFrames && wasActive) {
            scope.launch {
                driver.buildNavEnd().forEach { ble.write(it) }
            }
        }
    }

    fun onInstruction(step: NavInstruction?) {
        _hud.update { it.copy(instruction = step) }
    }

    companion object {
        private const val TAG = "NavBridge"

        /**
         * Row widths (primary text, secondary text) per cluster family.
         * The Ntorq's line 1 is firmware-rendered distance, so both app
         * text channels target the one 12-character free-text line.
         */
        internal fun rowCharsFor(model: VehicleModel): Pair<Int, Int> =
            if (model == VehicleModel.JUPITER_110 || model == VehicleModel.JUPITER_125) {
                RowChars.JUPITER to RowChars.JUPITER
            } else {
                RowChars.NTORQ_LINE_2 to RowChars.NTORQ_LINE_2
            }
    }
}
