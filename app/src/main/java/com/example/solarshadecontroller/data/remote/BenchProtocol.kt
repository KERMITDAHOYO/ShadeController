package com.example.solarshadecontroller.data.remote

import com.example.solarshadecontroller.model.*
import org.json.JSONObject

open class BenchProtocolException(message: String) : Exception(message)
class IncompatibleBenchProtocolException(message: String) : BenchProtocolException(message)
class BenchStateIdentityException(message: String) : BenchProtocolException(message)
data class BenchFrame(val bootId: String, val uptimeMs: Long, val state: ShadeState,
    val allowedCommands: Set<String>, val telemetry: BenchTelemetry)
data class BenchAck(val commandId: String?, val accepted: Boolean, val reason: String, val frame: BenchFrame)

/** Live v3 only. Older simulation/integration firmware cannot provide live motion authorization. */
object BenchProtocol {
    const val VERSION = 3
    const val INTEGRATION_VERSION = VERSION
    const val ADDRESS = "192.168.4.1"
    val heldCommands = setOf("JOG_START")
    val motionCommands = setOf("FULL_DEPLOY", "FULL_RETRACT", "TARGET_POSITION", "JOG_KEEPALIVE") + heldCommands
    val commandTypes = motionCommands + setOf("STOP", "JOG_STOP", "SET_MODE", "ACK_FAULTS",
        "CAL_BEGIN", "CAL_ABORT", "CONFIRM_ENDPOINT")

