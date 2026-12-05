# Android control updates

This is an implementation note for the existing application, not the final EMET report. Both supported sources remain simulations: **Phone Demo** runs locally; **ESP32 Simulation** reads the Nano's simulated sensors, limits, motion and position. Physical relay/motor outputs remain disabled. These changes do not enable a real winch interface.

## UI behavior

- **Target & jog** is reached from Controls. Enter a whole percentage from 0 through 100 using the numeric keyboard, or populate the field with 25%, 50% or 75%. Invalid/empty input disables **Set Position** and never reuses a previous valid value. Set Position opens **Move shade to XX%?**; only Confirm submits the selected value.
- Deploy, Retract and Manual/Automatic changes use one shared confirmation dialog. Cancel/dismiss makes no proposed change. Navigation, backgrounding or an invalidating connection/interlock change clears pending proposals. Confirmation rechecks availability and clears the proposal before invoking one callback. The reported mode remains selected until new telemetry arrives. Re-selecting a Stop-latched mode is an explicit, confirmed rearm.
- A mode confirmation opened during movement includes a one-tap Stop. STOP and jog release never require confirmation.
- Jog messages occupy a fixed-height, independently scrollable status area. The position-confidence subtitle reserves two lines, target helper/status text reserves its height, and button text stays constant while pressed. The list does not scroll during an owned press. Press handlers stop on release, cancel, leaving visible bounds, lifecycle pause and disposal; a synchronous direction owner prevents two opposing starts before recomposition. Jog start does not hide the keyboard and change viewport geometry during a touch.
- Settings retains its bottom-navigation destination; the redundant top-right icon and classroom/promotional text are removed. Source labels and hardware limitations remain visible.
- Settings has compact temperature and wind choices; **Save settings** persists them app-wide. Readings and threshold text show one localized decimal. Temperature edits use the chosen unit while retaining full-precision canonical Celsius; unit changes alone never parse a rounded display back into a threshold. Unedited remote Fahrenheit DTO values are preserved exactly. Wind remains canonical mph. Validation messages also use the selected display units.

