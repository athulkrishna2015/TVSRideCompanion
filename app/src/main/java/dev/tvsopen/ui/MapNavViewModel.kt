// The in-app navigation engine behind MapNavScreen: GPS, search, routing,
// the off-route/reroute policy, HUD publishing, spoken guidance and recents.
//
// It lives in a ViewModel so a configuration change the manifest does not
// handle (dark/light switch, font scale, density, locale) recreates the
// activity without ending the ride. Only a deliberate exit (back, Close)
// or the ViewModel being cleared calls close(), which is what the old
// composable's onDispose did on every recreation.
//
// Every Android dependency sits behind a small seam (LocationSource,
// HudSink, Announcer, RecentsStore, NavRepository's HttpGet) so the policy
// runs on the JVM; see MapNavViewModelTest.

package dev.tvsopen.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.tvsopen.nav.maps.LatLon
import dev.tvsopen.nav.maps.NAV_USER_AGENT
import dev.tvsopen.nav.maps.NO_ROUTES_MESSAGE
import dev.tvsopen.nav.maps.NavProgress
import dev.tvsopen.nav.maps.NavRepository
import dev.tvsopen.nav.maps.PlaceResult
import dev.tvsopen.nav.maps.RouteData
import dev.tvsopen.nav.maps.UrlConnectionHttpGet
import dev.tvsopen.nav.maps.VoiceGuide
import dev.tvsopen.nav.maps.distanceM
import dev.tvsopen.nav.maps.offRouteM
import dev.tvsopen.nav.maps.progressAt
import dev.tvsopen.prefs.RidePrefs
import dev.tvsopen.protocol.PictogramId
import dev.tvsopen.session.HudState
import dev.tvsopen.ui.app.LocationPermissionPolicy
import dev.tvsopen.session.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.CoroutineContext

/** Provider tag published into Session HUD for in-app navigation. */
internal const val IN_APP_PROVIDER = "in-app"

/** Label given to a destination picked by tapping the map. Never stored in recents. */
internal const val DROPPED_PIN = "Dropped pin"

internal fun fmtDistance(m: Double): String =
    if (m < 1000) "${m.toInt()} m" else String.format(Locale.US, "%.1f km", m / 1000)

internal fun fmtClockEta(
    etaMinutes: Int,
    nowMs: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getDefault(),
): String {
    val at = nowMs + etaMinutes * 60_000L
    return SimpleDateFormat("h:mm a", Locale.US).apply { this.timeZone = timeZone }.format(Date(at))
}

/**
 * The status line. [text] is exactly what the screen shows; the type is
 * what the screen decides on (the old code matched on the strings).
 */
internal sealed class NavStatus(val text: String) {
    /** Shown while navigating too, not only before: something changed. */
    open val isAlert: Boolean get() = false

    data object WaitingForGps : NavStatus("Waiting for GPS fix — turn Location on if this stays")
    data object Ready : NavStatus("Search a destination to start")
    data object LocationPermissionNeeded : NavStatus("Location permission needed for in-app navigation")

    /**
     * Foreground location is granted but background is not: guidance can
     * freeze with the screen off (the OEM stops GPS delivery and the
     * location-typed foreground service degrades). Alert so the chip —
     * and its action — stay visible while navigating.
     */
    data object BackgroundLocationNeeded :
        NavStatus("Allow background location so guidance keeps running with the screen off") {
        override val isAlert get() = true
    }
    data class LocationUnavailable(val message: String?) : NavStatus("Location unavailable: $message")
    data object Searching : NavStatus("Searching…")
    data object PlaceNotFound : NavStatus("Place not found")
    data object TapAResult : NavStatus("Tap a result")
    data class SearchFailed(val message: String?) : NavStatus("Search failed: $message") {
        override val isAlert get() = true
    }
    data class Found(val label: String) : NavStatus("Found: $label")
    data class StopAdded(val label: String) : NavStatus("Stop added: $label")
    data object TooManyStops : NavStatus("Stop limit reached")
    data object Routing : NavStatus("Routing…")
    data class RoutingFailed(val message: String?) : NavStatus("Routing failed: $message") {
        override val isAlert get() = true
    }
    data class Navigating(val label: String) : NavStatus("Navigating to $label")
    data object Rerouting : NavStatus("Rerouting…") {
        override val isAlert get() = true
    }
    data class RerouteFailed(val message: String?) : NavStatus("Reroute failed: $message") {
        override val isAlert get() = true
    }
    data object Stopped : NavStatus("Stopped")
}

