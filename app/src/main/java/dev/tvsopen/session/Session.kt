// Single source of truth for the UI.
//
// The Compose screens must not reach into the BLE service directly: a GATT
// callback has no business knowing a ViewModel exists. Everything the UI shows
// is published here as StateFlow, and the service pushes into it.

package dev.tvsopen.session

import android.content.Context
import dev.tvsopen.prefs.RidePrefs
import dev.tvsopen.protocol.DecodedFrame
import dev.tvsopen.protocol.DriverRegistry
import dev.tvsopen.protocol.Field
import dev.tvsopen.protocol.MusicInfo
import dev.tvsopen.protocol.NtorqFrames
import dev.tvsopen.protocol.VehicleModel
import dev.tvsopen.transport.ConnectionState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/**
 * Live telemetry, derived from decoded inbound frames.
 *
 * `avgEconomyKmpl` and `distanceToEmptyKm` are decoded but deliberately not
 * surfaced on the dashboard: TVS's Ntorq 125 manual lists every display
 * element the cluster has, and neither range nor fuel economy is one of them.
 * They are phone-app or cloud figures, and this app has no cloud.
 */
data class Telemetry(
    val speedKmh: Int? = null,            // SM1 idx 2
    val odometerKm: Double? = null,       // SM1 idx 3..5, /10
    val fuelBars: Int? = null,            // SM1 idx 6, low nibble
    val averageSpeedKmh: Int? = null,     // SM1 idx 7
    val tripStatus: Int? = null,          // SM1 idx 8
    val topSpeedKmh: Int? = null,         // SM1 idx 9
    val throttlePercent: Int? = null,     // SM1 idx 10, /2
    val timeTo60Sec: Double? = null,      // SM1 idx 13, /10
    /** Fastest valid 0-60 run seen, kept by the phone (see reduce). */
    val bestRun60Sec: Double? = null,
    val tripFMeters: Int? = null,         // SM1 idx 14..16, /10
    val engineRpm: Int? = null,           // SM1 idx 17..18
    val serviceDue: Boolean? = null,      // SM2 idx 4
    /** MIL / check-engine lamp, from 0x11 diagnostics byte bit 2. */
    val milOn: Boolean? = null,
    /** Blink-code count from 0x11 byte 8 when the MIL is reporting a fault. */
    val milBlinkCode: Int? = null,
    val softwareVersion: String? = null,  // SM2 idx 7
    val avgEconomyKmpl: Int? = null,      // SM3 idx 8
    val instantEconomyKmpl: Int? = null,  // SM3 idx 9
    val distanceToEmptyKm: Int? = null,   // SM3 idx 11..12
    val engineTempC: Int? = null,         // SM4 idx 8
    val batteryVoltage: Int? = null,      // SM4 idx 11
    val lastFrameAt: Long = 0L,
    /**
     * Odometer reading when this link was established.
     *
     * The official app shows "Connected Distance" on its Vehicle Overview, but
     * that is computed server-side from ride records. We have no cloud, so this
     * is the same number done locally: odometer now minus odometer at connect.
     */
    val odometerAtConnectKm: Double? = null,
    val rawFuelLevel: Int? = null,
    val gearPosition: Int? = null,
    val tripAKm: Double? = null,
    val tripBKm: Double? = null,
    val batteryPercent: Int? = null,
    val ignitionOn: Boolean? = null,
) {
    /**
     * Distance travelled on this connection, or null when it cannot be known —
     * either no odometer yet, or the bike appears to have gone backwards
     * (a reset or a cluster swap), which must not report as a negative ride.
     */
    fun connectedDistanceKm(): Double? {
        val start = odometerAtConnectKm ?: return null
        val now = odometerKm ?: return null
        val d = now - start
        return if (d >= 0) d else null
    }

    /** No frames for this long means the link is stale, not merely idle. */
    fun isFresh(now: Long = System.currentTimeMillis()): Boolean =
        lastFrameAt > 0 && now - lastFrameAt < STALE_AFTER_MS

    companion object {
        const val STALE_AFTER_MS = 10_000L

        /** Run times outside this range are noise or a timed-out attempt (15.0). */
        const val MIN_RUN_60_SEC = 2.0
        const val MAX_RUN_60_SEC = 14.9

        /** Bars in the Ntorq 125 cluster's fuel gauge. TVS manual, section 1c. */
        const val FUEL_BAR_MAX = 6
    }
}

