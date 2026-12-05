# Nano ESP32 bench acceptance checklist

Use only an Android phone and a USB-powered **Arduino Nano ESP32** running `arduino/Solar_Shade_Controller/Solar_Shade_Controller.ino`. No GPIO wiring, relays, motors, limit switches or sensors should be attached. Every movement, endpoint and environmental value is a simulation, including telemetry originating on a genuine board.

Record phone model/Android version, firmware version, core/library versions and date with each run. Do not include API tokens or Wi-Fi passwords in test notes or screenshots. A check is complete only after the expected behavior is observed on the actual setup named in the record.

## Build and platform checks

| Check | Expected result | Actual result |
| --- | --- | --- |
| Android build and unit tests | Existing app builds and protocol/control tests pass | Earlier baseline **passed**; current UI coverage/results are separate in UI_CONTROL_UPDATES.md and current Gradle reports |
| Android instrumentation | Dialog confirm/cancel, single submission, Stop, navigation/lifecycle, exact targets, stable press-and-hold jogs, units and disconnected startup pass on an emulator/device | Earlier baseline **passed**; current UI coverage/results are separate in UI_CONTROL_UPDATES.md and current Gradle reports |
| Official Nano compile | `arduino-cli compile --fqbn arduino:esp32:nano_nora` succeeds using Arduino ESP32 Boards 2.0.18-arduino.5 and ArduinoJson 7.4.2 | **Passed**; exit 0, 770,653 bytes flash / 57,512 bytes globals. `arduino-compile-final.log` |
| USB board identification | Actual Nano USB port is identified; COM1/Bluetooth links are not mistaken for a Nano | No Nano identified in development inventory |
| Upload and Serial Monitor | Intended board runs this sketch and prints startup at 115200 baud | Not performed |
| Motor-output invariant | Configuration and status report disabled; sketch never initializes or writes motor/relay GPIO | **Source/compile and four actual-sketch behavior variants passed**; physical pass not performed |

## Physical phone-to-board checks

These checks have **not** been completed merely by compiling or running PHONE DEMO. Leave them unmarked until performed using a genuine Nano.

