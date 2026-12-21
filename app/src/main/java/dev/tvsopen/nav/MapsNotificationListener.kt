package dev.tvsopen.nav

import android.app.Notification
import android.content.ComponentName
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import dev.tvsopen.log.Log
import dev.tvsopen.prefs.RidePrefs
import dev.tvsopen.protocol.MusicInfo
import dev.tvsopen.protocol.TftFrames
import dev.tvsopen.session.ClusterAlert
import dev.tvsopen.session.Session
import dev.tvsopen.transport.ConnectionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Reads turn-by-turn out of *any* maps app.
 *
 * This is the same approach as the official app
 * (`com.tvs.ble.feature.NotificationListenerService`): the cluster has no idea
 * what a maps app is, so we take instructions from whatever app is foreground
 * and forward them over BLE. No map SDK, no API key, no account — which is
 * what makes "use Google Maps without a TVS account" work.
 *
 * ## Recognising a navigation notification
 *
 * There is no standard flag, so we accept a notification when it
 *  - comes from a known maps package, **or**
 *  - looks like navigation (has the navigation extras we use).
 *
 * A user-configurable package allowlist comes first so a new maps app works
 * without a code change.
 */
class MapsNotificationListener : NotificationListenerService() {

    private val _instruction = MutableStateFlow<NavInstruction?>(null)
    val instruction: StateFlow<NavInstruction?> = _instruction.asStateFlow()

    /** True when a maps app is currently navigating. */
    private val _navigating = MutableStateFlow(false)
    val navigating: StateFlow<Boolean> = _navigating.asStateFlow()

    /** Built-in maps apps plus the packages the rider added in More. */
    private fun allowedPackages(): Set<String> =
        DEFAULT_MAPS_PACKAGES + RidePrefs.load(applicationContext).extraMapsPackages

    /** Key of the notification that posted the current step, for teardown. */
    @Volatile
    private var activeNavKey: String? = null

    /** Package that posted the current step, so the watchdog can check if the
     *  route is still live before treating quiet as "navigation ended". */
    @Volatile
    private var activeNavPackage: String? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        val pkg = n.packageName
        val extras = n.notification?.extras ?: return
        if (pkg.isBlank()) return
        // The listener sees *every* notification on the phone. With no scooter
        // connected there is nothing to mirror, and recording them for hours
        // would turn the log into a diary of unrelated personal notifications.
        if (Session.connection.value.state != ConnectionState.CONNECTED) return
        if (mirrorMusic(n, extras)) return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val ongoing = n.isOngoing

        val progress = runCatching {
            extras.getInt(Notification.EXTRA_PROGRESS, -1)
        }.getOrDefault(-1)
        val progressMax = runCatching {
            extras.getInt(Notification.EXTRA_PROGRESS_MAX, -1)
        }.getOrDefault(-1)
        val parsed = NavParsing.parse(
            title, text, bigText, subText,
            progress = progress, progressMax = progressMax,
        )
        val distance = parsed.distanceMeters
        val category = n.notification?.category
        // Kept at DEBUG: the Log tab is the evidence base for why a given
        // notification did or did not reach the cluster.
        Log.d(TAG, "notification posted category=$category ongoing=$ongoing")

        // What this notification is — navigation, a call, a message or
        // nothing — is decided by NotificationClassifier from plain values, so
        // the decision is unit-tested. This method only gathers the facts and
        // acts on the answer.
        val hasNavExtras = extras.containsKey("android.app.extra.MAPS_MODE") ||
            extras.containsKey("navigation.mode")
        val prefs = RidePrefs.load(this)
        val kind = NotificationClassifier.classify(
            NotificationFacts(
                pkg = pkg,
                ownPackage = packageName,
                category = category,
                channelId = n.notification?.channelId,
                ongoing = ongoing,
                title = title,
                text = text,
                bigText = bigText,
                distanceMeters = distance,
                hasNavExtras = hasNavExtras,
                hasIncomingCallExtras =
                    extras.containsKey("android.telecom.extra.INCOMING_CALL_EXTRAS") ||
                        extras.containsKey("android.telecom.extra.INCOMING_CALL_ADDRESS"),
                hasMessagingStyle = extractMessagingStyle(n.notification) != null,
                isGroupSummary = n.notification?.let { (it.flags and Notification.FLAG_GROUP_SUMMARY) != 0 } == true,
            ),
            MirrorPolicy(
                mapsPackages = allowedPackages(),
                callPackages = prefs.extraCallPackages,
                messagePackages = prefs.extraMessagePackages,
                mirrorAnyAppNotifications = prefs.mirrorAnyAppNotifications,
                mirrorPhoneCalls = prefs.mirrorPhoneCalls,
                mirrorMessages = prefs.mirrorMessages,
            ),
        )