/**
 * Fold one decoded frame into a telemetry snapshot. Pure: no global state, no
 * clock, no Android types, so it is safe inside `MutableStateFlow.update`
 * (which may re-run it) and testable against literal frames.
 *
 * Only fields the frame actually carries are overwritten, so a slow frame
 * (say `0x19`, once a second) does not blank values that arrived with the
 * fast `0x10` stream. The one exception is [Telemetry.fuelBars], which a
 * `0x10` frame always replaces - see the comment at its assignment.
 *
 * [fuelLowNibble] is the connected driver's `Capabilities.fuelLowNibble`;
 * [nowMillis] becomes [Telemetry.lastFrameAt] for every frame, known or not.
 */
internal fun Telemetry.reduce(
    frame: DecodedFrame,
    fuelLowNibble: Boolean,
    nowMillis: Long,
): Telemetry {
    val cur = this
    val now = nowMillis

    // Raw integer divided once, here, into a Double — never an Int, so a
    // 7.3 s 0-60 run does not become 7, and a 3098.0 km odometer does not
    // become 3098 and then 309. (It did both of those before the driver
    // stopped pre-scaling in decode.)
    fun scaled(name: Field, div: Double): Double? =
        frame.field(name)?.let { it / div }

    return when (frame.dataId) {
        0x10 -> cur.copy(
            speedKmh = frame.field(Field.SPEED)?.toInt() ?: cur.speedKmh,
            odometerKm = scaled(Field.ODOMETER, 10.0) ?: cur.odometerKm,
            // Baseline for "this connection", from the first frame that
            // carries an odometer — see onConnection, which clears it.
            odometerAtConnectKm = cur.odometerAtConnectKm
                ?: scaled(Field.ODOMETER, 10.0),
            // Fuel is the low nibble of index 6 — that is exactly what the
            // official app does (NtorqSpeedOMeter1.getFuelLevel takes the last
            // hex character), and this app matches it. The decode is right;
            // the bar interpretation is not.
            //
            // The cluster's own gauge has SIX bars per TVS's manual, and the
            // raw value transmitted while the dash was photographed reading
            // FUEL EMPTY was 7. A six-bar gauge cannot represent 7, so 7 is
            // not a bar count. Clamping it to 6 — what this used to do —
            // displayed a FULL tank on an empty one.
            //
            // So an out-of-range value is dropped rather than clamped, and
            // the gauge says so. A genuine 0..6 still renders normally.
            // Note the absence of `?: cur.fuelBars`: a rejected reading has
            // to clear the previous one, not leave a stale level on screen.
            fuelBars = frame.field(Field.FUEL_LEVEL)?.toInt()
                ?.let { if (fuelLowNibble) it and 0x0F else it }
                ?.takeIf { it in 0..Telemetry.FUEL_BAR_MAX },
            rawFuelLevel = frame.field(Field.RAW_FUEL_LEVEL)?.toInt(),
            averageSpeedKmh = frame.field(Field.AVERAGE_SPEED)?.toInt() ?: cur.averageSpeedKmh,
            // Byte 8 is TRIP_STATUS on Ntorq layouts and ECONOMY_STATUS on
            // Jupiter's PRIMARY layout; same eco/power byte, two names.
            tripStatus = (frame.field(Field.TRIP_STATUS)
                ?: frame.field(Field.ECONOMY_STATUS))?.toInt() ?: cur.tripStatus,
            // A carried 0 means the cluster does not offer the field (the
            // 150 SX sends top-speed byte 9 as 0 at any speed, issue #43),
            // not a 0 km/h top speed: keep the last reading, or null.
            topSpeedKmh = frame.field(Field.TOP_SPEED)?.toInt()
                ?.takeIf { it > 0 } ?: cur.topSpeedKmh,
            throttlePercent = scaled(Field.THROTTLE_POSITION, 2.0)?.toInt()
                ?: cur.throttlePercent,
            timeTo60Sec = scaled(Field.TIME_60KMPH, 10.0)
                ?: cur.timeTo60Sec,
            // On the 150 hybrid console byte 13 is the latest 0-60 run
            // (10.3, 7.5 s seen at ~60 km/h, 15.0 s at low speed = a timed-out
            // attempt), not a record. Keep the fastest valid one.
            bestRun60Sec = scaled(Field.TIME_60KMPH, 10.0)
                ?.takeIf { it >= Telemetry.MIN_RUN_60_SEC && it < Telemetry.MAX_RUN_60_SEC }
                ?.let { run -> cur.bestRun60Sec?.let { minOf(it, run) } ?: run }
                ?: cur.bestRun60Sec,
            tripFMeters = scaled(Field.TRIP_F_METER, 10.0)?.toInt() ?: cur.tripFMeters,
            engineRpm = frame.field(Field.ENGINE_RPM)?.toInt() ?: cur.engineRpm,
            lastFrameAt = now,
        )

        0x11 -> cur.reduceStatusFrame(frame, now)

        FRAME_EV_BATTERY -> cur.reduceEvBattery(frame, now)

        // The 150 SX transmits 0x19 regularly but with the economy and
        // distance-to-empty slots permanently zero (issue #43, 8,056
        // frames). A carried 0 is "not offered", not a 0 kmpl reading:
        // keep the last reading, or null, which renders as "—".
        0x19 -> cur.reduceTripEconomy(frame, now, ::scaled)

        // 0x16 is decoded on two models: the Ntorq 150 TFT reads temperature
        // and battery from it, the 150 SX reads top speed and best 0-60.
        // Absent fields keep their previous value.
        0x18, NtorqFrames.TFT_16.dataId -> cur.copy(
            engineTempC = frame.field(Field.ENGINE_TEMPRATURE)?.toInt() ?: cur.engineTempC,
            batteryVoltage = frame.field(Field.BATTERY_VOLTAGE)?.toInt() ?: cur.batteryVoltage,
            topSpeedKmh = frame.field(Field.TOP_SPEED)?.toInt() ?: cur.topSpeedKmh,
            lastFrameAt = now,
        )

        else -> cur.copy(lastFrameAt = now)
    }
}

