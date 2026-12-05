package com.example.solarshadecontroller.model

enum class DataSource { ESP32_CONTROLLER }
enum class BenchPhase { DISCONNECTED, REQUESTING_WIFI, WIFI_READY, VERIFYING, CONNECTED, INCOMPATIBLE, ERROR }
enum class BenchReadingSource { HARDWARE }
enum class BenchReadingValidity { VALID, UNAVAILABLE, FAULT }
enum class BenchCommandStatus { PENDING, ACCEPTED, REJECTED, UNKNOWN }
enum class CalibrationStage {
    IDLE, FIND_UPPER, VERIFY_UPPER, DEPLOY_READY, DEPLOYING, VERIFY_LOWER,
    RETRACT_READY, RETRACTING, VERIFY_RETURN, COMPLETE, ABORTED, HOME_NOT_FOUND
}
data class WinchCalibrationState(
    val stage: CalibrationStage = CalibrationStage.IDLE,
    val endpointPending: String? = null,
    val message: String = "",
    val candidateDeploySeconds: Double? = null,
    val candidateRetractSeconds: Double? = null,
)
data class BenchCommandOutcome(val type: String, val status: BenchCommandStatus, val reason: String)
data class BenchLimitReading(val active: Boolean? = null, val source: BenchReadingSource? = null)
data class BenchSensorReading(
    val value: Double? = null,
    val source: BenchReadingSource? = null,
    val validity: BenchReadingValidity = BenchReadingValidity.UNAVAILABLE,
)

/** Nano-reported inputs, commanded relay bits, capabilities, and calibration progress. */
data class BenchTelemetry(
    val upperLimit: BenchLimitReading = BenchLimitReading(),
    val lowerLimit: BenchLimitReading = BenchLimitReading(),
    val temperature: BenchSensorReading = BenchSensorReading(),
    val wind: BenchSensorReading = BenchSensorReading(),
    val deployRelayCommanded: Boolean? = null,
    val retractRelayCommanded: Boolean? = null,
    val motorOutputsInhibited: Boolean? = null,
    val movementSource: BenchReadingSource? = null,
    val deployPermitted: Boolean = false,
    val retractPermitted: Boolean = false,
    val positionTargets: Boolean = false,
    val jogLease: Boolean = false,
    val autoReady: Boolean = false,
    val benchSettings: Boolean = false,
    val positionReady: Boolean = false,
    val windMillivolts: Double? = null,
    val windSampleValid: Boolean = false,
    val windAverageMillivolts: Double? = null,
    val windAverageSamples: Int = 0,
    val windAverageMinMillivolts: Double? = null,
    val windAverageMaxMillivolts: Double? = null,
    val windAverageId: Long = 0L,
    val autoBlockedReason: String? = null,
    val outputsCommissioned: Boolean = false,
    val autoCommissioned: Boolean = false,
    val settingsRevision: Long = 0L,
    val calibration: WinchCalibrationState = WinchCalibrationState(),
) {
    fun permitsDirection(deploy: Boolean): Boolean =
        if (deploy) deployPermitted && lowerLimit.active == false && upperLimit.active != null
        else retractPermitted && upperLimit.active == false && lowerLimit.active != null

    /** Supervised manual calibration may be available while temperature/wind setup is incomplete. */
    fun motionInputsReady(): Boolean =
        upperLimit.source == BenchReadingSource.HARDWARE && upperLimit.active != null &&
            lowerLimit.source == BenchReadingSource.HARDWARE && lowerLimit.active != null &&
            !(upperLimit.active && lowerLimit.active) && motorOutputsInhibited == false &&
            outputsCommissioned && movementSource == BenchReadingSource.HARDWARE &&
            deployRelayCommanded != null && retractRelayCommanded != null &&
            !(deployRelayCommanded && retractRelayCommanded)

    fun autoInputsReady(): Boolean =
        autoReady && autoCommissioned && motionInputsReady() && positionReady &&
            temperature.validity == BenchReadingValidity.VALID &&
            wind.validity == BenchReadingValidity.VALID &&
            temperature.source == BenchReadingSource.HARDWARE &&
            wind.source == BenchReadingSource.HARDWARE
}
data class BenchDeviceInfo(
    val protocolVersion: Int,
    val deviceId: String,
    val deviceName: String,
    val firmwareVersion: String,
    val hardwareMode: String,
    val dataSource: String,
    val motorOutputsEnabled: Boolean,
    val ipAddress: String,
    val bootId: String,
    val uptimeMs: Long,
)

data class BenchLinkState(
    val phase: BenchPhase = BenchPhase.DISCONNECTED,
    val message: String = "Disconnected",
    val info: BenchDeviceInfo? = null,
    val settings: BenchSettings? = null,
    val lastHeartbeatMillis: Long? = null,
    val commandMessage: String? = null,
    val allowedCommands: Set<String> = emptySet(),
    val pendingCommands: Set<String> = emptySet(),
    val telemetry: BenchTelemetry? = null,
    val telemetryFresh: Boolean = false,
    val commandOutcome: BenchCommandOutcome? = null,
    val motionOutcomeUnknown: Boolean = false,
)
