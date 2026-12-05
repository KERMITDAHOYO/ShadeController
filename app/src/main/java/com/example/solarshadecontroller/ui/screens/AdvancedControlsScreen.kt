package com.example.solarshadecontroller.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.North
import androidx.compose.material.icons.outlined.South
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.ui.*
import com.example.solarshadecontroller.ui.components.*
import com.example.solarshadecontroller.ui.control.*
import org.json.JSONObject

@Composable
fun AdvancedControlsScreen(
    state: ShadeState, propose: (CommandProposal) -> Unit, actions: ShadeActions, back: () -> Unit,
) {
    var targetText by rememberSaveable { mutableStateOf("") }
    var held by remember { mutableStateOf<Movement?>(null) }
    val position = parseTargetPercent(targetText)
    val keyboard = LocalSoftwareKeyboardController.current
    val board = state.bench.telemetry
    val targetFields = position?.let { JSONObject().put("targetPercent", it) }
    val targetEnabled = targetFields != null && commandAvailable(state, "TARGET_POSITION", targetFields)

    fun start(direction: Movement): Boolean {
        if (held != null || !actions.onHoldStart(if (direction == Movement.DEPLOYING) "JOG_DEPLOY" else "JOG_RETRACT")) return false
        held = direction
        return true
    }
    fun end(direction: Movement) {
        if (held == direction) {
            held = null
            actions.onHoldStop()
        }
    }
    fun enabled(direction: Movement): Boolean {
        val deploy = direction == Movement.DEPLOYING
        if (held == null) return holdAvailable(state, deploy)
        return held == direction && hasTelemetry(state) && board?.motionInputsReady() == true &&
            (if (deploy) board.lowerLimit.active == false else board.upperLimit.active == false) &&
            state.mode == OperatingMode.MANUAL &&
            (state.movement == direction || "JOG_START" in state.bench.pendingCommands || "JOG_START" in state.bench.allowedCommands)
    }

    ScreenList(scrollEnabled = held == null) {
        item { ScreenTitle("Target & jog", back) }
        item {
            Panel {
                SectionLabel("Target position")
                OutlinedTextField(
                    value = targetText, onValueChange = { targetText = it.take(12) },
                    modifier = Modifier.fillMaxWidth().testTag("target_input"),
                    label = { Text("Deployment") }, suffix = { Text("%") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = targetText.isNotEmpty() && position == null,
                    supportingText = { Text(if (targetText.isNotEmpty() && position == null) "Enter a whole number from 0 to 100."
                        else "0% retracted · 100% deployed", minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(25, 50, 75).forEach { value ->
                        OutlinedButton(
                            onClick = { targetText = value.toString() },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("target_" + value),
                            contentPadding = PaddingValues(4.dp),
                        ) { Text(value.toString() + "%") }
                    }
                }
                Button(
                    onClick = {
                        if (position != null && targetFields != null) {
                            keyboard?.hide()
                            propose(CommandProposal("TARGET_POSITION", "Move shade to " + position + "%?", fields = targetFields))
                        }
                    },
                    enabled = targetEnabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("set_position"),
                ) { Text("Set position") }
                val guidance = when {
                    !hasTelemetry(state) -> "Connect to the Nano."
                    board?.positionReady != true -> "Calibrate and re-home to set a target."
                    state.mode != OperatingMode.MANUAL -> "Switch to Manual to set a target."
                    else -> state.targetPercent?.let { "Reported target · " + it.display(0) + "%" }.orEmpty()
                }
                Text(guidance, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            Panel {
                SectionLabel("Jog")
                Text("Use while the shade is in view.", style = MaterialTheme.typography.bodySmall)
                JogButton("Deploy jog", "jog_deploy", enabled(Movement.DEPLOYING),
                    { start(Movement.DEPLOYING) }, { end(Movement.DEPLOYING) }, Modifier.fillMaxWidth(), Icons.Outlined.South)
                JogButton("Retract jog", "jog_retract", enabled(Movement.RETRACTING),
                    { start(Movement.RETRACTING) }, { end(Movement.RETRACTING) }, Modifier.fillMaxWidth(), Icons.Outlined.North)
                CommandStatus(state, fixedLines = 3)
            }
        }
    }
}