/** What the cluster is displaying right now. */
data class HudState(
    val active: Boolean = false,
    val instructionTitle: String? = null,
    val street: String? = null,
    val distanceMeters: Int = -1,
    /** Total route distance remaining, metres; 0 when the provider does not say. */
    val remainingMeters: Int = 0,
    val etaMinutes: Int = 0,
    val pictogramId: Int? = null,
    val provider: String? = null,
    val framesSent: Int = 0,
    val lastError: String? = null,
)

/**
 * A call or message to mirror on the cluster.
 *
 * [subtitle] carries the number or a short source label (e.g. "WhatsApp").
 * The message text itself is never included: the cluster gets a name and a
 * count, not the content.
 */
data class ClusterAlert(
    val kind: Kind,
    val title: String,
    val subtitle: String = "",
    /** Source notification key, so removal clears only the alert it posted. */
    val key: String = "",
) {
    enum class Kind { CALL, MESSAGE }

    /**
     * Same content under a different [key]. Telephony and the dialer's
     * notification both post the same caller (different keys); the cluster
     * frame depends only on kind/title/subtitle, so re-sending identical
     * content under a new key is a duplicate write.
     */
    fun sameContent(other: ClusterAlert?): Boolean =
        other != null && kind == other.kind && title == other.title && subtitle == other.subtitle
}

/** Result of one alert transition: what shows now, and what waits behind a call. */
internal data class AlertTransition(val current: ClusterAlert?, val pending: ClusterAlert?)

