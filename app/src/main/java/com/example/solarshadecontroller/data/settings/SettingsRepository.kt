package com.example.solarshadecontroller.data.settings

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.example.solarshadecontroller.model.*
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.shadeSettingsDataStore by preferencesDataStore(
    name = "shade_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

/** Device state is never restored from preferences. Legacy simulation keys are ignored and removed. */
class SettingsRepository(context: Context) {
    private val store = context.applicationContext.shadeSettingsDataStore
    val settings: Flow<AppSettings> = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }.map { p ->
        AppSettings(
            darkTheme = p[DARK] ?: defaultSettings.darkTheme,
            windUnit = WindUnit.entries.firstOrNull { it.name == p[WIND_UNIT] } ?: defaultSettings.windUnit,
            temperatureUnit = TemperatureUnit.entries.firstOrNull { it.name == p[TEMPERATURE_UNIT] } ?: defaultSettings.temperatureUnit,
        )
    }
    suspend fun save(settings: AppSettings) {
        require(settings.validationErrors().isEmpty()) { settings.validationErrors().joinToString("\n") }
        store.edit { p ->
            p.clear()
            p[DARK] = settings.darkTheme
            p[WIND_UNIT] = settings.windUnit.name
            p[TEMPERATURE_UNIT] = settings.temperatureUnit.name
        }
    }
    suspend fun reset() = save(defaultSettings)
    companion object {
        val defaultSettings = AppSettings()
        private val DARK = booleanPreferencesKey("dark_theme")
        private val WIND_UNIT = stringPreferencesKey("wind_unit")
        private val TEMPERATURE_UNIT = stringPreferencesKey("temperature_unit")
    }
}
