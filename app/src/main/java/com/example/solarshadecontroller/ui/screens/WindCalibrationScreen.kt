package com.example.solarshadecontroller.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.ui.components.*
import com.example.solarshadecontroller.ui.control.hasTelemetry

@Composable
private fun NumberField(label: String, unit: String, raw: String, tag: String, change: (String) -> Unit) {
    OutlinedTextField(
        value = raw, onValueChange = { change(it.take(20)) }, label = { Text(label) },
        suffix = { Text(unit) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

@Composable
fun AutoSettingsPanel(state: ShadeState, preferences: AppSettings, save: (BenchSettings) -> Unit) {
    val live = hasTelemetry(state)
    val current = state.bench.settings.takeIf { live }
    val board = state.bench.telemetry
    Panel {
        SectionLabel("Auto settings")
        if (current == null) {
            Text("Connect to read the controller settings.", style = MaterialTheme.typography.bodyMedium)
        } else {
            val unit = preferences.temperatureUnit
            val windUnit = preferences.windUnit
            var deploy by rememberSaveable(current.deployThresholdC, unit) { mutableStateOf<String?>(null) }
            var retract by rememberSaveable(current.retractThresholdC, unit) { mutableStateOf<String?>(null) }
            var highWind by rememberSaveable(current.highWindMph, windUnit) { mutableStateOf<String?>(null) }
            var tried by rememberSaveable { mutableStateOf(false) }
            val deployC = deploy?.let { parseDisplayNumber(it)?.temperatureCFromDisplay(unit) ?: Double.NaN }
                ?: current.deployThresholdC
            val retractC = retract?.let { parseDisplayNumber(it)?.temperatureCFromDisplay(unit) ?: Double.NaN }
                ?: current.retractThresholdC
            val limit = highWind?.let {
                val shown = parseDisplayNumber(it) ?: Double.NaN
                if (windUnit == WindUnit.KPH) shown / 1.609344 else shown
            } ?: current.highWindMph
            val cutoff = if (current.windCalibrated && current.windMphPerMillivolt > 0.0)
                current.windZeroMillivolts + limit / current.windMphPerMillivolt else 0.0
            val draft = current.copy(deployThresholdC = deployC, retractThresholdC = retractC,
                highWindMph = limit, highWindMillivolts = cutoff)
            val errors = draft.validationErrors().map { error ->
                when {
                    error.startsWith("Temperature thresholds must be between") ->
                        "Temperature range " + (-40.0).temperatureDisplay(unit).oneDecimal() + "–" +
                            125.0.temperatureDisplay(unit).oneDecimal() + " " + unit.label()
                    error.startsWith("High-wind limit must be between") ->
                        "Wind limit range " + 1.0.windDisplay(windUnit).oneDecimal() + "–" +
                            100.0.windDisplay(windUnit).oneDecimal() + " " + windUnit.label()
                    else -> error
                }
            }
            NumberField("Hot deploy", unit.label(), deploy ?: current.deployThresholdC.temperatureDisplay(unit).oneDecimal(), "hot_threshold") { deploy = it }
            NumberField("Cool retract", unit.label(), retract ?: current.retractThresholdC.temperatureDisplay(unit).oneDecimal(), "cool_threshold") { retract = it }
            NumberField("High wind", windUnit.label(), highWind ?: current.highWindMph.windDisplay(windUnit).oneDecimal(), "wind_threshold") { highWind = it }
            if (current.windCalibrated && cutoff.isFinite()) DiagnosticRow("A0 trip point", cutoff.oneDecimal() + " mV")
            else Text("Wind calibration needed for an A0 trip point.", style = MaterialTheme.typography.bodySmall)
            if (tried && errors.isNotEmpty()) Notice(errors.first(), critical = true)
            Button(
                onClick = { tried = true; if (errors.isEmpty()) save(draft) },
                enabled = board?.benchSettings == true && state.bench.pendingCommands.isEmpty() && state.movement == Movement.STOPPED,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save_auto_settings"),
            ) { Text("Save Auto settings") }
            if (state.bench.commandOutcome?.type == "SETTINGS") CommandStatus(state, tag = "settings_status")
        }
    }
}

@Composable
fun WindCalibrationScreen(state: ShadeState, save: (BenchSettings) -> Unit, back: () -> Unit) {
    val connected = hasTelemetry(state)
    val report = state.bench.telemetry.takeIf { connected }
    val settings = state.bench.settings.takeIf { connected }
    val boot = state.bench.info?.bootId
    var zero by rememberSaveable(boot) { mutableStateOf<Double?>(null) }
    var reference by rememberSaveable(boot) { mutableStateOf<Double?>(null) }
    var check by rememberSaveable(boot) { mutableStateOf<Double?>(null) }
    var zeroId by rememberSaveable(boot) { mutableLongStateOf(-1L) }
    var referenceId by rememberSaveable(boot) { mutableLongStateOf(-1L) }
    var referenceMph by rememberSaveable(boot) { mutableStateOf("") }
    var checkMph by rememberSaveable(boot) { mutableStateOf("") }
    var capturedReferenceMph by rememberSaveable(boot) { mutableStateOf<Double?>(null) }
    var capturedCheckMph by rememberSaveable(boot) { mutableStateOf<Double?>(null) }
    var spinBaseline by rememberSaveable(boot) { mutableStateOf<Double?>(null) }
    var spinResponse by rememberSaveable(boot) { mutableStateOf(false) }
    fun resetCapture() {
        zero = null
        reference = null
        check = null
        zeroId = -1L
        referenceId = -1L
        capturedReferenceMph = null
        capturedCheckMph = null
    }
    LaunchedEffect(state.bench.phase) {
        if (state.bench.phase != BenchPhase.CONNECTED) {
            resetCapture()
            spinBaseline = null
            spinResponse = false
        }
    }
    val liveVoltage = report?.windMillivolts?.takeIf { report.windSampleValid }
    LaunchedEffect(liveVoltage, spinBaseline) {
        val baseline = spinBaseline
        if (baseline != null && liveVoltage != null && kotlin.math.abs(liveVoltage - baseline) >= 5.0) {
            spinResponse = true
        }
    }
    val average = report?.windAverageMillivolts
    val averageId = report?.windAverageId ?: -1L
    val spread = report?.windAverageMaxMillivolts?.let { high -> report.windAverageMinMillivolts?.let { high - it } }
    val sampleReady = report?.windSampleValid == true && report.windAverageSamples >= 12 &&
        average != null && spread != null && spread in 0.0..140.0
    val referenceVelocity = parseDisplayNumber(referenceMph)?.takeIf { it in 0.5..100.0 }
    val checkVelocity = parseDisplayNumber(checkMph)?.takeIf { it in 0.5..100.0 }
    val span = if (reference != null && zero != null) reference!! - zero!! else null
    val slope = span?.takeIf { it >= 5.0 }?.let { capturedReferenceMph?.div(it) }
    val estimatedCheck = if (check != null && zero != null && slope != null)
        ((check!! - zero!!) * slope).coerceAtLeast(0.0) else null
    val checkError = estimatedCheck?.let { measured -> capturedCheckMph?.let { kotlin.math.abs(measured - it) } }
    val checkPasses = checkError?.let { it <= maxOf(1.0, capturedCheckMph!! * 0.15) } == true
    val draft = if (settings != null && slope != null && zero != null && checkPasses) settings.copy(
        windZeroMillivolts = zero!!,
        windMphPerMillivolt = slope,
        windReferenceMillivolts = reference!!,
        windReferenceMph = capturedReferenceMph!!,
        windCheckMillivolts = check!!,
        windCheckMph = capturedCheckMph!!,
        windCalibrated = true,
        windDisconnectVerified = false,
        highWindMillivolts = zero!! + settings.highWindMph / slope,
    ) else null
    val errors = draft?.validationErrors().orEmpty()

    ScreenList {
        item { ScreenTitle("Wind Calibration", back) }
        item {
            Panel {
                SectionLabel("Live A0")
                DiagnosticRow("Voltage", liveVoltage?.let { it.oneDecimal() + " mV" } ?: "Unavailable")
                DiagnosticRow("Sample window", if (sampleReady) average!!.oneDecimal() + " mV average" else "Awaiting stable samples")
                DiagnosticRow("Calibration", if (settings?.windCalibrated == true) "Saved on Nano" else "Wind calibration needed")
                Text(when {
                    spinResponse -> "Voltage changed during spin check."
                    spinBaseline != null -> "Spin the cups and watch for a voltage change."
                    else -> "Start the spin check with the cups still."
                }, style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(
                    onClick = { spinBaseline = average; spinResponse = false },
                    enabled = sampleReady,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wind_spin_check"),
                ) { Text(if (spinBaseline != null) "Repeat spin check" else "Start spin check") }
            }
        }
        item {
            Panel {
                SectionLabel(when {
                    !connected -> "Connect to begin"
                    zero == null -> "1 · Set zero"
                    reference == null -> "2 · Capture reference"
                    check == null -> "3 · Check another speed"
                    else -> "Review calibration"
                })
                when {
                    !connected -> Text("Connect to the Nano to capture samples.")
                    zero == null -> {
                        Text("Keep the cups still until the sample window is steady.")
                        Button(onClick = { zero = average; zeroId = averageId }, enabled = sampleReady,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("capture_zero")) { Text("Set zero") }
                    }
                    reference == null -> {
                        Text("Enter the reference meter speed at a steady airflow.")
                        NumberField("Reference speed", "mph", referenceMph, "reference_speed") { referenceMph = it }
                        Text(if (sampleReady && average!! - zero!! < 5.0) "Use a higher, steady airflow to increase the voltage span." else " ",
                            minLines = 2, maxLines = 2, style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { reference = average; capturedReferenceMph = referenceVelocity; referenceId = averageId },
                            enabled = sampleReady && averageId > zeroId && referenceVelocity != null && average!! - zero!! >= 5.0,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("capture_reference")) { Text("Capture reference") }
                    }
                    check == null -> {
                        Text("Use a different steady airflow and enter the meter speed.")
                        NumberField("Check speed", "mph", checkMph, "check_speed") { checkMph = it }
                        Button(onClick = { check = average; capturedCheckMph = checkVelocity },
                            enabled = sampleReady && averageId > referenceId && checkVelocity != null &&
                                average!! - zero!! >= 5.0 && kotlin.math.abs(checkVelocity - capturedReferenceMph!!) >= 1.0,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("capture_check")) { Text("Check speed") }
                    }
                    else -> {
                        DiagnosticRow("Meter", capturedCheckMph?.let { it.oneDecimal() + " mph" } ?: "Unavailable")
                        DiagnosticRow("Calculated", estimatedCheck?.let { it.oneDecimal() + " mph" } ?: "Unavailable")
                        if (!checkPasses) {
                            Notice("Check differs from the meter. Capture again at a steady speed.", critical = true)
                            OutlinedButton(onClick = { check = null; capturedCheckMph = null }) { Text("Repeat check") }
                        }
                        if (errors.isNotEmpty()) Notice(errors.first(), critical = true)
                        Button(
                            onClick = { draft?.let(save) },
                            enabled = draft != null && errors.isEmpty() && report?.benchSettings == true &&
                                state.bench.pendingCommands.isEmpty() && state.movement == Movement.STOPPED,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save_wind_calibration"),
                        ) { Text("Save wind calibration") }
                    }
                }
                if (zero != null) TextButton(onClick = ::resetCapture) { Text("Start over") }
                CommandStatus(state)
            }
        }
    }
}