/**
 * The alert state after [incoming] is posted over ([current], [pending]).
 *
 * A call outranks a message: a message posted while a call alert is up waits
 * as pending instead of replacing it. Caller-ID apps post their own
 * notification a second into the ring (Truecaller does, `category=null`), and
 * in any-app mode that is mirrored as a message. It used to replace the call
 * alert, so the call's end cleared "the message" and the caller stayed on the
 * cluster; on the TFT the call's blank caller frame was never sent. Seen on a
 * phone, 2026-12-15. Dropping the message outright lost it forever, though —
 * messages arriving during a call never reached the cluster at all — so it is
 * held and promoted when the call clears. A newer call supersedes the waiter
 * (by then it is stale), as does any post that is not a message behind a call.
 */
internal fun postAlert(
    current: ClusterAlert?,
    pending: ClusterAlert?,
    incoming: ClusterAlert?,
): AlertTransition = when {
    incoming == null -> AlertTransition(pending, null)
    incoming.kind == ClusterAlert.Kind.MESSAGE && current?.kind == ClusterAlert.Kind.CALL ->
        AlertTransition(current, incoming)
    else -> AlertTransition(incoming, null)
}

/**
 * The alert state after the notification keyed [key] is removed. Clearing the
 * showing alert promotes a waiting message; clearing the waiting one (its
 * notification was dismissed during the call) just drops it.
 */
internal fun clearAlertTransition(
    current: ClusterAlert?,
    pending: ClusterAlert?,
    key: String,
): AlertTransition = when {
    current?.key == key -> AlertTransition(pending, null)
    pending?.key == key -> AlertTransition(current, null)
    else -> AlertTransition(current, pending)
}

data class ConnectionSnapshot(
    val state: ConnectionState = ConnectionState.DISCONNECTED,
    val model: VehicleModel = VehicleModel.UNKNOWN,
    val address: String? = null,
)

/**
 * Where the scooter was last seen.
 *
 * There is no cloud in this project, so this cannot be a server-side record.
 * It is written locally when the phone has a fix while the cluster is connected,
 * and it never leaves the device — there is no permission that would let it.
 */
data class ParkedInfo(
    val atMillis: Long,
    val label: String? = null,
    val distanceMeters: Int? = null,
)

/**
 * Session store.
 *
 * Mutable rather than a ViewModel: the BLE service and the notification
 * listener are framework components with their own lifecycles, and neither can
 * easily hold a ViewModel. A process-scoped singleton they can both write to is
 * simpler and has no lifecycle trap.
 */
private const val FRAME_EV_BATTERY = 0x13
private const val MAX_BATTERY_PERCENT = 100
private const val TENTHS_PER_KM = 10L

private fun Telemetry.reduceStatusFrame(
    frame: DecodedFrame,
    now: Long,
): Telemetry = copy(
    gearPosition = frame.field(Field.GEAR_POSITION)?.toInt() ?: gearPosition,
    serviceDue = (frame.field(Field.SERVICE_REMINDER)?.toInt()?.let { it != 0 })
        ?: serviceDue,
    milOn = (frame.field(Field.VEHICLE_DIAGNOSTICS)?.toInt()
        ?.let { (it and 0x04) != 0 }) ?: milOn,
    milBlinkCode = frame.field(Field.MIL_BLINK_CODE)?.toInt()
        ?: milBlinkCode,
    softwareVersion = frame.field(Field.SOFTWARE_VERSION)?.toInt()
        ?.let { "0x%X".format(it) } ?: softwareVersion,
    batteryPercent = batteryPercent ?: frame.field(Field.BATTERY_PERCENTAGE)?.toInt()
        ?.takeIf { it in 0..MAX_BATTERY_PERCENT },
    ignitionOn = frame.field(Field.IGNITION_ON)?.let { it == 1L } ?: ignitionOn,
    lastFrameAt = now,
)

private fun Telemetry.reduceEvBattery(
    frame: DecodedFrame,
    now: Long,
): Telemetry = copy(
    batteryPercent = frame.field(Field.BATTERY_PERCENTAGE)?.toInt()
        ?.takeIf { it in 0..MAX_BATTERY_PERCENT } ?: batteryPercent,
    distanceToEmptyKm = frame.field(Field.DISTANCE_TO_EMPTY)
        ?.let { (it / TENTHS_PER_KM).toInt() } ?: distanceToEmptyKm,
    lastFrameAt = now,
)

