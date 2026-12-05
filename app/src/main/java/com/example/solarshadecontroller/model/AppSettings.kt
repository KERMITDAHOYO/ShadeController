package com.example.solarshadecontroller.model

enum class WindUnit { MPH, KPH }

/** Phone preferences only. All motion and automatic-control settings live on the Nano. */
data class AppSettings(
    val darkTheme: Boolean = true,
    val esp32Address: String = "192.168.4.1",
    val windUnit: WindUnit = WindUnit.MPH,
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
) {
    fun validationErrors(): List<String> =
        if (esp32Address == "192.168.4.1") emptyList()
        else listOf("The controller address must be 192.168.4.1.")
}
