> Historical October 28 Phone Demo baseline. For the current Android–Nano bench integration, see [BENCH_ENGINEERING_REPORT](BENCH_ENGINEERING_REPORT.md).

# Solar Shade Controller — engineering development report

**EMET 4400 · October 28, 2026 (America/Denver)**

The existing Android project now contains a complete local demonstration with four screens, one shared simulation, an animated shade, persistent settings, diagnostics, and a visibly disabled live interface. No physical ESP32 or winch operation is implemented.

## A. Project changes

The application ID and namespace remain `com.example.solarshadecontroller`. Minimum API 26, compile/target SDK 37, AGP 9.5.0, Gradle 9.6.0, Kotlin Compose plugin 2.2.10, and Compose BOM 2026.02.01 are preserved. The project was accessible at `E:\Anything Home PC\ShadeController`; it is not a Git checkout.

Created under `app/src/main/java/com/example/solarshadecontroller/`:

- `model/AppSettings.kt`, `model/ShadeState.kt`: validated settings, wind units, immutable system state, faults, events, and scenarios.
- `domain/ShadeEngine.kt`: elapsed-time integration, command priority, endpoints, targets, automatic policy, fault inhibition, and explicit recovery.
- `data/ShadeRepository.kt`, `data/demo/DemoShadeRepository.kt`, `data/remote/Esp32ShadeRepository.kt`, `data/settings/SettingsRepository.kt`: shared source contract, demo engine publication, inert remote boundary, and DataStore persistence.
- `viewmodel/ShadeViewModel.kt`: single cancellable clock loop, foreground Stop, settings, and shared state ownership.
- `ui/ShadeApp.kt`, `ui/components/ShadeComponents.kt`, and four files under `ui/screens/`: navigation, visualization, controls, forms, and diagnostics.

Modified `MainActivity.kt`, `ui/theme/Theme.kt`, the application manifest, XML theme and launcher vectors, `app/build.gradle.kts`, and `gradle/libs.versions.toml`. Root build/settings files, Gradle wrapper, existing package identity, typography, backup rules, and starter tests are preserved. Added three JVM test files, `androidTest/ShadeAppTest.kt`, documentation, and screenshot evidence.