private fun Telemetry.reduceTripEconomy(
    frame: DecodedFrame,
    now: Long,
    scaled: (Field, Double) -> Double?,
): Telemetry = copy(
    tripAKm = scaled(Field.TRIP_A_DISTANCE, 10.0) ?: tripAKm,
    tripBKm = scaled(Field.TRIP_B_DISTANCE, 10.0) ?: tripBKm,
    avgEconomyKmpl = frame.field(Field.AVERAGE_FUEL_ECONOMY)?.toInt()
        ?.takeIf { it > 0 } ?: avgEconomyKmpl,
    instantEconomyKmpl = frame.field(Field.INSTANTANEOUS_FUEL_ECONOMY)?.toInt()
        ?.takeIf { it > 0 } ?: instantEconomyKmpl,
    distanceToEmptyKm = frame.field(Field.DISTANCE_TO_EMPTY)?.toInt()
        ?.takeIf { it > 0 } ?: distanceToEmptyKm,
    lastFrameAt = now,
)

object Session {

    /**
     * Serialises every mutating entry point that is more than one atomic flow
     * write. Frames and link-state changes arrive from the main thread and
     * from IO collectors; `ThermalSession`, `LowFuelRule` and `RideLog` are
     * plain unsynchronised objects, and connect/disconnect are check-then-set.
     */
    private val lock = Any()

    /**
     * One-shot "stop & exit" request, emitted by the ride notification's
     * action (via RideService) so a live activity can finish itself the
     * same way the in-app Exit does. No replay: a relaunch in the same
     * process must not instantly exit again.
     */
    private val _exitRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val exitRequests: SharedFlow<Unit> = _exitRequests.asSharedFlow()

    fun requestExit() { _exitRequests.tryEmit(Unit) }

    private val _telemetry = MutableStateFlow(Telemetry())
    val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    private val _hud = MutableStateFlow(HudState())
    val hud: StateFlow<HudState> = _hud.asStateFlow()

    private val _alert = MutableStateFlow<ClusterAlert?>(null)
    val alert: StateFlow<ClusterAlert?> = _alert.asStateFlow()

    /** Message waiting behind a call alert; see [postAlert]. Guarded by [alertLock]. */
    private var pendingAlert: ClusterAlert? = null
    private val alertLock = Any()

    /**
     * Missed calls counted this trip, mirrored into keepalive byte 10
     * where the cluster firmware renders "N MISSED CALLS" (manual p.40).
     * Reset when the link drops (trip end); process start is zero.
     */
    private val _missedCallCount = MutableStateFlow(0)
    val missedCallCount: StateFlow<Int> = _missedCallCount.asStateFlow()

    fun incrementMissedCalls() {
        _missedCallCount.update { it + 1 }
    }

    fun resetMissedCalls() {
        _missedCallCount.value = 0
    }

    private val thermal = ThermalSession()
    private val _thermalAlert = MutableStateFlow<String?>(null)
    /** Warm-up / overheat labels computed from telemetry, never sent to the cluster. */
    val thermalAlert: StateFlow<String?> = _thermalAlert.asStateFlow()

    private val lowFuel = LowFuelRule()
    private val _lowFuelAlert = MutableStateFlow<String?>(null)
    val lowFuelAlert: StateFlow<String?> = _lowFuelAlert.asStateFlow()

    private val _connection = MutableStateFlow(ConnectionSnapshot())
    val connection: StateFlow<ConnectionSnapshot> = _connection.asStateFlow()

    private val _parked = MutableStateFlow<ParkedInfo?>(null)
    val parked: StateFlow<ParkedInfo?> = _parked.asStateFlow()

    private val _rideMode = MutableStateFlow(false)
    val rideMode: StateFlow<Boolean> = _rideMode.asStateFlow()

    /**
     * Local ride log, created once `TvsApp` supplies a Context.
     *
     * Nullable rather than injected so `Session` stays usable from a
     * BroadcastReceiver that has no Activity to construct it with.
     */
    @Volatile
    private var rideLog: RideLog? = null