internal data class MapNavUiState(
    val status: NavStatus = NavStatus.WaitingForGps,
    val destination: LatLon? = null,
    val destLabel: String = "",
    /** Intermediate stops, routed in order before [destination]. */
    val stops: List<PlaceResult> = emptyList(),
    /** Journey leg being driven: 0 = towards stops[0] (or the destination). */
    val currentLeg: Int = 0,
    /** Last picked place; the screen flies the camera there to preview it. */
    val previewAt: LatLon? = null,
    /** Map tap waiting on the navigate-here / add-as-stop choice. */
    val pinPromptAt: LatLon? = null,
    val searchResults: List<PlaceResult> = emptyList(),
    val recents: List<String> = emptyList(),
    val searchOpen: Boolean = false,
    val routes: List<RouteData> = emptyList(),
    val routeIdx: Int = 0,
    val myLoc: LatLon? = null,
    val speedKmh: Float = 0f,
    val bearingDeg: Float? = null,
    val navigating: Boolean = false,
    val progress: NavProgress? = null,
    /** Label of an external destination waiting on the replace prompt. */
    val replacePromptLabel: String? = null,
) {
    val route: RouteData? get() = routes.getOrNull(routeIdx)

    /** Label of the place this leg drives to: the current stop, else the destination. */
    val currentTargetLabel: String get() = stops.getOrNull(currentLeg)?.label ?: destLabel

    /** Coordinates of the place this leg drives to. */
    val currentTargetAt: LatLon? get() = stops.getOrNull(currentLeg)?.at ?: destination

    /** Stops still ahead, including the current leg's stop when there is one. */
    val remainingStopCount: Int get() = (stops.size - currentLeg).coerceAtLeast(0)

    /**
     * Status chip: always before navigating (search/routing feedback);
     * while navigating only for an alert, since "Navigating to X"
     * duplicates the destination pill.
     */
    val showStatus: Boolean get() = (!navigating || status.isAlert) && status.text.isNotBlank()
}

/** One GPS fix. [speedMps] / [bearingDeg] are null when the fix has none. */
internal data class LocationFix(val at: LatLon, val speedMps: Float?, val bearingDeg: Float?)

/** Where fixes come from. Production: [AndroidLocationSource]. */
internal interface LocationSource {
    /** Begin delivering fixes. Throws SecurityException without permission. */
    fun start(onFix: (LocationFix) -> Unit)

    fun stop()

    /** Last cached position, or null. May throw SecurityException. */
    fun lastKnown(): LatLon?
}

/** The process-wide HUD the cluster bridge mirrors. Production: [Session]. */
internal interface HudSink {
    val provider: String?
    fun update(change: (HudState) -> HudState)

    /**
     * Cluster-reported road speed in m/s, refreshed from telemetry.
     * Used as the dead-reckoning speed when GPS fixes stop arriving
     * (screen-off starvation) but the scooter is demonstrably moving.
     * Production: [Session] telemetry. Null when no link/no reading.
     */
    val clusterSpeedMps: Float?
        get() = null
}

/** Below this clue the fix counts as fresh; above it the fix is stale. */
internal const val FRESH_FIX_MS = 5_000L

/** Spoken guidance. Production: [VoiceGuide]. */
internal interface Announcer {
    fun maybeAnnounce(p: NavProgress)
    fun shutdown()
}

/** Recent destinations, `label|lat,lon` newest first. Production: [RidePrefs]. */
internal interface RecentsStore {
    fun load(): List<String>
    fun add(entry: String)
}

/**
 * Drops search results that arrive for a query the rider has already
 * edited past. Live typing fires overlapping Nominatim requests; only
 * the newest query's answer may reach the list.
 */
internal class StaleSearchGuard {
    private var current: String = ""

    fun setCurrent(q: String) {
        current = q.trim()
    }

    /** True when [q] is still the text in the field (apply the result). */
    fun accepts(q: String): Boolean = q.trim() == current
}

/** Camera to restore after a recreated MapView. */
internal data class MapCamera(val center: LatLon, val zoom: Double)

/**
 * Off-route timer: a reroute is due once the rider has been more than
 * [thresholdM] off the route for longer than [holdMs].
 */
