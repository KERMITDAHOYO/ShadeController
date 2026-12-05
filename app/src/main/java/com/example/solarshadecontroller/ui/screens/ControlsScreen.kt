package com.example.solarshadecontroller.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.North
import androidx.compose.material.icons.outlined.South
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.ui.CommandProposal
import com.example.solarshadecontroller.ui.components.*
import com.example.solarshadecontroller.ui.control.*
import org.json.JSONObject

@Composable
fun ControlsScreen(
    state: ShadeState,
    preferences: AppSettings,
    propose: (CommandProposal) -> Unit,
    save: (BenchSettings) -> Unit,
    openAdvanced: () -> Unit,
) {
    val board = state.bench.telemetry
    ScreenList {
        item { ScreenTitle("Control") }
        item {
            Panel {
                SectionLabel("Operating mode")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OperatingMode.entries.forEach { mode ->
                        val fields = JSONObject().put("mode", mode.name)
                        val selected = hasTelemetry(state) && state.mode == mode
                        val label = if (mode == OperatingMode.AUTO) "Auto" else "Manual"
                        FilterChip(
                            selected = selected,
                            onClick = {
                                propose(if (mode == OperatingMode.AUTO) CommandProposal(
                                    "SET_MODE", "Enable Auto?", "The shade can move in response to temperature and wind readings.",
                                    "Enable Auto", fields,
                                ) else CommandProposal("SET_MODE", "Switch to Manual?", "The controller stops current motion.",
                                    "Switch to Manual", fields))
                            },
                            enabled = commandAvailable(state, "SET_MODE", fields) && (!selected || state.stopLatched),
                            label = { Text(label) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("mode_" + mode.name.lowercase()),
                        )
                    }
                }
                if (!hasTelemetry(state)) Text("Connect in Device to enable controls.", style = MaterialTheme.typography.bodyMedium)
                else board?.autoBlockedReason?.takeIf { it.isNotBlank() }?.let { Notice(it) }
                if (hasTelemetry(state) && state.mode == OperatingMode.AUTO && state.stopLatched)
                    Text("Auto paused. Select Auto to resume.", style = MaterialTheme.typography.bodyMedium)
            }
        }
        item {
            Panel {
                SectionLabel("Movement")
                PositionReadout(state, compact = true)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { propose(CommandProposal("FULL_DEPLOY", "Deploy shade fully?")) },
                        enabled = commandAvailable(state, "FULL_DEPLOY"),
                        modifier = Modifier.weight(1f).heightIn(min = 60.dp).testTag("deploy"),
                    ) {
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Icon(Icons.Outlined.South, null)
                            Text("Deploy")
                        }
                    }
                    Button(
                        onClick = { propose(CommandProposal("FULL_RETRACT", "Retract shade fully?")) },
                        enabled = commandAvailable(state, "FULL_RETRACT"),
                        modifier = Modifier.weight(1f).heightIn(min = 60.dp).testTag("retract"),
                    ) {
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Icon(Icons.Outlined.North, null)
                            Text("Retract")
                        }
                    }
                }
                OutlinedButton(openAdvanced, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("advanced_button")) {
                    Icon(Icons.Outlined.Tune, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Target & jog")
                }
                if (state.bench.commandOutcome?.type != "SETTINGS") CommandStatus(state)
            }
        }
        item { AutoSettingsPanel(state, preferences, save) }
    }
}

