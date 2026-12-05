package com.example.solarshadecontroller.model

import java.text.DecimalFormatSymbols
import java.util.Locale

enum class TemperatureUnit { CELSIUS, FAHRENHEIT }

fun TemperatureUnit.label(): String = if (this == TemperatureUnit.FAHRENHEIT) "°F" else "°C"

/** ShadeState and the Phone Demo use Celsius; the protocol adapter owns wire Fahrenheit. */
fun Double.temperatureDisplay(unit: TemperatureUnit): Double =
    if (unit == TemperatureUnit.FAHRENHEIT) this * 9.0 / 5.0 + 32.0 else this

fun Double.temperatureCFromDisplay(unit: TemperatureUnit): Double =
    if (unit == TemperatureUnit.FAHRENHEIT) (this - 32.0) * 5.0 / 9.0 else this

fun Double.oneDecimal(locale: Locale = Locale.getDefault()): String = String.format(locale, "%.1f", this)

/** Decimal keyboard input, including a locale's decimal separator; grouping is not accepted. */
fun parseDisplayNumber(text: String, locale: Locale = Locale.getDefault()): Double? {
    val symbols = DecimalFormatSymbols.getInstance(locale)
    val normalized = text.map { character ->
        when {
            character == symbols.decimalSeparator -> '.'
            character == symbols.minusSign -> '-'
            character.isDigit() -> ('0'.code + Character.digit(character, 10)).toChar()
            else -> character
        }
    }.joinToString("")
    if (!normalized.matches(Regex("-?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)"))) return null
    return normalized.toDoubleOrNull()?.takeIf { it.isFinite() }
}
