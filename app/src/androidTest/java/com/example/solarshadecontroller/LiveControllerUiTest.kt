package com.example.solarshadecontroller

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.lifecycle.Lifecycle
import com.example.solarshadecontroller.model.*
import com.example.solarshadecontroller.ui.ShadeActions
import com.example.solarshadecontroller.ui.ShadeApp
import com.example.solarshadecontroller.ui.theme.SolarShadeControllerTheme
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Fixture-driven live UI. Captured callbacks never connect to a Nano or energize outputs. */
@RunWith(AndroidJUnit4::class)
class LiveControllerUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val frame = mutableStateOf(LiveUiFixtures.ready())
    private val preferences = mutableStateOf(AppSettings())
    private val commands = mutableListOf<Pair<String, JSONObject>>()
    private val heldCommands = mutableListOf<String>()
    private val savedSettings = mutableListOf<BenchSettings>()
    private val connectionRequests = mutableListOf<Triple<String, String, String>>()
    private var stops = 0
    private var releases = 0

    private fun launch(compact: Boolean = false, onHeld: (String) -> Unit = {}) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, if (compact) 1.3f else density.fontScale)) {
                SolarShadeControllerTheme {
                    Box(if (compact) Modifier.size(320.dp, 640.dp) else Modifier) {
                        ShadeApp(frame.value, preferences.value, ShadeActions(
                            onCommand = { type, fields -> commands += type to JSONObject(fields.toString()) },
                            onStop = { stops++ },
                            onHoldStart = { type -> heldCommands += type; onHeld(type); true },
                            onHoldStop = { releases++ },
                            onSavePreferences = { preferences.value = it },
                            onSaveController = { savedSettings += it },
                            onConnect = { ssid, password, token -> connectionRequests += Triple(ssid, password, token) },
                        ))
                    }
                }
            }
        }
    }

    private fun tab(name: String) = compose.onNodeWithTag("nav_$name").performClick()
    private fun scroll(tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("screen_list").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag)
    }
    private fun advanced() { tab("controls"); scroll("advanced_button").performClick() }
    private fun winch() { tab("device"); scroll("winch_calibration").performClick() }
    private fun wind() { tab("device"); scroll("wind_calibration").performClick() }
    private fun confirm() = compose.onNodeWithTag("confirm_command").assertIsEnabled().performClick()
    private fun cancel() = compose.onNodeWithTag("cancel_command").performClick()

    @Test fun deviceConnectUsesFirmwareDefaultsWithoutTyping() {
        frame.value = ShadeState()
        launch()
        assertTrue(connectionRequests.isEmpty())
        tab("device")
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("connect_device") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        scroll("connect_device").performClick()
        assertEquals(Triple(BuildConfig.NANO_SSID, BuildConfig.NANO_PASSWORD, BuildConfig.NANO_API_TOKEN),
            connectionRequests.single())
    }

    @Test fun modelFollowsNanoPositionAndOpensHardwareDetails() {
        launch()
        fun describe(text: String) = SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.StateDescription, text
        )
        scroll("shade_model").assert(describe("50 percent deployed"))
        compose.runOnIdle { frame.value = frame.value.copy(positionPercent = 23.0) }
        scroll("shade_model").assert(describe("23 percent deployed"))
        scroll("open_shade_model").performClick()
        compose.onNodeWithText("Shade model").assertExists()
        scroll("model_parts").performClick()
        compose.onNodeWithTag("screen_list").performScrollToNode(hasText("Winch and cable"))
        compose.onNodeWithText("Winch and cable").performClick()
        compose.onNodeWithText("Done").assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle { frame.value = ShadeState() }
        scroll("shade_model").assert(describe("Preview, live position unavailable"))
    }

    @Test fun catCamShowsBundledVideoAndReturnsToControls() {
        launch()
        tab("cat_cam")
        compose.onNodeWithTag("cat_tv_frame").assertIsDisplayed()
        compose.onNodeWithTag("cat_video_player").assertIsDisplayed()
        compose.onNodeWithTag("cat_video_picker").assertDoesNotExist()
        tab("controls")
        scroll("deploy").assertIsEnabled()
        compose.onNodeWithTag("cat_video_player").assertDoesNotExist()
    }

    @Test fun fullTravelRequiresConfirmationAndCancelNeverSubmits() {
        launch(); tab("controls")
        scroll("deploy").performClick()
        compose.onNodeWithText("Deploy shade fully?").assertExists()
        cancel()
        assertTrue(commands.isEmpty())
        scroll("deploy").performClick(); confirm()
        assertEquals(listOf("FULL_DEPLOY"), commands.map { it.first })
        assertEquals(50.0, frame.value.positionPercent!!, 0.0)
        assertEquals(Movement.STOPPED, frame.value.movement)
        scroll("retract").performClick()
        compose.onNodeWithText("Retract shade fully?").assertExists()
        cancel()
        assertEquals(1, commands.size)
        scroll("retract").performClick(); confirm()
        assertEquals(listOf("FULL_DEPLOY", "FULL_RETRACT"), commands.map { it.first })
    }

    @Test fun exactTargetsValidateAndPresetsOnlyPopulate() {
        launch(); advanced()
        listOf("", "-1", "101", "3.7", "abc").forEach { value ->
            scroll("target_input").performTextReplacement(value)
            scroll("set_position").assertIsNotEnabled()
        }
        listOf(0, 15, 37, 50, 83, 100).forEach { target ->
            scroll("target_input").performTextReplacement(target.toString())
            scroll("set_position").performClick()
            compose.onNodeWithText("Move shade to $target%?").assertExists()
            cancel()
        }
        assertTrue(commands.isEmpty())
        listOf(25, 50, 75).forEach { target ->
            scroll("target_$target").performClick()
            scroll("target_input").assertTextContains(target.toString())
        }
        scroll("target_input").performTextReplacement("37")
        scroll("set_position").performClick(); confirm()
        assertEquals("TARGET_POSITION", commands.single().first)
        assertEquals(37, commands.single().second.getInt("targetPercent"))
        assertEquals(50.0, frame.value.positionPercent!!, 0.0)
    }

    @Test fun modeIsReportedStateUntilNanoTelemetryChanges() {
        launch(); tab("controls")
        scroll("mode_auto").performClick(); cancel()
        assertTrue(commands.isEmpty())
        assertEquals(OperatingMode.MANUAL, frame.value.mode)
        scroll("mode_auto").performClick(); confirm()
        assertEquals("SET_MODE", commands.single().first)
        assertEquals("AUTO", commands.single().second.getString("mode"))
        assertEquals(OperatingMode.MANUAL, frame.value.mode)
        compose.runOnIdle { frame.value = frame.value.copy(mode = OperatingMode.AUTO) }
        scroll("deploy").assertIsNotEnabled()
        scroll("mode_manual").performClick(); cancel()
        assertEquals(1, commands.size)
        scroll("mode_manual").performClick(); confirm()
        assertEquals("MANUAL", commands.last().second.getString("mode"))
    }

    @Test fun pendingCommandBlocksDuplicatesAndStopStaysAccessible() {
        launch(); tab("controls")
        compose.runOnIdle { frame.value = frame.value.copy(bench = frame.value.bench.copy(pendingCommands = setOf("FULL_DEPLOY"))) }
        scroll("deploy").assertIsNotEnabled()
        scroll("retract").assertIsNotEnabled()
        compose.onNodeWithTag("stop").assertIsEnabled().performClick()
        assertEquals(1, stops)
        assertTrue(commands.isEmpty())
    }

    @Test fun lostFreshnessCannotConfirmOrCreateMovementAndStopRemainsAvailable() {
        launch(); tab("controls"); scroll("deploy").performClick()
        compose.runOnIdle { frame.value = frame.value.copy(bench = frame.value.bench.copy(telemetryFresh = false)) }
        compose.onNodeWithTag("command_confirmation").assertDoesNotExist()
        scroll("deploy").assertIsNotEnabled()
        compose.onNodeWithTag("stop").assertIsEnabled().performClick()
        assertEquals(1, stops)
        assertTrue(commands.isEmpty())
        tab("dashboard")
        scroll("position").assertTextEquals("—")
        scroll("temperature_reading").assertTextEquals("—")
        scroll("wind_reading").assertTextEquals("—")
    }

    @Test fun targetsRequireControllerCalibrationAndTrustedReference() {
        val ready = frame.value
        frame.value = ready.copy(positionPercent = null, confidence = PositionConfidence.UNKNOWN,
            bench = ready.bench.copy(telemetry = ready.bench.telemetry!!.copy(positionReady = false, positionTargets = false)))
        launch(); advanced()
        scroll("target_25").performClick()
        scroll("set_position").assertIsNotEnabled()
        compose.runOnIdle { frame.value = ready.copy(confidence = PositionConfidence.UNCALIBRATED,
            bench = ready.bench.copy(telemetry = ready.bench.telemetry!!.copy(positionReady = false, positionTargets = false))) }
        scroll("set_position").assertIsNotEnabled()
        assertTrue(commands.isEmpty())
    }

    @Test fun liveReadingsUseSelectedUnitsAndOneDecimal() {
        launch()
        scroll("temperature_reading").assertTextEquals("48.0 °C")
        scroll("wind_reading").assertTextEquals("18.5 mph")
        compose.runOnIdle { preferences.value = preferences.value.copy(temperatureUnit = TemperatureUnit.FAHRENHEIT, windUnit = WindUnit.KPH) }
        scroll("temperature_reading").assertTextEquals("118.4 °F")
        scroll("wind_reading").assertTextEquals("29.7 km/h")
        assertEquals(48.0, frame.value.temperatureC!!, 0.0)
        assertEquals(18.47382, frame.value.windMph!!, 0.0)
    }

    @Test fun invalidSensorReadingsStayUnavailableAndReportedFaultBlocksMotion() {
        frame.value = frame.value.let { it.copy(temperatureC = null, windMph = null,
            faults = setOf(FaultCode.TEMPERATURE_SENSOR, FaultCode.WIND_SENSOR),
            bench = it.bench.copy(allowedCommands = setOf("STOP", "SET_MODE", "ACK_FAULTS"),
                telemetry = it.bench.telemetry!!.copy(autoReady = false, windSampleValid = false,
                    temperature = BenchSensorReading(null, BenchReadingSource.HARDWARE, BenchReadingValidity.FAULT),
                    wind = BenchSensorReading(null, BenchReadingSource.HARDWARE, BenchReadingValidity.FAULT)))) }
        launch()
        scroll("temperature_reading").assertTextEquals("—")
        scroll("wind_reading").assertTextEquals("—")
        tab("controls")
        scroll("deploy").assertIsNotEnabled()
        scroll("retract").assertIsNotEnabled()
        scroll("mode_auto").assertIsNotEnabled()
        compose.onNodeWithTag("stop").assertIsEnabled()
        assertTrue(commands.isEmpty())
    }

    @Test fun deviceUnitSelectorsChangeOnlyDisplayPreferences() {
        val settings = frame.value.bench.settings
        launch(); tab("device")
        scroll("temperature_unit_FAHRENHEIT").performClick()
        scroll("wind_unit_KPH").performClick()
        assertEquals(TemperatureUnit.FAHRENHEIT, preferences.value.temperatureUnit)
        assertEquals(WindUnit.KPH, preferences.value.windUnit)
        assertEquals(settings, frame.value.bench.settings)
        assertTrue(commands.isEmpty())
        tab("dashboard")
        scroll("temperature_reading").assertTextEquals("118.4 °F")
        scroll("wind_reading").assertTextEquals("29.7 km/h")
    }

    @Test fun incompatibleFirmwareDisplaysAnUpdateMessageWithoutLiveValues() {
        frame.value = frame.value.let { it.copy(bench = it.bench.copy(
            phase = BenchPhase.INCOMPATIBLE, telemetryFresh = false,
            message = "Update Nano firmware to protocol 3.")) }
        launch()
        scroll("position").assertTextEquals("—")
        compose.onNodeWithText("Update needed").assertExists()
        compose.onNodeWithTag("screen_list").performScrollToNode(hasText("Update Nano firmware to protocol 3."))
        compose.onNodeWithText("Update Nano firmware to protocol 3.").assertExists()
        tab("controls"); scroll("deploy").assertIsNotEnabled()
        assertTrue(commands.isEmpty())
    }

    @Test fun rejectedCommandReportsReasonAndRetainsReportedState() {
        launch(); tab("controls"); scroll("deploy").performClick(); confirm()
        compose.runOnIdle { frame.value = frame.value.copy(bench = frame.value.bench.copy(
            commandOutcome = BenchCommandOutcome("FULL_DEPLOY", BenchCommandStatus.REJECTED, "Lower path inhibited"))) }
        scroll("command_status").assertTextContains("Rejected · Lower path inhibited")
        assertEquals(50.0, frame.value.positionPercent!!, 0.0)
        assertEquals(Movement.STOPPED, frame.value.movement)
    }

    @Test fun diagnosticsShowsControllerInputsAndVoltage() {
        launch(); tab("device"); scroll("diagnostics").performClick()
        compose.onNodeWithTag("screen_list").performScrollToNode(hasText("1250.0 mV"))
        compose.onNodeWithText("1250.0 mV").assertExists()
        compose.onNodeWithText("3.0-test").assertExists()
        compose.onNodeWithTag("stop").assertIsEnabled()
        assertTrue(commands.isEmpty())
    }

    @Test fun autoReadinessIsReportedAndBlockedAutoCannotSubmit() {
        frame.value = frame.value.let { it.copy(bench = it.bench.copy(
            telemetry = it.bench.telemetry!!.copy(autoReady = false, autoBlockedReason = "Wind calibration needed"))) }
        launch(); tab("controls")
        scroll("mode_auto").assertIsNotEnabled()
        assertTrue(commands.isEmpty())
    }

    @Test fun autoSettingsRejectInvalidHysteresisAndSaveCanonicalThresholdsTogether() {
        val original = frame.value.bench.settings!!
        launch(); tab("controls")
        scroll("hot_threshold").performTextReplacement("40")
        scroll("save_auto_settings").performClick()
        assertTrue(savedSettings.isEmpty())
        scroll("hot_threshold").performTextReplacement("60")
        scroll("cool_threshold").performTextReplacement("50")
        scroll("wind_threshold").performTextReplacement("30")
        scroll("save_auto_settings").performClick()
        val saved = savedSettings.single()
        assertEquals(60.0, saved.deployThresholdC, 0.0)
        assertEquals(50.0, saved.retractThresholdC, 0.0)
        assertEquals(30.0, saved.highWindMph, 0.0)
        assertEquals(1750.0, saved.highWindMillivolts, 0.0)
        assertEquals(original.deploySeconds, saved.deploySeconds, 0.0)
        assertEquals(original.retractSeconds, saved.retractSeconds, 0.0)
        assertEquals(original.windMphPerMillivolt, saved.windMphPerMillivolt, 0.0)
        assertEquals(original, frame.value.bench.settings)
    }

    @Test fun unitOnlyChangesPreserveExactUneditedControllerThresholds() {
        val exact = frame.value.bench.settings!!.copy(deployThresholdC = 55.123456789, retractThresholdC = 45.23456789)
        frame.value = frame.value.copy(bench = frame.value.bench.copy(settings = exact))
        launch(); tab("controls")
        repeat(3) {
            compose.runOnIdle { preferences.value = preferences.value.copy(temperatureUnit = TemperatureUnit.FAHRENHEIT, windUnit = WindUnit.KPH) }
            compose.waitForIdle()
            compose.runOnIdle { preferences.value = preferences.value.copy(temperatureUnit = TemperatureUnit.CELSIUS, windUnit = WindUnit.MPH) }
            compose.waitForIdle()
        }
        scroll("save_auto_settings").performClick()
        assertEquals(exact, savedSettings.single())
    }

    private fun windWindow(id: Long, millivolts: Double, samples: Int = 64, spread: Double = 4.0) {
        compose.runOnIdle {
            val old = frame.value
            frame.value = old.copy(bench = old.bench.copy(telemetry = old.bench.telemetry!!.copy(
                windMillivolts = millivolts, windSampleValid = true, windAverageMillivolts = millivolts,
                windAverageSamples = samples, windAverageMinMillivolts = millivolts - spread / 2,
                windAverageMaxMillivolts = millivolts + spread / 2, windAverageId = id)))
        }
    }

    @Test fun windCalibrationRequiresNewStableWindowsAndPreservesFullSettingsTransaction() {
        val original = frame.value.bench.settings!!
        launch(); wind(); windWindow(1, 1000.0)
        scroll("capture_zero").assertIsEnabled().performClick()
        scroll("reference_speed").performTextReplacement("10")
        windWindow(1, 1250.0)
        scroll("capture_reference").assertIsNotEnabled()
        windWindow(2, 1250.0)
        scroll("capture_reference").assertIsEnabled().performClick()
        scroll("check_speed").performTextReplacement("20")
        scroll("capture_check").assertIsNotEnabled()
        windWindow(3, 1500.0)
        scroll("capture_check").assertIsEnabled().performClick()
        scroll("save_wind_calibration").assertIsEnabled().performClick()
        val saved = savedSettings.single()
        assertTrue(saved.windCalibrated)
        assertFalse(saved.windDisconnectVerified)
        assertEquals(1000.0, saved.windZeroMillivolts, 0.0)
        assertEquals(0.04, saved.windMphPerMillivolt, 0.0)
        assertEquals(1250.0, saved.windReferenceMillivolts, 0.0)
        assertEquals(10.0, saved.windReferenceMph, 0.0)
        assertEquals(1500.0, saved.windCheckMillivolts, 0.0)
        assertEquals(20.0, saved.windCheckMph, 0.0)
        assertEquals(1625.0, saved.highWindMillivolts, 0.0)
        assertEquals(original.deploySeconds, saved.deploySeconds, 0.0)
        assertEquals(original.retractSeconds, saved.retractSeconds, 0.0)
        assertEquals(original, frame.value.bench.settings)
    }

    @Test fun windCalibrationRejectsUnstableSamplesInvalidSpeedsAndSmallSignalSpan() {
        launch(); wind(); windWindow(1, 1000.0, samples = 11)
        scroll("capture_zero").assertIsNotEnabled()
        windWindow(1, 1000.0, spread = 200.0)
        scroll("capture_zero").assertIsNotEnabled()
        windWindow(1, 1000.0)
        scroll("capture_zero").performClick()
        windWindow(2, 1250.0)
        listOf("", "-1", "101", "abc").forEach { value ->
            scroll("reference_speed").performTextReplacement(value)
            scroll("capture_reference").assertIsNotEnabled()
        }
        scroll("reference_speed").performTextReplacement("10")
        windWindow(3, 1003.0)
        scroll("capture_reference").assertIsNotEnabled()
        assertTrue(savedSettings.isEmpty())
    }

    @Test fun windCalibrationDoesNotSaveAFailedSecondSpeedCheck() {
        launch(); wind(); windWindow(1, 1000.0)
        scroll("capture_zero").performClick()
        scroll("reference_speed").performTextReplacement("10")
        windWindow(2, 1250.0); scroll("capture_reference").performClick()
        scroll("check_speed").performTextReplacement("20")
        windWindow(3, 1400.0); scroll("capture_check").performClick()
        scroll("save_wind_calibration").assertIsNotEnabled()
        assertTrue(savedSettings.isEmpty())
    }

    private fun calibration(stage: CalibrationStage, endpoint: String? = null) {
        compose.runOnIdle {
            val old = frame.value
            val upper = endpoint == "UPPER"
            val lower = endpoint == "LOWER"
            frame.value = old.copy(upperLimit = upper, lowerLimit = lower,
                bench = old.bench.copy(telemetry = old.bench.telemetry!!.copy(
                    upperLimit = BenchLimitReading(upper, BenchReadingSource.HARDWARE),
                    lowerLimit = BenchLimitReading(lower, BenchReadingSource.HARDWARE),
                    deployPermitted = !lower, retractPermitted = !upper,
                    calibration = WinchCalibrationState(stage = stage, endpointPending = endpoint))))
        }
    }

    @Test fun guidedWinchStepsAdvanceOnlyWithNanoFramesAndPhysicalEndpointConfirmation() {
        launch(); winch()
        scroll("begin_calibration").performClick(); cancel()
        assertTrue(commands.isEmpty())
        scroll("begin_calibration").performClick(); confirm()
        assertEquals("CAL_BEGIN", commands.single().first)
        assertEquals(CalibrationStage.IDLE, frame.value.bench.telemetry!!.calibration.stage)
        calibration(CalibrationStage.VERIFY_UPPER, "UPPER")
        scroll("verify_endpoint").performClick(); cancel()
        assertEquals(1, commands.size)
        scroll("verify_endpoint").performClick(); confirm()
        assertEquals("CONFIRM_ENDPOINT", commands.last().first)
        assertEquals("UPPER", commands.last().second.getString("endpoint"))
        calibration(CalibrationStage.DEPLOY_READY)
        scroll("calibration_hold").assertIsEnabled().performTouchInput { down(center) }
        assertEquals("CAL_DEPLOY_HOLD", heldCommands.last())
        compose.onRoot().performTouchInput { up() }
        calibration(CalibrationStage.VERIFY_LOWER, "LOWER")
        scroll("verify_endpoint").performClick(); confirm()
        assertEquals("LOWER", commands.last().second.getString("endpoint"))
        calibration(CalibrationStage.RETRACT_READY)
        scroll("calibration_hold").assertIsEnabled().performTouchInput { down(center) }
        assertEquals("CAL_RETRACT_HOLD", heldCommands.last())
        compose.onRoot().performTouchInput { up() }
        calibration(CalibrationStage.VERIFY_RETURN, "UPPER")
        scroll("verify_endpoint").performClick(); confirm()
        assertEquals("UPPER", commands.last().second.getString("endpoint"))
        assertEquals(CalibrationStage.VERIFY_RETURN, frame.value.bench.telemetry!!.calibration.stage)
        calibration(CalibrationStage.COMPLETE)
        compose.onNodeWithTag("screen_list").performScrollToNode(hasText("Calibration saved"))
        compose.onNodeWithText("Calibration saved").assertExists()
        assertEquals(4, commands.size)
    }

    @Test fun rehomeAtAnAssertedUpperInputRequestsVerificationWithoutOptimisticRelayState() {
        frame.value = LiveUiFixtures.ready(0.0)
        launch(); winch()
        scroll("rehome_hold").assertIsEnabled().performTouchInput { down(center) }
        assertEquals("REHOME_HOLD", heldCommands.single())
        assertEquals(false, frame.value.bench.telemetry!!.retractRelayCommanded)
        compose.onRoot().performTouchInput { up() }
        assertTrue(releases > 0)
        assertTrue(commands.isEmpty())
    }

    @Test fun calibrationCancelAndStopRemainDirectActions() {
        launch(); winch(); calibration(CalibrationStage.DEPLOY_READY)
        scroll("cancel_calibration").assertIsEnabled().performClick()
        assertEquals("CAL_ABORT", commands.single().first)
        compose.onNodeWithTag("stop").assertIsEnabled().performClick()
        assertEquals(1, stops)
        assertEquals(CalibrationStage.DEPLOY_READY, frame.value.bench.telemetry!!.calibration.stage)
    }

    @Test fun offlineCalibrationCannotStartHeldMovement() {
        frame.value = ShadeState()
        launch(); winch()
        scroll("begin_calibration").assertIsNotEnabled()
        scroll("rehome_hold").assertIsNotEnabled()
        assertTrue(heldCommands.isEmpty())
        assertTrue(commands.isEmpty())
    }

    @Test fun stopInsideMovingModeConfirmationCancelsProposal() {
        frame.value = frame.value.copy(movement = Movement.DEPLOYING, status = SystemStatus.DEPLOYING)
        launch(); tab("controls"); scroll("mode_auto").performClick()
        compose.onNodeWithTag("command_confirmation").assertExists()
        compose.onAllNodesWithTag("stop").onLast().performClick()
        compose.onNodeWithTag("command_confirmation").assertDoesNotExist()
        assertEquals(1, stops)
        assertTrue(commands.isEmpty())
    }

    @Test fun jogReleaseAndMovingOutsideEndTheHeldCommand() {
        launch(); advanced()
        scroll("jog_deploy").performTouchInput { down(center) }
        assertEquals(1, heldCommands.size)
        compose.onNodeWithTag("jog_deploy").performTouchInput { moveTo(Offset(center.x, -30f)) }
        compose.waitForIdle()
        assertTrue(releases > 0)
        compose.onRoot().performTouchInput { up() }
        val baseline = releases
        scroll("jog_retract").performTouchInput { down(center) }
        compose.onRoot().performTouchInput { cancel() }
        compose.waitForIdle()
        assertTrue(releases > baseline)
    }

    @Test fun navigationAndBackgroundingReleaseTheHeldCommand() {
        launch(); advanced()
        scroll("jog_deploy").performTouchInput { down(center) }
        val beforeNavigation = releases
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onRoot().performTouchInput { cancel() }
        compose.waitForIdle()
        assertTrue(releases > beforeNavigation)
        scroll("advanced_button").performClick()
        scroll("jog_deploy").performTouchInput { down(center) }
        val beforeBackground = releases
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onRoot().performTouchInput { cancel() }
        compose.waitForIdle()
        assertTrue(releases > beforeBackground)
    }

    @Test fun jogGeometryStaysFixedWhenLongStatusAndEstimatedPositionArrive() = stableJog(false)
    @Test fun compactLargerTextJogGeometryStaysFixed() = stableJog(true)

    private fun stableJog(compact: Boolean) {
        frame.value = LiveUiFixtures.ready(0.0)
        launch(compact) {
            val old = frame.value
            frame.value = old.copy(positionPercent = 1.0, upperLimit = false,
                confidence = PositionConfidence.ESTIMATED, movement = Movement.DEPLOYING,
                warning = "Controller status update while jogging. ".repeat(16),
                bench = old.bench.copy(commandOutcome = BenchCommandOutcome("JOG_START", BenchCommandStatus.ACCEPTED,
                    "Controller status update while jogging. ".repeat(16)), telemetry = old.bench.telemetry!!.copy(
                    upperLimit = BenchLimitReading(false, BenchReadingSource.HARDWARE), deployRelayCommanded = true)))
        }
        advanced(); scroll("jog_retract")
        val deploy = compose.onNodeWithTag("jog_deploy").fetchSemanticsNode().boundsInRoot
        val retract = compose.onNodeWithTag("jog_retract").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("jog_deploy").performTouchInput { down(pointerId = 0, position = center) }
        try {
            compose.waitForIdle()
            assertEquals(deploy, compose.onNodeWithTag("jog_deploy").fetchSemanticsNode().boundsInRoot)
            assertEquals(retract, compose.onNodeWithTag("jog_retract").fetchSemanticsNode().boundsInRoot)
            compose.onRoot().performTouchInput { down(pointerId = 1, position = retract.center); up(pointerId = 1) }
            assertEquals(1, heldCommands.size)
        } finally { compose.onRoot().performTouchInput { up(pointerId = 0) } }
        assertTrue(releases > 0)
    }
}
