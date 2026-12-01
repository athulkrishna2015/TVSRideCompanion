package dev.tvsopen.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.tvsopen.log.Log
import dev.tvsopen.nav.MapsNotificationListener
import dev.tvsopen.prefs.RidePrefs

/** One installed app that can be launched as a navigation source. */
internal data class NavApp(val pkg: String, val label: String)

/** Known maps packages that are actually installed and launchable here. */
internal fun installedNavApps(ctx: Context): List<NavApp> {
    val pm = ctx.packageManager
    val packages = MapsNotificationListener.DEFAULT_MAPS_PACKAGES +
        RidePrefs.load(ctx).extraMapsPackages
    return packages.toSortedSet().mapNotNull { pkg ->
        val info = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
            ?: return@mapNotNull null
        if (pm.getLaunchIntentForPackage(pkg) == null) return@mapNotNull null
        NavApp(pkg, pm.getApplicationLabel(info).toString())
    }
}

/** Bring a navigation app to the foreground. Our service keeps mirroring. */
internal fun launchNavApp(ctx: Context, pkg: String) {
    val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
    if (intent == null) {
        Toast.makeText(ctx, "Could not open that app", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching { ctx.startActivity(intent) }.onFailure {
        Log.w("NavLauncher", "could not launch $pkg: ${it.message}")
        Toast.makeText(ctx, "Could not open that app", Toast.LENGTH_SHORT).show()
    }
}

/** Fallback for maps apps the rider added but that are not in the known set. */
private fun launchNavChooser(ctx: Context) {
    val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))
    runCatching { ctx.startActivity(Intent.createChooser(geo, "Start navigation with")) }
        .onFailure {
            Log.w("NavLauncher", "no navigation app accepted the chooser: ${it.message}")
            Toast.makeText(ctx, "No navigation app found", Toast.LENGTH_SHORT).show()
        }
}

/**
 * Pick which navigation app to open. Starting a route happens in that app;
 * this app stays connected and keeps mirroring whatever it posts.
 */
@Composable
internal fun NavAppPicker(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val apps = remember(ctx) { installedNavApps(ctx) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Start navigation") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (apps.isEmpty()) {
                    Text("No known navigation app is installed.")
                } else {
                    apps.forEach { app ->
                        TextButton(
                            onClick = { launchNavApp(ctx, app.pkg); onDismiss() },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(app.label, modifier = Modifier.fillMaxWidth()) }
                    }
                }
                TextButton(
                    onClick = { launchNavChooser(ctx); onDismiss() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Other apps…", modifier = Modifier.fillMaxWidth()) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
