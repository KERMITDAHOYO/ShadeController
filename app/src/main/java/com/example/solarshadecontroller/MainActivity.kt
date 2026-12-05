package com.example.solarshadecontroller

import android.os.Bundle
import android.os.Build
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.solarshadecontroller.ui.ShadeApp
import com.example.solarshadecontroller.ui.ShadeActions
import com.example.solarshadecontroller.ui.theme.SolarShadeControllerTheme
import com.example.solarshadecontroller.viewmodel.ShadeViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: ShadeViewModel by viewModels()
    private data class ConnectionRequest(val ssid: String, val password: String, val token: String, val verify: Boolean)
    // Credentials and pending intent deliberately never enter saved instance state or DataStore.
    private var pendingRequest: ConnectionRequest? = null
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val request = pendingRequest
        pendingRequest = null
        if (request != null && requiredConnectionPermissions().all { permission ->
                ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED }) {
            startUserConnection(request)
        } else if (request != null) viewModel.connectionPermissionDenied()
    }

    private fun requiredConnectionPermissions(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= 37) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
        else if (Build.VERSION.SDK_INT >= 29) {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    private fun userConnection(ssid: String, password: String, token: String, verify: Boolean) {
        val request = ConnectionRequest(ssid, password, token, verify)
        val missing = requiredConnectionPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) startUserConnection(request)
        else { pendingRequest = request; permissions.launch(missing.toTypedArray()) }
    }

    private fun startUserConnection(request: ConnectionRequest) {
        if (request.verify) viewModel.connectDevice(request.ssid, request.password, request.token)
        else {
            viewModel.findDevice(request.ssid, request.password, request.token)
            if (Build.VERSION.SDK_INT < 29) startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val state by viewModel.state.collectAsStateWithLifecycle()
            val ready by viewModel.ready.collectAsStateWithLifecycle()
            LaunchedEffect(settings.darkTheme) {
                val transparent = android.graphics.Color.TRANSPARENT
                val bars = if (settings.darkTheme) SystemBarStyle.dark(transparent)
                    else SystemBarStyle.light(transparent, transparent)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            SolarShadeControllerTheme(darkTheme = settings.darkTheme) {
                if (ready) {
                    ShadeApp(
                        state = state, settings = settings,
                        actions = ShadeActions(
                            onCommand = viewModel::command, onStop = viewModel::stop,
                            onHoldStart = viewModel::holdStart, onHoldStop = viewModel::holdStop,
                            onConnect = { ssid, password, token -> userConnection(ssid, password, token, true) },
                            onFind = { ssid, password, token -> userConnection(ssid, password, token, false) },
                            onDisconnect = viewModel::disconnect,
                            onOpenWifiSettings = { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) },
                            onSavePreferences = viewModel::saveSettings,
                            onSaveController = viewModel::saveController,
                        )
                    )
                } else {
                    Surface(Modifier.fillMaxSize()) {
                        Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    }
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        viewModel.setForeground(true)
    }

    override fun onPause() {
        viewModel.setForeground(false)
        super.onPause()
    }
}