    private val _rides = MutableStateFlow<List<Ride>>(emptyList())
    val rides: StateFlow<List<Ride>> = _rides.asStateFlow()

    private val _totalRides = MutableStateFlow(0)
    val totalRides: StateFlow<Int> = _totalRides.asStateFlow()

    private val _totalRideDistanceKm = MutableStateFlow(0.0)
    val totalRideDistanceKm: StateFlow<Double> = _totalRideDistanceKm.asStateFlow()

    fun attachRideLog(context: android.content.Context) {
        if (rideLog != null) return
        synchronized(lock) {
            if (rideLog != null) return
            val log = RideLog(context)
            rideLog = log
            _rides.value = log.rides.value
            _totalRides.value = log.totalRides
            _totalRideDistanceKm.value = log.totalDistanceKm
            val prefs = context.applicationContext.getSharedPreferences("tvsride", Context.MODE_PRIVATE)
            best60Prefs = prefs
            prefs.getString(KEY_BEST_60, null)?.toDoubleOrNull()?.let { saved ->
                _telemetry.update { it.copy(bestRun60Sec = it.bestRun60Sec ?: saved) }
            }
        }
    }

    private var best60Prefs: android.content.SharedPreferences? = null
    private const val KEY_BEST_60 = "best_run_60"

    /** Forget the phone's best 0-60 (the scooter's own record is untouched). */
    fun resetBest60() {
        best60Prefs?.edit()?.remove(KEY_BEST_60)?.apply()
        _telemetry.update { it.copy(bestRun60Sec = null) }
    }

    /** Keep the open ride's distance in step with the odometer. */
    private fun trackRideDistance() {
        val log = rideLog ?: return
        // connectedDistanceKm() is a Telemetry member, not a Session one, so the
        // receiver has to be spelled out. It is null when the odometer went
        // backwards (cluster reset/swap); substituting 0.0 here used to wipe
        // the whole open ride when finish() folded it into the totals.
        val distance = _telemetry.value.connectedDistanceKm() ?: return
        val before = log.rides.value
        log.update(distance)
        // RideLog only emits when the displayed tenth of a kilometre changed;
        // mirror that change without re-publishing on every telemetry frame.
        if (log.rides.value !== before) _rides.value = log.rides.value
    }

    fun setRideMode(on: Boolean) { _rideMode.value = on }

    fun onParked(info: ParkedInfo) { _parked.value = info }

    fun loadParked(context: Context) {
        val p = RidePrefs.load(context)
        val at = p.parkedAtMillis
        if (at > 0L) {
            _parked.value = ParkedInfo(atMillis = at, label = p.parkedLabel, distanceMeters = null)
        }
    }

    /** Mirror RideLog state into Session right after start/finish, not only
     *  when a distance frame arrives. Otherwise the More tab shows a stale
     *  ride list for the first stretch of every ride. */
    private fun syncRideFlows() {
        val log = rideLog ?: return
        _rides.value = log.rides.value
        _totalRides.value = log.totalRides
        _totalRideDistanceKm.value = log.totalDistanceKm
    }

    fun onConnection(
        state: ConnectionState,
        model: VehicleModel,
        address: String?,
    ) = synchronized(lock) {
        val previous = _connection.value
        val wasConnected = previous.state == ConnectionState.CONNECTED
        val isConnected = state == ConnectionState.CONNECTED

        // Stamp the baseline on the first frame after a connect, so
        // "Connected Distance" is measured from the start of this link.
        // Cleared here rather than stamped: at CONNECTED time the odometer is
        // either stale (previous link) or null (fresh install, forever — the
        // old code stamped null once and "This connection" never recovered).
        // onFrame fills it from the first 0x10 that carries an odometer.
        if (isConnected && !wasConnected) {
            _telemetry.update { it.copy(odometerAtConnectKm = null) }
            thermal.reset()
            _thermalAlert.value = null
            lowFuel.reset()
            _lowFuelAlert.value = null
            rideLog?.start()
            syncRideFlows()
        }
        if (!isConnected && wasConnected) {
            rideLog?.finish()
            syncRideFlows()
        }

        val changedCluster = previous.model != model || previous.address != address
        val resetModel = previous.model == VehicleModel.RONIN_U368 ||
            model == VehicleModel.RONIN_U368 ||
            previous.model == VehicleModel.IQUBE ||
            model == VehicleModel.IQUBE
        if (changedCluster && resetModel) {
            _telemetry.value = Telemetry()
        }
        _connection.value = ConnectionSnapshot(state, model, address)
    }

