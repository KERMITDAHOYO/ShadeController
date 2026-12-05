package com.example.solarshadecontroller.domain

import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.ui.components.windDisplay
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class MeasurementUnitsTest {
    @Test fun celsiusReadingsConvertAtFreezingBoilingAndNegativeTemperatures() {
        assertEquals(32.0, 0.0.temperatureDisplay(TemperatureUnit.FAHRENHEIT), 0.0)
        assertEquals(212.0, 100.0.temperatureDisplay(TemperatureUnit.FAHRENHEIT), 0.0)
        assertEquals(-40.0, (-40.0).temperatureDisplay(TemperatureUnit.FAHRENHEIT), 0.0)
        assertEquals(37.4, 37.4.temperatureDisplay(TemperatureUnit.CELSIUS), 0.0)
    }

    @Test fun editedFahrenheitThresholdConvertsBackToCanonicalCelsius() {
        assertEquals(55.0, 131.0.temperatureCFromDisplay(TemperatureUnit.FAHRENHEIT), 0.0)
        assertEquals(45.0, 113.0.temperatureCFromDisplay(TemperatureUnit.FAHRENHEIT), 0.0)
        assertEquals(37.4, 37.4.temperatureCFromDisplay(TemperatureUnit.CELSIUS), 0.0)
    }


    @Test fun displayedNumbersHaveOneDecimalWithoutChangingPrecision() {
        val reading = 18.47382
        assertEquals("18.5", reading.oneDecimal(Locale.US))
        assertEquals("18,5", reading.oneDecimal(Locale.GERMANY))
        assertEquals(18.47382, reading, 0.0)
        assertEquals("0.0", 0.0.oneDecimal(Locale.US))
    }

    @Test fun windConversionUsesTheExactMilesToKilometersFactor() {
        val mph = 18.47382
        assertEquals(mph, mph.windDisplay(WindUnit.MPH), 0.0)
        assertEquals(mph * 1.609344, mph.windDisplay(WindUnit.KPH), 0.0)
        assertEquals("18.5", mph.windDisplay(WindUnit.MPH).oneDecimal(Locale.US))
        assertEquals("29.7", mph.windDisplay(WindUnit.KPH).oneDecimal(Locale.US))
        assertEquals(mph, mph.windDisplay(WindUnit.KPH) / 1.609344, 0.000000000001)
    }

    @Test fun decimalInputSupportsLocaleSeparatorAndRejectsGroupingAndNonNumbers() {
        assertEquals(18.5, parseDisplayNumber("18,5", Locale.GERMANY)!!, 0.0)
        assertEquals(18.5, parseDisplayNumber("18.5", Locale.US)!!, 0.0)
        assertEquals(-40.0, parseDisplayNumber("-40", Locale.US)!!, 0.0)
        for (text in listOf("", "NaN", "Infinity", "1,234.5", "18 mph", "55 5"))
            assertNull(text, parseDisplayNumber(text, Locale.US))
    }


}