| Check | Procedure and expected observation | Result |
| --- | --- | --- |
| No startup connection | Launch in each app data mode. No Wi-Fi request, API polling, handshake or automatic reconnect begins. ESP32 mode starts disconnected. | Not performed |
| User-approved Wi-Fi | Tap Find Nearby Device, approve only SolarShade-ESP32. Denial/cancellation leaves the app disconnected with an explanation. No cloud/router is required. | Not performed |
| Manual legacy fallback | On API 26–28, join the AP in Wi-Fi Settings, return and explicitly Connect. Joining Wi-Fi by itself is not board verification. | Not performed |
| Local network routing | With cellular enabled and the Nano AP lacking internet, board requests still reach the selected Wi-Fi Network. | Not performed |
| Authentication | Correct API token succeeds. Wrong/missing token is rejected; the UI does not become verified/connected. Credentials never appear in Serial/diagnostics. | Not performed |
| Device identity | App shows board name, firmware, uptime, IP and BENCH_SIMULATION with motor outputs disabled; Serial Monitor records handshake. | Not performed |
| Sensor source | App shows ESP32 Simulation / SIMULATED_ESP32 and gradual values matching the board's 170–180 °F / 10–20 mph status after conversion to the selected display units. They are labeled simulated measurements. | Not performed |
| Initial UNKNOWN | After board reboot/reset, positionPercent is null/unknown and presets cannot execute. No invented position is displayed. | Not performed |
| Confirmation cancellation | Tap Deploy, Retract or Set Position, inspect the proposed action, then Cancel. No proposed command is received or queued. | Not performed |
| Full retract/reference | Select Manual and confirm; tap Retract and confirm once. One accepted command appears in Serial; nonblocking simulation reaches upper endpoint and establishes known 0%. | Not performed |
| Single confirmation | Repeatedly tap Confirm during submission. Only one command is sent; dialogs do not stack and duplicate pending requests are blocked. | Not performed |
| Exact targets and shortcuts | From a known reference, enter 0, 15, 37, 50, 83 and 100; Set Position then Confirm each. Board owns integration/estimated position. Shortcuts 25/50/75 only populate the entry. Empty, negative, decimal, letter and above-100 input cannot submit. | Not performed |
| Full deploy | Tap Deploy and confirm. Board reports increasing estimate, then simulated lower endpoint / 100%. | Not performed |
| Mode confirmation | Manual/Automatic selection opens one dialog. Cancel preserves mode; Confirm submits once. Automatic warning explains sensor-based movement; the shown mode follows Nano telemetry. | Not performed |
| Units and persistence | Select °F/°C and mph/km/h, save and restart. Readings/editors use selected units with one-decimal readings; underlying thresholds remain unchanged across repeated unit switches. Wire fields remain Fahrenheit/mph. | Not performed |
| One-tap Stop | While moving, tap Stop once. Board acknowledges and stops; app reflects board state. Stop is a network request, not a hardwired emergency stop. | Not performed |
| Jog release/layout | Press/hold Deploy Jog or Retract Jog without a dialog, then release/cancel/move outside. Each requests JOG_STOP. Status/position changes do not move or resize the held button, including compact screens and large text. | Not performed |
| Jog keepalive expiry | Interrupt the phone connection while jogging. Board stops no later than its configured keepalive timeout plus observed processing/network margin. Default watchdog is 650 ms. Measure rather than assume. | Not performed |
| Direction conflict | Attempt incompatible/opposite commands. Board rejects with a useful reason; two directions cannot be active together. | Not performed |
| Cancel/navigation | Dismiss a confirmation or navigate away. No delayed command fires. Navigate away during a jog: JOG_STOP/timeout stops it. | Not performed |
| Background | Open a confirmation or start jog/manual travel, then background the app. Pending confirmation clears; manual motion ends through Stop/release or bounded session expiry. No command automatically resumes on return. | Not performed |
| Manual session timeout | Interrupt heartbeat during a phone-initiated full/target motion. Board stops within the configured manual-session timeout plus measured margin (default 1800 ms). | Not performed |
| Explicit disconnect | Disconnect releases the phone's Wi-Fi request and stops polling/heartbeats; board logs session closure or bounded expiry. Reconnect requires a new deliberate action. | Not performed |
| Reboot/stale state | Reboot board during connection/motion. Boot identity/uptime change invalidates the old session/reference; old commands are not replayed. | Not performed |
| Protocol mismatch / bad JSON | Wrong version, malformed JSON, nonfinite/out-of-range percentages and inconsistent telemetry are rejected without inventing safe readings or accepted motion. | Not performed |
| AUTO autonomy | Establish reference, select AUTO, use hot/cool conditions. Board applies hysteresis. Disconnect phone and confirm board AUTO continues independently with outputs disabled. | Not performed |
| Wind priority | Trigger board high wind. Deployment is inhibited, with the defined simulated retraction response subject to higher-priority Stop/fault rules. | Not performed |
| Missing sensors | Trigger failed readings or build with SIMULATE_SENSORS=false. Values become null/unavailable; missing readings are never interpreted as safe. | Not performed |
| No physical simulation fallback | Build with SIMULATE_MOVEMENT=false. Unsupported movement is rejected; no elapsed-time physical travel is invented and no GPIO is actuated. | Not performed |

## Evidence notes

- PHONE DEMO tests validate the Android-local simulator and control interactions only.
- JSON/HTTP fixtures validate protocol parsing, acknowledgments and rejection handling against a test fixture, not board Wi-Fi or USB Serial.
- Official Nano compilation establishes compatibility with the selected compiler/core/libraries; it does not establish wireless range, OS Wi-Fi approval, Serial reception, physical timing, hardware protection, or actual winch readiness.
- No physical motor-control path is included. A future phase still requires electrical/interface verification, firmware/hardware interlocks, real sensors/limits, calibration, authorization improvements and documented safety tests.

