package com.example.solarshadecontroller.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.ui.components.*
import com.example.solarshadecontroller.ui.control.hasTelemetry

@Composable
fun DashboardScreen(state: ShadeState, preferences: AppSettings, openDevice: () -> Unit, openModel: () -> Unit) {
    val live = hasTelemetry(state)
    val board = state.bench.telemetry
    ScreenList {
        item { ScreenTitle("Dashboard") }
        item {
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    SectionLabel("Shade position")
                    IconButton(onClick = openModel, modifier = Modifier.testTag("open_shade_model")) {
                        Icon(Icons.Outlined.OpenInFull, "Expand shade model")
                    }
                }
                if (live) Text(
                    (if (state.mode == OperatingMode.AUTO) "Auto" else "Manual") + " · " +
                        if (state.stopLatched && state.movement == Movement.STOPPED) "Paused" else state.movement.readable(),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
                PositionReadout(state)
                PositionTrack(state.positionPercent.takeIf { live })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Retracted", style = MaterialTheme.typography.labelMedium)
                    Text("Deployed", style = MaterialTheme.typography.labelMedium)
                }
                ShadeModelView(state)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Panel(Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Thermostat, null, tint = MaterialTheme.colorScheme.tertiary)
                    Text("Temperature", style = MaterialTheme.typography.labelMedium)
                    Text(
                        if (live) state.temperatureC?.let {
                            it.temperatureDisplay(preferences.temperatureUnit).oneDecimal() + " " + preferences.temperatureUnit.label()
                        } ?: "—" else "—",
                        Modifier.testTag("temperature_reading"),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (live && state.temperatureC == null) Text(
                        if (board?.temperature?.validity == BenchReadingValidity.FAULT) "Sensor fault" else "Unavailable",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Panel(Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Air, null, tint = MaterialTheme.colorScheme.primary)
                    Text("Wind speed", style = MaterialTheme.typography.labelMedium)
                    Text(
                        if (live) state.windMph?.let { it.windDisplay(preferences.windUnit).oneDecimal() + " " + preferences.windUnit.label() } ?: "—" else "—",
                        Modifier.testTag("wind_reading"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    )
                    if (live && state.windMph == null) Text(
                        if (board?.windSampleValid == true) "Wind calibration needed" else "Signal unavailable",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        if (!live) item {
            Notice(if (state.bench.phase == BenchPhase.INCOMPATIBLE) state.bench.message else "Connect to the Nano ESP32 to view live readings.")
            TextButton(onClick = openDevice) { Text("Open Device") }
        }
        if (live && state.faults.isNotEmpty()) item { Notice(state.faults.joinToString("\n") { it.label }, critical = true) }
    }
}

