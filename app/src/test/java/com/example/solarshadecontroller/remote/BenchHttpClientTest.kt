package com.example.solarshadecontroller.remote

import com.example.solarshadecontroller.data.remote.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BenchHttpClientTest {
    private class Connection(private val code: Int, private val payload: String) : HttpURLConnection(URL("http://192.168.4.1")) {
        val body = ByteArrayOutputStream()
        var closed = false
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun connect() = Unit
        override fun getResponseCode() = code
        override fun getOutputStream() = body
        override fun getInputStream() = ByteArrayInputStream(payload.toByteArray())
        override fun getErrorStream() = ByteArrayInputStream(payload.toByteArray())
    }
    @Test fun usesExplicitNetworkExactBenchHostAuthHeaderAndBoundedTimeouts() {
        val connection = Connection(200, fixture("live-info").toString())
        var opened: URL? = null
        val transport = BenchHttpTransport(BenchNetwork { opened = it; connection }, "test-token")
        val result = transport.request("GET", "/api/info", null)
        assertEquals("192.168.4.1", opened!!.host)
        assertEquals("http", opened!!.protocol)
        assertEquals("test-token", connection.getRequestProperty("X-Shade-Token"))
        assertEquals(700, connection.connectTimeout)
        assertEquals(700, connection.readTimeout)
        assertFalse(connection.instanceFollowRedirects)
        assertTrue(connection.closed)
        assertFalse(BenchProtocol.info(result).motorOutputsEnabled)
    }
    @Test fun http422PreservesRejectedAcknowledgmentAndCommandJson() {
        val ack = fixture("live-rejection-ack").put("commandId", "session:1").put("accepted", false).put("reason", "Unknown reference")
        val connection = Connection(422, ack.toString())
        val api = BenchApi(BenchHttpTransport(BenchNetwork { connection }, "test-token"))
        val result = api.command("session", 1, "TARGET_POSITION", JSONObject().put("targetPercent", 25).put("observedUptimeMs", 700))
        assertFalse(result.accepted)
        assertEquals("Unknown reference", result.reason)
        val sent = JSONObject(connection.body.toString("UTF-8"))
        assertEquals("session:1", sent.getString("commandId"))
        assertEquals(25, sent.getInt("targetPercent"))
        assertEquals("POST", connection.requestMethod)
    }
    @Test fun rejectsRedirectAuthenticationFailureAndOversizedBodiesWithoutFollowingAnotherHost() {
        for ((code, body) in listOf(302 to "{}", 401 to "{}", 200 to "x".repeat(32769))) {
            val connection = Connection(code, body)
            try {
                BenchHttpTransport(BenchNetwork { connection }, "test-token").request("GET", "/api/status", null)
                fail("Expected bounded transport failure")
            } catch (_: IOException) { }
            assertTrue(connection.closed)
            assertFalse(connection.instanceFollowRedirects)
        }
    }

    @Test fun liveHeartbeatAndJogRenewalSendControllerUptimeAndTheAcceptedJogId() {
        val requests = mutableListOf<Pair<String, JSONObject>>()
        val api = BenchApi(BenchTransport { method, path, body ->
            assertEquals("POST", method)
            val payload = checkNotNull(body)
            requests.add(path to payload)
            JSONObject().put("protocolVersion", 3).put("accepted", true).put("reason", "Fixture acknowledgment")
                .put("state", fixture("live-status")).apply {
                    if (payload.has("commandId")) put("commandId", payload.getString("commandId"))
                }
        })
        assertTrue(api.heartbeat("session", version = 3, observedUptimeMs = 700).accepted)
        val jog = api.command("session", 1, "JOG_START",
            JSONObject().put("direction", "DEPLOY").put("purpose", "JOG").put("observedUptimeMs", 700), version = 3)
        assertEquals("session:1", jog.commandId)
        assertTrue(api.command("session", 2, "JOG_KEEPALIVE",
            JSONObject().put("jogId", jog.commandId).put("observedUptimeMs", jog.frame.uptimeMs), version = 3).accepted)
        assertEquals(listOf("/api/heartbeat", "/api/command", "/api/command"), requests.map { it.first })
        assertTrue(requests.all { (_, body) -> body.getInt("protocolVersion") == 3 && body.getLong("observedUptimeMs") == 700L })
        assertEquals("session:1", requests.last().second.getString("jogId"))
        assertEquals("session:2", requests.last().second.getString("commandId"))
        assertFalse(requests.last().second.has("direction"))
    }

    @Test fun nonSuccessResponseCannotClaimCommandAcceptance() {
        val ack = fixture("live-rejection-ack").put("commandId", "session:1").put("accepted", true)
        for (code in listOf(400, 409, 422)) {
            val connection = Connection(code, ack.toString())
            val api = BenchApi(BenchHttpTransport(BenchNetwork { connection }, "test-token"))
            try {
                api.command("session", 1, "STOP")
                fail("An error status cannot confirm acceptance")
            } catch (_: IOException) { }
        }
    }
}

