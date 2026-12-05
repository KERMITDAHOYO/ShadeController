package com.example.solarshadecontroller.model

enum class OperatingMode { MANUAL, AUTO }
enum class Movement { STOPPED, DEPLOYING, RETRACTING }
enum class PositionConfidence { CONFIRMED, ESTIMATED, UNKNOWN, UNCALIBRATED }
enum class SystemStatus {
    STOPPED, DEPLOYING, RETRACTING, FULLY_RETRACTED, FULLY_DEPLOYED,
    POSITION_UNKNOWN, UNCALIBRATED, FAULT
}
enum class ConnectionState { DISCONNECTED, ESP32_CONNECTED }
enum class FaultCode(val label: String) {
    TEMPERATURE_SENSOR("Temperature sensor unavailable"),
    WIND_SENSOR("Wind sensor unavailable"),
    INVALID_TELEMETRY("Missing or invalid telemetry"),
    CONNECTION_LOST("Connection lost"),
    MOVEMENT_TIMEOUT("Movement timeout"),
    CONFLICTING_COMMANDS("Conflicting direction requests"),
    CONFLICTING_LIMITS("Both endpoint switches active"),
    UNEXPECTED_LIMIT("Unexpected endpoint information"),
    HOME_NOT_FOUND("Home not found"),
    STORAGE("Controller storage fault"),
    LIMIT_INPUT("Limit input unavailable"),
    OUTPUT_INHIBITED("Outputs not commissioned"),
}
data class DiagnosticEvent(val id: Long, val timestampMillis: Long, val message: String)

/** Read-only controller state. No local movement estimate or optimistic command result. */
data class ShadeState(
    val temperatureC: Double? = null,
    val windMph: Double? = null,
    val positionPercent: Double? = null,
    val confidence: PositionConfidence = PositionConfidence.UNKNOWN,
    val upperLimit: Boolean = false,
    val lowerLimit: Boolean = false,
    val mode: OperatingMode = OperatingMode.MANUAL,
    val movement: Movement = Movement.STOPPED,
    val status: SystemStatus = SystemStatus.POSITION_UNKNOWN,
    val connection: ConnectionState = ConnectionState.DISCONNECTED,
    val faults: Set<FaultCode> = emptySet(),
    val warning: String? = null,
    val targetPercent: Double? = null,
    val stopLatched: Boolean = true,
    val relay1: Boolean = false,
    val relay2: Boolean = false,
    val lastCommunicationMillis: Long? = null,
    val events: List<DiagnosticEvent> = emptyList(),
    val dataSource: DataSource = DataSource.ESP32_CONTROLLER,
    val bench: BenchLinkState = BenchLinkState(),
)
