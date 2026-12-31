package dev.tvsopen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.tvsopen.protocol.VehicleModel
import dev.tvsopen.session.Telemetry
import dev.tvsopen.session.Session
import dev.tvsopen.ui.components.CardPadding
import dev.tvsopen.ui.components.HeroStat
import dev.tvsopen.ui.components.LargeTitleScreen
import dev.tvsopen.ui.components.StatTile
import dev.tvsopen.ui.components.TonalCard
import java.util.Locale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue

/**
 * Vehicle Overview.
 *
 * Laid out from what TVS's own app shows for an Ntorq: top speed, top RPM, best
 * 0-60, the fuel gauge, then distance travelled.
 *
 * ## Why these and not the old tile grid
 *
 * The previous dashboard put six values in a 2+3 tile grid. Those are the same
 * six quantities — they are real cluster display elements, per TVS's Ntorq 125
 * manual (odometer 1a, fuel 1c, speedometer 1d, engine temperature 1e, service
 * 1h, trip A/B/F 1k) — but a glanceable tile is the wrong shape for them. This
 * screen groups them the way the hardware presents them and adds the two the
 * official app shows that we can also produce locally.
 *
 * ## What is absent, and why
 *
 * The official Overview has a **Ride mode** selector (Race / Race x Street /
 * Street). Ride modes are server-side in TVS's app, tied to an account and a
 * ride history. This project has neither, so there is no mode to select. A
 * control that cannot do anything is worse than an absent one.
 *
 * "Total Rides" and the ride list are also cloud data and are not shown.
 */
@Composable
fun OverviewScreen(modifier: Modifier = Modifier) {
    // Collected here, not in MainActivity: telemetry arrives on every BLE
    // frame, so a root collection recomposed the nav bar, Home and Log as well.
    // This screen is the only one showing these values.
    val telemetry by Session.telemetry.collectAsStateWithLifecycle()
    val connection by Session.connection.collectAsStateWithLifecycle()
    LargeTitleScreen("Vehicle Overview", modifier) { Readings(telemetry, connection.model) }
}

@Composable
private fun Readings(telemetry: Telemetry, model: VehicleModel) {
    val isRonin = model == VehicleModel.RONIN_U368
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Text(
            "Live from the instrument cluster",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(16.dp))

        Headline(telemetry)

        FuelOrBatterySection(telemetry, model)
        AlertNotices()

        SectionLabel("Mileage (full tank)")
        TonalCard {
            Box(Modifier.padding(CardPadding)) {
                FullTankCard(telemetry.odometerKm)
            }
        }

        SectionLabel("Distance Travelled")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(
                Icons.Filled.Route,
                telemetry.odometerKm?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                "Total distance",
                Modifier.weight(1f),
            )
            StatTile(
                Icons.Filled.Route,
                telemetry.connectedDistanceKm()
                    ?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                "This connection",
                Modifier.weight(1f),
            )
        }

        if (isRonin) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile(
                    Icons.Filled.Route,
                    telemetry.tripAKm?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                    "Trip A (km)",
                    Modifier.weight(1f),
                )
                StatTile(
                    Icons.Filled.Route,
                    telemetry.tripBKm?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                    "Trip B (km)",
                    Modifier.weight(1f),
                )
            }
        }

        SectionLabel("Cluster telemetry")
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EngineTiles(telemetry, isRonin)
            StatusTiles(telemetry)
        }

        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun FuelOrBatterySection(telemetry: Telemetry, model: VehicleModel) {
    val isIqube = model == VehicleModel.IQUBE
    val isRonin = model == VehicleModel.RONIN_U368
    SectionLabel(if (isIqube) "Battery" else "Fuel")
    when {
        isIqube -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(
                Icons.Filled.BatteryChargingFull,
                telemetry.batteryPercent?.let { "$it%" } ?: "—",
                "Battery",
                Modifier.weight(1f),
            )
            StatTile(
                Icons.Filled.Route,
                telemetry.distanceToEmptyKm?.let { "$it km" } ?: "—",
                "Range",
                Modifier.weight(1f),
            )
        }
        isRonin -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(
                Icons.Filled.LocalGasStation,
                telemetry.rawFuelLevel?.toString() ?: "—",
                "Fuel (raw)",
                Modifier.weight(1f),
            )
            StatTile(
                Icons.Filled.Speed,
                telemetry.gearPosition?.takeIf { it in 1..5 }?.toString() ?: "—",
                "Gear",
                Modifier.weight(1f),
            )
        }
        else -> FuelGauge(telemetry.fuelBars)
    }
}