    /**
     * Fold one decoded frame into the telemetry snapshot ([reduce]) and run
     * the rules that hang off it: ride distance, low fuel, thermal.
     */
    fun onFrame(frame: DecodedFrame) = synchronized(lock) {
        val now = System.currentTimeMillis()

        // The fuel byte's meaning is model-gated: the 125 family extracts the
        // low nibble, the 110 family passes the raw byte through (dex-verified
        // split behind JUPITER_U566). Read it from the current driver rather
        // than hardcoding the Ntorq rule for every model.
        val fuelLowNibble = DriverRegistry.forModel(_connection.value.model)
            .capabilities.fuelLowNibble
        // Publish first, then fold into the ride. The old `.also` ran before
        // the assignment, so every distance update was one frame stale and
        // the last frame of a short ride was never recorded.
        val updated = _telemetry.updateAndGet { it.reduce(frame, fuelLowNibble, now) }
        if (frame.dataId == 0x10) {
            updated.bestRun60Sec?.let { best60Prefs?.edit()?.putString(KEY_BEST_60, it.toString())?.apply() }
        }
        if (frame.dataId == 0x10) {
            rideLog?.let { log ->
                val before = log.rides.value
                log.sample(
                    updated.speedKmh,
                    frame.field(Field.THROTTLE_POSITION)?.toInt(),
                    // A zero run time is dropped from the frame, so default to 0.
                    frame.field(Field.TIME_60KMPH)?.toInt() ?: 0,
                    now,
                )
                if (log.rides.value !== before) _rides.value = log.rides.value
            }
            trackRideDistance()
            lowFuel.next(updated.fuelBars, Telemetry.FUEL_BAR_MAX)?.let {
                _lowFuelAlert.value = it
            }
        }
        // 0x16 (TFT) carries the temperature instead of 0x18 on that model;
        // feed whichever frame the cluster sent so thermal alerts fire there too.
        if (frame.dataId == 0x18 || frame.dataId == NtorqFrames.TFT_16.dataId) {
            val temp = frame.field(Field.ENGINE_TEMPRATURE)?.toInt()
            if (temp != null) {
                val events = thermal.onReading(temp, now)
                if (events.isNotEmpty()) _thermalAlert.value = events.joinToString(" · ")
            }
        }
    }

    fun onHud(update: (HudState) -> HudState) {
        // Atomic RMW: the listener (main) and the bridge collector (IO)
        // both write HUD fields; a plain read-modify-write could let a
        // stale IO update overwrite a just-posted instruction.
        _hud.update { update(it) }
    }

    /**
     * Post or clear the active cluster alert (call/message); see [postAlert].
     *
     * Synchronized rather than `update {}`: the transition rewrites the
     * (showing, pending) pair together, and an `update` lambda may re-run
     * under CAS contention, consuming the pending alert twice.
     */
    fun onAlert(alert: ClusterAlert?) {
        synchronized(alertLock) {
            val t = postAlert(_alert.value, pendingAlert, alert)
            pendingAlert = t.pending
            _alert.value = t.current
        }
    }

    /** Clear the alert only if it was posted by [key]; promotes a waiting message. */
    fun clearAlert(key: String) {
        synchronized(alertLock) {
            val t = clearAlertTransition(_alert.value, pendingAlert, key)
            pendingAlert = t.pending
            _alert.value = t.current
        }
    }

    private val _music = MutableStateFlow<MusicInfo?>(null)

    /** What the phone is playing, from the player's media notification. */
    val music: StateFlow<MusicInfo?> = _music.asStateFlow()

    fun onMusic(music: MusicInfo?) {
        _music.value = music
    }
}