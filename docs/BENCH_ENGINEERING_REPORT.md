# Android–Nano ESP32 bench integration report

**EMET 4400 · October 29, 2026 · firmware 0.2.0**

Implemented bidirectional local Wi-Fi/HTTP bench communication in the existing Android app and a complete matching single-file Arduino Nano ESP32 sketch. Phone Demo remains available. All board sensors, endpoints and movement remain simulated; no motor/relay GPIO implementation exists. No physical Nano or phone was connected during development, so physical Wi-Fi/Serial operation is not claimed as tested.

## Project changes

Preserved application ID/package `com.example.solarshadecontroller`, API 26 minimum, SDK 37 compile/target, AGP 9.5.0, Gradle 9.6.0, Kotlin Compose 2.2.10, Compose BOM 2026.02.01, existing theme/Canvas, four primary destinations, local engine and DataStore preferences. No replacement Android project or cloud service was introduced.

- Added `model/BenchModels.kt` and extended `ShadeState.kt` for source, connection phases, board identity/configuration, heartbeat and capabilities.
- Implemented `data/remote/BenchWifiConnector.kt`, `BenchHttpClient.kt`, `BenchProtocol.kt` and `Esp32ShadeRepository.kt`: explicit Wi-Fi selection, selected-Network HTTP routing, strict schema validation, authenticated sessions, ordered ACKs, heartbeat/jog leases, no command retry/replay and fail-closed telemetry.
- Updated `MainActivity.kt`, `ShadeViewModel.kt`, `ShadeRepository.kt`, manifest and `res/xml/network_security_config.xml`. Permissions are requested only from user actions. Local HTTP is scoped to 192.168.4.1; credentials are memory-only.
- Updated existing UI screens/shell/components; added `HoldControls.kt`, `ui/control/HoldGate.kt`, `HoldCancellation.kt`, and `AdvancedControlsScreen.kt`. Full travel/presets use continuous two-second holds, Stop is one tap, jogging ends on release/cancellation/navigation/backgrounding, and every Stop cancels older unfinished confirmations.
- Added exactly one production firmware file: `arduino/Solar_Shade_Controller/Solar_Shade_Controller.ino`. Separate `arduino/tests` files are development test doubles, not extra firmware source dependencies.
- Added protocol/repository/hold/HTTP JVM tests, expanded Activity instrumentation, and added installed-network-policy and synthetic connected-board UI checks. Test-only org.json20240303 supports JVM parsing; no new Android runtime networking library was needed.

Official Arduino ESP32 Boards **2.0.18-arduino.5** and ArduinoJson **7.4.2** were installed. Existing AVR tools were preserved. The board target was verified as **Arduino Nano ESP32**, FQBN `arduino:esp32:nano_nora`, rather than a generic ESP32 board.

## Implemented behavior

Phone Demo and ESP32 Simulation are separate sources. Real Hardware remains unavailable. App construction, saved source selection and startup never request Wi-Fi or HTTP. Find/Connect explicitly invoke supported Android selection/permission behavior; older Android has a manual Wi-Fi Settings fallback. Wi-Fi association is separate from an authenticated, protocol-compatible board session. Device shows firmware, uptime, source/configuration flags, heartbeat, command acceptance/rejection and errors.

The Nano owns Fahrenheit/mph simulation, position integration, UNKNOWN homing, endpoints, targets, AUTO hysteresis and fault handling. Initial reference is unknown; a full simulated retraction establishes0%. Intermediate positions are estimated. A 10 ms FreeRTOS control task checks session/jog deadlines independently of HTTP/USB I/O; bounded logging never blocks that task. Default manual lease 1800 ms, jog lease 650 ms. AUTO does not depend on a phone session. Duplicate/stale commands cannot restart movement or renew leases. Output flags remain false even with ENABLE_MOTOR_OUTPUTS edited true.

## Executed validation

From the existing project, using Studio's bundled JBR:

```powershell
$env:JAVA_HOME = 'E:\Anything Home PC\Android_Studio\jbr'
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --console=plain
```

**Final full run passed in 1 min 42 s** (`bench-release-check.log`, 83 tasks). A Gradle fixture-resource path type error in an earlier attempt was corrected before this run.

