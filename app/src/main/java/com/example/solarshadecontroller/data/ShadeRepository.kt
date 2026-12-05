package com.example.solarshadecontroller.data

import com.example.solarshadecontroller.model.*
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** The live Nano is the sole runtime state source. */
interface ShadeRepository {
    val state: StateFlow<ShadeState>
    fun tick()
    fun stop()
    fun submitCommand(type: String, parameters: JSONObject = JSONObject()): Boolean
    fun holdStart(intent: String): Boolean
    fun holdStop()
    fun updateSettings(settings: AppSettings)
    fun disconnect()
}
