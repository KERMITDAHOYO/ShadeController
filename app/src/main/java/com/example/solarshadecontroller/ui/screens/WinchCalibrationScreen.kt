package com.example.solarshadecontroller.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.North
import androidx.compose.material.icons.outlined.South
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.ui.*
import com.example.solarshadecontroller.ui.components.*
import com.example.solarshadecontroller.ui.control.*
import org.json.JSONObject

@Composable
fun WinchCalibrationScreen(
    state: ShadeState, actions: ShadeActions, propose: (CommandProposal) -> Unit, back: () -> Unit,
) {
    val board = state.bench.telemetry
    val stage = board?.calibration?.stage ?: CalibrationStage.IDLE
    val endpoint = board?.calibration?.endpointPending
    val connected = hasTelemetry(state)
    var held by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(actions)
    val currentState by rememberUpdatedState(state)
    DisposableEffect(Unit) {
        onDispose {
            latest.onHoldStop()
            if ("CAL_ABORT" in currentState.bench.allowedCommands) latest.onCommand("CAL_ABORT", JSONObject())
        }
    }

    val modeSet = state.mode == OperatingMode.MANUAL
    val canUseMotion = connected && board?.motionInputsReady() == true && modeSet
    val holdPurpose = when (stage) {
        CalibrationStage.DEPLOY_READY, CalibrationStage.DEPLOYING -> "CAL_DEPLOY_HOLD"
        CalibrationStage.RETRACT_READY, CalibrationStage.RETRACTING -> "CAL_RETRACT_HOLD"
        else -> "REHOME_HOLD"
    }
    val deploy = holdPurpose == "CAL_DEPLOY_HOLD"
    val directionKnown = if (deploy) board?.lowerLimit?.active != null else board?.upperLimit?.active != null
    val upperAsserted = board?.upperLimit?.active == true
    val currentDirection = if (deploy) Movement.DEPLOYING else Movement.RETRACTING
    val matchingLimitClear = if (deploy) board?.lowerLimit?.active == false else board?.upperLimit?.active == false
    val continuing = held && matchingLimitClear &&
        (state.movement == currentDirection || "JOG_START" in state.bench.pendingCommands)
    val directionAllowed = continuing || board?.permitsDirection(deploy) == true || (holdPurpose == "REHOME_HOLD" && upperAsserted)
    val holdStage = stage in setOf(
        CalibrationStage.IDLE, CalibrationStage.FIND_UPPER, CalibrationStage.DEPLOY_READY,
        CalibrationStage.DEPLOYING, CalibrationStage.RETRACT_READY, CalibrationStage.RETRACTING,
        CalibrationStage.ABORTED, CalibrationStage.HOME_NOT_FOUND, CalibrationStage.COMPLETE,
    )
    val holdEnabled = canUseMotion && holdStage && endpoint == null && directionKnown && directionAllowed &&
        (held || ("JOG_START" in state.bench.allowedCommands && state.bench.pendingCommands.isEmpty()))

    ScreenList(scrollEnabled = !held) {
        item { ScreenTitle("Winch Calibration", back) }
        item {
            Panel {
                Text(when (stage) {
                    CalibrationStage.FIND_UPPER -> "1 · Find 0%"
                    CalibrationStage.VERIFY_UPPER -> "Verify 0%"
                    CalibrationStage.DEPLOY_READY, CalibrationStage.DEPLOYING -> "2 · Deploy to 100%"
                    CalibrationStage.VERIFY_LOWER -> "Verify 100%"
                    CalibrationStage.RETRACT_READY, CalibrationStage.RETRACTING -> "3 · Retract to 0%"
                    CalibrationStage.VERIFY_RETURN -> "Verify 0% and save"
                    CalibrationStage.COMPLETE -> "Calibration saved"
                    CalibrationStage.HOME_NOT_FOUND -> "Home not found"
                    CalibrationStage.ABORTED -> "Run cancelled"
                    else -> "Re-home"
                }, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium)
                val guidance = when {
                    !connected -> "Connect to the Nano to continue."
                    !canUseMotion -> "Manual motion is unavailable. Check the limit inputs and output commissioning."
                    stage == CalibrationStage.COMPLETE -> "The Nano reports both travel times saved."
                    endpoint == "UPPER" -> "Check that the shade is physically at the top."
                    endpoint == "LOWER" -> "Check that the shade is physically at the bottom."
                    stage == CalibrationStage.HOME_NOT_FOUND -> "Check the upper switch and travel path before retrying."
                    deploy -> "Hold until the shade reaches the lower limit."
                    holdPurpose == "CAL_RETRACT_HOLD" -> "Hold until the shade reaches the upper limit."
                    upperAsserted -> "Hold Re-home to request top verification. The relay stays off."
                    else -> "Hold Re-home until the shade reaches the upper limit."
                }
                Text(guidance, Modifier.testTag("calibration_instruction"), minLines = 4, maxLines = 4,
                    style = MaterialTheme.typography.bodyMedium)
                if (endpoint != null) {
                    val point = if (endpoint == "UPPER") "top" else "bottom"
                    Button(
                        onClick = {
                            propose(CommandProposal("CONFIRM_ENDPOINT", "Verify physical endpoint?",
                                "Confirm only if you can see the shade at the " + point + ".",
                                "Verify endpoint", JSONObject().put("endpoint", endpoint)))
                        },
                        enabled = commandAvailable(state, "CONFIRM_ENDPOINT", JSONObject().put("endpoint", endpoint)),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("verify_endpoint"),
                    ) { Text("Verify endpoint") }
                } else if (holdStage) {
                    JogButton(
                        label = when (holdPurpose) {
                            "CAL_DEPLOY_HOLD" -> "Hold Deploy"
                            "CAL_RETRACT_HOLD" -> "Hold Retract"
                            else -> "Re-home"
                        },
                        tag = if (holdPurpose == "REHOME_HOLD") "rehome_hold" else "calibration_hold",
                        enabled = holdEnabled,
                        onStart = {
                            if (held || !actions.onHoldStart(holdPurpose)) false
                            else { held = true; true }
                        },
                        onStop = { held = false; actions.onHoldStop() },
                        modifier = Modifier.fillMaxWidth(),
                        icon = if (deploy) Icons.Outlined.South else Icons.Outlined.North,
                    )
                }
                CommandStatus(state, fixedLines = 3)
            }
        }
        item {
            Panel {
                SectionLabel("Travel calibration")
                val data = state.bench.settings.takeIf { connected }
                DiagnosticRow("Deploy", data?.takeIf { it.calibrated }?.deploySeconds?.let { it.oneDecimal() + " s" } ?: "Unavailable")
                DiagnosticRow("Retract", data?.takeIf { it.calibrated }?.retractSeconds?.let { it.oneDecimal() + " s" } ?: "Unavailable")
                if (stage in setOf(CalibrationStage.IDLE, CalibrationStage.ABORTED, CalibrationStage.HOME_NOT_FOUND, CalibrationStage.COMPLETE)) {
                    OutlinedButton(
                        onClick = { propose(CommandProposal("CAL_BEGIN", "Begin full-stroke calibration?",
                            "Plan the required rest between the two strokes. Keep the shade in view.")) },
                        enabled = commandAvailable(state, "CAL_BEGIN"),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("begin_calibration"),
                    ) { Text("Begin calibration") }
                } else {
                    OutlinedButton(
                        onClick = { actions.onHoldStop(); actions.onCommand("CAL_ABORT", JSONObject()) },
                        enabled = commandAvailable(state, "CAL_ABORT"),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cancel_calibration"),
                    ) { Text("Cancel calibration") }
                }
            }
        }
    }
}

