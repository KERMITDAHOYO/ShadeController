package com.example.solarshadecontroller.data.remote

import com.example.solarshadecontroller.data.ShadeRepository
import com.example.solarshadecontroller.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import kotlin.math.abs

/** Explicit local Wi-Fi sessions; all operating state is read back from the live controller. */
class Esp32ShadeRepository(
    private val scope: CoroutineScope,
    private val wifi: BenchWifiConnector,
    private val apiFactory: (BenchNetwork, String) -> BenchApi = { network, token -> BenchApi(BenchHttpTransport(network, token)) },
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val elapsedClock: () -> Long = { System.nanoTime() / 1_000_000L },
) : ShadeRepository {
    private val mutableState = MutableStateFlow(ShadeState())
    override val state = mutableState.asStateFlow()
    private val exchange = Mutex()
    private var epoch = 0L
    private var intentEpoch = 0L
    private var sequence = 0L
    private var eventId = 0L
    private var api: BenchApi? = null
    private var sessionId: String? = null
    private var selected: BenchNetwork? = null
    private var token = ""
    private var verifyWhenSelected = false
    private var connectJob: Job? = null
    private var heartbeatJob: Job? = null
    private var holdJob: Job? = null
    private var holdRequested = false
    private var teardownJob: Job? = null
    private var lastFrameAt: Long? = null

    init {
        scope.launch {
            wifi.selection.collect { selection ->
                when (selection.phase) {
                    BenchPhase.REQUESTING_WIFI -> link(BenchPhase.REQUESTING_WIFI, selection.message)
                    BenchPhase.WIFI_READY -> {
                        selected = selection.network
                        if (state.value.bench.phase != BenchPhase.CONNECTED) {
                            link(BenchPhase.WIFI_READY, selection.message)
                            if (verifyWhenSelected) { verifyWhenSelected = false; verify() }
                        }
                    }
                    BenchPhase.ERROR -> fail(selection.message, releaseNetwork = false)
                    else -> Unit
                }
            }
        }
    }
    fun findDevice(ssid: String, password: String, apiToken: String) = prepare(ssid, password, apiToken, false)
    fun connectDevice(ssid: String, password: String, apiToken: String) = prepare(ssid, password, apiToken, true)
    private fun prepare(ssid: String, password: String, apiToken: String, connect: Boolean) {
        if (teardownJob?.isActive == true) { event("Previous session is closing"); return }
        if (state.value.bench.phase in setOf(BenchPhase.CONNECTED, BenchPhase.VERIFYING)) return
        if (apiToken.length !in 8..128 || apiToken.any { it == '\r' || it == '\n' }) {
            fail("Enter the API token configured in the Nano sketch"); return
        }
        token = apiToken
        if (connect && selected != null && wifi.selection.value.network != null) { verify(); return }
        if (!wifi.supportsNetworkRequest) {
            if (connect) { verifyWhenSelected = true; wifi.useCurrentWifi() }
            else link(BenchPhase.DISCONNECTED, "Join the Nano Wi-Fi in Android settings, then Connect")
            return
        }
        if (ssid.toByteArray(Charsets.UTF_8).size !in 1..32 || password.length !in 8..63 || password.any { it.code !in 32..126 }) {
            fail("Enter an SSID and an 8–63 character WPA2 password"); return
        }
        selected = null
        verifyWhenSelected = connect
        wifi.request(ssid, password)
    }
    fun permissionDenied() = fail("Connection permission denied")
    private fun verify() {
        val network = selected ?: return
        connectJob?.cancel()
        val attempt = ++epoch
        intentEpoch++
        link(BenchPhase.VERIFYING, "Verifying Nano")
        connectJob = scope.launch {
            try {
                exchange.withLock {
                    val candidate = apiFactory(network, token)
                    val info = withContext(io) { candidate.info() }
                    // Fetch parameters before OPEN so the first live authorization remains fresh.
                    val settings = withContext(io) { candidate.settings() }
                    val opened = withContext(io) { candidate.openSession() }
                    BenchProtocol.version(opened)
                    if (!opened.boolean("accepted")) throw BenchProtocolException(opened.string("reason"))
                    val newSession = opened.string("sessionId")
                    val confirmed = BenchProtocol.info(opened.getJSONObject("info"))
                    val frame = BenchProtocol.frame(opened.getJSONObject("state"))
                    if (info.bootId != confirmed.bootId || info.deviceId != confirmed.deviceId || frame.bootId != info.bootId)
                        throw BenchStateIdentityException("Nano changed during connection; reconnect")
                    if (attempt != epoch) {
                        withContext(io) { runCatching { candidate.closeSession(newSession) } }
                        return@withLock
                    }
                    api = candidate; sessionId = newSession; sequence = 0
                    lastFrameAt = elapsedClock()
                    mutableState.value = frame.state.copy(events = state.value.events, lastCommunicationMillis = wallClock(),
                        bench = BenchLinkState(phase = BenchPhase.CONNECTED, message = "Connected",
                            info = info.copy(uptimeMs = frame.uptimeMs), settings = settings,
                            lastHeartbeatMillis = wallClock(), allowedCommands = frame.allowedCommands,
                            telemetry = frame.telemetry, telemetryFresh = true))
                    event("Connected to " + info.deviceName + " · firmware " + info.firmwareVersion)
                    startHeartbeat(attempt)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { if (attempt == epoch) fail(error) }
        }
    }
    private fun startHeartbeat(attempt: Long) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive && attempt == epoch) {
                delay(HEARTBEAT_INTERVAL_MS)
                try {
                    exchange.withLock {
                        val client = api ?: return@withLock
                        val session = sessionId ?: return@withLock
                        val uptime = state.value.bench.info?.uptimeMs ?: return@withLock
                        val ack = withContext(io) { client.heartbeat(session, observedUptimeMs = uptime) }
                        if (attempt != epoch) return@withLock
                        if (!ack.accepted) throw BenchProtocolException("Session rejected: " + ack.reason)
                        publishFrame(ack.frame, heartbeat = true)
                        refreshSettings(client)
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { if (attempt == epoch) fail(error); return@launch }
            }
        }
    }
    private fun publishFrame(frame: BenchFrame, heartbeat: Boolean = false) {
        val previous = state.value
        if (frame.bootId != previous.bench.info?.bootId || frame.uptimeMs < (previous.bench.info?.uptimeMs ?: 0))
            throw BenchStateIdentityException("Nano restarted; reconnect and Re-home")
        lastFrameAt = elapsedClock()
        mutableState.value = frame.state.copy(events = previous.events, lastCommunicationMillis = wallClock(),
            bench = previous.bench.copy(info = previous.bench.info.copy(uptimeMs = frame.uptimeMs),
                message = "Connected", lastHeartbeatMillis = if (heartbeat) wallClock() else previous.bench.lastHeartbeatMillis,
                allowedCommands = frame.allowedCommands, telemetry = frame.telemetry, telemetryFresh = true))
    }
    override fun submitCommand(type: String, parameters: JSONObject): Boolean {
        if (type == "STOP") { stop(); return state.value.bench.phase == BenchPhase.CONNECTED }
        if (type == "JOG_STOP") { holdStop(); return state.value.bench.phase == BenchPhase.CONNECTED }
        if (type in setOf("SET_MODE", "CAL_BEGIN", "CAL_ABORT")) clearHold()
        return command(type, JSONObject(parameters.toString()))
    }
    override fun stop() { clearHold(); command("STOP") }
    private fun clearHold() {
        intentEpoch++; holdRequested = false; holdJob?.cancel(); holdJob = null
    }
    fun deploy() { submitCommand("FULL_DEPLOY") }
    fun retract() { submitCommand("FULL_RETRACT") }
    fun target(percent: Double) {
        if (!percent.isFinite() || percent !in 0.0..100.0 || percent % 1.0 != 0.0) {
            outcome("TARGET_POSITION", BenchCommandStatus.REJECTED, "Enter a whole percentage from 0 to 100"); return
        }
        submitCommand("TARGET_POSITION", JSONObject().put("targetPercent", percent.toInt()))
    }
    fun setMode(mode: OperatingMode) { submitCommand("SET_MODE", JSONObject().put("mode", mode.name)) }
    fun acknowledgeFaults() { submitCommand("ACK_FAULTS") }
    private fun command(type: String, parameters: JSONObject = JSONObject(), after: ((BenchAck) -> Unit)? = null): Boolean {
        val attempt = epoch
        val intent = intentEpoch
        val sensitive = type in BenchProtocol.motionCommands || type in setOf("SET_MODE", "CAL_BEGIN", "CONFIRM_ENDPOINT")
        if (type in state.value.bench.pendingCommands) return false
        blockReason(type, parameters)?.let { outcome(type, BenchCommandStatus.REJECTED, it); return false }
        pending(type, true)
        outcome(type, BenchCommandStatus.PENDING, "Waiting for Nano")
        scope.launch {
            try {
                exchange.withLock {
                    if (attempt != epoch) return@withLock
                    if (sensitive && intent != intentEpoch) { outcome(type, BenchCommandStatus.REJECTED, "Cancelled before sending"); return@withLock }
                    blockReason(type, parameters)?.let { outcome(type, BenchCommandStatus.REJECTED, it); return@withLock }
                    val client = api ?: return@withLock
                    val session = sessionId ?: return@withLock
                    if (sensitive && !(type == "SET_MODE" && parameters.optString("mode") == "MANUAL"))
                        parameters.put("observedUptimeMs", state.value.bench.info!!.uptimeMs)
                    val next = ++sequence
                    val ack = withContext(io) {
                        if (attempt != epoch || sensitive && intent != intentEpoch) null
                        else client.command(session, next, type, parameters)
                    } ?: return@withLock
                    if (attempt != epoch) return@withLock
                    publishFrame(ack.frame)
                    if (type == "STOP" && ack.accepted) setUnknownMotion(false)
                    outcome(type, if (ack.accepted) BenchCommandStatus.ACCEPTED else BenchCommandStatus.REJECTED, ack.reason)
                    after?.invoke(ack)
                    refreshSettings(client)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (attempt == epoch) {
                    if (sensitive || type == "STOP") setUnknownMotion(true)
                    outcome(type, BenchCommandStatus.UNKNOWN, readable(error))
                    invalidateTelemetry()
                    if (error is IncompatibleBenchProtocolException || error is BenchStateIdentityException) fail(error)
                }
            } finally { if (attempt == epoch) pending(type, false) }
        }
        return true
    }
    private fun blockReason(type: String, parameters: JSONObject): String? {
        val current = state.value
        if (current.bench.phase != BenchPhase.CONNECTED) return "Disconnected"
        if (type in setOf("STOP", "JOG_STOP", "CAL_ABORT")) return null
        if (type !in BenchProtocol.commandTypes) return "Unsupported command"
        if (!current.bench.telemetryFresh || statusAge() >= STALE_AFTER_MS) return "Controller status is stale"
        if (type !in current.bench.allowedCommands) return "Controller interlock or mode restriction"
        val manual = type in BenchProtocol.motionCommands
        val auto = type == "SET_MODE" && parameters.optString("mode") == "AUTO"
        val authorizes = manual || auto || type in setOf("CAL_BEGIN", "CONFIRM_ENDPOINT")
        if (authorizes && statusAge() >= MOTION_PROOF_MAX_AGE_MS) return "Waiting for fresh controller status"
        if ((manual || type in setOf("CAL_BEGIN", "CONFIRM_ENDPOINT")) && current.mode != OperatingMode.MANUAL) return "Select Manual"
        if (authorizes && current.bench.motionOutcomeUnknown) return "Request Stop before another movement"
        val telemetry = current.bench.telemetry ?: return "Controller telemetry unavailable"
        if (auto) return if (telemetry.autoInputsReady()) null else telemetry.autoBlockedReason ?: "Auto setup incomplete"
        if (!manual) return null
        if (!telemetry.motionInputsReady()) return "Motion interlocks unavailable"
        if (current.faults.any { it !in setOf(FaultCode.TEMPERATURE_SENSOR, FaultCode.WIND_SENSOR) }) return "Controller fault requires attention"
        if (type != "JOG_KEEPALIVE" && current.movement != Movement.STOPPED) return "Stop before a new movement"
        val deploy = when (type) {
            "FULL_DEPLOY" -> true
            "FULL_RETRACT" -> false
            "JOG_START", "JOG_KEEPALIVE" -> {
                if (!telemetry.jogLease) return "Hold lease unavailable"
                if (type == "JOG_START" && parameters.optString("purpose") == "REHOME" && telemetry.upperLimit.active == true) return null
                parameters.optString("direction") == "DEPLOY"
            }
            "TARGET_POSITION" -> {
                val position = current.positionPercent
                if (!telemetry.positionTargets || !telemetry.positionReady || position == null) return "Re-home and travel calibration required"
                val target = parameters.optDouble("targetPercent", Double.NaN)
                if (!target.isFinite() || target !in 0.0..100.0 || target % 1.0 != 0.0) return "Enter a whole percentage from 0 to 100"
                if (target == position) return null
                target > position
            }
            else -> return null
        }
        return if (telemetry.permitsDirection(deploy)) null else "Direction inhibited"
    }
    override fun holdStart(intent: String): Boolean {
        if (holdRequested) return false
        val directionAndPurpose = when (intent) {
            "JOG_DEPLOY" -> "DEPLOY" to "JOG"
            "JOG_RETRACT" -> "RETRACT" to "JOG"
            "REHOME_HOLD" -> "RETRACT" to "REHOME"
            "CAL_DEPLOY_HOLD" -> "DEPLOY" to "CAL_DEPLOY"
            "CAL_RETRACT_HOLD" -> "RETRACT" to "CAL_RETRACT"
            else -> return false
        }
        holdRequested = true
        val intentAtStart = intentEpoch
        val direction = directionAndPurpose.first
        val purpose = directionAndPurpose.second
        val submitted = command("JOG_START", JSONObject().put("direction", direction).put("purpose", purpose)) { ack ->
            if (!ack.accepted) { holdRequested = false; return@command }
            if (!holdRequested || intentAtStart != intentEpoch) return@command
            if (ack.frame.state.movement == Movement.STOPPED) {
                // Re-home can request verification with the upper input already asserted.
                holdRequested = false
                return@command
            }
            val holdId = ack.commandId ?: return@command
            holdJob = scope.launch {
                try {
                    while (isActive && holdRequested && intentAtStart == intentEpoch) {
                        delay(JOG_RENEW_INTERVAL_MS)
                        if (!renewHold(intentAtStart, direction, purpose, holdId)) break
                    }
                } finally {
                    if (holdRequested && intentAtStart == intentEpoch) {
                        holdRequested = false; intentEpoch++
                        command("JOG_STOP")
                    }
                }
            }
        }
        if (!submitted) holdRequested = false
        return submitted
    }
    private suspend fun renewHold(intent: Long, direction: String, purpose: String, holdId: String): Boolean {
        val attempt = epoch
        return try {
            exchange.withLock {
                if (!holdRequested || intent != intentEpoch) return@withLock false
                val parameters = JSONObject().put("direction", direction).put("purpose", purpose)
                if (blockReason("JOG_KEEPALIVE", parameters) != null) return@withLock false
                val client = api ?: return@withLock false
                val session = sessionId ?: return@withLock false
                // The lease renewal identifies the accepted start; it cannot start a different movement.
                val renewal = JSONObject().put("jogId", holdId).put("observedUptimeMs", state.value.bench.info!!.uptimeMs)
                val next = ++sequence
                val ack = withContext(io) {
                    if (attempt != epoch || intent != intentEpoch) null
                    else client.command(session, next, "JOG_KEEPALIVE", renewal)
                } ?: return@withLock false
                if (attempt != epoch || intent != intentEpoch) return@withLock false
                publishFrame(ack.frame)
                if (!ack.accepted) outcome("JOG_KEEPALIVE", BenchCommandStatus.REJECTED, ack.reason)
                ack.accepted
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) {
            if (attempt == epoch) { setUnknownMotion(true); outcome("JOG_KEEPALIVE", BenchCommandStatus.UNKNOWN, readable(error)); invalidateTelemetry() }
            false
        }
    }
    fun jogStart(direction: Movement): Boolean = when (direction) {
        Movement.DEPLOYING -> holdStart("JOG_DEPLOY")
        Movement.RETRACTING -> holdStart("JOG_RETRACT")
        Movement.STOPPED -> false
    }
    fun jogStop() = holdStop()
    override fun holdStop() {
        val held = holdRequested || holdJob != null
        clearHold()
        if (held) command("JOG_STOP")
    }
    fun saveBenchSettings(settings: BenchSettings) {
        val errors = settings.validationErrors()
        if (errors.isNotEmpty()) { outcome("SETTINGS", BenchCommandStatus.REJECTED, errors.joinToString(" ")); return }
        if (state.value.bench.phase != BenchPhase.CONNECTED || !state.value.bench.telemetryFresh ||
            statusAge() >= MOTION_PROOF_MAX_AGE_MS || state.value.bench.telemetry?.benchSettings != true) {
            outcome("SETTINGS", BenchCommandStatus.REJECTED, "Fresh controller settings unavailable"); return
        }
        if (state.value.movement != Movement.STOPPED || holdRequested) { outcome("SETTINGS", BenchCommandStatus.REJECTED, "Stop before saving"); return }
        if ("SETTINGS" in state.value.bench.pendingCommands) return
        val attempt = epoch
        pending("SETTINGS", true)
        outcome("SETTINGS", BenchCommandStatus.PENDING, "Waiting for Nano save and readback")
        scope.launch {
            try {
                exchange.withLock {
                    if (attempt != epoch) return@withLock
                    val client = api ?: return@withLock
                    val session = sessionId ?: return@withLock
                    if (statusAge() >= MOTION_PROOF_MAX_AGE_MS || state.value.movement != Movement.STOPPED || holdRequested) {
                        outcome("SETTINGS", BenchCommandStatus.REJECTED, "Save cancelled; controller state changed"); return@withLock
                    }
                    val response = withContext(io) { client.updateSettings(session, settings, observedUptimeMs = state.value.bench.info!!.uptimeMs) }
                    val ack = BenchProtocol.ack(response)
                    if (attempt != epoch) return@withLock
                    publishFrame(ack.frame)
                    if (ack.accepted) {
                        val acknowledged = BenchProtocol.settings(response.getJSONObject("settings"))
                        val readback = withContext(io) { client.settings() }
                        verifyReadback(settings, acknowledged, readback)
                        mutableState.value = state.value.copy(bench = state.value.bench.copy(settings = readback))
                    }
                    outcome("SETTINGS", if (ack.accepted) BenchCommandStatus.ACCEPTED else BenchCommandStatus.REJECTED, ack.reason)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (attempt == epoch) {
                    outcome("SETTINGS", BenchCommandStatus.UNKNOWN, readable(error)); invalidateTelemetry()
                    if (error is IncompatibleBenchProtocolException || error is BenchStateIdentityException) fail(error)
                }
            } finally { if (attempt == epoch) pending("SETTINGS", false) }
        }
    }
    private suspend fun refreshSettings(client: BenchApi) {
        val revision = state.value.bench.telemetry?.settingsRevision ?: return
        if (state.value.bench.settings?.revision == revision) return
        val readback = withContext(io) { client.settings() }
        BenchProtocol.ensure(readback.revision >= revision, "Settings readback is older than controller state")
        mutableState.value = state.value.copy(bench = state.value.bench.copy(settings = readback))
    }
    private fun verifyReadback(requested: BenchSettings, acknowledged: BenchSettings, readback: BenchSettings) {
        BenchProtocol.ensure(acknowledged.revision == requested.revision + 1 && acknowledged == readback,
            "Settings changed before readback")
        val expected = BenchProtocol.settingsRequest("readback", requested)
        val actual = BenchProtocol.settingsRequest("readback", readback)
        expected.keys().forEach { key ->
            if (key !in setOf("protocolVersion", "sessionId", "revision")) {
                val left = expected.get(key); val right = actual.get(key)
                val matches = if (left is Number && right is Number)
                    abs(left.toDouble() - right.toDouble()) <= maxOf(0.001, abs(left.toDouble()) * 0.00001) else left == right
                BenchProtocol.ensure(matches, "Saved settings did not match " + key)
            }
        }
    }
    override fun updateSettings(settings: AppSettings) { require(settings.validationErrors().isEmpty()) }
    override fun tick() { if (statusAge() >= STALE_AFTER_MS) invalidateTelemetry() }
    private fun statusAge(): Long = lastFrameAt?.let { elapsedClock() - it } ?: Long.MAX_VALUE
    private fun invalidateTelemetry() {
        val current = state.value
        if (!current.bench.telemetryFresh) return
        mutableState.value = ShadeState(events = current.events, connection = current.connection,
            lastCommunicationMillis = current.lastCommunicationMillis,
            bench = current.bench.copy(telemetryFresh = false, allowedCommands = emptySet(), message = "Controller readings are stale"))
    }
    override fun disconnect() {
        if (teardownJob?.isActive == true) { if (!scope.isActive) wifi.release(); return }
        val previous = state.value
        val client = api
        val session = sessionId
        val stopNeeded = holdRequested || previous.bench.motionOutcomeUnknown ||
            previous.bench.pendingCommands.any { it in BenchProtocol.motionCommands || it in setOf("SET_MODE", "STOP") } ||
            previous.mode == OperatingMode.MANUAL && previous.movement != Movement.STOPPED
        val stopSequence = ++sequence
        epoch++; clearHold(); verifyWhenSelected = false
        connectJob?.cancel(); heartbeatJob?.cancel()
        api = null; sessionId = null; selected = null; lastFrameAt = null
        mutableState.value = ShadeState(events = previous.events)
        if (client == null || session == null || !scope.isActive) { token = ""; wifi.release(); return }
        teardownJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                exchange.withLock {
                    if (stopNeeded) {
                        try {
                            val ack = withContext(io) { client.command(session, stopSequence, "STOP") }
                            if (ack.frame.bootId != previous.bench.info?.bootId) throw BenchStateIdentityException("STOP came from another boot")
                            outcome("STOP", if (ack.accepted) BenchCommandStatus.ACCEPTED else BenchCommandStatus.REJECTED, ack.reason)
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (error: Exception) { outcome("STOP", BenchCommandStatus.UNKNOWN, readable(error)) }
                    }
                    withContext(io) { runCatching { client.closeSession(session) } }
                }
            } finally { wifi.release(); token = ""; event("Disconnected; movement is never replayed") }
        }
    }
    private fun fail(error: Exception) = fail(readable(error), phase = if (error is IncompatibleBenchProtocolException) BenchPhase.INCOMPATIBLE else BenchPhase.ERROR)
    private fun fail(message: String, releaseNetwork: Boolean = true, phase: BenchPhase = BenchPhase.ERROR) {
        epoch++; clearHold(); verifyWhenSelected = false
        connectJob?.cancel(); heartbeatJob?.cancel()
        api = null; sessionId = null; selected = null; lastFrameAt = null
        if (releaseNetwork) wifi.release()
        val safe = sanitize(message)
        token = ""
        val prior = state.value.bench
        val result = prior.commandOutcome?.let { if (it.status == BenchCommandStatus.PENDING) it.copy(status = BenchCommandStatus.UNKNOWN, reason = safe) else it }
        mutableState.value = ShadeState(events = state.value.events,
            bench = prior.copy(phase = phase, message = safe, telemetryFresh = false, allowedCommands = emptySet(), pendingCommands = emptySet(), commandOutcome = result))
    }
    private fun link(phase: BenchPhase, message: String) {
        mutableState.value = ShadeState(events = state.value.events, bench = state.value.bench.copy(
            phase = phase, message = message, telemetryFresh = false, allowedCommands = emptySet(), pendingCommands = emptySet()))
    }
    private fun pending(type: String, active: Boolean) {
        val link = state.value.bench
        mutableState.value = state.value.copy(bench = link.copy(pendingCommands = if (active) link.pendingCommands + type else link.pendingCommands - type))
    }
    private fun setUnknownMotion(unknown: Boolean) {
        mutableState.value = state.value.copy(bench = state.value.bench.copy(motionOutcomeUnknown = unknown))
    }
    private fun outcome(type: String, status: BenchCommandStatus, reason: String) {
        val result = BenchCommandOutcome(type, status, sanitize(reason))
        mutableState.value = state.value.copy(bench = state.value.bench.copy(commandOutcome = result))
        if (status != BenchCommandStatus.PENDING) event(type + " " + status.name + ": " + result.reason)
    }
    private fun event(message: String) {
        val safe = sanitize(message)
        val current = state.value
        mutableState.value = current.copy(events = (listOf(DiagnosticEvent(++eventId, wallClock(), safe)) + current.events).take(100),
            bench = current.bench.copy(commandMessage = safe))
    }
    private fun sanitize(message: String) = message.replace(token.takeIf { it.isNotEmpty() } ?: "\u0000", "[redacted]").take(256)
    private fun readable(error: Exception): String = when (error) {
        is BenchProtocolException -> error.message ?: "Protocol validation failed"
        is org.json.JSONException -> "Incomplete controller response"
        is java.net.SocketTimeoutException -> "Controller request timed out"
        is SecurityException -> "Local-network permission denied"
        is java.io.IOException -> error.message ?: "Controller communication failed"
        else -> "Controller response failed validation"
    }
    companion object {
        const val HEARTBEAT_INTERVAL_MS = 250L
        const val JOG_RENEW_INTERVAL_MS = 150L
        const val STALE_AFTER_MS = 1000L
        const val MOTION_PROOF_MAX_AGE_MS = 650L
    }
}
