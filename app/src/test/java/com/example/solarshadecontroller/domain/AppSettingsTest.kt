package com.example.solarshadecontroller.domain

import com.example.solarshadecontroller.model.*
import org.junit.Assert.*
import org.junit.Test

class AppSettingsTest {
    @Test fun phoneSettingsDoNotChangeControllerIdentity() {
        assertTrue(AppSettings().validationErrors().isEmpty())
        assertTrue(AppSettings(esp32Address = "10.0.0.1").validationErrors().isNotEmpty())
        assertTrue(AppSettings(temperatureUnit = TemperatureUnit.FAHRENHEIT, windUnit = WindUnit.KPH).validationErrors().isEmpty())
    }

    @Test fun thresholdsMustHaveDeadbandAndOnlyPairedTravelIsValid() {
        assertTrue(BenchSettings(deployThresholdC = 44.0, retractThresholdC = 45.0).validationErrors().isNotEmpty())
        assertTrue(BenchSettings(deployThresholdC = 45.1, retractThresholdC = 45.0).validationErrors().isNotEmpty())
        assertTrue(BenchSettings(deploySeconds = 20.0, calibrated = true).validationErrors().isNotEmpty())
        assertTrue(BenchSettings(deploySeconds = 20.0, retractSeconds = 46.0, calibrated = true).validationErrors().isNotEmpty())
        assertTrue(BenchSettings(deploySeconds = 20.0, retractSeconds = 19.0, calibrated = true).validationErrors().isEmpty())
    }

    @Test fun windFitAndTripUseMeasuredValues() {
        val calibrated = BenchSettings(
            highWindMph = 25.0, highWindMillivolts = 1625.0, windZeroMillivolts = 1000.0,
            windMphPerMillivolt = 0.04, windReferenceMillivolts = 1250.0, windReferenceMph = 10.0,
            windCheckMillivolts = 1500.0, windCheckMph = 20.0, windCalibrated = true,
        )
        assertTrue(calibrated.validationErrors().isEmpty())
        assertTrue(calibrated.copy(windCheckMph = 30.0).validationErrors().isNotEmpty())
        assertTrue(calibrated.copy(highWindMillivolts = 1525.0).validationErrors().isNotEmpty())
        assertTrue(calibrated.copy(windReferenceMillivolts = 1001.0).validationErrors().isNotEmpty())
    }
}

