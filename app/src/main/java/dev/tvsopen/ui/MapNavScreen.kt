// In-app navigation: OpenStreetMap view + OSRM route + our own maneuver
// engine feeding the same Session HUD the provider-notification path uses.
// No Google account, no API key: tiles/search/routing hit the fixed public
// OSM/OSRM/Nominatim hosts from dev.tvsopen.nav.maps.NavRepository.
//
// This file renders MapNavViewModel's state and forwards events to it; the
// engine (GPS, routing, reroute, HUD, voice, recents) lives there so a
// configuration change does not end the ride.
//
// Layout is deliberately overlay-based: the map is full-bleed and every
// control floats over it (search pill, maneuver banner, primary action,
// remaining pill, zoom/recenter rail, overflow menu). Stacking panels in a
// column squeezed the map to a strip, especially in landscape.

package dev.tvsopen.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.tvsopen.log.Log
import dev.tvsopen.nav.NavShortCodes
import dev.tvsopen.nav.maps.ExternalDestination
import dev.tvsopen.nav.maps.LatLon
import dev.tvsopen.nav.maps.OsmLinks
import dev.tvsopen.nav.maps.RouteData
import dev.tvsopen.prefs.RidePrefs
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.ScaleBarOverlay
import org.osmdroid.views.overlay.gestures.RotationGestureOverlay
import kotlin.math.abs

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * The overlays of one MapView, kept across updates so a tick moves a
 * marker instead of rebuilding every overlay (and re-projecting the whole
 * route polyline) once a second.
 */
private class MapOverlays {
    var rotation: RotationGestureOverlay? = null
    var events: MapEventsOverlay? = null
    var routeLine: Polyline? = null
    var lineRoute: RouteData? = null
    var destMarker: Marker? = null
    var destAt: LatLon? = null
    val stopMarkers = mutableListOf<Marker>()
    val stopAts = mutableListOf<LatLon?>()
    var meMarker: Marker? = null
    var meAt: LatLon? = null
    var scaleBar: ScaleBarOverlay? = null

    fun all(): List<Overlay> =
        listOfNotNull(rotation, events, routeLine, destMarker, meMarker, scaleBar) + stopMarkers
}

private const val FULL_CIRCLE_DEG = 360f

/** Night-mode scrim over the (always light) OSM tiles; see mapDark below. */
private const val MAP_DARK_SCRIM_ALPHA = 0.5f

/** Map orientation in [0, FULL_CIRCLE_DEG): 0 is north up, increasing clockwise. */
private fun normalizeOrientationDeg(deg: Float): Float {
    var r = deg % FULL_CIRCLE_DEG
    if (r < 0f) r += FULL_CIRCLE_DEG
    return r
}

/**
 * A destination handed in by an external map link: points drop the pin
 * directly; searches seed the field (the caller's live-search effect
 * then runs it). Consumed once applied, so it cannot re-fire on recompose.
 */
@Composable
private fun ExternalDestinationEffect(
    vm: MapNavViewModel,
    dest: ExternalDestination?,
    onQuery: (String) -> Unit,
    onConsumed: () -> Unit,
) {
    LaunchedEffect(dest) {
        val target = dest ?: return@LaunchedEffect
        when (target) {
            is ExternalDestination.Point -> vm.openExternalPoint(target.label, target.at)
            is ExternalDestination.Search -> {
                if (!vm.state.value.searchOpen) vm.toggleSearch()
                onQuery(target.label)
            }
        }
        onConsumed()
    }
}