/** Top speed, engine speed and best 0–60. */
@Composable
private fun Headline(telemetry: Telemetry) {
    // The three headline figures, as the official app shows them flanking
    // the cluster graphic.
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HeroStat(
            Icons.Filled.Speed,
            telemetry.topSpeedKmh?.toString() ?: "—",
            "km/h",
            "Top Speed",
            MaterialTheme.colorScheme.primaryContainer,
            Modifier.weight(1f),
        )
        HeroStat(
            Icons.Filled.Bolt,
            telemetry.engineRpm?.toString() ?: "—",
            "rpm",
            // Not "Top RPM": this is the current engine speed from 0x10
            // bytes 17-18. Only the speed tile is a top-speed field, and
            // that is because the cluster sends one, not because we
            // compute it.
            "Engine RPM",
            MaterialTheme.colorScheme.secondaryContainer,
            Modifier.weight(1f),
        )
    }

    Spacer(Modifier.height(12.dp))
    HeroStat(
        Icons.Filled.Timer,
        (telemetry.bestRun60Sec ?: telemetry.timeTo60Sec)
            ?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
        "sec",
        "Best 0–60",
        MaterialTheme.colorScheme.secondaryContainer,
    )
    TextButton(onClick = { Session.resetBest60() }) {
        Text("Reset app's best 0–60")
    }
}

/** Battery, coolant, range and service. */
@Composable
private fun EngineTiles(telemetry: Telemetry, isRonin: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatTile(
            Icons.Filled.BatteryChargingFull,
            telemetry.batteryVoltage?.let { String.format(Locale.US, "%.1f", it / 10.0) } ?: "—",
            "Battery (V)",
            Modifier.weight(1f),
        )
        StatTile(
            Icons.Filled.Thermostat,
            telemetry.engineTempC?.toString() ?: "—",
            if (isRonin) "Engine temp (°C)" else "Coolant (°C)",
            Modifier.weight(1f),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatTile(
            Icons.Filled.LocalGasStation,
            telemetry.distanceToEmptyKm?.takeIf { it > 0 }?.toString() ?: "—",
            "Range (km)",
            Modifier.weight(1f),
        )
        StatTile(
            Icons.Filled.Build,
            when (telemetry.serviceDue) {
                true -> "Due"
                false -> "OK"
                null -> "—"
            },
            "Service",
            Modifier.weight(1f),
        )
    }
}

/** Check-engine lamp, economy and firmware. */
@Composable
private fun StatusTiles(telemetry: Telemetry) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatTile(
            Icons.Filled.Warning,
            when (telemetry.milOn) {
                true -> telemetry.milBlinkCode?.takeIf { it > 0 }?.let { "On ($it)" } ?: "On"
                false -> "Off"
                null -> "—"
            },
            "Check engine",
            Modifier.weight(1f),
        )
        StatTile(
            Icons.Filled.Speed,
            telemetry.avgEconomyKmpl?.takeIf { it > 0 }?.let { "$it kmpl" } ?: "—",
            "Avg economy",
            Modifier.weight(1f),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatTile(
            Icons.Filled.Speed,
            telemetry.instantEconomyKmpl?.takeIf { it > 0 }?.let { "$it kmpl" } ?: "—",
            "Instant economy",
            Modifier.weight(1f),
        )
        StatTile(
            Icons.Filled.Build,
            telemetry.softwareVersion ?: "—",
            "Firmware",
            Modifier.weight(1f),
        )
    }
}

/** Alerts change rarely; keep their flows out of the telemetry-heavy screen. */
@Composable
private fun AlertNotices() {
    val thermalAlert by Session.thermalAlert.collectAsStateWithLifecycle()
    val lowFuelAlert by Session.lowFuelAlert.collectAsStateWithLifecycle()
    val notices = listOfNotNull(thermalAlert, lowFuelAlert)
    if (notices.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        TonalCard(color = MaterialTheme.colorScheme.errorContainer) {
            Text(
                notices.joinToString(" · "),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(CardPadding),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Six-segment fuel gauge.
 *
 * Six, not five, because TVS's manual says six for this cluster — and a
 * clamp at five silently discarded a full tank. Segments fill from the E side,
 * matching the official app's E…F bar. Renders as dashes rather than a filled
 * bar so "no data" and "empty" cannot be confused.
 */
@Composable
private fun FuelGauge(bars: Int?) {
    val filled = bars ?: 0
    TonalCard {
        Column(Modifier.padding(20.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "E",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(10.dp))
                Row(
                    Modifier.weight(1f).semantics(mergeDescendants = true) {
                        contentDescription = if (bars == null) "Fuel reading unavailable"
                        else "Fuel $filled of ${Telemetry.FUEL_BAR_MAX} bars"
                    },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    repeat(Telemetry.FUEL_BAR_MAX) { i ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(28.dp)
                                .background(
                                    if (bars != null && i < filled)
                                        MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    CircleShape,
                                ),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "F",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                // Three states, not two: a real level, no frame at all yet, and
                // a frame whose value is outside the six-bar gauge and so cannot
                // be a bar count. Collapsing the third into the second would
                // report a level the cluster never sent.
                if (bars != null) "$filled of ${Telemetry.FUEL_BAR_MAX} bars"
                else "No usable reading",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