Gesture and lifecycle handling use the standard Compose [pointer input APIs](https://developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures) and [lifecycle observer cleanup](https://developer.android.com/develop/ui/compose/side-effects).

## Changed files

Production Kotlin paths below are relative to `app/src/main/java/com/example/solarshadecontroller/`:

- `model/AppSettings.kt`, `model/BenchModels.kt`, new `model/MeasurementUnits.kt`
- `data/settings/SettingsRepository.kt`, `data/remote/Esp32ShadeRepository.kt`, `viewmodel/ShadeViewModel.kt`
- `ui/ShadeApp.kt`, `ui/components/ShadeComponents.kt`, `ui/components/HoldControls.kt`, new `ui/control/ControlPolicy.kt`
- `ui/screens/ControlsScreen.kt`, `AdvancedControlsScreen.kt`, `DashboardScreen.kt`, `SettingsScreen.kt`, `BenchSettingsPanel.kt`, `DeviceScreen.kt`

Focused JVM coverage is in new `ControlPolicyTest.kt`, new `domain/MeasurementUnitsTest.kt`, and updated `Esp32ShadeRepositoryTest.kt` / `remote/BenchProtocolTest.kt`. Instrumentation coverage is in updated `ShadeAppTest.kt` / `BenchControlsUiTest.kt` and new `JogLayoutUiTest.kt` / `BenchSettingsUiTest.kt`. Existing resource files, Gradle dependencies, package/application identity and the firmware sketch are unchanged. This note and the target-control description in `BENCH_PROTOCOL.md` document the update.

The active instructions in `README.md`, `docs/ARCHITECTURE.md`, `docs/BENCH_SETUP.md` and `docs/BENCH_TEST_CHECKLIST.md` were also updated. Historical engineering reports were preserved.

## Executed validation — November 3, 2026

Final command, using the installed Android Studio JBR:

```powershell
$env:JAVA_HOME = 'E:\Anything Home PC\Android_Studio\jbr'
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --console=plain
```

**BUILD SUCCESSFUL** in 4m 36s. Evidence: `ui-control-final-validation.log` and the generated Gradle XML/HTML reports.

| Check | Actual result |
| --- | --- |
| Debug APK | Built: `app/build/outputs/apk/debug/app-debug.apk` |
| JVM suite | 79 tests, 0 failures/errors/skips |
| API 37 emulator suite | 28 tests, 0 failures/errors/skips on `Medium_Phone_API_37.0` |
| Android lint | 0 errors, 18 warnings, 10 hints |
| Target input | 0, 15, 37, 50, 83, 100 accepted; empty/negative/decimal/letters/above-100 blocked; shortcuts populate without moving; confirmation/cancel verified |
| Dialogs and mode | Deploy/Retract/target and both mode directions verified; duplicate submission, background/back dismissal, connection loss while pending, and stopping a prior manual target on mode change covered |
| Jog | Release, cancellation, moving outside, navigation and background Stop verified; second opposing touch cannot start; exact button bounds preserved across endpoint/confidence/motion/long-status updates at normal and 320dp compact width with 1.3 font scale |
| Units and precision | Conversion/localized formatting and full-precision interlocks tested; repeated unit switches preserve exact local thresholds and unedited remote DTO values; saved settings survive Activity recreation |
| Fresh process / visual check | Final APK installed on emulator; Dashboard and Settings visually inspected. Saved Fahrenheit, force-stopped the process and relaunched: Dashboard showed **118.4 °F** for the same **48.0 °C** local input. No movement was requested in this manual check. |

APK SHA-256: `74651da27af86cf05413f9facb29dd107296273aadba4ce33711c6ecf1157fd2`.

These tests use Phone Demo and synthetic/fixture-backed ESP32 frames. No genuine Nano Wi-Fi exchange, USB upload, physical phone/controller interaction, real relay/limit switch operation, watchdog timing on hardware, or motor movement was tested. The unchanged firmware was inspected for existing commands/independent timeouts; it was not reflashed or freshly compiled in this UI update. Layout tests cover the named emulator configurations, not every Android device/OS/font configuration.

## Existing API used by the controls

The checked-in firmware is `arduino/Solar_Shade_Controller/Solar_Shade_Controller.ino`; the complete existing contract is [BENCH_PROTOCOL.md](BENCH_PROTOCOL.md). The Nano access point and selected-network HTTP routing are retained, with no internet service. Network exchanges run off the UI thread, use bounded connect/read timeouts, and are serialized. Authentication, explicit connection, boot/session identity checks and command ACK validation remain in place.

The UI uses the existing `POST /api/command` request envelope:

```json
{
  "protocolVersion": 1,
  "sessionId": "<current session>",
  "commandId": "<current session>:<increasing integer>",
  "type": "TARGET_POSITION",
  "targetPercent": 37
}
```

`TARGET_POSITION` with numeric `targetPercent` in 0..100 already exists in the checked-in Nano firmware. No endpoint, field or firmware update is required for whole-percentage entry. Android restricts its input and repository/ViewModel boundary to whole numbers. The Nano still owns validation, movement execution, endpoint handling and estimated-position integration. Unknown/uncalibrated targets, faults, unavailable sensors and incompatible mode/capabilities block target requests. Full retraction retains the existing Nano-supported **unknown-position homing** path; a percentage target cannot create a reference.

Full Deploy and Retract use `FULL_DEPLOY` and `FULL_RETRACT`; mode changes use `SET_MODE` with `mode:"AUTO"` or `mode:"MANUAL"`. Firmware handles a mode change by calling `halt("Mode change")` before assigning the new mode, so Android does not issue a separate STOP/SET_MODE sequence that could race. The single controller operation stops the prior motion, then applies its automatic policy if enabled. A new AUTO command is blocked locally when current telemetry reports faults, unavailable sensors or uncalibrated position.

Responses contain `accepted`, a readable `reason`, the matching `commandId`, and an authoritative `state` frame. HTTP delivery alone is not success. Android retains the returned mode/position even when the requested change is rejected; it does not derive movement or position from a successful request or elapsed phone time. Pending command types are tracked separately from reported device state to prevent duplicate in-flight submissions. STOP invalidates unsent movement and mode intentions. Disconnect/error clears pending requests and capabilities; there is no automatic connection, command retry or movement replay.

## Jog leases and stopping

Press begins one `JOG_START` with `direction:"DEPLOY"` or `"RETRACT"`. A successful start may begin `JOG_KEEPALIVE` renewals at 200 ms intervals. Releasing or cancelling the press requests `JOG_STOP`, including when release occurs before the start ACK. An opposing start is ignored while a jog press is held. No keepalive can restart a stopped jog. STOP, screen disposal/navigation and app backgrounding invalidate the held intent; they do not store a movement for later reconnection.

The checked-in firmware has a 10 ms control-task period, **650 ms jog timeout**, and **1800 ms manual-session timeout**. A normal session heartbeat is sent every 350 ms; it cannot renew the separate jog lease. Expired sessions stop phone-owned full/target/jog movement. Firmware-owned AUTO operation remains independent of phone connection loss. Android now refuses a declared controller session timeout over 2000 ms (supported range 1000..2000 ms), preserving the requested maximum for app-controlled movement.

Phone STOP/session close are best-effort network requests. In particular, releasing an Android Wi-Fi request during disconnect can prevent delivery of a final close/STOP. The independent controller watchdog, rather than a guaranteed phone request, bounds communication-loss motion. The timeout constants and state machine are implemented in simulation; timing on a physical Nano and actual output hardware is still unverified.

## Units and precision

The API is explicit: status temperature is `temperatureF`, remote thresholds are `deployThresholdF`/`retractThresholdF`, and wind is `windMph`. `BenchProtocol.frame` converts Fahrenheit telemetry into the application's canonical Celsius state once. Local Phone Demo thresholds remain Celsius; the remote settings boundary remains Fahrenheit to preserve compatibility. Display unit choice does not change either physical threshold. Wind calculations and policy continue to use full-precision mph; UI formatting rounds readings to one decimal only.

## Before physical motor testing

- Implement and review the real GPIO/relay and sensor/limit-switch interface; the current sketch intentionally cannot activate it.
- Validate independent limit stops, mutually exclusive directions, calibrated travel, fault handling, output defaults and watchdog stopping on the actual Nano and verified factory control interface.
- Verify phone-to-Nano Wi-Fi communication, gesture release/cancel/background behavior, session loss, firmware reset and no-replay recovery on the real test setup.
- Establish real endpoint references and approved operating thresholds/travel times. The provided values and simulated limits are examples.
- Provide a suitable independent physical stop/disconnect and review the development transport/credentials for the intended deployment.

No physical motor activation or hardware-safety verification is part of these Android changes.
