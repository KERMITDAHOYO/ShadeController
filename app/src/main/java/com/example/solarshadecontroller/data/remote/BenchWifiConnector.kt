package com.example.solarshadecontroller.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import com.example.solarshadecontroller.model.BenchPhase
import java.net.HttpURLConnection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WifiSelection(val phase: BenchPhase = BenchPhase.DISCONNECTED,
    val network: BenchNetwork? = null, val message: String = "No app-selected Wi-Fi network.")

interface BenchWifiConnector {
    val selection: StateFlow<WifiSelection>
    val supportsNetworkRequest: Boolean
    fun request(ssid: String, password: String)
    fun useCurrentWifi()
    fun release()
}

/** This object is passive until a user action calls request/useCurrentWifi. No saved network requests. */
class AndroidBenchWifiConnector(context: Context) : BenchWifiConnector {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val mutableSelection = MutableStateFlow(WifiSelection())
    override val selection: StateFlow<WifiSelection> = mutableSelection.asStateFlow()
    override val supportsNetworkRequest: Boolean get() = Build.VERSION.SDK_INT >= 29
    private var callback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var generation = 0L

    @Synchronized
    override fun request(ssid: String, password: String) {
        release()
        if (Build.VERSION.SDK_INT < 29) {
            mutableSelection.value = WifiSelection(message = "Open Wi-Fi settings, join the Nano AP, then press Connect.")
            return
        }
        val epoch = generation
        try {
            val specifier = WifiNetworkSpecifier.Builder().setSsid(ssid).setWpa2Passphrase(password).build()
            val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(specifier).build()
            val listener = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    synchronized(this@AndroidBenchWifiConnector) {
                        if (epoch != generation) return
                        mutableSelection.value = WifiSelection(BenchPhase.WIFI_READY,
                            BenchNetwork { url -> network.openConnection(url) as HttpURLConnection },
                            "App-selected Wi-Fi available. Arduino communication still needs verification.")
                    }
                }
                override fun onUnavailable() {
                    unavailable("Wi-Fi request denied, unavailable, or timed out. Press Find to try again.", epoch)
                }
                override fun onLost(network: Network) {
                    unavailable("Selected Wi-Fi connection lost. Reconnect requires a new button press.", epoch)
                }
            }
            callback = listener
            mutableSelection.value = WifiSelection(BenchPhase.REQUESTING_WIFI,
                message = "Waiting for Android's Wi-Fi selection/approval. No internet is required.")
            connectivity.requestNetwork(request, listener, 45_000)
        } catch (_: SecurityException) {
            unavailable("Wi-Fi permission denied. Allow the requested nearby-device/location permissions and try again.")
        } catch (_: IllegalArgumentException) {
            unavailable("Invalid SSID or WPA2 password. Use 8–63 ASCII password characters.")
        } catch (_: RuntimeException) {
            unavailable("Android could not request this Wi-Fi network. Check that Wi-Fi and location services are enabled.")
        }
    }

    /** API 26–28 fallback: only called by explicit Connect after the user joins in system settings. */
    @Suppress("DEPRECATION")
    @Synchronized
    override fun useCurrentWifi() {
        release()
        try {
            val network = connectivity.allNetworks.firstOrNull {
                connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
            if (network == null) { unavailable("No Wi-Fi network. Join the Nano AP in Android Wi-Fi settings first."); return }
            val epoch = generation
            val listener = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(lost: Network) {
                    if (lost == network) unavailable("Selected Wi-Fi lost. Press Connect to start a new session.", epoch)
                }
            }
            callback = listener
            connectivity.registerNetworkCallback(NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), listener)
            mutableSelection.value = WifiSelection(BenchPhase.WIFI_READY,
                BenchNetwork { url -> network.openConnection(url) as HttpURLConnection },
                "Current Wi-Fi selected by explicit Connect. Verifying the Nano is still required.")
        } catch (_: SecurityException) { unavailable("Network permission denied.") }
        catch (_: RuntimeException) { unavailable("Cannot use the current Wi-Fi network. Open Wi-Fi settings and retry.") }
    }

    @Synchronized
    private fun unavailable(message: String, expectedGeneration: Long? = null) {
        if (expectedGeneration != null && expectedGeneration != generation) return
        releaseCallback()
        mutableSelection.value = WifiSelection(BenchPhase.ERROR, message = message)
    }
    private fun releaseCallback() {
        generation++
        callback?.let { try { connectivity.unregisterNetworkCallback(it) } catch (_: IllegalArgumentException) { } }
        callback = null
    }
    @Synchronized
    override fun release() {
        releaseCallback()
        mutableSelection.value = WifiSelection()
    }
}
