package com.example.solarshadecontroller.data.remote

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/** Requests always use the explicitly selected Android Network, never the default/cellular route. */
fun interface BenchNetwork { fun openConnection(url: URL): HttpURLConnection }
fun interface BenchTransport { fun request(method: String, path: String, body: JSONObject?): JSONObject }

class BenchHttpTransport(private val network: BenchNetwork, private val token: String) : BenchTransport {
    override fun request(method: String, path: String, body: JSONObject?): JSONObject {
        require(path in setOf("/api/info", "/api/status", "/api/session", "/api/heartbeat", "/api/command", "/api/settings"))
        require(token.isNotBlank() && token.length <= 128 && token.none { it == '\r' || it == '\n' })
        val connection = network.openConnection(URL("http://${BenchProtocol.ADDRESS}$path"))
        try {
            connection.requestMethod = method
            connection.connectTimeout = REQUEST_TIMEOUT_MS
            connection.readTimeout = REQUEST_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("X-Shade-Token", token)
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Connection", "close")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                val payload = body.toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(payload.size)
                connection.outputStream.use { it.write(payload) }
            }
            val code = connection.responseCode
            if (code == 401) throw IOException("API authentication rejected. Check the separate API token.")
            if (code in 300..399) throw IOException("Unexpected redirect refused.")
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { it.readBytesBounded(32_768) } ?: throw IOException("Empty board response")
            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            if (code !in setOf(200, 400, 409, 422) || (code != 200 && json.opt("accepted") == true))
                throw IOException("Board HTTP error $code")
            // Semantic rejections retain their parsed ACK, allowing the UI to report rejected vs accepted.
            return json
        } finally { connection.disconnect() }
    }

    companion object {
        const val REQUEST_TIMEOUT_MS = 700
    }
}

private fun java.io.InputStream.readBytesBounded(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(2048)
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        if (output.size() + read > limit) throw IOException("Board response exceeds the supported size")
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

class BenchApi(private val transport: BenchTransport) {
    fun info() = BenchProtocol.info(transport.request("GET", "/api/info", null))
    fun settings(version: Int = BenchProtocol.VERSION) =
        BenchProtocol.settings(transport.request("GET", "/api/settings", null), version)

    fun openSession(version: Int = BenchProtocol.VERSION) =
        transport.request("POST", "/api/session", BenchProtocol.request(version).put("action", "OPEN"))

    fun closeSession(sessionId: String, version: Int = BenchProtocol.VERSION) = transport.request("POST", "/api/session",
        BenchProtocol.request(version).put("action", "CLOSE").put("sessionId", sessionId))

    fun heartbeat(sessionId: String, version: Int = BenchProtocol.VERSION, observedUptimeMs: Long? = null): BenchAck {
        val body = BenchProtocol.request(version).put("sessionId", sessionId)
        if (version == BenchProtocol.INTEGRATION_VERSION)
            body.put("observedUptimeMs", requireNotNull(observedUptimeMs))
        return BenchProtocol.ack(transport.request("POST", "/api/heartbeat", body), expectedVersion = version)
    }

    fun command(
        sessionId: String,
        sequence: Long,
        type: String,
        parameters: JSONObject = JSONObject(),
        version: Int = BenchProtocol.VERSION,
    ): BenchAck {
        val request = BenchProtocol.command(sessionId, sequence, type, parameters, version)
        return BenchProtocol.ack(transport.request("POST", "/api/command", request), "$sessionId:$sequence", version)
    }
    fun updateSettings(
        sessionId: String,
        settings: com.example.solarshadecontroller.model.BenchSettings,
        version: Int = BenchProtocol.VERSION,
        observedUptimeMs: Long,
    ): JSONObject = transport.request("POST", "/api/settings", BenchProtocol.settingsRequest(sessionId, settings, version)
        .put("observedUptimeMs", observedUptimeMs))
}