// The screen is one branchy composition (map, search, steps, dialogs);
// splitting it further churns unrelated UI for a metric.
@Suppress("CyclomaticComplexMethod")
@Composable
fun MapNavScreen(
    onClose: () -> Unit,
    externalDestination: ExternalDestination? = null,
    onExternalConsumed: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val vm: MapNavViewModel = viewModel(
        factory = remember { MapNavViewModel.factory(ctx.applicationContext as Application) },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val route = state.route
    val navigating = state.navigating
    var query by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var showSteps by remember { mutableStateOf(false) }
    var follow by rememberSaveable { mutableStateOf(true) }
    // Manual map orientation (osmdroid degrees); NaN means "auto": heading-up
    // while following during navigation, otherwise keep the current
    // orientation (north-up initially, whatever a two-finger rotate or a
    // pan left it at). Captured when a two-finger rotation gesture ends,
    // set by the rotate menu/compass reset, cleared by recenter.
    var manualOrientation by rememberSaveable { mutableStateOf(Float.NaN) }
    // North-up lock (the rail's North-up/Heading-up toggle): while on, the
    // map is forced to 0° every update, overriding heading-up and manual
    // angles. A two-finger rotate or the rotate menu unlocks it.
    var northLocked by rememberSaveable { mutableStateOf(false) }
    // Map night mode, independent of the app theme (persisted in
    // RidePrefs): a translucent black scrim over the light OSM tiles.
    // CARTO's dark tiles need an API key, so dimming the tiles we already
    // cache is the keyless route; the scrim has no pointer handling, so
    // gestures still reach the map underneath.
    var mapDark by rememberSaveable { mutableStateOf(RidePrefs.load(ctx).mapDarkMode) }
    var shownOrientation by remember { mutableStateOf(0f) }
    val rotatingRef = remember { BooleanArray(1) }
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    val overlays = remember { MapOverlays() }

    // Last programmatic camera centre, used to tell our own setCenter calls
    // apart from user pans in the MapListener (both fire onScroll).
    // Initialised to now so the factory's first setCenter (which also
    // fires onScroll) is treated as programmatic, not a user pan.
    val lastProgrammaticRef = remember { longArrayOf(System.currentTimeMillis()) }

    // Last time a genuine single-finger pan passed touch slop (set by the
    // MapView touch listener, cleared whenever follow is (re)enabled).
    // onScroll cancels follow ONLY when this is set: programmatic centring
    // also fires onScroll, and the initial factory/LaunchedEffect centres
    // can be dispatched asynchronously >500 ms later (observed on device:
    // Follow switched itself Off before anyone touched the map), which a
    // pure timestamp guard cannot tell from a user pan.
    val userPanningRef = remember { LongArray(1) }
    fun centerProgrammatic(map: MapView, at: LatLon) {
        lastProgrammaticRef[0] = System.currentTimeMillis()
        map.controller.setCenter(GeoPoint(at.lat, at.lon))
    }

    fun leave() {
        vm.close()
        onClose()
    }

    /** Open [url] in the rider's browser (OpenStreetMap sign-in/editor). */
    fun openExternal(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Log.w("MapNav", "could not open link: ${it.message}") }
    }

    fun mapCenterNow(): LatLon? =
        mapViewRef?.mapCenter?.let { LatLon(it.latitude, it.longitude) }

    fun mapZoomNow(): Int = (mapViewRef?.zoomLevelDouble ?: 15.0).toInt()

    BackHandler { leave() }
    // GPS and TTS start with the screen. Leaving the screen no longer
    // stops navigation: the engine keeps publishing HUD while the ride
    // continues (reconnect resume + screen-off guidance), and only the
    // explicit Stop action (or ViewModel clearing) ends it.
    DisposableEffect(vm) {
        vm.onScreenShown()
        onDispose {
            if (ctx.findActivity()?.isChangingConfigurations != true) vm.onScreenHidden()
        }
    }

    // Live search-as-you-type: every keystroke (re)arms the ViewModel's
    // debounced search; the stale-result guard drops out-of-order hits.
    LaunchedEffect(query) {
        if (state.searchOpen && !navigating) vm.onQueryChanged(query)
    }

    ExternalDestinationEffect(
        vm = vm,
        dest = externalDestination,
        onQuery = { query = it },
        onConsumed = onExternalConsumed,
    )

    // An external link arrived mid-route: never silently overwrite the
    // active navigation; the rider chooses.
    state.replacePromptLabel?.let { label ->
        AlertDialog(
            onDismissRequest = { vm.dismissReplaceExternal() },
            title = { Text("Replace active route?") },
            text = { Text("Navigation is in progress. Replace it with \u201C$label\u201D?") },
            confirmButton = {
                TextButton(onClick = { vm.confirmReplaceExternal() }) { Text("Replace") }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissReplaceExternal() }) { Text("Keep current route") }
            },
        )
    }

    // A dropped/long-pressed pin with a destination already set: the rider
    // chooses what the point is for, including adding a place there on
    // OpenStreetMap (sign-in happens in the browser; see OsmLinks).
    state.pinPromptAt?.let { pin ->
        AlertDialog(
            onDismissRequest = { vm.dismissPinPrompt() },
            title = { Text("Dropped pin") },
            text = { Text("Navigate to this pin, add it as a stop, or add a place there on OpenStreetMap.") },
            confirmButton = {
                TextButton(onClick = { vm.confirmPinAsDestination() }) { Text("Navigate here") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { vm.confirmPinAsStop() }) { Text("Add as stop") }
                    TextButton(onClick = {
                        openExternal(OsmLinks.editorUrl(pin, mapZoomNow()))
                        vm.dismissPinPrompt()
                    }) { Text("Add place on OSM") }
                    TextButton(onClick = { vm.dismissPinPrompt() }) { Text("Cancel") }
                }
            },
        )
    }

    // A started navigation is a fresh follow session: forget any pan
    // recorded before it.
    LaunchedEffect(navigating) {
        if (navigating) userPanningRef[0] = 0
    }

    // Osmdroid asks hosts to forward resume/pause to the MapView; the
    // matching pause and detach on removal are in the AndroidView's onRelease.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(mapViewRef, lifecycleOwner) {
        val map = mapViewRef
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                // onScreenShown also re-checks the permission statuses on
                // re-entry (return from the permission dialog/Settings).
                Lifecycle.Event.ON_RESUME -> {
                    map?.onResume()
                    vm.onScreenShown()
                }
                Lifecycle.Event.ON_PAUSE -> map?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Center on GPS once when the first fix arrives; after that, only the
    // recenter button (or follow-while-navigating) moves the camera.
    LaunchedEffect(state.myLoc, mapViewRef) {
        val at = state.myLoc
        val map = mapViewRef
        if (at != null && map != null && !vm.centeredInitially) {
            centerProgrammatic(map, at)
            vm.centeredInitially = true
        }
    }

    // Picking a place flies the camera to it, so the rider can SEE the
    // destination (and judge the search hit) before starting — the pin
    // alone was useless when the destination was kilometres off-screen.
    LaunchedEffect(state.previewAt, mapViewRef) {
        val at = state.previewAt
        val map = mapViewRef
        if (at != null && map != null && !navigating) {
            lastProgrammaticRef[0] = System.currentTimeMillis()
            if (map.zoomLevelDouble < 14.0) map.controller.setZoom(14.0)
            map.controller.animateTo(GeoPoint(at.lat, at.lon))
        }
    }

    // ---- Full-bleed map with floating overlays ---------------------------
    // Everything except the map itself is a small pill/card anchored to an
    // edge, so the map keeps the whole screen in portrait AND landscape.
    Box(Modifier.fillMaxSize()) {
        // CARTO dark tiles now require an API key (watermarked "API KEY
        // REQUIRED" tiles in testing), so both themes use the standard
        // keyless OSM tiles; only the app chrome goes dark. The MapView is
        // therefore not keyed on the theme.
        AndroidView(
            // Clip: heading rotation draws the map outside its
            // layout bounds, which would cover the overlays.
            modifier = Modifier.fillMaxSize().clipToBounds(),
            factory = { context ->
                Configuration.getInstance().userAgentValue = context.packageName
                MapView(context).apply {
                    // Detach is explicit, in onRelease below, rather than
                    // implied by every detach from the window.
                    setDestroyMode(false)
                    // Pinch-to-zoom is OFF by default in osmdroid:
                    // setMultiTouchControls(true) creates the
                    // MultiTouchController that handles it.
                    setMultiTouchControls(true)
                    // Two-finger rotation needs osmdroid's gesture overlay
                    // on top of multitouch: without it nothing consumes the
                    // rotate gesture and the map stays north/heading-up.
                    val rotationOverlay = RotationGestureOverlay(this).apply { setEnabled(true) }
                    overlays.rotation = rotationOverlay
                    // Scale bar, raised a little off the bottom-left corner
                    // so the Start button does not sit on it.
                    val scaleBarOverlay = ScaleBarOverlay(this).apply {
                        setAlignBottom(true)
                        setScaleBarOffset(12, 140)
                    }
                    overlays.scaleBar = scaleBarOverlay
                    // Record genuine pans: a single-finger drag past
                    // touch slop. Pinch (2 pointers) and taps don't
                    // count — zooming must not cancel follow. Returning
                    // false leaves the event for osmdroid's own handling.
                    // Two-finger gestures also mark a rotation in progress:
                    // the update block must not fight the gesture with
                    // heading-up, and on release the map's orientation
                    // becomes the manual one.
                    val touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop
                    var downX = 0f
                    var downY = 0f
                    var sawTwoPointers = false
                    val thisMap = this
                    setOnTouchListener { _, ev ->
                        when (ev.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                downX = ev.x
                                downY = ev.y
                            }
                            MotionEvent.ACTION_POINTER_DOWN -> {
                                if (ev.pointerCount >= 2) {
                                    sawTwoPointers = true
                                    rotatingRef[0] = true
                                }
                            }
                            MotionEvent.ACTION_MOVE -> {
                                if (ev.pointerCount == 1 &&
                                    kotlin.math.hypot(ev.x - downX, ev.y - downY) > touchSlopPx
                                ) {
                                    userPanningRef[0] = System.currentTimeMillis()
                                }
                            }
                            MotionEvent.ACTION_UP -> {
                                if (sawTwoPointers) {
                                    sawTwoPointers = false
                                    rotatingRef[0] = false
                                    northLocked = false
                                    thisMap.post { manualOrientation = thisMap.getMapOrientation() }
                                }
                            }
                        }
                        false
                    }
                    // Panning stops follow mode (like Google Maps):
                    // without this the camera yanked the user back to
                    // their position on every GPS tick, making the map
                    // impossible to explore. Zoom does not cancel follow.
                    addMapListener(object : org.osmdroid.events.MapAdapter() {
                        override fun onScroll(event: org.osmdroid.events.ScrollEvent): Boolean {
                            // Cancel follow only for a genuine user pan:
                            // a pan was recorded AND this scroll is not
                            // the echo of our own recent centring. The
                            // pan flag is cleared whenever follow is
                            // re-enabled, so echoes of the recenter jump
                            // itself can't re-cancel it.
                            val now = System.currentTimeMillis()
                            if (userPanningRef[0] > 0 &&
                                now - lastProgrammaticRef[0] > 500
                            ) {
                                follow = false
                            }
                            return false
                        }
                    })
                    setTileSource(TileSourceFactory.MAPNIK)
                    // A MapView rebuilt after a configuration change picks
                    // up where the last one was; a fresh visit starts at the
                    // best known point (restored camera, then live state),
                    // and the first-fix effect centres once GPS arrives.
                    // No hard-coded fallback centre: none is right for
                    // every rider, and a wrong one frames the wrong place.
                    val cam = vm.camera
                    controller.setZoom(cam?.zoom ?: 15.0)
                    val startAt = cam?.center
                        ?: vm.state.value.myLoc
                        ?: vm.state.value.destination
                        ?: vm.state.value.route?.points?.firstOrNull()
                    if (startAt != null) {
                        controller.setCenter(GeoPoint(startAt.lat, startAt.lon))
                    }
                    mapViewRef = this
                }
            },
            update = { map ->
                val events = overlays.events ?: MapEventsOverlay(object : MapEventsReceiver {
                    override fun singleTapConfirmedHelper(p: GeoPoint): Boolean =
                        vm.onMapTap(LatLon(p.latitude, p.longitude))

                    override fun longPressHelper(p: GeoPoint): Boolean =
                        vm.onMapLongPress(LatLon(p.latitude, p.longitude))
                }).also { overlays.events = it }

                // Route line: one Polyline, re-pointed only when the route
                // object changes (start, reroute, alternative).
                if (route == null) {
                    overlays.lineRoute = null
                } else if (route !== overlays.lineRoute) {
                    val line = overlays.routeLine ?: Polyline(map).also { overlays.routeLine = it }
                    line.setPoints(route.points.map { GeoPoint(it.lat, it.lon) })
                    overlays.lineRoute = route
                }

                val dest = state.destination
                val destMarker = dest?.let { d ->
                    val m = overlays.destMarker ?: Marker(map).also { overlays.destMarker = it }
                    if (d != overlays.destAt) {
                        m.position = GeoPoint(d.lat, d.lon)
                        overlays.destAt = d
                    }
                    if (m.title != state.destLabel) m.title = state.destLabel
                    m
                }

                // One numbered marker per intermediate stop, trimmed/extended
                // to match the stops list each update.
                while (overlays.stopMarkers.size < state.stops.size) {
                    overlays.stopMarkers.add(Marker(map))
                    overlays.stopAts.add(null)
                }
                while (overlays.stopMarkers.size > state.stops.size) {
                    overlays.stopMarkers.removeAt(overlays.stopMarkers.lastIndex)
                    overlays.stopAts.removeAt(overlays.stopAts.lastIndex)
                }
                val stopMarkers = state.stops.mapIndexed { i, stop ->
                    val m = overlays.stopMarkers[i]
                    if (overlays.stopAts[i] != stop.at) {
                        m.position = GeoPoint(stop.at.lat, stop.at.lon)
                        overlays.stopAts[i] = stop.at
                    }
                    val title = "Stop ${i + 1}: ${stop.label}"
                    if (m.title != title) m.title = title
                    m
                }

                val at = state.myLoc
                val meMarker = at?.let { a ->
                    val m = overlays.meMarker ?: Marker(map).also {
                        it.title = "You"
                        overlays.meMarker = it
                    }
                    if (a != overlays.meAt) {
                        m.position = GeoPoint(a.lat, a.lon)
                        overlays.meAt = a
                    }
                    m
                }

                // Z-order: rotation gestures, taps, route, stops,
                // destination, you, scale bar on top.
                val wanted: List<Overlay> = listOfNotNull(
                    overlays.rotation,
                    events,
                    overlays.routeLine?.takeIf { route != null },
                ) + stopMarkers + listOfNotNull(destMarker, meMarker, overlays.scaleBar)
                if (map.overlays.toList() != wanted) {
                    map.overlays.clear()
                    map.overlays.addAll(wanted)
                }

                if (at != null && follow && navigating) {
                    // Follow only drives the camera while navigating;
                    // before that the rider explores freely (the
                    // recenter button jumps back to GPS position).
                    centerProgrammatic(map, at)
                }

                // Orientation: a manual angle (two-finger rotate, rotate
                // menu, compass reset) always wins. Without one, heading-up
                // applies only while following during navigation, and
                // otherwise the current orientation is left alone — a pan
                // or a rotate the rider did by hand must not snap the map
                // back to north on the next GPS tick.
                val manual = manualOrientation.takeIf { !it.isNaN() }
                if (!rotatingRef[0]) {
                    when {
                        northLocked -> {
                            if (abs(map.getMapOrientation()) > 0.01f) {
                                map.setMapOrientation(0f)
                            }
                        }
                        manual != null -> {
                            if (abs(map.getMapOrientation() - manual) > 0.01f) {
                                map.setMapOrientation(manual)
                            }
                        }
                        follow && navigating -> {
                            val b = state.bearingDeg
                            val target = if (b != null) -b else 0f
                            if (abs(map.getMapOrientation() - target) > 0.01f) {
                                map.setMapOrientation(target)
                            }
                        }
                        else -> Unit
                    }
                }
                // Publish the live orientation for the compass label,
                // guarded so an unchanged map does not recompose per tick.
                val liveOrientation = map.getMapOrientation()
                if (abs(liveOrientation - shownOrientation) > 0.5f) {
                    shownOrientation = liveOrientation
                }
                map.invalidate()
            },
            onRelease = { map ->
                // Keep the camera only for the MapView that replaces this
                // one after a configuration change.
                if (ctx.findActivity()?.isChangingConfigurations == true) {
                    val c = map.mapCenter
                    vm.camera = MapCamera(LatLon(c.latitude, c.longitude), map.zoomLevelDouble)
                }
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    map.onPause()
                }
                // Overlays not on the map at this moment would miss the
                // detach the map gives its own.
                val onMap = map.overlays.toList()
                overlays.all().filter { o -> onMap.none { it === o } }.forEach { it.onDetach(map) }
                map.onDetach()
                if (mapViewRef === map) mapViewRef = null
            },
        )

        // Night-mode scrim (independent of the app theme): dims the light
        // OSM tiles under the controls. No pointer modifiers, so touches
        // still land on the MapView beneath.
        if (mapDark) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = MAP_DARK_SCRIM_ALPHA)),
            )
        }

        // Top edge: Close / destination-or-search / Menu, then (when
        // relevant) the search card, the status chip and the maneuver banner.
        Column(
            Modifier.align(Alignment.TopStart).fillMaxWidth().padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Surface(tonalElevation = 4.dp) {
                    TextButton(onClick = { leave() }) { Text("Close") }
                }
                if (!navigating) {
                    Surface(tonalElevation = 4.dp) {
                        TextButton(onClick = { vm.toggleSearch() }) {
                            Text(if (state.searchOpen) "Hide search" else "Search destination")
                        }
                    }
                } else {
                    Surface(tonalElevation = 4.dp) {
                        Text(
                            if (state.stops.isEmpty()) {
                                "To: ${state.destLabel}"
                            } else {
                                "To: ${state.currentTargetLabel} · " +
                                    "stop ${state.currentLeg + 1}/${state.stops.size + 1}"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
                Box {
                    Surface(tonalElevation = 4.dp) {
                        TextButton(onClick = { menuOpen = true }) { Text("Menu") }
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(if (follow) "Follow: On" else "Follow: Off") },
                            onClick = {
                                follow = !follow
                                if (follow) userPanningRef[0] = 0
                                menuOpen = false
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("⟲ Rotate map 15°") },
                            onClick = {
                                northLocked = false
                                manualOrientation = normalizeOrientationDeg(shownOrientation) - 15f
                                menuOpen = false
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("⟳ Rotate map 15°") },
                            onClick = {
                                northLocked = false
                                manualOrientation = normalizeOrientationDeg(shownOrientation) + 15f
                                menuOpen = false
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Reset map north up") },
                            onClick = {
                                northLocked = true
                                menuOpen = false
                            },
                        )
                        if (route != null) {
                            DropdownMenuItem(
                                text = { Text("Steps") },
                                onClick = {
                                    showSteps = true
                                    menuOpen = false
                                },
                            )
                        }
                        state.routes.forEachIndexed { i, r ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Route ${i + 1} · ${fmtDistance(r.totalDistanceM)} · " +
                                            "${(r.totalDurationS / 60).toInt()} min" +
                                            (if (i == state.routeIdx) " ✓" else "")
                                    )
                                },
                                onClick = {
                                    vm.selectRoute(i)
                                    menuOpen = false
                                },
                            )
                        }
                        // OpenStreetMap in the browser: signing in and
                        // editing happen on osm.org; nothing is stored here.
                        DropdownMenuItem(
                            text = { Text("OpenStreetMap login") },
                            onClick = {
                                openExternal(OsmLinks.LOGIN_URL)
                                menuOpen = false
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Add a place on OpenStreetMap") },
                            onClick = {
                                val at = state.pinPromptAt ?: state.destination
                                    ?: mapCenterNow() ?: state.myLoc
                                if (at != null) openExternal(OsmLinks.editorUrl(at, mapZoomNow()))
                                menuOpen = false
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Edit this area on OpenStreetMap") },
                            onClick = {
                                val at = mapCenterNow() ?: state.myLoc
                                if (at != null) openExternal(OsmLinks.editorUrl(at, mapZoomNow()))
                                menuOpen = false
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Report a map problem") },
                            onClick = {
                                val at = mapCenterNow() ?: state.myLoc
                                if (at != null) openExternal(OsmLinks.noteUrl(at, mapZoomNow()))
                                menuOpen = false
                            },
                        )
                        state.destination?.let { destAt ->
                            DropdownMenuItem(
                                text = { Text("Open destination on OpenStreetMap") },
                                onClick = {
                                    openExternal(OsmLinks.placeUrl(destAt))
                                    menuOpen = false
                                },
                            )
                        }
                        if (navigating) {
                            DropdownMenuItem(
                                text = { Text("Stop navigation") },
                                onClick = {
                                    vm.stop()
                                    menuOpen = false
                                },
                            )
                        }
                    }
                }
            }

            if (!navigating && state.searchOpen) {
                Surface(tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(8.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it }, // triggers live search via LaunchedEffect
                                label = { Text("Destination") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { vm.runSearch(query) }),
                                trailingIcon = {
                                    if (state.status is NavStatus.Searching) {
                                        CircularProgressIndicator(Modifier.padding(8.dp))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            Button(onClick = { vm.runSearch(query) }) { Text("Search") }
                        }
                        if (state.searchResults.isNotEmpty()) {
                            Column(
                                Modifier.heightIn(max = 240.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                state.searchResults.forEach { hit ->
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TextButton(
                                            onClick = { vm.pickResult(hit) },
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Text(hit.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                        TextButton(onClick = { vm.addStopResult(hit) }) {
                                            Text("+ Stop")
                                        }
                                    }
                                }
                            }
                        } else if (query.isBlank() && state.recents.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Entries are distinct (the ViewModel dedupes them).
                                items(state.recents, key = { it }) { entry ->
                                    val label = entry.substringBefore("|")
                                    FilterChip(
                                        selected = false,
                                        onClick = { vm.pickRecent(entry) },
                                        label = { Text("Recent: $label") },
                                    )
                                }
                            }
                        }
                        // Intermediate stops, in driving order: reorder with
                        // the arrows, remove with ×. They route before the
                        // destination; add more from search (+ Stop), a map
                        // tap, or a long-press.
                        if (state.stops.isNotEmpty()) {
                            Text(
                                "Stops",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                            state.stops.forEachIndexed { i, stop ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "${i + 1}. ${stop.label}",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = { vm.moveStop(i, -1) },
                                        enabled = i > 0,
                                    ) { Text("↑") }
                                    TextButton(
                                        onClick = { vm.moveStop(i, 1) },
                                        enabled = i < state.stops.lastIndex,
                                    ) { Text("↓") }
                                    TextButton(onClick = { vm.removeStop(i) }) { Text("×") }
                                }
                            }
                            TextButton(onClick = { vm.clearStops() }) { Text("Clear stops") }
                        }
                    }
                }
            }

            // Status chip: always visible before navigating (search/routing
            // feedback); while navigating only when something changed
            // (rerouting / failure), since "Navigating to X" duplicates the
            // destination pill.
            if (state.showStatus) {
                Surface(tonalElevation = 4.dp) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            state.status.text,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        // The two permission statuses carry their own fix:
                        // precise foreground via the system dialog, background
                        // via the dialog (API 29) or Settings (30+). Without
                        // these the chip was a dead end — first-run denial, or
                        // an Approximate-only grant, left no way back.
                        val needsForeground =
                            state.status == NavStatus.LocationPermissionNeeded
                        if (needsForeground || state.status == NavStatus.BackgroundLocationNeeded) {
                            TextButton(onClick = {
                                val perms = (ctx.findActivity() as? MainActivity)?.permissionCoordinator
                                if (needsForeground) {
                                    perms?.requestLocation()
                                } else {
                                    perms?.requestBackgroundLocation()
                                }
                            }) {
                                Text(if (needsForeground) "Grant" else "Allow")
                            }
                        }
                    }
                }
            }

            // Maneuver banner: one glance while riding — big arrow glyph,
            // big countdown, full instruction (never ellipsised away),
            // and a freshness line so a frozen GPS is obvious at a peek.
            state.progress?.takeIf { navigating }?.let { p ->
                val staleSec = vm.staleFixAge() / 1000
                Surface(
                    tonalElevation = 4.dp,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier
                            .height(IntrinsicSize.Min)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            NavShortCodes.uiArrow(p.pictogram),
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                fmtDistance(p.distanceMeters.toDouble()),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                p.instruction,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (staleSec > 0) "⚠ GPS ${staleSec}s old" else "GPS live",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (staleSec > 0) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }

        // Right edge: zoom + recenter rail, thumb-reachable mid-map.
        Column(
            Modifier.align(Alignment.CenterEnd).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(onClick = { mapViewRef?.controller?.zoomIn() }) { Text("+") }
            OutlinedButton(onClick = { mapViewRef?.controller?.zoomOut() }) { Text("−") }
            OutlinedButton(
                onClick = {
                    follow = true
                    // Recenter re-engages auto orientation (heading-up
                    // while navigating): a manual rotation is forgotten.
                    northLocked = false
                    manualOrientation = Float.NaN
                    userPanningRef[0] = 0
                    val at = state.myLoc
                    val map = mapViewRef
                    if (at != null && map != null) centerProgrammatic(map, at)
                },
            ) { Text("◎") }
            // Compass: shows the live map orientation; tap locks north-up.
            OutlinedButton(onClick = { northLocked = true }) {
                Text("${normalizeOrientationDeg(shownOrientation).toInt()}° N")
            }
            // Orientation mode toggle: always north-up vs follow the
            // heading (heading-up while navigating). A manual two-finger
            // angle reads as "Manual" until this is tapped.
            OutlinedButton(onClick = {
                if (northLocked) {
                    northLocked = false
                    manualOrientation = Float.NaN
                } else {
                    northLocked = true
                }
            }) {
                Text(
                    when {
                        northLocked -> "North-up"
                        manualOrientation.isNaN() -> "Heading-up"
                        else -> "Manual"
                    },
                )
            }
            // Map night mode, independent of the app theme (persisted).
            OutlinedButton(onClick = {
                mapDark = !mapDark
                RidePrefs.load(ctx).mapDarkMode = mapDark
            }) {
                Text(if (mapDark) "Dark ✓" else "Dark")
            }
        }

        // Bottom-left: the primary action, one tap, out of the map's way.
        Box(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            if (!navigating) {
                Button(
                    enabled = state.myLoc != null && state.destination != null,
                    onClick = { vm.startNavigation() },
                ) { Text("Start") }
            } else {
                OutlinedButton(onClick = { vm.stop() }) { Text("Stop") }
            }
        }

        // Bottom-center: remaining / ETA / speed, one compact pill.
        if (navigating) {
            val p = state.progress
            Surface(
                tonalElevation = 4.dp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
            ) {
                Text(
                    "Remaining ${fmtDistance(p?.remainingMeters ?: 0.0)} · ETA " +
                        "${fmtClockEta(p?.etaMinutes ?: 0)} · ${state.speedKmh.toInt()} km/h",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }

    // Steps live in a dialog now, not a permanent strip under the map.
    if (showSteps) {
        route?.let { r ->
            AlertDialog(
                onDismissRequest = { showSteps = false },
                title = { Text("Steps") },
                text = {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                        // Position plus start along the route: unique
                        // within a route.
                        itemsIndexed(r.steps, key = { i, step -> "$i@${step.startAlongM}" }) { _, step ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    step.instruction,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    fmtDistance(step.distanceM),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSteps = false }) { Text("Close") }
                },
            )
        }
    }
}
