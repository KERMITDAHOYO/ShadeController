package com.example.solarshadecontroller.model

import kotlin.math.abs

/** One Nano-persisted transaction. Travel calibration is read-only outside the guided stroke flow. */
data class BenchSettings(
    val deployThresholdC: Double = 55.0,
    val retractThresholdC: Double = 45.0,
    val highWindMph: Double = 20.0,
    val highWindMillivolts: Double = 0.0,
    val windZeroMillivolts: Double = 0.0,
    val windMphPerMillivolt: Double = 0.0,
    val windReferenceMillivolts: Double = 0.0,
    val windReferenceMph: Double = 0.0,
    val windCheckMillivolts: Double = 0.0,
    val windCheckMph: Double = 0.0,
    val windCalibrated: Boolean = false,
    val protectivePathsVerified: Boolean = false,
    val windDisconnectVerified: Boolean = false,
    val deploySeconds: Double = 0.0,
    val retractSeconds: Double = 0.0,
    val calibrated: Boolean = false,
    val jogTimeoutMs: Long = 650L,
    val sessionTimeoutMs: Long = 1200L,
    val revision: Long = 0L,
) {
    val winchCalibrated: Boolean get() = calibrated
    fun validationErrors(): List<String> = buildList {
        if (!deployThresholdC.isFinite() || deployThresholdC !in -40.0..125.0 ||
            !retractThresholdC.isFinite() || retractThresholdC !in -40.0..125.0)
            add("Temperature thresholds must be between -40 and 125 °C.")
        if (deployThresholdC - retractThresholdC < 0.5)
            add("Deploy temperature must be above retract temperature.")
        if (!highWindMph.isFinite() || highWindMph !in 1.0..100.0)
            add("High-wind limit must be between 1 and 100 mph.")
        if (listOf(highWindMillivolts, windZeroMillivolts, windReferenceMillivolts, windCheckMillivolts).any { !it.isFinite() || it !in 0.0..3300.0 })
            add("Wind calibration voltage must be within 0–3300 mV.")
        if (!windMphPerMillivolt.isFinite() || windMphPerMillivolt < 0.0 ||
            !windReferenceMph.isFinite() || !windCheckMph.isFinite()) add("Wind calibration values are invalid.")
        if (windCalibrated) {
            if (windMphPerMillivolt <= 0.0 || windZeroMillivolts !in 1.0..3200.0 ||
                windReferenceMillivolts !in 1.0..3250.0 || windCheckMillivolts !in 1.0..3250.0 ||
                windReferenceMph !in 0.5..100.0 || windCheckMph !in 0.5..100.0 ||
                abs(windReferenceMph - windCheckMph) < 1.0 ||
                windReferenceMillivolts - windZeroMillivolts < 5.0 ||
                windCheckMillivolts - windZeroMillivolts < 5.0)
                add("Capture zero and two valid reference speeds before saving wind calibration.")
            else {
                val referencePrediction = (windReferenceMillivolts - windZeroMillivolts) * windMphPerMillivolt
                val checkPrediction = (windCheckMillivolts - windZeroMillivolts) * windMphPerMillivolt
                val expectedGain = windReferenceMph / (windReferenceMillivolts - windZeroMillivolts)
                if (abs(windMphPerMillivolt - expectedGain) > maxOf(0.00001, expectedGain * 0.001))
                    add("Wind gain does not match the reference measurement.")
                if (abs(checkPrediction - windCheckMph) > maxOf(1.0, windCheckMph * 0.15))
                    add("Second-speed wind check is outside tolerance.")
                val expectedTrip = windZeroMillivolts + highWindMph / windMphPerMillivolt
                if (!expectedTrip.isFinite() || expectedTrip !in 0.0..3250.0 || abs(expectedTrip - highWindMillivolts) > 1.0)
                    add("High-wind voltage does not match the saved wind calibration.")
            }
        }
        if (calibrated && (deploySeconds !in 1.0..45.0 || retractSeconds !in 1.0..45.0 ||
                !deploySeconds.isFinite() || !retractSeconds.isFinite()))
            add("Saved travel calibration is invalid.")
        if (jogTimeoutMs != 650L || sessionTimeoutMs != 1200L)
            add("Firmware watchdog timing is incompatible.")
        if (revision < 0) add("Invalid settings revision.")
    }
}
