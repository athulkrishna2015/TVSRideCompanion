package dev.tvsopen.transport

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.tvsopen.session.ParkedInfo
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import dev.tvsopen.Nucleus
import dev.tvsopen.R
import dev.tvsopen.log.Log
import dev.tvsopen.nav.MapsNotificationListener
import dev.tvsopen.nav.NavInstruction
import dev.tvsopen.nav.NavigationBridge
import dev.tvsopen.prefs.RidePrefs
import dev.tvsopen.protocol.Command
import dev.tvsopen.protocol.FrameWriter
import dev.tvsopen.protocol.DashState
import dev.tvsopen.protocol.DecodedFrame
import dev.tvsopen.protocol.DriverRegistry
import dev.tvsopen.protocol.Field
import dev.tvsopen.protocol.FrameCodec
import dev.tvsopen.protocol.NtorqDriver
import dev.tvsopen.protocol.ProtocolDriver
import dev.tvsopen.protocol.VehicleModel
import dev.tvsopen.session.ClusterAlert
import dev.tvsopen.session.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the BLE link and the HUD alive for as long as the session runs.
 *
 * A foreground service, because a ride outlasts any background execution
 * window and the cluster drops the link the moment the presence packet stops.
 */
class RideService : android.app.Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var bridge: NavigationBridge? = null
    /** Driver for the current link; needed outside connect() by the rider-name send. */
    private var driver: ProtocolDriver? = null
    /** Replays cluster media keys and call-switch presses on the phone. */
    private var mediaKeys: MediaKeys? = null
    private var callButtons: CallButtons? = null
    /**
     * Last call-switch value seen on 0x10 byte 12.
     *
     * The cluster repeats the switch inside a ~50 Hz stream, so acting on every
     * frame would answer and hang up twenty times in half a second. Only a
     * change from 0 to a command value is a press.
     */
    private var lastCallSwitch = 0
    /**
     * Held while connected, released on disconnect and on teardown.
     *
     * A foreground service alone does not keep the CPU awake: with the screen
     * off the coroutines driving the 2 s keepalive and 0.75 s nav control stall,
     * the cluster times out the HUD (the control frame is a liveness signal),
     * and then the link. The Doze exemption keeps the system from killing us;
     * this keeps us actually running. Partial, not full — the screen stays off.
     */
    @Volatile private var linkWakeLock: PowerManager.WakeLock? = null
    private val wakeLockGuard = Any()

    /** True after a CONNECTED state, so a disconnect records where the scooter was left. */
    private var hadLiveLink = false

    /** What the link state machine asks of this service; each line is what used to run inline. */
    @Suppress("TooManyFunctions") // implements LinkHost, one method per side effect
    private val host = object : LinkHost {
        override fun enterForeground() { this@RideService.enterForeground() }
        override fun rememberConnection(address: String, model: VehicleModel) {
            RidePrefs.load(this@RideService).updateLastConnection(address, model.name)
        }
        override fun publish(state: ConnectionState, model: VehicleModel, address: String?) {
            Session.onConnection(state, model, address)
        }
        override fun publishedState(): ConnectionState = Session.connection.value.state
        // A live route keeps reconnect attempts running past the official
        // ten (see LinkController.scheduleReconnect): scooter off/on
        // mid-route must resume by itself, however long the gap.
        override fun navigationActive(): Boolean = Session.hud.value.active
        override fun notify(text: String) { this@RideService.notify(text) }
        override fun stopBridgeLoops() {
            bridge?.stopKeepalive()
            bridge?.stopNavigation()
        }
        override fun releaseWakeLock() { this@RideService.releaseWakeLock() }
        override fun prepareLink(transport: ClusterTransport, model: VehicleModel): LinkSession =
            this@RideService.prepareLink(transport, model)
        override fun recordParked() { recordParkedIfPossible() }
        override fun forgetDriver() { driver = null }
        override fun forgetBridge() { bridge = null }
    }

    /**
     * The link state machine: connect requests, unexpected-drop recovery,
     * deliberate disconnect. Its retries and switch run on [scope], as they
     * always did, so `scope.cancel()` in [onDestroy] still stops them.
     */
    private val link = LinkController(
        newTransport = { ScooterBleService(applicationContext) },
        scheduler = CoroutineLinkScheduler(scope),
        host = host,
    )

    private fun holdWakeLock() {
        // Serialised with releaseWakeLock: an unsynchronised
        // check-assign-acquire racing a release could orphan a held lock
        // that nothing references again.
        synchronized(wakeLockGuard) {
            if (linkWakeLock?.isHeld == true) return
            val pm = getSystemService(PowerManager::class.java) ?: return
            linkWakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "TVSRide:link",
            ).apply {
                setReferenceCounted(false)
                acquire()
            }
            Log.i(TAG, "wake lock held for link lifetime")
        }
    }

    private fun releaseWakeLock() {
        synchronized(wakeLockGuard) {
            runCatching { if (linkWakeLock?.isHeld == true) linkWakeLock?.release() }
            linkWakeLock = null
        }
    }

    override fun onCreate() {
        super.onCreate()
        // The log file sink and the ride log are attached in TvsApp.onCreate,
        // which has always run by the time any component is created.
        val appVersion = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrDefault("unknown")
        Log.i(TAG, "service created (sdk ${Build.VERSION.SDK_INT}, " +
            "app $appVersion)")
        // Caller ID for calls whose dialer posts no notification.
        phoneState.start()

        // A `connectedDevice` foreground service needs BLUETOOTH_CONNECT or
        // BLUETOOTH_SCAN to be *granted*, not merely declared. Starting it
        // before the permission dialog is answered throws SecurityException
        // here, so degrade instead of throwing.
        //
        // Note this catch only covers the synchronous SecurityException. A
        // rejected *notification* is reported asynchronously by the system as a
        // RemoteServiceException and cannot be caught here — that is why
        // `buildNotification` creates the channel itself.
        try {
            startForegroundTyped("Starting…")
        } catch (e: SecurityException) {
            // Not necessarily Bluetooth. On Android 14+ a location-typed
            // startForeground from the background (the boot receiver) is
            // refused without background-location eligibility even when
            // while-in-use location is granted — observed 2026-12-13 via
            // MY_PACKAGE_REPLACED: the typed start was refused, the old
            // log blamed BLUETOOTH_CONNECT, stopSelf ran, and the boot
            // resume died before connecting. Retry connectedDevice-only
            // (the link is the point of the service); connect() re-tries
            // the widened type via enterForeground() once foregrounded.
            Log.w(TAG, "typed startForeground refused: ${e.message}; " +
                "retrying connectedDevice only")
            try {
                startForegroundConnectedDeviceOnly("Starting…")
            } catch (e2: SecurityException) {
                Log.e(TAG, "cannot enter foreground: ${e2.message}; stopping rather than idling")
                // Stopping is the point. If we keep running after a refused
                // startForeground, Android kills the whole app ~10s later with
                // ForegroundServiceDidNotStartInTimeException — a crash that
                // blames whichever Compose handler happened to start the
                // service, rather than the missing permission. MainActivity
                // checks first, so reaching this means we were started some
                // other way.
                stopSelf()
                return
            }
        }
    }

    /**
     * Enter foreground with the `location` type included only when a
     * location permission is actually granted.
     *
     * The in-app navigation engine consumes GPS updates with the screen
     * off; on Android 14+ a `connectedDevice`-only foreground service gets
     * no background location delivery, so the HUD froze at its last
     * instruction while the rider kept moving. Declaring the type
     * unconditionally would crash `startForeground` for riders who denied
     * location, hence the runtime check (the manifest declares both types;
     * the call passes a subset).
     */
    private fun startForegroundTyped(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val locGranted =
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
            val type = if (locGranted) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            }
            startForeground(NOTIF_ID, notification, type)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    /** connectedDevice-only entry: fallback when the location type is refused. */
    private fun startForegroundConnectedDeviceOnly(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    /** Called once the activity has the runtime BLE permissions. */
    private fun enterForeground() {
        enterForegroundWithFallback("Connecting…")
    }

    /**
     * Typed startForeground, falling back to connectedDevice-only when the
     * location type is refused (background start without background-location
     * eligibility). Shared by onCreate and every onStartCommand delivery:
     * Android arms its ~5 s startForeground deadline on *every*
     * startForegroundService() call — including redundant replays to an
     * already-foreground service (the find-my replay on reconnect/resume
     * crashed the app on Android 15, 2026-12-15, because those action
     * branches never answered with startForeground()).
     */
    private fun enterForegroundWithFallback(text: String) {
        try {
            startForegroundTyped(text)
        } catch (e: SecurityException) {
            Log.w(TAG, "typed startForeground refused: ${e.message}; " +
                "retrying connectedDevice only")
            runCatching { startForegroundConnectedDeviceOnly(text) }
                .onFailure { Log.w(TAG, "foreground still refused: ${it.message}") }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Answer every startForegroundService delivery with startForeground()
        // (except DISCONNECT, which stops the service anyway) — see
        // enterForegroundWithFallback. Without this, replayed actions
        // (find-my/rider-name) arm the FGS timeout with no response.
        if (intent?.action != ACTION_DISCONNECT && intent?.action != ACTION_EXIT) {
            val fgText =
                if (link.transport?.state?.value == ConnectionState.CONNECTED) "Connected"
                else "Starting…"
            enterForegroundWithFallback(fgText)
        }
        // Re-check on every delivery: the watcher needs READ_PHONE_STATE,
        // which the rider may grant (first-run prompts, More screen) while
        // this service is already running — onCreate alone would leave
        // telephony caller ID dead until the next service restart.
        // start() is a no-op once registered.
        phoneState.start()
        when (intent?.action) {
            ACTION_CONNECT -> handleConnect(intent)
            ACTION_FIND_MY -> bridge?.setFindMyScooter(true)
            ACTION_STOP_FIND_MY -> bridge?.setFindMyScooter(false)
            ACTION_START_NAV -> bridge?.startNavigation()
            ACTION_STOP_NAV -> bridge?.stopNavigation(sendEndFrames = true)
            ACTION_UPDATE_RIDER_NAME -> sendRiderNameIfConnected()
            ACTION_DISCONNECT, ACTION_EXIT -> {
                handleStopAction(intent.action)
                return START_NOT_STICKY
            }
            // START_STICKY delivers a null intent after the process is killed.
            // Falling through leaves the service alive and foregrounded with no
            // link, which looks connected on the dash and never recovers. Re-open
            // the last known cluster instead; harmless when there is none.
            null -> resumeLastConnection()
            else -> Log.w(TAG, "unknown action ${intent?.action}; ignoring")
        }
        return START_STICKY
    }

    private fun handleConnect(intent: Intent) {
        val address = intent.getStringExtra(EXTRA_ADDRESS)
        if (address.isNullOrBlank()) {
            Log.w(TAG, "connect requested without an address; ignoring")
            return
        }
        val model = vehicleModelOrNull(intent.getStringExtra(EXTRA_MODEL))
            ?: VehicleModel.DEFAULT_MODEL
        link.connect(address, model)
    }

    /**
     * Re-open the last link, if one is remembered and ride mode is still on.
     *
     * This is what makes `START_STICKY` and `RECEIVE_BOOT_COMPLETED` mean
     * something: both start this service without an address, and without this
     * the app would come back to life doing nothing.
     */
    private fun resumeLastConnection() {
        val prefs = RidePrefs.load(this)
        val address = prefs.lastAddress
        if (address.isNullOrBlank()) {
            Log.i(TAG, "sticky restart with no remembered cluster; idling")
            return
        }
        if (!prefs.resumeOnBoot && link.transport?.let { it.state.value == ConnectionState.CONNECTED } != true) {
            // Only resume automatically when the user opted in; otherwise stay
            // idle rather than silently reattaching to their scooter.
            Log.i(TAG, "sticky restart; not resuming (resume-on-boot is off)")
            return
        }
        val model = vehicleModelOrNull(prefs.lastModelId)
            ?: VehicleModel.DEFAULT_MODEL
        Log.i(TAG, "sticky restart; resuming $address")
        link.connect(address, model)
    }

    /**
     * The service side of one link, built by [link] just before it asks the
     * transport to connect: the driver, the nav bridge and their collectors.
     */
    private fun prepareLink(transport: ClusterTransport, model: VehicleModel): LinkSession {
        // Driven by `sharesNtorqProtocol()`, not by listing models here. This
        // used to special-case `VehicleModel.NTORQ` and defer everything else to
        // the registry, which is a second list that has to agree with the one
        // `Nucleus` registers from — and it silently did not when the Ntorq 125
        // Race was added, because a miss here means the generic profile and a
        // dashboard full of `—` rather than an error. One source of truth.
        val driver = if (model.sharesNtorqProtocol()) {
            NtorqDriver(model)
        } else {
            DriverRegistry.forModel(model)
        }
        transport.codec = model.frameCodec()
        if (transport.codec != FrameCodec.Plain) {
            Log.i(TAG, "frames for ${model.displayName} are unscrambled in the transport")
        }
        // Rider-configurable cadences (More → Connection); read here, at
        // link preparation, so a settings change applies on the next connect.
        val cadencePrefs = RidePrefs.load(this)
        val b = NavigationBridge(
            transport,
            scope,
            driver,
            controlIntervalMs = cadencePrefs.navTickMs,
            textSwapIntervalMs = cadencePrefs.navTickMs,
            pingIntervalMs = cadencePrefs.keepaliveMs,
        )
        bridge = b
        this.driver = driver
        mediaKeys = mediaKeys ?: MediaKeys(applicationContext)
        callButtons = callButtons ?: CallButtons(applicationContext)
        lastCallSwitch = 0
        return RideLink(transport, model, driver, b)
    }

    /** One link's collectors and its CONNECTED / DISCONNECTED effects, bound to its own bridge. */
    private inner class RideLink(
        private val transport: ClusterTransport,
        private val model: VehicleModel,
        private val driver: ProtocolDriver,
        private val b: NavigationBridge,
    ) : LinkSession {
        private val drv = driver

        /** Greeting → alert replay → keepalive for this connect; cancelled on disconnect. */
        private var connectedJob: Job? = null

        /**
         * Scope bound to this link's job (set in [start]): children launched
         * here die with the link. Launching them on the service scope let a
         * repeater from a torn-down link keep writing beside its successor.
         */
        private var linkScope: CoroutineScope = scope

        override fun start(onState: suspend (ConnectionState) -> Unit): LinkTask = JobTask(
            scope.launch {
                linkScope = CoroutineScope(coroutineContext)
                // The link owns a wake lock while connected; without it the
                // keepalive and nav loops stall the moment the screen goes off.
                // Held on CONNECTED and released on DISCONNECTED rather than for
                // the whole job: after a drop the collectors stay alive waiting
                // for a reconnect, and holding a lock through that idle wait would
                // drain the battery for nothing.
                // One for the bridge (nav state)…
                //
                // Driven by `Session.hud`, not by BLE frames. It used to be a
                // `transport.frames.collect` that re-read the instruction on every
                // frame through `MapsNotificationListenerRef` — and that ref was
                // never assigned anywhere, so the bridge was handed `null` every
                // time. Navigation mirroring therefore sent **nothing at all**, and
                // looked fine because the UI strip reads `Session.hud` itself and
                // never went through the bridge. Sampling navigation on the BLE
                // clock was wrong twice over: it couples two unrelated rates, and it
                // means a nav step waits for the next frame to be forwarded.
                launch {
                    Session.hud.collect { hud ->
                        b.onInstruction(
                            NavInstruction(
                                title = hud.instructionTitle.orEmpty(),
                                street = hud.street.orEmpty(),
                                distanceMeters = hud.distanceMeters,
                                etaMinutes = hud.etaMinutes,
                                pictogram = hud.pictogramId,
                                provider = hud.provider.orEmpty(),
                                remainingMeters = hud.remainingMeters,
                            ).takeIf { hud.active },
                        )
                    }
                }
                // …one decoding telemetry into the UI session, answering the
                // cluster's handshake when it challenges…
                launch {
                    transport.frames.collect { frame ->
                        if (frame.direction != BleFrame.Direction.INBOUND) return@collect
                        val response = driver.buildChallengeResponse(frame.bytes)
                        if (response != null) {
                            Log.i(TAG, "answering cluster challenge")
                            transport.write(response)
                        } else {
                            val decoded = driver.decode(frame.bytes)
                            if (decoded != null) {
                                Session.onFrame(decoded)
                                handleClusterButton(driver, decoded)
                            }
                        }
                    }
                }
                // …and one following the link state; [link] publishes it to the
                // Session, logs it, and calls back into onConnected /
                // onDisconnected below. The bridge keeps its own HUD counters,
                // so frames-sent and errors are mirrored into the Session the UI
                // actually reads — otherwise "Hud frames sent" stays 0 forever
                // while the bridge counts privately.
                launch {
                    transport.state.collect { st -> onState(st) }
                }
                launch {
                    var lastAlert: ClusterAlert? = null
                    val ringingCall = AtomicReference<ClusterAlert?>()
                    var callRepeatJob: Job? = null
                    Session.alert.collect { alert ->
                        val t = link.transport ?: return@collect
                        if (t.state.value != ConnectionState.CONNECTED) {
                            lastAlert = alert
                            if (alert?.kind == ClusterAlert.Kind.CALL) {
                                ringingCall.set(alert)
                                if (callRepeatJob == null) {
                                    callRepeatJob = startCallFrameRepeater(drv, linkScope) { ringingCall.get() }
                                }
                            } else {
                                ringingCall.set(null)
                                callRepeatJob?.cancel()
                                callRepeatJob = null
                            }
                            return@collect
                        }
                        if (alert != null) {
                            // Same caller posted twice — telephony broadcast,
                            // then the dialer notification ~200 ms later —
                            // differs only by key; the cluster frame would be
                            // identical, so send it once. Session already
                            // holds the newer key, so removal still clears.
                            if (!alert.sameContent(lastAlert)) sendAlert(drv, t, alert)
                            if (alert.kind == ClusterAlert.Kind.CALL) {
                                ringingCall.set(alert)
                                if (callRepeatJob == null) {
                                    callRepeatJob = startCallFrameRepeater(drv, linkScope) { ringingCall.get() }
                                }
                            } else {
                                ringingCall.set(null)
                                callRepeatJob?.cancel()
                                callRepeatJob = null
                            }
                        } else if (lastAlert?.kind == ClusterAlert.Kind.CALL) {
                            ringingCall.set(null)
                            callRepeatJob?.cancel()
                            callRepeatJob = null
                            sendCallEnded(drv, t)
                        } else if (lastAlert?.kind == ClusterAlert.Kind.MESSAGE) {
                            clearSocialCounts(drv, t)
                        }
                        lastAlert = alert
                    }
                }
                launch {
                    var wasPlaying = false
                    Session.music.collect { music ->
                        val t = link.transport ?: return@collect
                        if (t.state.value != ConnectionState.CONNECTED) return@collect
                        if (music == null && !wasPlaying) return@collect
                        val frames = drv.buildMusic(music)
                        if (frames.isEmpty()) return@collect
                        wasPlaying = music != null
                        if (writeAll(t, frames)) {
                            Log.i(TAG, if (music == null) "cluster music stopped" else "cluster music: mirrored")
                        } else {
                            Log.w(TAG, "cluster music frame not sent; link not ready")
                        }
                    }
                }
                launch {
                    b.hud.collect { h ->
                        Session.onHud { it.copy(framesSent = h.framesSent, lastError = h.lastError) }
                    }
                }
            },
        )

        override suspend fun onConnected() {
            hadLiveLink = true
            notify("Connected to ${model.displayName}")
            holdWakeLock()
            if (!transport.codec.supportsWrites) return
            // Auto-start here, not only from the activity's
            // LaunchedEffect: if the UI process dies while the
            // screen is off, nothing else sends START_NAV and
            // the mirror silently stays down. startNavigation
            // early-returns when already running, and the
            // toggle's explicit STOP_NAV still wins — the next
            // onInstruction(null) clears it.
            if (RidePrefs.load(this@RideService).navigationMirroring) {
                b.startNavigation()
                // Turns posted while the link was down were
                // ignored. Replay the live notification now so
                // the cluster resumes on the current step even
                // if the maps app stays quiet afterwards.
                MapsNotificationListener.replayActiveOnConnect()
            }
            // Greeting → alert replay → keepalive run on a child job: this
            // collector must stay responsive to a rapid DISCONNECTED while
            // sendRiderNameNow is still retrying its writes, and onDisconnected
            // cancels the child so a dead link cannot start a keepalive.
            connectedJob?.cancel()
            connectedJob = linkScope.launch {
                // Greeting first, like the official sendInitialData:
                // the cluster shows it on ignition, and a name saved
                // while disconnected goes out on the next connect. Awaited
                // here so the alert replay below cannot overtake it.
                sendRiderNameNow()
                // An alert that arrived while disconnected was
                // recorded by the alert collector but never sent:
                // StateFlow will not re-fire for the same value
                // on reconnect, so replay the current one here.
                link.transport?.let { t ->
                    Session.alert.value?.let { alert ->
                        sendAlert(drv, t, alert)
                    }
                    // Music is a StateFlow: a track unchanged across a
                    // reconnect is not re-emitted, so replay it here too.
                    Session.music.value?.let { music ->
                        val frames = drv.buildMusic(music)
                        if (frames.isNotEmpty()) writeAll(t, frames)
                    }
                }
                if (driver.capabilities.keepalive) {
                    b.startKeepalive {
                        DashState(
                            timeMillis = System.currentTimeMillis(),
                            batteryBars = batteryBars(),
                            signalBars = PhoneStatus.SIGNAL_BARS,
                            missedCalls = Session.missedCallCount.value,
                        )
                    }
                }
            }
        }

        override fun onDisconnected() {
            connectedJob?.cancel()
            connectedJob = null
            // Trip end: the missed-call count the cluster displays resets
            // once a trip completes (manual p.40).
            Session.resetMissedCalls()
            // Navigation must resume by itself on the next connect: the
            // bridge restarts in onConnected and the listener replays the
            // live notification. Nothing here clears Session HUD, so the
            // last step is still there to re-send.
            releaseWakeLock()
            // Stop the bridge loops with the link: they run on
            // the service scope, not linkJob, so without this
            // they keep firing no-op writes (and hold the
            // stale instruction) until a later connect.
            b.stopKeepalive()
            b.stopNavigation()
            recordParkedIfPossible()
            notify("Disconnected")
        }
    }

    /** Coarse phone battery as 0-5 bars, for the cluster ping packet. */
    private fun batteryBars(): Int {
        val pct = android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY
        val level = getSystemService(android.os.BatteryManager::class.java)
            ?.getIntProperty(pct) ?: -1
        return PhoneStatus.batteryBars(level)
    }

    /**
     * Send the saved rider name when there is a live link, else just remember it.
     *
     * A blank name is not "send an empty greeting" — the cluster shows
     * `HELLO RIDER` in that state, so there is nothing to write. A save made
     * while disconnected goes out on the next connect instead, which is why
     * this never warns: no link is the normal case, not a fault.
     *
     * Suspends so onConnected can await it (greeting before the alert
     * replay); the ACTION_UPDATE_RIDER_NAME path uses [sendRiderNameIfConnected].
     * Retried briefly: CONNECTED is published before discovery/CCCD setup
     * finishes, and the greeting write was lost in exactly that window
     * (2026-12-15 17:56:09) with no retry until the next connect.
     */
    private suspend fun sendRiderNameNow() {
        val name = RidePrefs.load(this).riderName
        val transport = link.transport
        val drv = driver
        val frame = if (name.isNullOrBlank() || transport == null || drv == null) {
            null
        } else if (transport.state.value != ConnectionState.CONNECTED) {
            Log.i(TAG, "rider name saved; will send on next connection")
            null
        } else {
            drv.buildRiderName(name)
        }
        if (frame != null && transport != null) {
            var sent = false
            var attempt = 0
            while (!sent && attempt < RIDER_NAME_ATTEMPTS) {
                sent = transport.write(frame)
                attempt++
                if (!sent && attempt < RIDER_NAME_ATTEMPTS) delay(RIDER_NAME_RETRY_MS)
            }
            if (sent) {
                Log.i(TAG, "rider name sent (${name.orEmpty().length} chars)")
            } else {
                Log.w(TAG, "rider name not sent; link not ready")
            }
        }
    }

    private fun sendRiderNameIfConnected() {
        scope.launch { sendRiderNameNow() }
    }

    /**
     * Write one-shot frames (alerts, greeting, call-end) with brief retries.
     *
     * A single failed write() used to be the frame's end while the log
     * already claimed "mirrored": the busy-drop path returns false, notably
     * in the connect window while discovery/CCCD setup is still pending.
     * These frames are rare and user-visible, unlike the bridge's repeating
     * ticks, so retrying briefly is right; callers log only on success. On
     * total failure the onConnected alert replay / next connect is the
     * recovery path.
     */
    private suspend fun writeWithRetry(transport: FrameWriter, frame: ByteArray): Boolean {
        var sent = false
        var attempt = 0
        while (!sent && attempt < ALERT_WRITE_ATTEMPTS) {
            sent = transport.write(frame)
            attempt++
            if (!sent && attempt < ALERT_WRITE_ATTEMPTS) delay(ALERT_WRITE_RETRY_MS)
        }
        return sent
    }

    /** True when every frame landed; see [writeWithRetry]. */
    private suspend fun writeAll(transport: FrameWriter, frames: List<ByteArray>): Boolean {
        var sent = true
        for (frame in frames) {
            sent = writeWithRetry(transport, frame) && sent
        }
        return sent
    }

    private suspend fun sendAlert(
        driver: ProtocolDriver,
        transport: FrameWriter,
        alert: ClusterAlert,
    ) {
        // Clusters that show counts, not text (the Ntorq 150 TFT).
        if (alert.kind == ClusterAlert.Kind.MESSAGE && driver.buildSocialCounts(0, 0, 0, 0) != null) {
            social.add(alert)
            val frame = social.frame(driver)
            if (frame != null && writeWithRetry(transport, frame)) {
                Log.i(TAG, "cluster message alert: counts ${social.summary()}")
            } else if (frame != null) {
                Log.w(TAG, "cluster message alert not sent; link not ready")
            }
            return
        }
        val plan = AlertFrames.plan(driver, alert)
        if (writeAll(transport, plan.frames)) {
            plan.logLine?.let { Log.i(TAG, it) }
        } else {
            Log.w(TAG, "cluster alert frame not sent; link not ready")
        }
    }

    /**
     * Repeats the current caller row at the rider-configured cadence (default: TVS Connect's 80 ms).
     * Launched on the link scope so the repeater dies with its link, not with the service.
     */
    private fun startCallFrameRepeater(
        driver: ProtocolDriver,
        linkScope: CoroutineScope,
        currentCall: () -> ClusterAlert?,
    ): Job = linkScope.launch {
        val intervalMs = RidePrefs.load(this@RideService).callerRepeatMs
        while (currentCall() != null) {
            delay(intervalMs)
            val alert = currentCall() ?: return@launch
            val transport = link.transport ?: continue
            if (transport.state.value == ConnectionState.CONNECTED) sendAlert(driver, transport, alert)
        }
    }

    private val phoneState by lazy { PhoneStateWatcher(this) }

    /** Unread counts for clusters that show them; see [SocialCounts]. */
    private val social = SocialCounts()

    private suspend fun clearSocialCounts(driver: ProtocolDriver, transport: FrameWriter) {
        if (social.isEmpty()) return
        social.clear()
        val frame = social.frame(driver) ?: return
        if (writeWithRetry(transport, frame)) {
            Log.i(TAG, "cluster message counts cleared")
        } else {
            Log.w(TAG, "cluster message counts not cleared; link not ready")
        }
    }

    private suspend fun sendCallEnded(driver: ProtocolDriver, transport: FrameWriter) {
        // Best-effort clear: send an idle/ended caller frame where the driver
        // supports it. The cluster typically times the display out on its own.
        val frame = driver.buildCallerInfo("", null, Command.CALL_IDLE) ?: return
        if (writeWithRetry(transport, frame)) {
            Log.i(TAG, "cluster call alert cleared")
        } else {
            Log.w(TAG, "call-ended frame not sent; link not ready")
        }
    }

    private fun recordParkedIfPossible() {
        if (!hadLiveLink) return
        hadLiveLink = false
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            Log.i(TAG, "parked spot not recorded: no location permission")
            return
        }
        val lm = getSystemService(LocationManager::class.java) ?: return
        val loc = bestLastLocation(lm) ?: run {
            Log.i(TAG, "parked spot not recorded: no recent location fix")
            return
        }
        val label = String.format(Locale.US, "%.5f, %.5f", loc.latitude, loc.longitude)
        val info = ParkedInfo(System.currentTimeMillis(), label, null)
        RidePrefs.load(this).saveParked(info.atMillis, info.label)
        Session.onParked(info)
        // Coordinates are exact home/work locations; keep them in prefs/UI only.
        Log.i(TAG, "parked spot saved")
    }

    @SuppressLint("MissingPermission")
    private fun bestLastLocation(lm: LocationManager): Location? {
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )
        return providers.asSequence()
            .mapNotNull { provider ->
                runCatching {
                val enabled = provider == LocationManager.PASSIVE_PROVIDER || lm.isProviderEnabled(provider)
                if (enabled) lm.getLastKnownLocation(provider) else null
                }.getOrNull()
            }
            .filter { ParkedLocationPolicy.isRecent(it.time, System.currentTimeMillis()) }
            .maxByOrNull { it.time }
    }

    /**
     * Act on the two inbound channels the cluster uses as a remote control.
     *
     * `0x6B` carries media commands on both families (`0x54` is the ACK/doc
     * channel, not a command). `0x10` byte 12 carries the call switch on the
     * Jupiter; on the Ntorq the same offset is transcribed as a location tag,
     * so the call path is gated on the driver's capability rather than on the
     * id alone.
     */
    private fun handleClusterButton(driver: ProtocolDriver, frame: DecodedFrame) {
        if (frame.dataId == ClusterInput.MEDIA_DATA_ID && driver.capabilities.musicKeys) {
            val cmd = frame.field(Field.MUSIC_COMMAND)?.toInt() ?: return
            mediaKeys?.handle(cmd)
            return
        }
        if (frame.dataId == ClusterInput.CALL_SWITCH_DATA_ID && driver.capabilities.callButtons) {
            val sw = frame.field(Field.SWITCH_STATUS)?.toInt() ?: ClusterInput.CALL_SWITCH_IDLE
            // Edge-trigger: the stream repeats the same value for tens of
            // frames, so act only on the transition into a command.
            ClusterInput.callSwitchPress(lastCallSwitch, sw)?.let { callButtons?.handle(it) }
            lastCallSwitch = sw
        }
    }

    override fun onDestroy() {
        phoneState.stop()
        link.teardown()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    /**
     * Create the channel if it is missing.
     *
     * This has to be callable from `buildNotification`, not just from `notify`.
     * `startForeground` posts to the channel too, and posting to a channel that
     * does not exist yet fails as
     * `CannotPostForegroundServiceNotificationException: Bad notification for
     * startForeground` — an exception the *system* posts back to the app's main
     * thread, so the `try`/`catch` around `startForeground` cannot catch it and
     * the process dies. That is exactly what happened: the channel was only
     * created as a side effect of `notify`, which nothing reached because no
     * connection had ever completed, so the first `startForeground` in
     * `onCreate` always faced a channel that had never been created.
     */
    /**
     * DISCONNECT tears the link down and stops the service. EXIT (the
     * notification's "Stop & exit") additionally matches the in-app Exit
     * contract: release companion presence observation (else Android
     * relaunches us when the cluster appears), drop the notification, and
     * ask any live activity to finish. Preferences and rides are kept.
     */
    private fun handleStopAction(action: String?) {
        if (action == ACTION_EXIT) {
            Log.i(TAG, "exit requested from notification")
            stopObservingCompanion()
            Session.requestExit()
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        link.teardown()
        stopSelf()
    }

    /** Release companion presence observation; context-side twin of the activity's. */
    private fun stopObservingCompanion() {
        val prefs = RidePrefs.load(this)
        val observed = prefs.observedCompanion ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                getSystemService(CompanionDeviceManager::class.java)
                    ?.stopObservingDevicePresence(observed)
            }
        }
        prefs.observedCompanion = null
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Ride", NotificationManager.IMPORTANCE_LOW),
        )
    }

    private fun notify(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        // Before the builder, not after: an FGS notification is a real post.
        ensureChannel()
        val pending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, dev.tvsopen.ui.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val exitPending = PendingIntent.getService(
            this,
            1,
            Intent(this, RideService::class.java).setAction(ACTION_EXIT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle("TVSRide")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pending)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel, "Stop & exit", exitPending,
            )
            .build()
    }

    companion object {
        private const val TAG = "RideService"

        /** Retries for one-shot alert/greeting frames (see writeWithRetry). */
        private const val ALERT_WRITE_ATTEMPTS = 4
        private const val ALERT_WRITE_RETRY_MS = 250L
        private const val RIDER_NAME_ATTEMPTS = 3
        private const val RIDER_NAME_RETRY_MS = 300L
        const val CHANNEL = "ride"
        const val NOTIF_ID = 1
        const val ACTION_CONNECT = "dev.tvsopen.CONNECT"
        const val ACTION_FIND_MY = "dev.tvsopen.FIND_MY"
        const val ACTION_STOP_FIND_MY = "dev.tvsopen.STOP_FIND_MY"
        const val ACTION_START_NAV = "dev.tvsopen.START_NAV"
        const val ACTION_STOP_NAV = "dev.tvsopen.STOP_NAV"
        const val ACTION_UPDATE_RIDER_NAME = "dev.tvsopen.UPDATE_RIDER_NAME"
        const val ACTION_DISCONNECT = "dev.tvsopen.DISCONNECT"
        const val ACTION_EXIT = "dev.tvsopen.EXIT"

        const val EXTRA_ADDRESS = "address"
        const val EXTRA_MODEL = "model"

        /**
         * The intent that asks this service to connect to [address] as [model]
         * (a [VehicleModel] enum name). Each caller decides its own model
         * fallback; an unparseable name ends as the default model in
         * [onStartCommand].
         */
        fun connectIntent(context: Context, address: String, model: String): Intent =
            Intent(context, RideService::class.java)
                .setAction(ACTION_CONNECT)
                .putExtra(EXTRA_ADDRESS, address)
                .putExtra(EXTRA_MODEL, model)
    }
}