internal class OffRouteTimer(
    private val thresholdM: Double = 60.0,
    private val holdMs: Long = 10_000,
) {
    private var sinceMs: Long? = null

    fun reset() {
        sinceMs = null
    }

    /**
     * Feed one engine tick; true when a reroute should start now (and the
     * timer re-arms). [moving] distinguishes a parked rider (speed ~0):
     * off-route time spent stationary must not trigger a reroute loop.
     */
    fun shouldReroute(offRouteM: Double, nowMs: Long, moving: Boolean = true): Boolean {
        if (!moving) {
            sinceMs = null
            return false
        }
        val since = sinceMs
        val due = offRouteM > thresholdM && since != null && nowMs - since > holdMs
        sinceMs = when {
            offRouteM <= thresholdM -> null // back on route: disarm
            since == null -> nowMs // just left the route: start timing
            due -> null // firing re-arms
            else -> since
        }
        return due
    }
}

/** `label|lat,lon` → destination, or null when the entry is malformed. */
internal fun parseRecent(entry: String): Pair<String, LatLon>? {
    val label = entry.substringBefore("|")
    val parts = entry.substringAfter("|").split(",")
    val lat = parts.getOrNull(0)?.toDoubleOrNull()
    val lon = parts.getOrNull(1)?.toDoubleOrNull()
    return if (lat != null && lon != null) label to LatLon(lat, lon) else null
}

