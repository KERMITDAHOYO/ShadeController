package com.example.solarshadecontroller.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.solarshadecontroller.data.remote.AndroidBenchWifiConnector
import com.example.solarshadecontroller.data.remote.Esp32ShadeRepository
import com.example.solarshadecontroller.data.settings.SettingsRepository
import com.example.solarshadecontroller.model.*
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One live controller. Device telemetry and settings are never synthesized or restored locally. */
class ShadeViewModel(application: Application) : AndroidViewModel(application) {
    private val persistence = SettingsRepository(application)
    private val remote = Esp32ShadeRepository(viewModelScope, AndroidBenchWifiConnector(application))
    private var foreground = false
    private val mutableSettings = MutableStateFlow(SettingsRepository.defaultSettings)
    val settings = mutableSettings.asStateFlow()
    val state = remote.state
    private val mutableReady = MutableStateFlow(false)
    val ready = mutableReady.asStateFlow()
    private val mutableMessage = MutableStateFlow<String?>(null)
    val settingsMessage = mutableMessage.asStateFlow()

    init {
        viewModelScope.launch {
            persistence.settings.collect { updated ->
                remote.updateSettings(updated)
                mutableSettings.value = updated
                mutableReady.value = true
            }
        }
        viewModelScope.launch {
            while (isActive) {
                delay(100)
                if (foreground) remote.tick()
            }
        }
    }
    fun setForeground(active: Boolean) {
        if (foreground == active) return
        foreground = active
        if (!active && mutableReady.value) {
            if (remote.state.value.bench.phase == BenchPhase.CONNECTED) remote.disconnect()
            else remote.holdStop()
        }
    }
    fun command(type: String, parameters: JSONObject) {
        if (foreground && mutableReady.value) remote.submitCommand(type, parameters)
    }
    fun stop() { if (mutableReady.value) remote.stop() }
    fun holdStart(intent: String): Boolean =
        foreground && mutableReady.value && remote.holdStart(intent)
    fun holdStop() = remote.holdStop()
    fun disconnect() = remote.disconnect()
    fun findDevice(ssid: String, password: String, token: String) =
        remote.findDevice(ssid, password, token)
    fun connectDevice(ssid: String, password: String, token: String) =
        remote.connectDevice(ssid, password, token)
    fun connectionPermissionDenied() = remote.permissionDenied()
    fun saveController(settings: BenchSettings) {
        if (foreground && mutableReady.value) remote.saveBenchSettings(settings)
    }
    fun saveSettings(settings: AppSettings) {
        mutableMessage.value = null
        val errors = settings.validationErrors()
        if (errors.isNotEmpty()) { mutableMessage.value = errors.joinToString("\n"); return }
        viewModelScope.launch {
            try {
                persistence.save(settings)
                mutableMessage.value = "Preferences saved"
            } catch (_: IOException) {
                mutableMessage.value = "Preferences could not be saved"
            }
        }
    }
    override fun onCleared() {
        remote.disconnect()
        super.onCleared()
    }
}
