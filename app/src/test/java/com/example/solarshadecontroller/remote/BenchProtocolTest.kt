package com.example.solarshadecontroller.remote

import com.example.solarshadecontroller.data.remote.*
import com.example.solarshadecontroller.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

internal fun fixture(name: String): JSONObject = JSONObject(
    checkNotNull(BenchProtocolTest::class.java.classLoader?.getResourceAsStream(name + ".json")).bufferedReader().use { it.readText() },
)

class BenchProtocolTest {
    @Test fun actualSketchFramesParseAndRetainHardwareOnlyValidity() {
        val info = BenchProtocol.info(fixture("live-info"))
        assertEquals(3, info.protocolVersion)
        assertFalse(info.motorOutputsEnabled)
        val frame = BenchProtocol.frame(fixture("live-status"))
        assertEquals(info.bootId, frame.bootId)
        assertNull(frame.state.positionPercent)
        assertNull(frame.state.temperatureC)
        assertNull(frame.state.windMph)
        assertEquals(1650.0, frame.telemetry.windAverageMillivolts!!, 0.0)
        assertEquals(32, frame.telemetry.windAverageSamples)
        assertTrue(frame.telemetry.benchSettings)
        assertTrue(frame.telemetry.motorOutputsInhibited!!)
        assertEquals(BenchReadingSource.HARDWARE, frame.telemetry.upperLimit.source)
        assertFalse(frame.allowedCommands.contains("FULL_DEPLOY"))
        val settings = BenchProtocol.settings(fixture("live-settings"))
        assertEquals(frame.telemetry.settingsRevision, settings.revision)
        assertFalse(settings.calibrated)
        val rejection = BenchProtocol.ack(fixture("live-rejection-ack"))
        assertFalse(rejection.accepted)
        assertEquals(Movement.STOPPED, rejection.frame.state.movement)
        val saved = fixture("live-settings-ack")
        val saveAck = BenchProtocol.ack(saved)
        val readback = BenchProtocol.settings(saved.getJSONObject("settings"))
        assertTrue(saveAck.accepted)
        assertEquals(saveAck.frame.telemetry.settingsRevision, readback.revision)
        assertEquals(1625.0, readback.highWindMillivolts, 0.0)
        assertTrue(readback.windCalibrated)
    }

    @Test fun anOlderSketchGetsAnExplicitUpdateError() {
        for (version in 1..2) {
            val failure = assertThrows(IncompatibleBenchProtocolException::class.java) {
                BenchProtocol.info(fixture("live-info").put("protocolVersion", version))
            }
            assertTrue(failure.message!!.contains("Firmware update required"))
        }
    }

    @Test fun aSimulationSourceOrMismatchDoesNotBecomeLiveData() {
        val simulated = fixture("live-status")
        simulated.getJSONObject("temperature").put("source", "SIMULATION")
        assertThrows(BenchProtocolException::class.java) { BenchProtocol.frame(simulated) }
        val invalid = fixture("live-status").put("positionKnown", true)
        assertThrows(BenchProtocolException::class.java) { BenchProtocol.frame(invalid) }
        val wrongUnits = fixture("live-status")
        wrongUnits.getJSONObject("wind").put("unit", "KPH")
        assertThrows(BenchProtocolException::class.java) { BenchProtocol.frame(wrongUnits) }
    }

    @Test fun targetAndCalibrationRequestsRequireFreshnessAndWholePercentages() {
        val base = JSONObject().put("observedUptimeMs", 700)
        for (percent in listOf(0, 15, 37, 50, 83, 100)) {
            val cmd = BenchProtocol.command("s", 1, "TARGET_POSITION", base.put("targetPercent", percent))
            assertEquals(percent, cmd.getInt("targetPercent"))
            assertEquals("s:1", cmd.getString("commandId"))
        }
        for (percent in listOf(-1, 12.5, 101)) {
            assertThrows(BenchProtocolException::class.java) {
                BenchProtocol.command("s", 1, "TARGET_POSITION", base.put("targetPercent", percent))
            }
        }
        assertThrows(BenchProtocolException::class.java) { BenchProtocol.command("s", 1, "CAL_BEGIN") }
        assertThrows(BenchProtocolException::class.java) {
            BenchProtocol.command("s", 1, "CONFIRM_ENDPOINT", JSONObject().put("observedUptimeMs", 700).put("endpoint", "SIDE"))
        }
    }

    @Test fun writeRequestHasRevisionButNoEditableStrokeTimes() {
        val saved = BenchProtocol.settings(fixture("live-settings"))
        val request = BenchProtocol.settingsRequest("s", saved.copy(revision = 14))
        assertEquals(14L, request.getLong("revision"))
        assertFalse(request.has("deploySeconds"))
        assertFalse(request.has("retractSeconds"))
        assertFalse(request.has("calibrated"))
    }

    @Test fun ackMustBelongToTheSubmittedCommand() {
        val response = fixture("live-rejection-ack")
        assertThrows(BenchProtocolException::class.java) { BenchProtocol.ack(response, "other:1") }
    }
}

