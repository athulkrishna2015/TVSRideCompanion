package dev.tvsopen.transport

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import dev.tvsopen.log.Log
import dev.tvsopen.prefs.RidePrefs
import dev.tvsopen.session.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Feeds `PHONE_STATE` broadcasts to [PhoneCallAlerts] while the ride service
 * runs, so caller ID reaches the cluster even when the dialer posts no
 * notification. Registered at runtime, never in the manifest: it is only
 * wanted while a cluster may be connected.
 */
internal class PhoneStateWatcher(private val context: Context) {

    private var scope: CoroutineScope? = null
    private var registered: BroadcastReceiver? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
            // Deprecated for apps that want the number in general, but it is
            // still delivered to holders of READ_CALL_LOG, which is exactly the
            // caller-ID permission this app asks for.
            @Suppress("DEPRECATION")
            val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
            val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
            val mirrorCalls = RidePrefs.load(context).mirrorPhoneCalls
            val current = Session.alert.value
            // The contacts query blocks on a binder call: never run it on
            // the broadcast thread. goAsync() keeps the process alive for
            // the lookup; needsContactLookup skips it entirely when the
            // broadcast cannot post anyway.
            if (PhoneCallAlerts.needsContactLookup(state, number, mirrorCalls, current) &&
                granted(Manifest.permission.READ_CONTACTS)
            ) {
                val pending = goAsync()
                val jobScope = scope
                if (jobScope == null) {
                    pending.finish()
                    return
                }
                jobScope.launch {
                    try {
                        val resolved = number?.let(::contactName)
                        onPhoneState(state = state, number = number, contactName = resolved)
                    } finally {
                        pending.finish()
                    }
                }
            } else {
                onPhoneState(state = state, number = number, contactName = null)
            }
        }
    }

    /** Start listening; a no-op without READ_PHONE_STATE, which the broadcast needs. */
    fun start() {
        if (registered != null || !granted(Manifest.permission.READ_PHONE_STATE)) return
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        // System broadcasts reach a not-exported receiver.
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        registered = receiver
    }

    fun stop() {
        registered?.let { runCatching { context.unregisterReceiver(it) } }
        registered = null
        scope?.cancel()
        scope = null
    }

    private fun onPhoneState(state: String?, number: String?, contactName: String?) {
        val canReadNumber = granted(Manifest.permission.READ_CALL_LOG)
        val action = PhoneCallAlerts.decide(
            state = state,
            number = number,
            canReadNumber = canReadNumber,
            mirrorPhoneCalls = RidePrefs.load(context).mirrorPhoneCalls,
            current = Session.alert.value,
            contactName = contactName,
        )
        when (action) {
            is PhoneCallAlerts.Action.Post -> {
                // The number and name are personal data, and the log is exported.
                Log.i(TAG, "call mirrored from phone state")
                Session.onAlert(action.alert)
            }
            PhoneCallAlerts.Action.Clear -> Session.clearAlert(PhoneCallAlerts.KEY)
            PhoneCallAlerts.Action.None -> Unit
        }
    }

    private fun contactName(number: String): String? {
        if (!granted(Manifest.permission.READ_CONTACTS)) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val TAG = "PhoneState"
    }
}
