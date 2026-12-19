package dev.tvsopen.ui.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.tvsopen.R
import dev.tvsopen.prefs.CadencePolicy
import dev.tvsopen.prefs.RidePrefs
import dev.tvsopen.session.ConnectionSnapshot
import dev.tvsopen.transport.label
import dev.tvsopen.ui.SectionLabel
import dev.tvsopen.ui.SettingSwitchRow

/** Current link, scan/disconnect, presence-based auto-connect, and link cadences. */
@Suppress("LongParameterList") // one documented input per section control
internal fun LazyListScope.connectionSection(
    prefs: RidePrefs,
    connection: ConnectionSnapshot,
    autoConnect: Boolean,
    onAutoConnectChange: (Boolean) -> Unit,
    onScan: () -> Unit,
    onDisconnect: () -> Unit,
) {
    item { SectionLabel(stringResource(R.string.more_section_connection)) }
    item {
        ConnectionCard(
            prefs = prefs,
            connection = connection,
            autoConnect = autoConnect,
            onAutoConnectChange = onAutoConnectChange,
            onScan = onScan,
            onDisconnect = onDisconnect,
        )
    }
}

@Composable
internal fun ConnectionCard(
    prefs: RidePrefs,
    connection: ConnectionSnapshot,
    autoConnect: Boolean,
    onAutoConnectChange: (Boolean) -> Unit,
    onScan: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navTickMs by prefs.navTickMsFlow.collectAsStateWithLifecycle()
    val keepaliveMs by prefs.keepaliveMsFlow.collectAsStateWithLifecycle()
    val callerRepeatMs by prefs.callerRepeatMsFlow.collectAsStateWithLifecycle()
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(connection.model.displayName, style = MaterialTheme.typography.titleMedium)
            // .label, not the enum name: this printed "CONNECTING".
            Text(stringResource(R.string.more_connection_state, connection.state.label))
            connection.address?.let { Text(stringResource(R.string.more_connection_mac, it)) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onScan, modifier = Modifier.weight(1f)) {
                    // Decorative: the button's own text names the action.
                    Icon(Icons.Filled.Bluetooth, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.more_connection_scan))
                }
                OutlinedButton(onClick = onDisconnect, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.more_connection_disconnect))
                }
            }
            HorizontalDivider()
            SettingSwitchRow(
                title = stringResource(R.string.more_auto_connect_title),
                subtitle = stringResource(R.string.more_auto_connect_body),
                checked = autoConnect,
                onCheckedChange = onAutoConnectChange,
            )
            HorizontalDivider()
            CadencePicker(
                title = stringResource(R.string.more_nav_refresh_title),
                body = stringResource(R.string.more_nav_refresh_body),
                presetsMs = CadencePolicy.NAV_PRESETS_MS,
                labelRes = NAV_PRESET_LABEL_RES,
                selectedMs = navTickMs,
                onSelect = { prefs.navTickMs = it },
            )
            CadencePicker(
                title = stringResource(R.string.more_keepalive_title),
                body = stringResource(R.string.more_keepalive_body),
                presetsMs = CadencePolicy.KEEPALIVE_PRESETS_MS,
                labelRes = KEEPALIVE_PRESET_LABEL_RES,
                selectedMs = keepaliveMs,
                onSelect = { prefs.keepaliveMs = it },
            )
            CadencePicker(
                title = stringResource(R.string.more_caller_repeat_title),
                body = stringResource(R.string.more_caller_repeat_body),
                presetsMs = CadencePolicy.CALL_REPEAT_PRESETS_MS,
                labelRes = CALLER_REPEAT_PRESET_LABEL_RES,
                selectedMs = callerRepeatMs,
                onSelect = { prefs.callerRepeatMs = it },
            )
            OutlinedButton(
                onClick = { prefs.restoreCadenceDefaults() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.more_cadence_restore))
            }
        }
    }
}

// Label resources parallel to the CadencePolicy preset lists, same order.
private val NAV_PRESET_LABEL_RES = listOf(
    R.string.cadence_1500,
    R.string.cadence_750,
    R.string.cadence_375,
    R.string.cadence_80,
)

private val KEEPALIVE_PRESET_LABEL_RES = listOf(
    R.string.cadence_1000,
    R.string.cadence_2000,
    R.string.cadence_5000,
)

private val CALLER_REPEAT_PRESET_LABEL_RES = listOf(
    R.string.cadence_80,
    R.string.cadence_160,
    R.string.cadence_320,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CadencePicker(
    title: String,
    body: String,
    presetsMs: List<Long>,
    labelRes: List<Int>,
    selectedMs: Long,
    onSelect: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(
            body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // FlowRow, not Row: four chips can exceed the card width, and a
        // squeezed chip wraps its label one character per line.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presetsMs.zip(labelRes).forEach { (ms, res) ->
                FilterChip(
                    selected = selectedMs == ms,
                    onClick = { onSelect(ms) },
                    label = { Text(stringResource(res)) },
                )
            }
        }
    }
}