// Every collaborator is injected so the engine runs in a JVM test with fakes
// and virtual time; the factory below supplies the real ones.
@Suppress("LongParameterList")
internal class MapNavViewModel(
    private val repo: NavRepository,
    private val location: LocationSource,
    private val recentsStore: RecentsStore,
    private val hud: HudSink,
    private val newAnnouncer: () -> Announcer,
    context: CoroutineContext = Dispatchers.Main.immediate,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Waits between engine ticks; tests replace it and call [onTick]. */
    private val tickDelay: suspend () -> Unit = { delay(TICK_INTERVAL_MS) },
    /**
     * True when a foreground location grant exists but background does
     * not (API 29+ capability — see LocationPermissionPolicy). Production
     * supplies the real check; tests default to "nothing missing".
     */
    private val backgroundLocationMissing: () -> Boolean = { false },
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + context)

    private val _state = MutableStateFlow(MapNavUiState())
    val state: StateFlow<MapNavUiState> = _state.asStateFlow()

    /** True between [onScreenShown] and [close]: GPS and TTS are live. */
    private var active = false

    private var voice: Announcer? = null

    private val offRoute = OffRouteTimer()

    // Last along-route position for THIS route object: feeds the hinted
    // projection so parallel/looping geometry cannot snap progress across
    // the route. Reset when the route object changes (reroute/alternative).
    private var hintRoute: RouteData? = null
    private var lastAlongM: Double? = null

    // Multi-stop bookkeeping: how many stop legs the rider has completed,
    // and which journey leg the current route object's leg 0 is. A reroute
    // refetches only the remaining waypoints, so its legs renumber from
    // the first unreached stop; routeLegBase translates back to journey
    // legs for arrival detection and the current-target label.
    private var legsCompleted = 0
    private var routeLegBase = 0

    // Last fix stamp/speed, for dead-reckoning when fixes stop arriving
    // (screen off, OEM background freeze) — see [progressForTick].
    private var lastFixAtMs: Long? = null
    private var lastSpeedMps: Float = 0f

    private val searchGuard = StaleSearchGuard()
    private var searchJob: Job? = null
    private var startJob: Job? = null
    private var rerouteJob: Job? = null
    private var tickJob: Job? = null
    private var liveSearchJob: Job? = null

    /**
     * Map camera across a MapView recreation (configuration change). Not
     * UI state: written by the screen when its MapView is released, read
     * when the next one is built.
     */
    var camera: MapCamera? = null

    /** Whether the map was centred on the first fix of this screen visit. */
    var centeredInitially = false

    /**
     * The screen became visible. Idempotent: a recreated screen after a
     * configuration change finds everything already running.
     */
    fun onScreenShown() {
        if (!active) {
            active = true
            _state.value = MapNavUiState(
                // Older builds recorded dropped pins as recents; don't show those.
                recents = recentsStore.load().filter { !it.startsWith("$DROPPED_PIN|") }.distinct(),
            )
            voice = newAnnouncer()
            startLocation()
        } else {
            // Re-entry after a permission detour (system dialog or the
            // Settings page the background ask opens): retry instead of
            // staying parked on the permission status forever — the old
            // idempotent guard made the first denial permanent for this
            // screen visit. The live route/state is NOT reset here.
            when (_state.value.status) {
                NavStatus.LocationPermissionNeeded -> {
                    if (startLocation()) setStatus(NavStatus.WaitingForGps)
                }
                NavStatus.BackgroundLocationNeeded -> {
                    if (!backgroundLocationMissing()) {
                        setStatus(NavStatus.Navigating(_state.value.destLabel))
                    }
                }
                else -> Unit
            }
        }
        val last = try {
            location.lastKnown()
        } catch (e: SecurityException) {
            null
        }
        if (last != null) {
            _state.update {
                if (it.myLoc != null) it else it.copy(myLoc = last, status = readyIfWaiting(it.status))
            }
        }
    }

    /** Start GPS delivery; false (with status set) when permission/provider blocks it. */
    private fun startLocation(): Boolean = try {
        location.start(::onFix)
        true
    } catch (e: SecurityException) {
        setStatus(NavStatus.LocationPermissionNeeded)
        false
    } catch (e: Exception) {
        setStatus(NavStatus.LocationUnavailable(e.message))
        false
    }

    /**
     * The screen went away (back, tab switch) but the ride continues:
     * navigation keeps publishing HUD and the ticker keeps running, so
     * a scooter reconnect resumes the live step instead of a frozen one.
     * GPS/TTS stay live because guidance must work screen-off.
     */
    fun onScreenHidden() {
        // Intentionally no state change: hiding the screen does not stop
        // navigation, GPS or TTS (screen-off guidance depends on them).
    }

    /**
     * Full teardown: stop navigation, TTS and GPS, forget the visit.
     * Called on ViewModel clearing; [close] remains for compatibility.
     */
    fun close() {
        if (!active && !navigatingNow()) return
        active = false
        stopNav()
        searchJob?.cancel()
        liveSearchJob?.cancel()
        voice?.shutdown()
        voice = null
        location.stop()
        camera = null
        centeredInitially = false
        _state.value = MapNavUiState()
    }

    private fun navigatingNow(): Boolean = _state.value.navigating

    override fun onCleared() {
        close()
        scope.cancel()
    }

    // ---- GPS ---------------------------------------------------------------

    private fun onFix(fix: LocationFix) {
        lastFixAtMs = clock()
        fix.speedMps?.let { lastSpeedMps = it }
        _state.update {
            val speed = fix.speedMps
            it.copy(
                myLoc = fix.at,
                status = readyIfWaiting(it.status),
                speedKmh = if (speed != null) speed * 3.6f else it.speedKmh,
                bearingDeg = if (fix.bearingDeg != null && (speed ?: 0f) > 1f) fix.bearingDeg else it.bearingDeg,
            )
        }
        runEngine()
    }

    private fun readyIfWaiting(s: NavStatus) = if (s == NavStatus.WaitingForGps) NavStatus.Ready else s

    // ---- Engine ------------------------------------------------------------

    /** One engine tick, as the 1 s ticker runs it. */
    internal fun onTick() = runEngine()

    /**
     * Publish the current instruction into the HUD (which NavigationBridge
     * mirrors to the cluster exactly like a provider post), speak
     * thresholds, and reroute when well off the route.
     */
    private fun runEngine() {
        val s = _state.value
        val r = s.route
        val at = s.myLoc
        if (r == null || at == null || !s.navigating) return
        if (r !== hintRoute) {
            hintRoute = r
            lastAlongM = null
        }
        val progressed = progressForTick(r, at)
        lastAlongM = progressed.alongM
        // Reaching an intermediate stop is its own tick: announcing the
        // bare "Arrive at destination" of the concatenated steps would
        // tell the rider the ride is over at the first stop.
        val p = arrivalProgress(r, at, progressed) ?: progressed
        _state.update { it.copy(progress = p, currentLeg = legsCompleted) }
        hud.update {
            it.copy(
                active = true,
                instructionTitle = p.instruction,
                street = p.street,
                distanceMeters = p.distanceMeters,
                remainingMeters = p.remainingMeters.toInt(),
                etaMinutes = p.etaMinutes,
                pictogramId = p.pictogram,
                provider = IN_APP_PROVIDER,
            )
        }
        voice?.maybeAnnounce(p)
        // One reroute at a time: while one is in flight the timer is not
        // fed, so a slow fetch cannot start a second one 10 s later.
        if (rerouteJob?.isActive != true) checkReroute(at, p.offRouteM)
    }

    /**
     * If this tick reaches the stop at the end of the current leg, advance
     * the journey leg and return the arrival progress to publish instead;
     * null when no stop is reached. Reached means the along-route position
     * crossed the leg end (within a small window each side, so a GPS fix
     * just past the turn still counts) while actually near the stop, so a
     * parallel-road projection cannot fake an arrival.
     */
    private fun arrivalProgress(route: RouteData, at: LatLon, p: NavProgress): NavProgress? {
        val ends = route.legEndsM
        var result: NavProgress? = null
        // Journey legs routeLegBase .. routeLegBase+lastIndex-1 end at
        // intermediate stops; the last leg ends at the destination.
        var journeyLeg = routeLegBase
        while (result == null && ends.size >= 2 && journeyLeg < routeLegBase + ends.lastIndex) {
            val stop = _state.value.stops.getOrNull(journeyLeg)
            val legEnd = ends[journeyLeg - routeLegBase]
            val arrivedAt = stop?.takeIf {
                journeyLeg >= legsCompleted &&
                    p.alongM >= legEnd - STOP_ARRIVE_BEFORE_M &&
                    p.alongM <= legEnd + STOP_ARRIVE_AFTER_M &&
                    distanceM(at, it.at) <= STOP_NEAR_M
            }
            if (arrivedAt != null) {
                legsCompleted = journeyLeg + 1
                setStatus(NavStatus.Navigating(currentTargetLabelNow()))
                result = NavProgress(
                    instruction = "Arrive at ${arrivedAt.label}",
                    street = arrivedAt.label,
                    distanceMeters = 0,
                    etaMinutes = p.etaMinutes,
                    pictogram = PictogramId.DESTINATION,
                    remainingMeters = p.remainingMeters,
                    offRouteM = p.offRouteM,
                    alongM = p.alongM,
                )
            }
            journeyLeg++
        }
        return result
    }

    /** Label of the place the current journey leg drives to, right now. */
    private fun currentTargetLabelNow(): String =
        _state.value.stops.getOrNull(legsCompleted)?.label ?: _state.value.destLabel

    /** Waypoints still ahead: unreached stops in order, then the destination. */
    private fun remainingWaypoints(): List<LatLon> {
        val s = _state.value
        val dest = s.destination ?: return emptyList()
        return s.stops.drop(legsCompleted).map { it.at } + dest
    }

    /**
     * Progress for one engine tick.
     *
     * Fixes can stop arriving for minutes with the screen off (OEM
     * background freeze despite the location foreground-service type):
     * field evidence 2026-12-16 is a HUD pinned at one instruction —
     * same distance, same pictogram — for a whole 17-minute ride, then
     * snapping current the second the rider woke the phone. While the
     * fix is stale and the rider was moving, dead-reckon along the route
     * at the last known speed so the countdown keeps moving; the next
     * real fix re-projects and corrects any drift. Off-route distance
     * always comes from the real position, so rerouting stays honest.
     */
    /**
     * Milliseconds since the last fresh GPS fix (> [FRESH_FIX_MS] old),
     * or 0 while fixes are arriving. The screen surfaces this so the
     * rider can tell live guidance from dead-reckoned guidance.
     */
    internal fun staleFixAge(): Long {
        val fixAt = lastFixAtMs ?: return 0L
        val age = (clock() - fixAt).coerceAtLeast(0)
        return if (age > FRESH_FIX_MS) age else 0L
    }

    private fun progressForTick(r: RouteData, at: LatLon): NavProgress {
        val fixAt = lastFixAtMs
        val staleMs = if (fixAt == null) 0L else (clock() - fixAt).coerceAtLeast(0)
        val hint = lastAlongM
        val starved = fixAt != null && staleMs > STALE_FIX_MS
        // Speed clue preference: the cluster's own speedometer is live
        // whenever the scooter moves (BLE), even when GPS delivery is
        // frozen screen-off; the last GPS speed is the fallback.
        val speedMps = hud.clusterSpeedMps ?: lastSpeedMps
        val moving = speedMps > MIN_MOVING_MPS && hint != null
        return if (starved && moving) {
            val extrapolated = (hint + speedMps * (staleMs / MILLIS_PER_SECOND))
                .coerceIn(0.0, r.totalDistanceM)
            progressAt(r, extrapolated).copy(offRouteM = offRouteM(r, at))
        } else {
            progressAt(r, at, hint)
        }
    }

    private fun checkReroute(at: LatLon, offRouteM: Double) {
        // Parked or crawling in traffic (last fix speed ~0): off-route
        // time does not accumulate, so the rider gets no reroute storm
        // after a long stop off-route.
        val moving = lastSpeedMps > MIN_MOVING_MPS
        when {
            remainingWaypoints().isEmpty() -> offRoute.reset()
            offRoute.shouldReroute(offRouteM, clock(), moving) -> reroute(at)
        }
    }

    private fun reroute(from: LatLon) {
        setStatus(NavStatus.Rerouting)
        // The new route covers only the waypoints still ahead; remember
        // which journey leg its first leg is, for arrival detection.
        val base = legsCompleted
        val waypoints = remainingWaypoints()
        rerouteJob = scope.launch {
            try {
                val rs = repo.fetchRoutes(from, waypoints)
                // The rider may have pressed Stop while the reroute was in
                // flight; don't resurrect a route they just stopped.
                if (!_state.value.navigating) return@launch
                if (rs.isEmpty()) {
                    setStatus(NavStatus.RerouteFailed(NO_ROUTES_MESSAGE))
                    return@launch
                }
                offRoute.reset()
                routeLegBase = base
                _state.update {
                    it.copy(
                        routes = rs,
                        routeIdx = 0,
                        currentLeg = legsCompleted,
                        status = NavStatus.Navigating(currentTargetLabelNow()),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setStatus(NavStatus.RerouteFailed(e.message))
                return@launch
            }
            // This job is done for the engine's purposes: let the tick on
            // the new route start its off-route timer.
            if (rerouteJob === coroutineContext[Job]) rerouteJob = null
            runEngine()
        }
    }

    private fun startTicker() {
        tickJob?.cancel()
        tickJob = scope.launch {
            // Ticking on time as well as on fixes keeps reroute (and the ETA
            // clock) alive for a rider stopped off-route, whose provider
            // may repeat an identical fix or send none.
            while (true) {
                tickDelay()
                runEngine()
            }
        }
    }

    private fun stopNav() {
        startJob?.cancel()
        rerouteJob?.cancel()
        tickJob?.cancel()
        liveSearchJob?.cancel()
        offRoute.reset()
        pendingReplace = null
        legsCompleted = 0
        routeLegBase = 0
        _state.update {
            it.copy(
                navigating = false,
                routes = emptyList(),
                routeIdx = 0,
                currentLeg = 0,
                progress = null,
                replacePromptLabel = null,
            )
        }
        if (hud.provider == IN_APP_PROVIDER) {
            hud.update { it.copy(active = false) }
        }
    }

    private fun setStatus(s: NavStatus) = _state.update { it.copy(status = s) }

    // ---- User actions ------------------------------------------------------

    fun toggleSearch() = _state.update { it.copy(searchOpen = !it.searchOpen) }

    /** Shared by the Search button, the IME action, and live typing. */
    fun runSearch(query: String) {
        if (query.isBlank()) return
        searchGuard.setCurrent(query)
        setStatus(NavStatus.Searching)
        searchJob?.cancel()
        searchJob = scope.launch {
            try {
                // Fuzzy: near the rider when known, with loosened retries
                // only if the exact query finds nothing.
                val hits = repo.searchPlacesFuzzy(query, near = _state.value.myLoc)
                if (!searchGuard.accepts(query)) return@launch
                _state.update {
                    if (hits.isEmpty()) {
                        it.copy(searchResults = emptyList(), status = NavStatus.PlaceNotFound)
                    } else {
                        it.copy(searchResults = hits, status = NavStatus.TapAResult)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setStatus(NavStatus.SearchFailed(e.message))
            }
        }
    }

    fun pickResult(hit: PlaceResult) = setDestination(hit.label, hit.at)

    private var pendingReplace: Pair<String, LatLon>? = null

    /**
     * A place handed in by an external map link (exact coordinates).
     * While a route is active this must not silently overwrite it: the
     * rider gets a replace prompt instead (see [replacePromptLabel]).
     */
    fun openExternalPoint(label: String, at: LatLon) {
        if (_state.value.navigating) {
            pendingReplace = label to at
            _state.update { it.copy(replacePromptLabel = label) }
        } else {
            setDestination(label, at)
        }
    }

    /** Rider confirmed replacing the active route with the linked place. */
    fun confirmReplaceExternal() {
        val pending = pendingReplace
        pendingReplace = null
        _state.update { it.copy(replacePromptLabel = null) }
        if (pending != null) {
            stopNav()
            setDestination(pending.first, pending.second)
        }
    }

    /** Rider kept the active route; the linked place is dropped. */
    fun dismissReplaceExternal() {
        pendingReplace = null
        _state.update { it.copy(replacePromptLabel = null) }
    }

    fun pickRecent(entry: String) {
        val (label, at) = parseRecent(entry) ?: return
        setDestination(label, at)
    }

    /**
     * A map tap drops a pin, except while navigating. With no destination
     * yet the pin IS the destination; with one set, the tap waits on the
     * pin prompt (navigate here vs add as stop) instead of silently
     * replacing the destination the rider already chose.
     * Returns whether it was consumed.
     */
    fun onMapTap(at: LatLon): Boolean {
        if (_state.value.navigating) return false
        if (_state.value.destination == null) {
            setDestination(DROPPED_PIN, at)
        } else {
            _state.update { it.copy(pinPromptAt = at) }
        }
        return true
    }

    /** A map long-press always asks what the point is for. Returns whether consumed. */
    fun onMapLongPress(at: LatLon): Boolean {
        if (_state.value.navigating) return false
        _state.update { it.copy(pinPromptAt = at) }
        return true
    }

    /** Rider chose the pin as the destination, replacing any previous one. */
    fun confirmPinAsDestination() {
        val at = _state.value.pinPromptAt ?: return
        _state.update { it.copy(pinPromptAt = null) }
        setDestination(DROPPED_PIN, at)
    }

    /** Rider chose the pin as an intermediate stop. */
    fun confirmPinAsStop() {
        val at = _state.value.pinPromptAt ?: return
        _state.update { it.copy(pinPromptAt = null) }
        addStop(DROPPED_PIN, at)
    }

    /** Rider dismissed the pin prompt; nothing changes. */
    fun dismissPinPrompt() = _state.update { it.copy(pinPromptAt = null) }

    fun addStopResult(hit: PlaceResult) = addStop(hit.label, hit.at)

    /**
     * Add an intermediate stop, routed in order before the destination.
     * Only before navigation starts (a moving route does not change its
     * waypoints under the rider). Duplicates of an existing stop or of
     * the destination are refused quietly.
     */
    fun addStop(label: String, at: LatLon): Boolean {
        val s = _state.value
        var added = false
        when {
            s.navigating -> Unit
            s.stops.size >= MAX_STOPS -> setStatus(NavStatus.TooManyStops)
            s.destination != null && distanceM(s.destination, at) < 1.0 -> Unit
            s.stops.any { distanceM(it.at, at) < 1.0 } -> Unit
            else -> {
                _state.update {
                    it.copy(stops = s.stops + PlaceResult(label, at), status = NavStatus.StopAdded(label))
                }
                recordRecent(label, at)
                added = true
            }
        }
        return added
    }

    fun removeStop(index: Int) {
        val s = _state.value
        if (s.navigating || index !in s.stops.indices) return
        _state.update { it.copy(stops = s.stops.filterIndexed { i, _ -> i != index }) }
    }

    /** Move the stop at [index] by [delta] places (+1 towards the destination). */
    fun moveStop(index: Int, delta: Int) {
        val s = _state.value
        val target = index + delta
        if (s.navigating || index !in s.stops.indices || target !in s.stops.indices) return
        val moved = s.stops.toMutableList().apply {
            val stop = removeAt(index)
            add(target, stop)
        }
        _state.update { it.copy(stops = moved) }
    }

    fun clearStops() {
        if (_state.value.navigating) return
        _state.update { it.copy(stops = emptyList()) }
    }

    private fun setDestination(label: String, at: LatLon) {
        _state.update {
            it.copy(
                destination = at,
                destLabel = label,
                previewAt = at,
                searchResults = emptyList(),
                searchOpen = false,
                status = NavStatus.Found(label),
            )
        }
        recordRecent(label, at)
    }

    private fun recordRecent(label: String, at: LatLon) {
        // Dropped pins are exploratory taps, not places worth recalling:
        // recording each one flooded Recents with identical labels.
        if (label != DROPPED_PIN) {
            recentsStore.add("$label|${at.lat},${at.lon}")
            val recents = recentsStore.load().distinct()
            _state.update { it.copy(recents = recents) }
        }
    }

    fun startNavigation() {
        val s = _state.value
        val from = s.myLoc
        val to = s.destination
        if (from == null || to == null) return
        if (s.navigating || startJob?.isActive == true) return
        setStatus(NavStatus.Routing)
        // Stops route in order between the rider and the destination.
        val waypoints = s.stops.map { it.at } + to
        val firstTargetLabel = s.stops.firstOrNull()?.label ?: s.destLabel
        startJob = scope.launch {
            try {
                val rs = repo.fetchRoutes(from, waypoints)
                // NavRepository never returns an empty list (it throws
                // instead); guard anyway so navigating can't start routeless.
                if (rs.isEmpty()) {
                    setStatus(NavStatus.RoutingFailed(NO_ROUTES_MESSAGE))
                    return@launch
                }
                offRoute.reset()
                legsCompleted = 0
                routeLegBase = 0
                _state.update {
                    it.copy(
                        routes = rs,
                        routeIdx = 0,
                        currentLeg = 0,
                        navigating = true,
                        searchOpen = false,
                        // Background missing: say so (chip stays up as an
                        // alert, with the action to grant it) instead of
                        // freezing silently at the first screen-off.
                        status = if (backgroundLocationMissing()) {
                            NavStatus.BackgroundLocationNeeded
                        } else {
                            NavStatus.Navigating(firstTargetLabel)
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setStatus(NavStatus.RoutingFailed(e.message))
                return@launch
            }
            startTicker()
            runEngine()
        }
    }

    fun selectRoute(index: Int) {
        if (index !in _state.value.routes.indices) return
        _state.update { it.copy(routeIdx = index) }
        // The off-route timer was running against the old route; don't let
        // it fire a reroute on this one.
        offRoute.reset()
        runEngine()
    }

    /** The Stop button and the menu's "Stop navigation". */
    fun stop() {
        stopNav()
        setStatus(NavStatus.Stopped)
    }

    /** Typing in the destination field: debounce, then search live. */
    fun onQueryChanged(query: String) {
        searchGuard.setCurrent(query)
        liveSearchJob?.cancel()
        if (query.isBlank()) {
            _state.update { it.copy(searchResults = emptyList()) }
            return
        }
        liveSearchJob = scope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            runSearch(query)
        }
    }

    companion object {
        /** One engine tick per second, matching the GPS fix interval. */
        const val TICK_INTERVAL_MS = 1_000L

        /** Fixes older than this are treated as starved; see [progressForTick]. */
        const val STALE_FIX_MS = 5_000L

        /**
         * Below this speed the rider counts as parked: dead-reckoning or
         * rerouting on it would invent motion that is not there. 2 m/s
         * (~7 km/h) matches the cluster's own 2 km/h lap thresholds
         * scaled up for GPS noise at a standstill.
         */
        const val MIN_MOVING_MPS = 2f

        private const val MILLIS_PER_SECOND = 1000.0

        /** Debounce for live search-as-you-type; one Nominatim hit per pause. */
        const val SEARCH_DEBOUNCE_MS = 600L

        /** Most intermediate stops one route may carry. */
        const val MAX_STOPS = 8

        /** Arrive at a stop once this close (along-route) before its leg end. */
        private const val STOP_ARRIVE_BEFORE_M = 40.0

        /** ...and up to this far past it, for a fix that lands after the turn. */
        private const val STOP_ARRIVE_AFTER_M = 150.0

        /** ...while actually within this distance of the stop itself. */
        private const val STOP_NEAR_M = 250.0

        fun factory(app: Application): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val prefs = RidePrefs.load(app)
                MapNavViewModel(
                    repo = NavRepository(UrlConnectionHttpGet, NAV_USER_AGENT),
                    location = AndroidLocationSource(app),
                    recentsStore = object : RecentsStore {
                        override fun load() = prefs.recentDestinations
                        override fun add(entry: String) = prefs.addRecentDestination(entry)
                    },
                    hud = object : HudSink {
                        override val provider get() = Session.hud.value.provider
                        override fun update(change: (HudState) -> HudState) = Session.onHud(change)
                        override val clusterSpeedMps: Float? get() =
                            Session.telemetry.value.speedKmh?.let { it / 3.6f }
                    },
                    newAnnouncer = {
                        val guide = VoiceGuide(app)
                        object : Announcer {
                            override fun maybeAnnounce(p: NavProgress) = guide.maybeAnnounce(p)
                            override fun shutdown() = guide.shutdown()
                        }
                    },
                    backgroundLocationMissing = {
                        fun granted(permission: String) =
                            ContextCompat.checkSelfPermission(app, permission) ==
                                PackageManager.PERMISSION_GRANTED
                        LocationPermissionPolicy.backgroundRequest(
                            sdkInt = Build.VERSION.SDK_INT,
                            foregroundGranted = granted(Manifest.permission.ACCESS_FINE_LOCATION) ||
                                granted(Manifest.permission.ACCESS_COARSE_LOCATION),
                            backgroundGranted = granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                        ).isNotEmpty()
                    },
                )
            }
        }
    }
}