Added dependencies: Lifecycle ViewModel/runtime Compose 2.6.1, Navigation Compose 2.7.7, DataStore Preferences 1.1.1, and Material Icons Extended 1.7.8. Espresso was updated from 3.5.1 to 3.7.0 and AndroidX JUnit Extension from 1.1.5 to 1.3.0 because the original test injector failed on API 37. The [official AndroidX release notes](https://developer.android.com/jetpack/androidx/releases/test#espresso-3.7.0) document that input-API compatibility fix. No app toolchain upgrade was required.

## B. Implemented features

Implemented and verified through domain tests, emulator interaction tests, or screenshot inspection:

- Dashboard, Controls, Settings, and Device navigation, including Android Back and shared state across destinations.
- Monotonic, directional position integration; separate deployment/retraction durations; clamping; simulated endpoints; targets; explicit Estimated, UNKNOWN, and UNCALIBRATED states.
- MANUAL restrictions, AUTO temperature hysteresis, wind-priority retraction, Stop hold, and mutually exclusive simulated relay indicators.
- Sensor/link failures, contradictory endpoints/commands, injected timeout, recovery acknowledgment, explicit simulated references, and bounded diagnostic history.
- Validated persisted thresholds, calibration, theme, demo selection, address, and mph/km/h preference.
- Dark/light Material 3 UI, proportional Canvas illustration, global Stop during motion, and responsive controls for compact screens with enlarged text.
- Live telemetry shown as unavailable/unknown; physical commands and live demo-reset actions disabled.

Prepared for future development: repository transport boundary, stored device address, and the proposed [ESP32 contract](ESP32_INTEGRATION.md). Networking and physical actuation are not implemented.

## C. Build and test results

Actual commands ran from the existing project with Android Studio's bundled JBR:

```powershell
$env:JAVA_HOME = 'E:\Anything Home PC\Android_Studio\jbr'
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --console=plain
```

The final full run passed in **1 min 11 s** (`release-validation.log`). A final icon deprecation cleanup was then compiled, unit-tested, and lint-checked successfully in **15 s** using `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` (`artifact-build.log`).

| Check | Verified result |
| --- | --- |
| JVM tests | **36 passed:** 29 engine, 5 settings, 1 disabled-remote test, 1 preserved starter test. Includes a reproducible 4,000-action invariant test. |
| Emulator tests | **8 passed, 0 failed/skipped:** 7 actual-Activity scenarios plus the preserved starter test, API-37 Medium Phone AVD. |
| Lint | **0 errors, 17 warnings.** Older library custom checks, available dependency updates, and unused starter colors remain. Two Lifecycle library checks could not run because their lint API is obsolete. |
| Install/launch | `adb install` succeeded; cold launch returned `Status: ok`. |
| Process persistence | Selected km/h through Settings, saved, force-stopped the process, relaunched, and observed km/h on Dashboard. Test data was subsequently reset. [Screenshot](screenshots/process-relaunch-persistence.png). |
| Network boundary | Packaged APK permissions contain no INTERNET permission; application-wide cleartext traffic is disabled. |
| Visual checks | All four default 411 dp screens inspected, plus 320 dp with font scale 1.3, compact controls/scrolling/telemetry, and a partially deploying Dashboard. |

Reports: [JVM tests](../app/build/reports/tests/testDebugUnitTest/index.html), [emulator tests](../app/build/reports/androidTests/connected/debug/index.html), [lint](../app/build/reports/lint-results-debug.html). Evidence: [default Dashboard](screenshots/dashboard.png), [moving shade](screenshots/dashboard-moving.png), [compact controls](screenshots/controls-compact-large-text.png), [compact movement buttons](screenshots/controls-compact-buttons.png), [compact telemetry](screenshots/dashboard-compact-telemetry.png).

Initial validation found and repaired an API-27 theme attribute in min-26 resources, obsolete Espresso input reflection, compact label wrapping, and misleading live placeholders. The emulator required a graphics-mode restart during cold boot and once displayed a System UI not-responding dialog; subsequent tests and navigation worked. Native symbol-stripping and test-runner JVM warnings were nonblocking.

## D. Launch and demonstrate

1. Open `E:\Anything Home PC\ShadeController` in Android Studio, synchronize Gradle, and run `app` on an API-26-or-newer emulator/phone. Compilation uses installed SDK 37 and configured build tools 36.0.0.
2. Demo mode is enabled on first launch. Use Settings to restore example settings and reset the demonstration if needed.
3. In Controls, select MANUAL, Deploy, Stop, and Retract; try the target presets.
4. In Device, choose Hot collector, then select AUTO in Controls. Try Cool collector and High wind.
5. Trigger a fault, restore healthy demo inputs, acknowledge, establish a simulated endpoint if needed, and explicitly re-arm movement.
6. Save settings and relaunch to demonstrate persistence. All initial thresholds and travel times are labeled **EXAMPLE VALUES — NOT VALIDATED FOR REAL HARDWARE**.

The APK is [app-debug.apk](../app/build/outputs/apk/debug/app-debug.apk). The detailed classroom walkthrough is in [README](../README.md).

## E. Future ESP32 integration

Before enabling physical requests, establish the actual firmware API, device authorization and network safeguards, request acknowledgments/timeouts, stale-data handling, firmware-enforced output and endpoint interlocks, verified low-current motor-controller electrical interface, sensor/travel calibration, and documented hardware safety tests. Firmware must independently enforce safe behavior; Android is supervisory. The proposed HTTP endpoints have no backend yet.

## F. Known limits

The deterministic plant is idealized; simulated endpoints follow the time model. Timeout is an injected fault scenario, not physical stall detection. Intermediate percentages are estimates. Event history and current demo position are in memory; settings persist. Leaving the foreground stops simulation motion. Temperature display uses Celsius. Physical hardware, a physical phone, API-26 runtime behavior, physical touch, and animation smoothness under hands-on review were not tested. Static screenshots and automated emulator input do not establish those results. Software Stop is not a hardwired emergency stop or disconnect.