| Check | Observed result |
|---|---|
| JVM | **57 passed, 0 failed:**29 local-engine,5 local-settings,8 remote-repository,8 protocol/firmware-fixture,3 HTTP,3 hold-gate,1 preserved starter. |
| Emulator API 37 | **19 passed, 0 failed/skipped:**13 actual-Activity scenarios,3 synthetic connected-board UI gate tests,2 installed network-policy tests,1 starter context test. |
| Lint | **0 errors, 18 warnings:** existing/available dependency versions, unused starter colors and an older library lint registry. Two legacy Lifecycle custom checks could not run. No app toolchain upgrade was made to silence these. |
| Official Nano compile | `arduino-cli compile --fqbn arduino:esp32:nano_nora` passed with the final sketch. **770,653 bytes flash (24%);57,512 bytes globals (17%);270,168 bytes remaining RAM.** `arduino-compile-final.log`. |
| Actual-sketch WASM harness | **All 4 configurations passed:**4,463 normal,4,547 motor-flag-true,25 sensors-disabled,21 movement-disabled assertion checks. These are assertions, not 9,056 independent test cases. `arduino-harness-final.log`. |
| Protocol agreement | Six JSON fixtures emitted by the actual sketch serializers/ACK handler are parsed by Android tests. Checks reject wrong versions/source, enabled physical outputs, contradictory/null telemetry and mismatched ACKs. |
| Android policy | Installed policy permits HTTP to 192.168.4.1 and rejects192.168.4.2/example.com/global cleartext; current network permissions are declared. No real Nano request was made in these tests. |
| Startup/relaunch | Saved ESP32 mode cold-started disconnected with no Wi-Fi/permission dialog; screenshot and hierarchy inspected. |
| Visual review | Default phone Dashboard/Controls/Advanced/Device/Settings and320 dp/font 1.3 hold/advanced layouts inspected; labels wrap readably, Stop stays distinct, and further content scrolls. |

The actual-sketch harness compiles the production `.ino` with real ArduinoJson to WASM. Clock, Wi-Fi, HTTP, Serial and FreeRTOS APIs are doubles. It covers homing, presets/endpoints, Stop, jog/session expiry, AUTO independence, high wind, sensor failures, malformed/authenticated requests, settings atomicity, replay, blocked-I/O lock boundaries, credential redaction and disabled physical outputs. It does **not** prove physical RF, USB or real RTOS latency.

Reports: [JVM](../app/build/reports/tests/testDebugUnitTest/index.html), [emulator](../app/build/reports/androidTests/connected/debug/index.html), [lint](../app/build/reports/lint-results-debug.html). Visual evidence: [controls](screenshots/bench/controls-hold.png), [advanced](screenshots/bench/advanced-presets.png), [connection form](screenshots/bench/device-manual-connect.png), [cold start](screenshots/bench/esp32-cold-start-disconnected.png), [compact holds](screenshots/bench/compact-hold-buttons.png).

## Setup and handoff

Use [BENCH_SETUP](BENCH_SETUP.md) for the exact Arduino IDE board/library installation, USB upload, 115200 Serial Monitor, Android manual connection, authentication and demonstration sequence. Use [BENCH_PROTOCOL](BENCH_PROTOCOL.md) for paths, units, fields, commands and ACKs, and [BENCH_TEST_CHECKLIST](BENCH_TEST_CHECKLIST.md) for the remaining physical checks. Android APK: `app/build/outputs/apk/debug/app-debug.apk`.

Development AP/password: `SolarShade-ESP32` / `shade123`; separate API token: `shade-api`. Change matching sketch/app credentials for your bench. These are development values; HTTP is not end-to-end encrypted. All operating thresholds/travel durations are examples, not physical calibration or approved limits.

## Known limits and future work

No Nano USB upload, physical phone-to-Nano Wi-Fi exchange, actual Serial command reception, RF/routing/permission approval on a real phone, physical watchdog timing or API 26runtime pass was performed. No Nano USB device was found; COM1/Bluetooth ports were not treated as a Nano. Board settings are RAM-only until reboot; API credentials are not persisted. Event history/current demo state remain in memory. The fixed bench address requires matching firmware/protocol/network-security changes if changed.

Real sensors, switches, relays and winch operation remain intentionally unimplemented. Future electrical interface, protective devices, firmware/hardware interlocks, real calibration, factory-remote tracking, stall detection, device provisioning/encryption and hardware safety tests require a separate approved implementation. Network Stop and software watchdogs are not a hardwired emergency stop or hardware overtravel protection.

