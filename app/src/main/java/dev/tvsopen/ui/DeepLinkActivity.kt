// Trampoline for external map links.
//
// VIEW/SEND filters live here, not on MainActivity: a link tapped in
// WhatsApp or Chrome must not land TVSRide inside the caller's task
// stack, and MainActivity stays a plain MAIN/LAUNCHER activity. This
// activity parses (pure ExternalMapLink), forwards a fresh explicit
// intent carrying only the validated destination, and finishes.
//
// The https filters are unverified App Links (google.com is not ours to
// verify), so on Android 12+ they only compete where the user enables
// them; geo: and Share (ACTION_SEND) are the reliable entry points.
package dev.tvsopen.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import dev.tvsopen.log.Log
import dev.tvsopen.nav.maps.ExternalDestination
import dev.tvsopen.nav.maps.ExternalMapLink
import dev.tvsopen.nav.maps.cleanLabel
import dev.tvsopen.nav.maps.inRange
import dev.tvsopen.nav.maps.searchOrNull
import java.util.UUID

class DeepLinkActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dest = when (intent?.action) {
            Intent.ACTION_VIEW -> ExternalMapLink.fromViewData(intent.dataString)
            Intent.ACTION_SEND -> if (intent.type?.startsWith("text/plain", ignoreCase = true) == true) {
                ExternalMapLink.fromSharedText(intent.getStringExtra(Intent.EXTRA_TEXT))
            } else {
                null
            }
            else -> null
        }
        if (dest != null) {
            startActivity(NavTargetIntent.build(this, dest))
            Log.i("App", "external map link opened")
        }
        finish()
    }
}

/**
 * The trampoline → MainActivity handoff: a fresh explicit intent with
 * only typed extras (never the incoming intent), so nothing unvalidated
 * crosses. MainActivity removes the extras after reading (rotation-safe)
 * and checks the persisted event id (process-death redelivery-safe), so
 * the destination fires exactly once.
 */
internal object NavTargetIntent {

    const val ACTION = "dev.tvsopen.action.OPEN_NAV_TARGET"
    private const val EXTRA_KIND = "nav_target_kind"
    private const val EXTRA_LABEL = "nav_target_label"
    private const val EXTRA_LAT = "nav_target_lat"
    private const val EXTRA_LON = "nav_target_lon"
    private const val EXTRA_EVENT_ID = "nav_target_event_id"

    private const val KIND_POINT = "point"
    private const val KIND_SEARCH = "search"

    private val EXTRA_KEYS = listOf(EXTRA_KIND, EXTRA_LABEL, EXTRA_LAT, EXTRA_LON, EXTRA_EVENT_ID)

    fun build(context: Context, dest: ExternalDestination): Intent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_EVENT_ID, UUID.randomUUID().toString())
        }
        when (dest) {
            is ExternalDestination.Point -> intent.apply {
                putExtra(EXTRA_KIND, KIND_POINT)
                putExtra(EXTRA_LABEL, dest.label)
                putExtra(EXTRA_LAT, dest.at.lat)
                putExtra(EXTRA_LON, dest.at.lon)
            }
            is ExternalDestination.Search -> intent.apply {
                putExtra(EXTRA_KIND, KIND_SEARCH)
                putExtra(EXTRA_LABEL, dest.label)
            }
        }
        return intent
    }

    /**
     * Read and strip the handoff extras; null when this is not one.
     * [isDuplicate] reports (and records) an event id already consumed:
     * the system can redeliver its own copy of the intent after process
     * death, which removeExtra on our copy cannot stop.
     */
    fun readAndClear(
        intent: Intent?,
        isDuplicate: (String) -> Boolean = { false },
    ): ExternalDestination? {
        if (intent?.action != ACTION) return null
        val dest = when (intent.getStringExtra(EXTRA_KIND)) {
            KIND_POINT -> {
                // Extras are re-validated here, not trusted from the
                // trampoline: MainActivity is exported, so anyone can
                // hand-craft this action with forged coordinates/labels.
                val at = inRange(
                    intent.getDoubleExtra(EXTRA_LAT, Double.NaN),
                    intent.getDoubleExtra(EXTRA_LON, Double.NaN),
                )
                val rawLabel = intent.getStringExtra(EXTRA_LABEL)
                if (at != null && !rawLabel.isNullOrBlank()) {
                    ExternalDestination.Point(cleanLabel(rawLabel), at)
                } else {
                    null
                }
            }
            KIND_SEARCH -> intent.getStringExtra(EXTRA_LABEL)?.let(::searchOrNull)
            else -> null
        }
        val eventId = intent.getStringExtra(EXTRA_EVENT_ID)
        EXTRA_KEYS.forEach(intent::removeExtra)
        if (eventId != null && isDuplicate(eventId)) return null
        return dest
    }
}
