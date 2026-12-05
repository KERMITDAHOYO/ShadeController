package com.example.solarshadecontroller

import com.example.solarshadecontroller.data.remote.*
import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.remote.fixture
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Esp32ShadeRepositoryTest {
    private class Wifi : BenchWifiConnector {
        override val supportsNetworkRequest = true
        override val selection = MutableStateFlow(WifiSelection())
        var requests = 0
        override fun request(ssid: String, password: String) {
            requests++
            selection.value = WifiSelection(BenchPhase.WIFI_READY, BenchNetwork { error("Uses transport double") })
        }
        override fun useCurrentWifi() = request("", "")
        override fun release() { selection.value = WifiSelection() }
    }

    private class Rig : AutoCloseable {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val wifi = Wifi()
        var time = 700L
        var saved = fixture("live-settings")
        var board = fixture("live-status")
        var version = 3
        var accept = true
        var timeout = false
        var inconsistentReadback = false
        val requests = mutableListOf<String>()
        val commands = mutableListOf<JSONObject>()
        val settingsPosts = mutableListOf<JSONObject>()
        val repo = Esp32ShadeRepository(scope, wifi, { _, _ -> BenchApi(BenchTransport { _, path, body ->
            requests += path
            when (path) {
                "/api/info" -> fixture("live-info").put("protocolVersion", version)
                "/api/session" -> ack(body).apply {
                    if (body!!.optString("action") == "OPEN") {
                        put("sessionId", "s-test")
                        put("info", fixture("live-info"))
                    }
                }
                "/api/command" -> {
                    commands += JSONObject(body.toString())
                    if (timeout) throw IOException("Fixture transport timed out")
                    ack(body)
                }
                "/api/heartbeat" -> ack(body)
                "/api/settings" -> {
                    if (body == null) {
                        JSONObject(saved.toString()).apply {
                            if (inconsistentReadback && settingsPosts.isNotEmpty()) put("highWindMph", 99)
                        }
                    } else {
                        settingsPosts += JSONObject(body.toString())
                        val revision = body.getLong("revision")
                        if (revision != saved.getLong("revision")) {
                            envelope(false, "Revision changed")
                        } else {
                            for (key in body.keys()) if (saved.has(key) && key !in setOf("protocolVersion", "revision"))
                                saved.put(key, body.get(key))
                            saved.put("revision", revision + 1)
                            board.put("settingsRevision", revision + 1)
                            envelope(true, "Save accepted").put("settings", saved)
                        }
                    }
                }
                else -> error("Unexpected route " + path)
            }
        }) }, io = Dispatchers.Unconfined, wallClock = { time }, elapsedClock = { time })

        fun frame(): JSONObject = JSONObject(board.toString()).put("uptimeMs", time)
        fun envelope(accepted: Boolean, reason: String) = JSONObject().put("protocolVersion", 3)
            .put("accepted", accepted).put("reason", reason).put("state", frame())
        fun ack(body: JSONObject?) = envelope(accept, if (accept) "Accepted by test controller" else "Fixture rejection")
            .apply { body?.optString("commandId")?.takeIf { it.isNotBlank() }?.let { put("commandId", it) } }

        fun enableMotion() {
            board.put("motorOutputsInhibited", false).put("outputsCommissioned", true)
            board.put("calibrated", true).put("positionKnown", true).put("positionEstimated", true)
            board.put("positionPercent", 42.0).put("positionReady", true)
            board.getJSONObject("capabilities").put("positionTargets", true)
            board.getJSONObject("directions").put("deployPermitted", true).put("retractPermitted", true)
            board.put("allowedCommands", JSONArray(listOf("FULL_DEPLOY", "FULL_RETRACT", "JOG_START", "JOG_STOP", "TARGET_POSITION", "STOP")))
            saved.put("calibrated", true).put("deploySeconds", 20).put("retractSeconds", 20)
        }

        fun find() = repo.findDevice("SolarShade-ESP32", "fixture-password", "fixture-token")
        fun connect() = repo.connectDevice("SolarShade-ESP32", "fixture-password", "fixture-token")
        override fun close() { scope.cancel() }
    }

    @Test fun startupPassiveAndFindOnlySelectsWifi() = Rig().use { r ->
        assertTrue(r.requests.isEmpty())
        assertEquals(0, r.wifi.requests)
        r.find()
        assertEquals(BenchPhase.WIFI_READY, r.repo.state.value.bench.phase)
        assertTrue(r.requests.isEmpty())
        r.connect()
        assertEquals(BenchPhase.CONNECTED, r.repo.state.value.bench.phase)
        assertEquals(listOf("/api/info", "/api/settings", "/api/session"), r.requests)
    }

    @Test fun olderBoardNeverReceivesSessionOrCommand() = Rig().use { r ->
        r.version = 2
        r.connect()
        assertEquals(BenchPhase.INCOMPATIBLE, r.repo.state.value.bench.phase)
        assertTrue(r.repo.state.value.bench.message.contains("Firmware update"))
        assertEquals(listOf("/api/info"), r.requests)
        r.repo.stop()
        assertTrue(r.commands.isEmpty())
    }

    @Test fun acknowledgedTargetRetainsControllerPositionAndDoesNotReplay() = Rig().use { r ->
        r.enableMotion()
        r.connect()
        r.repo.target(37.0)
        assertEquals("TARGET_POSITION", r.commands.single().getString("type"))
        assertEquals(37, r.commands.single().getInt("targetPercent"))
        assertEquals(700, r.commands.single().getInt("observedUptimeMs"))
        assertEquals(42.0, r.repo.state.value.positionPercent!!, 0.0)
        assertEquals(BenchCommandStatus.ACCEPTED, r.repo.state.value.bench.commandOutcome!!.status)
        r.repo.disconnect()
        r.connect()
        assertEquals(1, r.commands.count { it.getString("type") == "TARGET_POSITION" })
    }

    @Test fun rejectedAndUnknownCommandDoNotLookLikeMovement() = Rig().use { r ->
        r.enableMotion()
        r.connect()
        r.accept = false
        r.repo.deploy()
        assertEquals(BenchCommandStatus.REJECTED, r.repo.state.value.bench.commandOutcome!!.status)
        assertEquals(42.0, r.repo.state.value.positionPercent!!, 0.0)
        r.timeout = true
        r.repo.retract()
        assertEquals(BenchCommandStatus.UNKNOWN, r.repo.state.value.bench.commandOutcome!!.status)
        assertNull(r.repo.state.value.positionPercent)
        assertTrue(r.repo.state.value.bench.motionOutcomeUnknown)
        assertFalse(r.repo.holdStart("JOG_DEPLOY"))
    }

    @Test fun releasePreservesEndpointWithDedicatedJogStop() = Rig().use { r ->
        r.enableMotion()
        r.connect()
        r.board.put("motionState", "RETRACTING")
        r.board.getJSONObject("relays").put("retractCommanded", true)
        assertTrue(r.repo.holdStart("REHOME_HOLD"))
        r.board.put("motionState", "STOPPED")
        r.board.getJSONObject("relays").put("retractCommanded", false)
        r.repo.holdStop()
        assertEquals(listOf("JOG_START", "JOG_STOP"), r.commands.map { it.getString("type") })
    }

    @Test fun settingsRequireMatchingReadbackBeforeAcceptance() = Rig().use { r ->
        r.connect()
        val original = r.repo.state.value.bench.settings!!
        r.repo.saveBenchSettings(original.copy(highWindMph = 27.0))
        assertEquals(0L, r.settingsPosts.single().getLong("revision"))
        assertEquals(27.0, r.repo.state.value.bench.settings!!.highWindMph, 0.0)
        assertEquals(1L, r.repo.state.value.bench.settings!!.revision)
        assertEquals(BenchCommandStatus.ACCEPTED, r.repo.state.value.bench.commandOutcome!!.status)
        r.inconsistentReadback = true
        r.repo.saveBenchSettings(r.repo.state.value.bench.settings!!.copy(highWindMph = 28.0))
        assertEquals(BenchCommandStatus.UNKNOWN, r.repo.state.value.bench.commandOutcome!!.status)
    }
}

