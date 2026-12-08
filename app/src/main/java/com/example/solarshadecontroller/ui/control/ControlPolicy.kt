package com.example.solarshadecontroller.ui.control

import com.example.solarshadecontroller.model.*
import org.json.JSONObject

/** An invalid edit cannot reuse an earlier target. Accept Unicode decimal keyboard digits. */
fun parseTargetPercent(text: String): Int? {
    if (text.isEmpty() || text.length > 3) return null
    var value = 0
    for (digit in text) {
        val number = Character.digit(digit, 10)
        if (number < 0) return null
        value = value * 10 + number
    }
    return value.takeIf { it <= 100 }
}

fun hasTelemetry(state: ShadeState): Boolean =
    state.bench.phase == BenchPhase.CONNECTED && state.bench.telemetryFresh

fun commandAvailable(state: ShadeState, type: String, fields: JSONObject? = null): Boolean {
    if (!hasTelemetry(state) || type !in state.bench.allowedCommands || state.bench.pendingCommands.isNotEmpty()) return false
    val device = state.bench.telemetry ?: return false
    return when (type) {
        "FULL_DEPLOY", "FULL_RETRACT" -> state.mode == OperatingMode.MANUAL &&
            state.movement == Movement.STOPPED && device.motionInputsReady() && device.permitsDirection(type == "FULL_DEPLOY")
        "TARGET_POSITION" -> state.mode == OperatingMode.MANUAL && state.movement == Movement.STOPPED &&
            device.motionInputsReady() && device.positionReady && device.positionTargets &&
            (fields?.opt("targetPercent") as? Number)?.toDouble()?.let { target ->
                val position = state.positionPercent ?: return@let false
                target in 0.0..100.0 && target % 1.0 == 0.0 &&
                    (target == position || device.permitsDirection(target > position))
            } == true
        "SET_MODE" -> fields?.optString("mode") != "AUTO" || device.autoReady
        "CAL_BEGIN" -> state.mode == OperatingMode.MANUAL && device.motionInputsReady() && state.movement == Movement.STOPPED
        "CONFIRM_ENDPOINT" -> state.movement == Movement.STOPPED &&
            device.calibration.endpointPending != null && fields?.optString("endpoint") == device.calibration.endpointPending
        else -> true
    }
}

fun holdAvailable(state: ShadeState, deploy: Boolean): Boolean =
    hasTelemetry(state) && "JOG_START" in state.bench.allowedCommands &&
        state.bench.pendingCommands.isEmpty() && state.mode == OperatingMode.MANUAL &&
        state.movement == Movement.STOPPED && state.bench.telemetry?.let { it.motionInputsReady() && it.permitsDirection(deploy) } == true