    fun request(protocolVersion: Int = VERSION): JSONObject {
        ensure(protocolVersion == VERSION, "Update Nano firmware to live protocol v3.")
        return JSONObject().put("protocolVersion", VERSION)
    }
    fun command(sessionId: String, sequence: Long, type: String, parameters: JSONObject = JSONObject(),
        protocolVersion: Int = VERSION): JSONObject {
        ensure(type in commandTypes && sessionId.isNotBlank() && sequence > 0, "Invalid command envelope")
        if (type == "TARGET_POSITION") ensure(parameters.integer("targetPercent") in 0L..100L, "Target must be a whole percentage from 0 to 100")
        if (type == "SET_MODE") ensure(parameters.string("mode") in setOf("AUTO", "MANUAL"), "Invalid operating mode")
        if (type == "JOG_START") {
            ensure(parameters.string("direction") in setOf("DEPLOY", "RETRACT"), "Invalid jog direction")
            ensure(parameters.string("purpose") in setOf("JOG", "REHOME", "CAL_DEPLOY", "CAL_RETRACT"), "Invalid held movement purpose")
        }
        if (type == "CONFIRM_ENDPOINT") ensure(parameters.string("endpoint") in setOf("UPPER", "LOWER"), "Invalid physical endpoint")
        if (type in motionCommands || type in setOf("CAL_BEGIN", "CONFIRM_ENDPOINT") || type == "SET_MODE" && parameters.optString("mode") == "AUTO")
            parameters.integer("observedUptimeMs")
        if (type == "JOG_KEEPALIVE") ensure(parameters.string("jogId").startsWith("$sessionId:"), "Hold identifier belongs to another session")
        return request(protocolVersion).put("sessionId", sessionId).put("commandId", "$sessionId:$sequence").put("type", type).apply {
            parameters.keys().forEach { key ->
                ensure(key !in setOf("protocolVersion", "sessionId", "commandId", "type"), "Reserved command property")
                put(key, parameters.get(key))
            }
        }
    }
    fun info(json: JSONObject): BenchDeviceInfo {
        version(json)
        if (json.string("hardwareMode") != "LIVE_CONTROLLER" || json.string("dataSource") != "REAL_HARDWARE")
            throw IncompatibleBenchProtocolException("Update Nano firmware to the live v3 controller build.")
        return BenchDeviceInfo(VERSION, json.string("deviceId"), json.string("deviceName"),
            json.string("firmwareVersion"), json.string("hardwareMode"), json.string("dataSource"),
            json.boolean("motorOutputsEnabled"), json.string("ipAddress"), json.string("bootId"), json.integer("uptimeMs")).also {
            ensure(it.ipAddress == ADDRESS, "Controller address is not 192.168.4.1")
        }
    }
    fun settings(json: JSONObject, protocolVersion: Int = VERSION): BenchSettings {
        version(json, protocolVersion)
        return BenchSettings(
            deployThresholdC = json.number("deployThresholdC"), retractThresholdC = json.number("retractThresholdC"),
            highWindMph = json.number("highWindMph"), highWindMillivolts = json.number("highWindMillivolts"),
            windZeroMillivolts = json.number("windZeroMillivolts"), windMphPerMillivolt = json.number("windMphPerMillivolt"),
            windReferenceMillivolts = json.number("windReferenceMillivolts"), windReferenceMph = json.number("windReferenceMph"),
            windCheckMillivolts = json.number("windCheckMillivolts"), windCheckMph = json.number("windCheckMph"),
            windCalibrated = json.boolean("windCalibrated"), protectivePathsVerified = json.boolean("protectivePathsVerified"),
            windDisconnectVerified = json.boolean("windDisconnectVerified"), deploySeconds = json.number("deploySeconds"),
            retractSeconds = json.number("retractSeconds"), calibrated = json.boolean("calibrated"),
            jogTimeoutMs = json.integer("jogTimeoutMs"), sessionTimeoutMs = json.integer("sessionTimeoutMs"), revision = json.integer("revision"),
        ).also { ensure(it.validationErrors().isEmpty(), it.validationErrors().joinToString(" ")) }
    }
    fun settingsRequest(sessionId: String, settings: BenchSettings, protocolVersion: Int = VERSION): JSONObject {
        ensure(settings.validationErrors().isEmpty(), settings.validationErrors().joinToString(" "))
        return request(protocolVersion).put("sessionId", sessionId).put("revision", settings.revision)
            .put("deployThresholdC", settings.deployThresholdC).put("retractThresholdC", settings.retractThresholdC)
            .put("highWindMph", settings.highWindMph).put("highWindMillivolts", settings.highWindMillivolts)
            .put("windZeroMillivolts", settings.windZeroMillivolts).put("windMphPerMillivolt", settings.windMphPerMillivolt)
            .put("windReferenceMillivolts", settings.windReferenceMillivolts).put("windReferenceMph", settings.windReferenceMph)
            .put("windCheckMillivolts", settings.windCheckMillivolts).put("windCheckMph", settings.windCheckMph)
            .put("windCalibrated", settings.windCalibrated).put("protectivePathsVerified", settings.protectivePathsVerified)
            .put("windDisconnectVerified", settings.windDisconnectVerified)
    }
    fun frame(json: JSONObject, expectedVersion: Int? = null): BenchFrame {
        version(json, expectedVersion)
        val mode = enumValue<OperatingMode>(json.string("controlMode"))
        val motion = enumValue<Movement>(json.string("motionState"))
        val upper = json.getJSONObject("upperLimit").limit()
        val lower = json.getJSONObject("lowerLimit").limit()
        val temperature = json.getJSONObject("temperature").sensor("CELSIUS", -55.0, 125.0)
        val wind = json.getJSONObject("wind").sensor("MPH", 0.0, 200.0)
        val relays = json.getJSONObject("relays")
        val deployRelay = relays.boolean("deployCommanded")
        val retractRelay = relays.boolean("retractCommanded")
        val directions = json.getJSONObject("directions")
        val capabilities = json.getJSONObject("capabilities")
        val calibrated = json.boolean("calibrated")
        val candidate = json.nullableNumber("positionPercent")
        val known = json.boolean("positionKnown")
        ensure(known == (candidate != null), "Position value and reference disagree")
        ensure(candidate == null || candidate in 0.0..100.0, "Position out of range")
        val bothLimits = upper.active == true && lower.active == true
        val position = candidate?.takeIf { !bothLimits &&
            (upper.active != true || it == 0.0) && (lower.active != true || it == 100.0) }
        ensure(json.boolean("positionEstimated") == (known && candidate!! > 0.0 && candidate < 100.0), "Invalid position confidence")
        val rawMv = json.nullableNumber("windMillivolts")
        ensure(rawMv == null || rawMv in 0.0..3300.0, "Wind input voltage out of range")
        val averageMv = json.nullableNumber("windAverageMillivolts")
        ensure(averageMv == null || averageMv in 0.0..3300.0, "Wind average voltage out of range")
        val calibrationJson = json.getJSONObject("calibration")
        val calibration = WinchCalibrationState(
            stage = enumValue(calibrationJson.string("stage")),
            endpointPending = calibrationJson.optionalString("endpointPending"),
            message = calibrationJson.optString("message", "").take(256),
            candidateDeploySeconds = calibrationJson.nullableNumber("candidateDeploySeconds"),
            candidateRetractSeconds = calibrationJson.nullableNumber("candidateRetractSeconds"),
        )
        ensure(calibration.endpointPending in setOf(null, "UPPER", "LOWER"), "Invalid pending endpoint")
        val telemetry = BenchTelemetry(
            upperLimit = upper, lowerLimit = lower, temperature = temperature, wind = wind,
            deployRelayCommanded = deployRelay, retractRelayCommanded = retractRelay,
            motorOutputsInhibited = json.boolean("motorOutputsInhibited"),
            movementSource = enumValue<BenchReadingSource>(json.string("movementSource")),
            deployPermitted = !bothLimits && directions.boolean("deployPermitted"),
            retractPermitted = !bothLimits && directions.boolean("retractPermitted"),
            positionTargets = capabilities.boolean("positionTargets"),
            jogLease = capabilities.boolean("jogLease"),
            autoReady = capabilities.boolean("autoReady"),
            benchSettings = capabilities.boolean("settings"),
            positionReady = json.boolean("positionReady") && calibrated && position != null,
            windMillivolts = rawMv, windSampleValid = json.boolean("windSampleValid") && rawMv != null,
            windAverageMillivolts = averageMv, windAverageSamples = json.integer("windAverageSamples").toInt().also { ensure(it in 0..10000, "Invalid wind sample count") },
            windAverageMinMillivolts = json.nullableNumber("windAverageMinMillivolts"),
            windAverageMaxMillivolts = json.nullableNumber("windAverageMaxMillivolts"),
            windAverageId = json.integer("windAverageId"),
            autoBlockedReason = json.optionalString("autoBlockedReason"),
            outputsCommissioned = json.boolean("outputsCommissioned"), autoCommissioned = json.boolean("autoCommissioned"),
            settingsRevision = json.integer("settingsRevision"), calibration = calibration,
        )
        val faults = buildSet {
            json.stringSet("faults").forEach { add(enumOrNull<FaultCode>(it) ?: FaultCode.INVALID_TELEMETRY) }
            if (bothLimits) add(FaultCode.CONFLICTING_LIMITS)
            if (deployRelay && retractRelay) add(FaultCode.CONFLICTING_COMMANDS)
            if ((lower.active == true && (motion == Movement.DEPLOYING || deployRelay)) ||
                (upper.active == true && (motion == Movement.RETRACTING || retractRelay))) add(FaultCode.UNEXPECTED_LIMIT)
        }
        val confidence = when {
            position != null && position > 0 && position < 100 -> PositionConfidence.ESTIMATED
            position != null -> PositionConfidence.CONFIRMED
            !calibrated -> PositionConfidence.UNCALIBRATED
            else -> PositionConfidence.UNKNOWN
        }
        val status = when {
            faults.isNotEmpty() -> SystemStatus.FAULT
            motion == Movement.DEPLOYING -> SystemStatus.DEPLOYING
            motion == Movement.RETRACTING -> SystemStatus.RETRACTING
            !calibrated -> SystemStatus.UNCALIBRATED
            position == null -> SystemStatus.POSITION_UNKNOWN
            position == 0.0 -> SystemStatus.FULLY_RETRACTED
            position == 100.0 -> SystemStatus.FULLY_DEPLOYED
            else -> SystemStatus.STOPPED
        }
        val target = json.nullableNumber("targetPercent")
        ensure(target == null || target in 0.0..100.0, "Invalid target percentage")
        val state = ShadeState(temperatureC = temperature.value, windMph = wind.value, positionPercent = position,
            confidence = confidence, upperLimit = upper.active == true, lowerLimit = lower.active == true,
            mode = mode, movement = motion, status = status, connection = ConnectionState.ESP32_CONNECTED,
            faults = faults, targetPercent = target, stopLatched = json.boolean("stopLatched"),
            relay1 = deployRelay, relay2 = retractRelay)
        val allowed = json.stringSet("allowedCommands")
        ensure(allowed.all { it in commandTypes }, "Unknown command capability")
        return BenchFrame(json.string("bootId"), json.integer("uptimeMs"), state, allowed, telemetry)
    }
    private fun JSONObject.limit(): BenchLimitReading {
        ensure(string("source") == "HARDWARE", "Live limit source required")
        ensure(has("active"), "Missing limit input")
        return BenchLimitReading(if (isNull("active")) null else boolean("active"), BenchReadingSource.HARDWARE)
    }
    private fun JSONObject.sensor(unit: String, low: Double, high: Double): BenchSensorReading {
        ensure(string("source") == "HARDWARE" && string("unit") == unit, "Live sensor source or units invalid")
        val validity = enumValue<BenchReadingValidity>(string("validity"))
        val value = nullableNumber("value")
        ensure(value == null || value in low..high, "Sensor value outside supported range")
        ensure((validity == BenchReadingValidity.VALID) == (value != null), "Sensor value and validity disagree")
        return BenchSensorReading(value, BenchReadingSource.HARDWARE, validity)
    }
    fun ack(json: JSONObject, expectedId: String? = null, expectedVersion: Int? = null): BenchAck {
        version(json, expectedVersion)
        val id = if (json.has("commandId")) json.string("commandId") else null
        if (expectedId != null && id != expectedId) throw BenchStateIdentityException("Command acknowledgment identifier mismatch")
        return BenchAck(id, json.boolean("accepted"), json.string("reason"), frame(json.getJSONObject("state"), VERSION))
    }
    fun version(json: JSONObject, expectedVersion: Int? = null): Int {
        val version = json.integer("protocolVersion")
        if (version != VERSION.toLong() || expectedVersion != null && version != expectedVersion.toLong())
            throw IncompatibleBenchProtocolException("Firmware update required: app needs live protocol v3; Nano reported v$version.")
        return VERSION
    }
    private inline fun <reified T : Enum<T>> enumValue(value: String): T =
        enumOrNull<T>(value) ?: throw BenchProtocolException("Unsupported ${T::class.simpleName} value")
    private inline fun <reified T : Enum<T>> enumOrNull(value: Any?): T? = enumValues<T>().firstOrNull { it.name == value }
    fun ensure(condition: Boolean, message: String) { if (!condition) throw BenchProtocolException(message) }
}
internal fun JSONObject.string(key: String): String {
    val value = get(key)
    BenchProtocol.ensure(value is String && value.isNotBlank() && value.length <= 256, "Invalid string: $key")
    return value as String
}
internal fun JSONObject.optionalString(key: String): String? =
    if (!has(key) || isNull(key)) null else string(key)
internal fun JSONObject.boolean(key: String): Boolean {
    val value = get(key)
    BenchProtocol.ensure(value is Boolean, "Invalid boolean: $key")
    return value as Boolean
}
internal fun JSONObject.number(key: String): Double {
    val value = opt(key)
    BenchProtocol.ensure(value is Number && value.toDouble().isFinite(), "Invalid number: $key")
    return (value as Number).toDouble()
}
internal fun JSONObject.integer(key: String): Long {
    val number = number(key)
    BenchProtocol.ensure(number >= 0 && number <= Long.MAX_VALUE.toDouble() && number % 1.0 == 0.0, "Invalid integer: $key")
    return number.toLong()
}
internal fun JSONObject.nullableNumber(key: String): Double? {
    BenchProtocol.ensure(has(key), "Missing field: $key")
    return if (isNull(key)) null else number(key)
}
internal fun JSONObject.stringSet(key: String): Set<String> {
    val array = getJSONArray(key)
    BenchProtocol.ensure(array.length() <= 40, "Too many values: $key")
    return (0 until array.length()).map { index ->
        val value = array.get(index)
        BenchProtocol.ensure(value is String && value.length <= 64, "Invalid value in $key")
        value as String
    }.toSet()
}