        when (kind) {
            NotificationKind.NAVIGATION -> {
                // Google Maps carries the turn direction as a drawn arrow in its
                // large icon, not as readable text. Read it so the cluster gets a
                // real pictogram instead of "GO". Text-keyword resolution still
                // wins when the provider supplies an instruction.
                // Render the icon only when text resolution found no pictogram:
                // reading it on every post (Maps reposts every ~10 s) wasted
                // main-thread bitmap work whenever the result was discarded.
                val grid = if (pkg == GOOGLE_MAPS && parsed.pictogram == null) {
                    runCatching { NavIconReader.read(applicationContext, n.notification?.getLargeIcon()) }
                        .getOrNull()
                } else null
                val arrow = grid?.let { ArrowGridClassifier.classify(it) }
                if (arrow != lastLoggedArrow) {
                    lastLoggedArrow = arrow
                    Log.i(TAG, "nav largeIcon ${NavIconReader.describe(grid)} -> $arrow")
                }
                postNav(pkg, parsed.copy(pictogram = parsed.pictogram ?: arrow), n.key)
            }
            NotificationKind.CALL -> postCall(
                n.key, pkg, extras, title, text,
                missed = category == Notification.CATEGORY_MISSED_CALL ||
                    title.contains("missed", ignoreCase = true),
            )
            NotificationKind.MESSAGE -> postMessage(
                n.key, pkg, n.notification, title, bigText.ifBlank { text },
            )
            NotificationKind.IGNORED -> Unit
        }
    }

    @Suppress("DEPRECATION")
    private fun hasLiveNavNotification(pkg: String): Boolean = runCatching {
        activeNotifications.any { sbn ->
            if (sbn.packageName != pkg) return@any false
            val notification = sbn.notification ?: return@any false
            val extras = notification.extras
            val hasNavExtras = extras.containsKey("android.app.extra.MAPS_MODE") ||
                extras.containsKey("navigation.mode")
            NavWatchdogPolicy.isLiveNavNotification(
                ongoing = sbn.isOngoing,
                category = notification.category,
                channelId = notification.channelId,
                hasNavExtras = hasNavExtras,
            )
        }
    }.getOrDefault(false)

    private fun postNav(pkg: String, parsed: ParsedNav, key: String) {
        // Maps reposts "Starting navigation…" with no distance mid-route.
        // Replacing a usable step with it blanks the cluster until the next
        // post; keep the live turn instead.
        if (parsed.distanceMeters < 0 && Session.hud.value.active) {
            // Still bookkeeping evidence the route is alive: track the new
            // key/package and cancel any pending clear, or the removal of
            // this repost would not match activeNavKey and clearing would
            // fall back to the slow watchdog path. The step timestamp is
            // deliberately not refreshed: a distance-less repost is not a
            // fresh step, and the 60 s watchdog remains the authority.
            activeNavKey = key
            activeNavPackage = pkg
            pendingClear?.let { handler.removeCallbacks(it) }
            pendingClear = null
            Log.i(TAG, "ignoring distance-less nav repost")
            return
        }
        if (parsed.distanceMeters < 0) {
            // No live step to protect and no distance to show. Accepting
            // this would park the bridge in AwaitingDistance — active on
            // the phone, silent on the cluster — until some later post,
            // which screen-off Maps may not send for minutes. The first
            // distance-bearing post sets the step instead. (Seen on the
            // 2026-12-17 reconnect: the replay landed on a distance-less
            // repost and nothing reached the cluster for seconds after.)
            Log.i(TAG, "ignoring distance-less nav post (no live step)")
            return
        }
        activeNavKey = key
        activeNavPackage = pkg
        lastNavStepAt = System.currentTimeMillis()
        handler.removeCallbacks(navWatchdog)
        handler.postDelayed(navWatchdog, NAV_STALE_MS)
        val step = NavInstruction(
            title = parsed.maneuver,
            street = parsed.street,
            distanceMeters = parsed.distanceMeters,
            etaMinutes = parsed.etaMinutes,
            pictogram = parsed.pictogram,
            provider = pkg,
            remainingMeters = parsed.remainingMeters,
        )
        // Maneuver text and street names are route data; never write them.
        Log.i(TAG, "nav step mirrored")
        Session.onHud {
            it.copy(
                active = true,
                instructionTitle = step.title,
                street = step.street,
                distanceMeters = step.distanceMeters,
                // Written on every step, including 0: omitting it let a
                // previous source's total (e.g. the in-app engine's) ride
                // along frozen on a later provider's route.
                remainingMeters = step.remainingMeters,
                etaMinutes = step.etaMinutes,
                pictogramId = step.pictogram,
                provider = step.provider,
            )
        }
        pendingClear?.let { handler.removeCallbacks(it) }
        pendingClear = null
        _instruction.value = step
        _navigating.value = true
    }

    @Suppress("LongParameterList") // one documented parameter per notification fact
    private fun postCall(
        key: String,
        pkg: String,
        extras: Bundle,
        title: String,
        text: String,
        missed: Boolean,
    ) {
        if (replaying || !alertDedup.firstTime("call:$key")) return
        if (missed) {
            // Official behaviour: a missed call is counted into the
            // keepalive (byte 10) and the cluster firmware renders
            // "N MISSED CALLS" itself; no caller alert for a call that
            // has already ended.
            Session.incrementMissedCalls()
            Log.i(TAG, "missed call counted")
            return
        }
        // Telecom puts a Uri here, not a String — getString() always returned
        // null and the number was taken from the notification text instead.
        // The untyped getter is deliberate: the typed ones need a class up front.
        @Suppress("DEPRECATION")
        val addr = extras.get("android.telecom.extra.INCOMING_CALL_ADDRESS")
        val number = (addr as? android.net.Uri)?.schemeSpecificPart
            ?: extras.getString("android.text")
            ?: text.takeIf { it.isNotBlank() }
            ?: ""
        val type = if (RidePrefs.load(this).mirrorCallDetails) {
            when {
                title.contains("outgoing", ignoreCase = true) ||
                    extras.getInt("android.telecom.extra.CALL_TYPE", -1) == 2 -> "Out "
                else -> ""
            }
        } else {
            ""
        }
        val name = "$type${title.ifBlank { number }.ifBlank { "Incoming call" }}"
        val label = appLabel(pkg).takeUnless { it == "Phone" } ?: ""
        // Caller name/number are personal data, and the log is exported.
        Log.i(TAG, "call mirrored")
        Session.onAlert(
            ClusterAlert(
                kind = ClusterAlert.Kind.CALL,
                title = name,
                subtitle = if (label.isNotBlank() && number.isNotBlank()) "$label · $number" else number.ifBlank { label },
                key = key,
            ),
        )
    }

    private fun postMessage(
        key: String,
        pkg: String,
        notification: Notification?,
        title: String,
        fallbackBody: String,
    ) {
        if (replaying || !alertDedup.firstTime("msg:$key")) return
        val info = extractMessageInfo(notification, title, fallbackBody)
        val app = appLabel(pkg)
        val withText = RidePrefs.load(this).mirrorMessageText && info.body.isNotBlank()
        val display = when {
            withText && app.isNotBlank() -> "${info.body} ($app)"
            withText -> info.body
            info.title.isNotBlank() && info.count > 1 -> "${info.title} ($app ${info.count})"
            info.title.isNotBlank() && app.isNotBlank() -> "${info.title} ($app)"
            info.title.isNotBlank() -> info.title
            info.count > 1 -> "$app: ${info.count} msgs"
            else -> app.ifBlank { "Message" }
        }
        // Never write a message body or notification title to the on-device
        // log: it is personal data and the file is exported by design.
        Log.i(TAG, "message mirrored")
        Session.onAlert(
            ClusterAlert(
                kind = ClusterAlert.Kind.MESSAGE,
                title = display,
                subtitle = app,
                key = key,
            ),
        )
    }

    internal data class MessageInfo(val title: String, val count: Int, val body: String = "")

    private fun extractMessageInfo(
        notification: Notification?,
        fallbackTitle: String,
        fallbackBody: String,
    ): MessageInfo = resolveMessageInfo(
        style = extractMessagingStyle(notification),
        fallbackTitle = fallbackTitle,
        fallbackBody = fallbackBody,
    )

    private fun extractMessagingStyle(notification: Notification?): NotificationCompat.MessagingStyle? =
        notification?.let {
            runCatching {
                NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it)
            }.getOrNull()
        }

    private fun appLabel(pkg: String): String = when (pkg) {
        "com.whatsapp" -> "WhatsApp"
        "org.telegram.messenger", "org.telegram.messenger.web" -> "Telegram"
        "com.google.android.apps.messaging" -> "Messages"
        "com.facebook.orca" -> "Messenger"
        "com.instagram.android" -> "Instagram"
        "com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer" -> "Phone"
        else -> pkg.substringAfterLast('.').replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }

    /**
     * A player's media notification becomes the cluster's music screen.
     *
     * Title and artist come from the notification (as the official app reads
     * them); position, duration and play state from its media session. The
     * Ntorq 150 TFT shows these; drivers without a music screen ignore them.
     * Returns true when [n] was a media notification.
     */
    private fun mirrorMusic(n: StatusBarNotification, extras: Bundle): Boolean {
        val media = isMediaNotification(
            n.notification?.category,
            extras.getString(Notification.EXTRA_TEMPLATE),
        )
        val token = if (media) extras.mediaSessionToken() else null
        if (token == null) return false
        runCatching { MediaController(this, token) }.getOrNull()?.let { publishMusic(n, extras, it) }
        return true
    }

    private fun publishMusic(n: StatusBarNotification, extras: Bundle, controller: MediaController) {
        val meta = controller.metadata
        val playback = controller.playbackState
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank()) return
        val audio = getSystemService(AudioManager::class.java)
        val volume = audio?.let {
            TftFrames.volumePercent(
                it.getStreamVolume(AudioManager.STREAM_MUSIC),
                it.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
            )
        } ?: 0
        musicKey = n.key
        // Track names stay out of the exported log, like message text.
        Session.onMusic(
            MusicInfo(
                title = title.trim(),
                artist = artist.trim(),
                playing = playback?.state == PlaybackState.STATE_PLAYING,
                elapsedSec = ((playback?.position ?: 0L) / MILLIS_PER_SECOND).toInt(),
                durationSec = ((meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L) / MILLIS_PER_SECOND)
                    .toInt(),
                volume = volume,
            ),
        )
    }

    @Suppress("DEPRECATION")
    private fun Bundle.mediaSessionToken(): MediaSession.Token? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
        } else {
            getParcelable(Notification.EXTRA_MEDIA_SESSION)
        }

    /** Key of the media notification that last fed [Session.music]. */
    private var musicKey: String? = null

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val removed = sbn ?: return
        val key = removed.key
        if (key == musicKey) {
            musicKey = null
            Session.onMusic(null)
        }
        // Clear a call/message alert posted from this notification. Removal
        // also re-arms the dedup keys at once: dialers and chats reuse the
        // same notification key for the next call/message, so waiting out the
        // cooldown would swallow a genuine second alert seconds later (a
        // redial inside 8 s). Reposts of a live notification never pass
        // through here, so the repost dedup itself is unaffected.
        alertDedup.forget("call:$key")
        alertDedup.forget("msg:$key")
        Session.clearAlert(key)

        // Clear only when the notification that posted the active step goes
        // away. Maps posts several notifications during a ride, and a removal
        // of any of them from an allowlisted app used to schedule a full clear
        // mid-route. Tracking the key also covers apps accepted structurally
        // rather than by package — those could never clear at all.
        if (activeNavKey == null || removed.key != activeNavKey) return
        activeNavKey = null
        // Keep activeNavPackage: removal here may just be Maps cancelling and
        // reposting (~9-13 s). The pending clear re-checks liveness, and a
        // repost re-sets it; clearing it now would blind the watchdog.
        pendingClear?.let { handler.removeCallbacks(it) }
        pendingClear = Runnable {
            // Maps cancels and reposts its notification constantly. A removal
            // alone used to wipe the HUD mid-route; only clear when no other
            // ongoing nav notification from that app remains. While unbound
            // we cannot read notifications at all: hasLiveNavNotification
            // would report false and clear a live route, the same blindness
            // the watchdog already refuses to act on.
            if (!bound.value) return@Runnable
            if (hasLiveNavNotification(removed.packageName)) {
                Log.i(TAG, "nav notification replaced; keeping the step")
                return@Runnable
            }
            Log.i(TAG, "navigation ended")
            Session.onHud { it.copy(active = false, remainingMeters = 0) }
            activeNavPackage = null
            _navigating.value = false
            _instruction.value = null
        }.also { handler.postDelayed(it, CLEAR_GRACE_MS) }
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pendingClear: Runnable? = null

    /** Reconnect replay attempts used so far; reset by [replayActiveOnConnect]. */
    private var replayAttempts = 0

    /**
     * One replay pass over the live notifications, re-armed until a usable
     * step (active, with a distance) is on the HUD or the budget in
     * [REPLAY_MAX_ATTEMPTS] runs out. Each pass goes through the normal
     * posted path, so classification, arrow reading and the distance-less
     * guards all apply exactly as for a fresh post.
     */
    @Suppress("DEPRECATION")
    private val replayRunnable: Runnable = object : Runnable {
        override fun run() {
            replaying = true
            try {
                runCatching { activeNotifications }
                    .getOrDefault(emptyArray())
                    .forEach {
                        runCatching { onNotificationPosted(it) }
                            .onFailure { e -> Log.w(TAG, "replay of one notification failed", e) }
                    }
            } finally {
                // A throw mid-replay must not wedge replaying=true forever:
                // call/message mirroring checks it and would stay silent.
                replaying = false
            }
            val hud = Session.hud.value
            val live = hud.active && hud.distanceMeters >= 0
            if (!live && replayAttempts < REPLAY_MAX_ATTEMPTS) {
                replayAttempts++
                handler.postDelayed(this, REPLAY_RETRY_MS)
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        bound.value = true
        // A route may already be running when the listener (re)binds. Replay
        // current notifications so the cluster picks it up immediately; old
        // call/message alerts are deliberately not sent as new ones.
        replaying = true
        try {
            runCatching { activeNotifications }
                .getOrDefault(emptyArray())
                .forEach {
                    runCatching { onNotificationPosted(it) }
                        .onFailure { e -> Log.w(TAG, "replay of one notification failed", e) }
                }
        } finally {
            replaying = false
        }
        Log.i(TAG, "listener connected; ${allowedPackages().size} allowed maps packages")
    }

    private var replaying = false
    private var lastLoggedArrow: Int? = -1

    // Mirrored alerts are deduped by the Android notification key only; no
    // caller number or message text is retained, hashed or logged.
    private val alertDedup = AlertDedup()

    // Some maps apps leave the navigation notification posted after the ride
    // ends. A watchdog clears the HUD when no new step arrives in time.
    private var lastNavStepAt = 0L
    private val navWatchdog: Runnable = Runnable {
        val quietMs = System.currentTimeMillis() - lastNavStepAt
        // Maps stops reposting while it is backgrounded — opening the camera
        // is enough. Silence is therefore not evidence the route ended: if the
        // ongoing navigation notification is still there, keep the last step
        // on the cluster and check again later. Only a genuinely gone route
        // should blank the HUD.
        // If the OEM has unbound us we cannot see notifications at all; do
        // not turn that blindness into a cleared cluster.
        val stillLive = !bound.value ||
            activeNavPackage?.let { hasLiveNavNotification(it) } == true
        if (NavWatchdogPolicy.shouldClear(Session.hud.value.active, quietMs, NAV_STALE_MS, stillLive)) {
            Log.i(TAG, "navigation step timed out; clearing HUD")
            Session.onHud { it.copy(active = false, remainingMeters = 0) }
            activeNavKey = null
            activeNavPackage = null
            _navigating.value = false
            _instruction.value = null
        } else if (Session.hud.value.active && stillLive) {
            handler.postDelayed(navWatchdog, NAV_STALE_MS)
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        bound.value = false
        Log.w(TAG, "listener disconnected — navigation mirroring unavailable")
        // An OEM can kill the listener without unbinding us. Rebind so mirroring
        // recovers without a reinstall or a toggle cycle.
        runCatching {
            requestRebind(ComponentName(this, MapsNotificationListener::class.java))
        }.onFailure { Log.w(TAG, "rebind request failed: ${it.message}") }
    }

    companion object {
        private const val TAG = "MapsNavListener"
        private const val MILLIS_PER_SECOND = 1000L

        /**
         * True for a music player's notification. A media session token alone
         * is not enough: this phone's dialer attaches one to its incoming-call
         * notification, and treating that as music swallowed the call alert
         * (2026-12-14). Calls are never music.
         */
        internal fun isMediaNotification(category: String?, template: String?): Boolean =
            category != Notification.CATEGORY_CALL &&
                (category == Notification.CATEGORY_TRANSPORT || template.orEmpty().contains("MediaStyle"))
        private const val GOOGLE_MAPS = "com.google.android.apps.maps"

        /** Whether Android has actually bound the reader, not just granted access. */
        val bound = MutableStateFlow(false)

        @Volatile
        private var instance: MapsNotificationListener? = null

        /**
         * Re-read the live notification after a BLE reconnect.
         *
         * Posts are ignored while the cluster is disconnected. If Maps goes
         * quiet after that, a turn posted during the gap would otherwise never
         * reach the cluster. Replaying the still-active notifications recovers
         * the current step regardless of which app is in the foreground.
         */
        @Suppress("DEPRECATION")
        fun replayActiveOnConnect() {
            val listener = instance ?: return
            // Persistent, not one-shot: a single pass misses when Maps is
            // mid-repost at the reconnect instant (observed 2026-12-17
            // 16:35:41 — no Maps notification in the active set, nav
            // frames waited ~4 s for a fresh post, and screen-off Maps
            // can stay quiet for minutes). Re-read until a usable step
            // lands or the retry budget runs out; the watchdog remains
            // the authority on clearing, nothing is invented here.
            listener.handler.removeCallbacks(listener.replayRunnable)
            listener.replayAttempts = 0
            listener.handler.post(listener.replayRunnable)
        }


        // Known message/call packages are no longer hard-coded here. Notification
        // category, telecom extras, MessagingStyle and the rider's own selections
        // in More decide what gets mirrored.

        /**
         * MessagingStyle → display info, pure so the fallback rules are
         * unit-tested: without a style the body is the notification's own
         * text (never the title relabelled as the body).
         */
        internal fun resolveMessageInfo(
            style: NotificationCompat.MessagingStyle?,
            fallbackTitle: String,
            fallbackBody: String,
        ): MessageInfo {
            if (style != null) {
                val conv = style.conversationTitle?.toString()?.trim().orEmpty()
                val messages = style.messages
                val count = messages.size
                val newest = messages.lastOrNull()
                val sender = conv.ifBlank {
                    newest?.person?.name?.toString()?.trim().orEmpty()
                }
                val body = newest?.text?.toString()?.trim().orEmpty()
                return MessageInfo(sender.ifBlank { fallbackTitle }, count.coerceAtLeast(1), body)
            }
            return MessageInfo(fallbackTitle, 1, fallbackBody.ifBlank { fallbackTitle })
        }

        /**
         * How long a cancelled navigation notification is given to be replaced.
         *
         * Fifteen seconds: long enough to survive a Maps repost (observed
         * around nine seconds), short enough that an ended route clears the
         * cluster promptly. The pending callback re-checks for a live nav
         * notification before clearing.
         */
        // Maps can drop and repost its notification with a new key at any
        // time. A short grace wiped a live route whenever the gap exceeded a
        // few seconds; only give up after a long silence.
        private const val CLEAR_GRACE_MS = 15_000L

        /**
         * Stale-step watchdog window. Screen-off Maps reposts are sparse
         * (field log 2026-12-16 evening: minutes of silence with the
         * screen off, then a burst), so 60 s blanked live guidance. The
         * watchdog only clears when no step arrived for this long AND
         * no live nav notification remains; 3 minutes rides out a
         * screen-off repost gap without hanging a finished route.
         */
        private const val NAV_STALE_MS = 180_000L

        /** Delay between reconnect replay attempts (see [replayActiveOnConnect]). */
        private const val REPLAY_RETRY_MS = 2_000L

        /** Replay attempts before giving up: ~60 s of 2 s retries. */
        private const val REPLAY_MAX_ATTEMPTS = 30

        val DEFAULT_MAPS_PACKAGES = setOf(
            "com.google.android.apps.maps",       // Google Maps
            "com.mappls.app",                     // MapMyIndia
            "com.mmi.android.mmaps",              // Mapmyne
            "org.organicmaps",                    // Organic Maps
            "com.here.app.maps",                  // HERE WeGo
            "com.waze",                           // Waze
            "com.tomtom.gotcha",                  // TomTom Go
            "com.transit.app.transitmaps",        // Transit
            "com.immobiletrack",
        )
    }
}
