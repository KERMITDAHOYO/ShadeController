package com.example.solarshadecontroller

import com.example.solarshadecontroller.model.*

/** Synthetic Nano frames only. No fixture transport or sensor generator ships in the app. */
internal object LiveUiFixtures {
    val commands = setOf("FULL_DEPLOY", "FULL_RETRACT", "STOP", "TARGET_POSITION", "SET_MODE",
        "JOG_START", "JOG_STOP", "ACK_FAULTS", "CAL_BEGIN", "CAL_ABORT", "CONFIRM_ENDPOINT")

    fun ready(position: Double = 50.0): ShadeState {
        val upper = position == 0.0
        val lower = position == 100.0
        return ShadeState(
            temperatureC = 48.0, windMph = 18.47382,
            positionPercent = position,
            confidence = if (upper || lower) PositionConfidence.CONFIRMED else PositionConfidence.ESTIMATED,
            upperLimit = upper, lowerLimit = lower, stopLatched = false,
            connection = ConnectionState.ESP32_CONNECTED, status = SystemStatus.STOPPED,
            bench = BenchLinkState(phase = BenchPhase.CONNECTED, telemetryFresh = true,
                message = "Connected", settings = BenchSettings(deploySeconds = 20.0, retractSeconds = 24.0,
                    calibrated = true, windCalibrated = true, windZeroMillivolts = 1000.0,
                    windMphPerMillivolt = 0.04, windReferenceMillivolts = 1250.0, windReferenceMph = 10.0,
                    windCheckMillivolts = 1500.0, windCheckMph = 20.0, highWindMph = 25.0, highWindMillivolts = 1625.0,
                    protectivePathsVerified = true, windDisconnectVerified = true), allowedCommands = commands,
                info = BenchDeviceInfo(3, "test-nano", "Test controller", "3.0-test",
                    "LIVE", "ESP32_CONTROLLER", true, "192.168.4.1", "fixture-boot", 1000),
                telemetry = BenchTelemetry(
                    upperLimit = BenchLimitReading(upper, BenchReadingSource.HARDWARE),
                    lowerLimit = BenchLimitReading(lower, BenchReadingSource.HARDWARE),
                    temperature = BenchSensorReading(48.0, BenchReadingSource.HARDWARE, BenchReadingValidity.VALID),
                    wind = BenchSensorReading(18.47382, BenchReadingSource.HARDWARE, BenchReadingValidity.VALID),
                    deployRelayCommanded = false, retractRelayCommanded = false,
                    motorOutputsInhibited = false, movementSource = BenchReadingSource.HARDWARE,
                    deployPermitted = !lower, retractPermitted = !upper,
                    positionReady = true, positionTargets = true, jogLease = true, autoReady = true, benchSettings = true,
                    outputsCommissioned = true, autoCommissioned = true,
                    windMillivolts = 1250.0, windSampleValid = true,
                    windAverageMillivolts = 1250.0, windAverageSamples = 64,
                    windAverageMinMillivolts = 1248.0, windAverageMaxMillivolts = 1252.0, windAverageId = 1L,
                )),
        )
    }
}
