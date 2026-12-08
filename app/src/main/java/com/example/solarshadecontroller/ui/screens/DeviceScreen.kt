package com.example.solarshadecontroller.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.solarshadecontroller.data.settings.NanoConnection
import com.example.solarshadecontroller.data.settings.NanoConnectionStore
import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.ui.ShadeActions
import com.example.solarshadecontroller.ui.components.*
import com.example.solarshadecontroller.ui.control.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DeviceScreen(state: ShadeState, preferences: AppSettings, actions: ShadeActions, open: (String) -> Unit) {
    val connected = state.bench.phase == BenchPhase.CONNECTED
    val busy = state.bench.phase in setOf(BenchPhase.REQUESTING_WIFI, BenchPhase.VERIFYING)
    val context = LocalContext.current.applicationContext
    val store = remember(context) { NanoConnectionStore(context) }
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(NanoConnection.defaults) }
    var draft by remember { mutableStateOf(NanoConnection.defaults) }
    var loaded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveMessage by remember { mutableStateOf<String?>(null) }
    var showConnection by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(store) {
        saved = withContext(Dispatchers.IO) { store.read() }
        draft = saved
        loaded = true
    }
    fun saveConnection(connection: NanoConnection) {
        if (saving || !loaded) return
        saving = true
        scope.launch {
            val stored = withContext(Dispatchers.IO) { runCatching { store.save(connection) }.isSuccess }
            if (stored) {
                saved = connection
                draft = connection
            }
            saveMessage = if (stored) "Connection details saved" else "Could not save connection details"
            saving = false
        }
    }
    ScreenList {
        item { ScreenTitle("Device") }
        item {
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("Nano ESP32")
                    Text(if (connected) preferences.esp32Address else "Local Wi-Fi",
                        style = MaterialTheme.typography.labelMedium)
                }
                Text(state.bench.message, style = MaterialTheme.typography.bodyMedium)
                if (connected || busy) {
                    OutlinedButton(actions.onDisconnect, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("disconnect")) { Text("Disconnect") }
                } else {
                    val connection = draft.copy(ssid = draft.ssid.trim())
                    Button(
                        onClick = { actions.onConnect(connection.ssid, connection.password, connection.token) },
                        enabled = loaded && !saving && connection.valid,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("connect_device"),
                    ) {
                        Icon(Icons.Outlined.Wifi, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Connect")
                    }
                    TextButton({ showConnection = !showConnection }) { Text(if (showConnection) "Hide connection details" else "Connection details") }
                    if (showConnection) {
                        OutlinedTextField(draft.ssid, { draft = draft.copy(ssid = it.take(32)) }, Modifier.fillMaxWidth().testTag("wifi_name"),
                            enabled = loaded && !saving,
                            singleLine = true, label = { Text("Wi-Fi name") })
                        OutlinedTextField(draft.password, { draft = draft.copy(password = it.take(63)) }, Modifier.fillMaxWidth().testTag("wifi_password"),
                            enabled = loaded && !saving,
                            singleLine = true, label = { Text("Wi-Fi password") }, visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                        OutlinedTextField(draft.token, { draft = draft.copy(token = it.take(128)) }, Modifier.fillMaxWidth().testTag("api_token"),
                            enabled = loaded && !saving,
                            singleLine = true, label = { Text("API token") }, visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                        OutlinedButton(
                            onClick = { saveConnection(connection) },
                            enabled = loaded && !saving && connection.valid && connection != saved,
                            modifier = Modifier.fillMaxWidth().testTag("save_connection"),
                        ) { Text("Save connection details") }
                        TextButton(
                            onClick = { saveConnection(NanoConnection.defaults) },
                            enabled = loaded && !saving && (saved != NanoConnection.defaults || draft != NanoConnection.defaults),
                        ) { Text("Reset to defaults") }
                        saveMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        TextButton(
                            onClick = { actions.onFind(connection.ssid, connection.password, connection.token) },
                            enabled = loaded && !saving && connection.valid,
                            modifier = Modifier.testTag("find_device"),
                        ) { Text("Find nearby Nano") }
                        TextButton(onClick = actions.onOpenWifiSettings) { Text("Open Wi-Fi settings") }
                    }
                }
            }
        }
        item {
            Panel {
                SectionLabel("Calibration")
                DeviceEntry("Winch Calibration", "winch_calibration", Icons.Outlined.Build) { open("winch") }
                DeviceEntry("Wind Calibration", "wind_calibration", Icons.Outlined.Air) { open("wind") }
                DeviceEntry("Diagnostics", "diagnostics", Icons.Outlined.MonitorHeart) { open("diagnostics") }
            }
        }
        item {
            Panel {
                SectionLabel("Display units")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TemperatureUnit.entries.forEach { unit ->
                        FilterChip(preferences.temperatureUnit == unit,
                            { actions.onSavePreferences(preferences.copy(temperatureUnit = unit)) },
                            { Text(unit.label()) }, Modifier.heightIn(min = 48.dp).testTag("temperature_unit_" + unit.name))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WindUnit.entries.forEach { unit ->
                        FilterChip(preferences.windUnit == unit,
                            { actions.onSavePreferences(preferences.copy(windUnit = unit)) },
                            { Text(unit.label()) }, Modifier.heightIn(min = 48.dp).testTag("wind_unit_" + unit.name))
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceEntry(label: String, tag: String, icon: ImageVector, open: () -> Unit) {
    OutlinedButton(open, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag)) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null)
    }
}

@Composable
fun DiagnosticsScreen(state: ShadeState, acknowledge: () -> Unit, back: () -> Unit) {
    val live = hasTelemetry(state)
    val report = state.bench.telemetry.takeIf { live }
    fun contact(value: Boolean?) = when (value) { true -> "Asserted / open"; false -> "Closed"; null -> "Unavailable" }
    fun relay(value: Boolean?) = when (value) { true -> "On command"; false -> "Off command"; null -> "Unavailable" }
    ScreenList {
        item { ScreenTitle("Diagnostics", back) }
        item {
            Panel {
                DiagnosticRow("Firmware", state.bench.info?.firmwareVersion ?: "Unavailable")
                DiagnosticRow("Protocol", state.bench.info?.protocolVersion?.toString() ?: "Unavailable")
                DiagnosticRow("Upper input · D3", contact(report?.upperLimit?.active))
                DiagnosticRow("Lower input · D4", contact(report?.lowerLimit?.active))
                DiagnosticRow("Retract relay · D5", relay(report?.retractRelayCommanded))
                DiagnosticRow("Deploy relay · D6", relay(report?.deployRelayCommanded))
                DiagnosticRow("A0 voltage", report?.windMillivolts?.let { it.oneDecimal() + " mV" } ?: "Unavailable")
                DiagnosticRow("Outputs", when (report?.motorOutputsInhibited) {
                    true -> "Inhibited"; false -> "Commissioned"; null -> "Unavailable"
                })
            }
        }
        item {
            Panel {
                SectionLabel("Faults")
                Text(if (!live) "Controller unavailable" else if (state.faults.isEmpty()) "No reported faults"
                    else state.faults.joinToString("\n") { it.label })
                if (commandAvailable(state, "ACK_FAULTS") && state.faults.isNotEmpty())
                    OutlinedButton(acknowledge, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Acknowledge faults") }
                CommandStatus(state)
            }
        }
    }
}

