package dev.tvsopen.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * What stopping costs right now. [connectedTo] is the vehicle name while a
 * link is up, null otherwise.
 */
internal fun exitDialogBody(connectedTo: String?): String =
    if (connectedTo != null) {
        "Connected to $connectedTo. Stopping ends navigation mirroring and " +
            "caller ID until you open the app again."
    } else {
        "Stopping ends the background service; the scooter will not " +
            "auto-connect until you open the app again."
    }

/**
 * Shown on Back from Home. Both ways of leaving are explicit taps; Back or a
 * tap outside only dismisses, so the service is never stopped by a gesture.
 */
@Composable
internal fun ExitConfirmDialog(
    connectedTo: String?,
    onStopAndExit: () -> Unit,
    onKeepRunning: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exit TVSRide?") },
        text = { Text(exitDialogBody(connectedTo)) },
        confirmButton = { TextButton(onClick = onStopAndExit) { Text("Stop & exit") } },
        dismissButton = { TextButton(onClick = onKeepRunning) { Text("Keep running") } },
    )
}
