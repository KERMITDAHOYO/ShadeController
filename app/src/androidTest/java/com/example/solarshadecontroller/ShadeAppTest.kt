package com.example.solarshadecontroller

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.solarshadecontroller.data.settings.SettingsRepository
import com.example.solarshadecontroller.model.TemperatureUnit
import com.example.solarshadecontroller.model.WindUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement

/** Actual installed application, with no device connection and no fabricated runtime source. */
@RunWith(AndroidJUnit4::class)
class ShadeAppTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val resetPreferences = TestRule { base: Statement, _: Description ->
        object : Statement() {
            override fun evaluate() {
                runBlocking { SettingsRepository(context).reset() }
                try { base.evaluate() }
                finally { runBlocking { SettingsRepository(context).reset() } }
            }
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(resetPreferences).around(compose)

    @Before fun waitForApplication() {
        compose.waitUntil(10_000L) {
            compose.onAllNodesWithTag("nav_dashboard").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun tab(name: String) {
        compose.onNodeWithTag("nav_$name").performClick().assertIsSelected()
    }

    private fun scrollTo(tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("screen_list").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag)
    }

    @Test fun offlineLaunchAndAllThreeDestinationsAreUsable() {
        compose.onNodeWithTag("nav_dashboard").assertIsSelected()
        scrollTo("position").assertTextEquals("—")
        compose.onNodeWithText("Phone Demo", substring = true).assertDoesNotExist()
        compose.onNodeWithText("ESP32 Simulation", substring = true).assertDoesNotExist()
        tab("controls")
        scrollTo("deploy").assertIsNotEnabled()
        scrollTo("retract").assertIsNotEnabled()
        tab("device")
        scrollTo("winch_calibration").assertExists()
        scrollTo("wind_calibration").assertExists()
        scrollTo("diagnostics").assertExists()
        tab("dashboard")
        scrollTo("position").assertTextEquals("—")
    }

    @Test fun recreationCannotReconnectOrManufacturePosition() {
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000L) {
            compose.onAllNodesWithTag("nav_dashboard").fetchSemanticsNodes().isNotEmpty()
        }
        scrollTo("position").assertTextEquals("—")
        tab("controls")
        scrollTo("deploy").assertIsNotEnabled()
        scrollTo("retract").assertIsNotEnabled()
        scrollTo("advanced_button").performClick()
        scrollTo("target_25").performClick()
        scrollTo("set_position").assertIsNotEnabled()
        scrollTo("jog_deploy").assertIsNotEnabled()
        scrollTo("jog_retract").assertIsNotEnabled()
    }

    @Test fun displayUnitsPersistAcrossActivityRecreationWithoutConnecting() {
        tab("device")
        scrollTo("temperature_unit_FAHRENHEIT").performClick()
        compose.waitUntil(5_000L) {
            runBlocking { SettingsRepository(context).settings.first().temperatureUnit == TemperatureUnit.FAHRENHEIT }
        }
        scrollTo("wind_unit_KPH").performClick()
        compose.waitUntil(5_000L) {
            runBlocking { SettingsRepository(context).settings.first().windUnit == WindUnit.KPH }
        }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000L) { compose.onAllNodesWithTag("nav_dashboard").fetchSemanticsNodes().isNotEmpty() }
        tab("device")
        scrollTo("temperature_unit_FAHRENHEIT").assertIsSelected()
        scrollTo("wind_unit_KPH").assertIsSelected()
        tab("dashboard")
        scrollTo("position").assertTextEquals("—")
    }
}
