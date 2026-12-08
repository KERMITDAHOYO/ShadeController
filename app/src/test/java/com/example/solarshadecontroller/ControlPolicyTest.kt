package com.example.solarshadecontroller

import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.ui.control.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ControlPolicyTest {
    @Test fun wholeTargetsAcceptEndpointsAndArbitraryPercentages() {
        listOf(0, 15, 37, 50, 83, 100).forEach { assertEquals(it, parseTargetPercent(it.toString())) }
        assertEquals(37, parseTargetPercent("٣٧"))
    }

    @Test fun invalidEditsCannotReuseAnEarlierValue() {
        listOf("", "-1", "101", "3.7", "abc", " 37", "37 ", "1e2", "+15", "1000").forEach {
            assertNull("Invalid input: " + it, parseTargetPercent(it))
        }
    }

    @Test fun freshControllerCapabilitiesGateAllRequests() {
        val state = ready()
        val target = JSONObject().put("targetPercent", 37)
        assertTrue(commandAvailable(state, "TARGET_POSITION", target))
        assertTrue(commandAvailable(state, "FULL_DEPLOY"))
        assertFalse(commandAvailable(state.copy(bench = state.bench.copy(telemetryFresh = false)), "TARGET_POSITION", target))
        assertFalse(commandAvailable(state.copy(bench = state.bench.copy(pendingCommands = setOf("FULL_DEPLOY"))), "TARGET_POSITION", target))
        val unreferenced = state.copy(bench = state.bench.copy(telemetry = state.bench.telemetry!!.copy(positionReady = false)))
        assertFalse(commandAvailable(unreferenced, "TARGET_POSITION", target))
    }

    @Test fun opposingLimitAndAutoGateRemainIndependent() {
        val state = ready()
        val lowerAsserted = state.copy(bench = state.bench.copy(telemetry = state.bench.telemetry!!.copy(
            lowerLimit = BenchLimitReading(true, BenchReadingSource.HARDWARE),
        )))
        assertFalse(holdAvailable(lowerAsserted, deploy = true))
        assertTrue(holdAvailable(lowerAsserted, deploy = false))
        assertFalse(commandAvailable(lowerAsserted, "TARGET_POSITION", JSONObject().put("targetPercent", 80)))
        assertTrue(commandAvailable(lowerAsserted, "TARGET_POSITION", JSONObject().put("targetPercent", 20)))
        assertFalse(commandAvailable(state, "SET_MODE", JSONObject().put("mode", "AUTO")))
        assertTrue(commandAvailable(state, "SET_MODE", JSONObject().put("mode", "MANUAL")))
    }

    private fun ready() = ShadeState(
        connection = ConnectionState.ESP32_CONNECTED,
        positionPercent = 50.0,
        bench = BenchLinkState(
            phase = BenchPhase.CONNECTED,
            telemetryFresh = true,
            allowedCommands = setOf("JOG_START", "FULL_DEPLOY", "FULL_RETRACT", "TARGET_POSITION", "SET_MODE"),
            telemetry = BenchTelemetry(
                upperLimit = BenchLimitReading(false, BenchReadingSource.HARDWARE),
                lowerLimit = BenchLimitReading(false, BenchReadingSource.HARDWARE),
                deployPermitted = true, retractPermitted = true,
                positionReady = true, positionTargets = true,
                motorOutputsInhibited = false, movementSource = BenchReadingSource.HARDWARE,
                outputsCommissioned = true, deployRelayCommanded = false, retractRelayCommanded = false,
            ),
        ),
    )
}

