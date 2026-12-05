# EMET 4400 Solar Shade Controller firmware handoff

## 1. Project and build

The Android Studio project is at `E:\Anything Home PC\ShadeController`. Its application ID and namespace are `com.example.solarshadecontroller`. It uses Kotlin, Jetpack Compose and Material 3, with minimum Android API 26, compile and target API 37, and the Gradle 9.6.0 wrapper. The existing single-file Nano sketch is `arduino\Solar_Shade_Controller\Solar_Shade_Controller.ino`, firmware 0.2.0. It implements the simulation protocol below. The upgrade changes the Android app and tests. Firmware 0.2.0 remains the reference for protocol v1.

### Controls present before the upgrade

- Dashboard, Controls, Settings and Device were bottom-navigation destinations. The top-right Settings button and promotional subtitle had already been removed.
- Manual/Auto, full Deploy/Retract and numeric targets already used confirmation dialogs. Target entry accepted whole percentages 0–100. The 25%, 50% and 75% shortcuts populated the entry before confirmation.
- The pressed jog button stayed in place while position or faults changed. Pressing began a jog immediately and release, pointer cancellation, moving outside, navigation or app pause ended the held input.
- Persisted °F/°C and mph/km/h choices, one-decimal wind, and full-precision threshold conversion were already implemented.
- The older `HoldGate` fired a full-travel or target request once when an uninterrupted press reached 2,000 ms. Releasing or cancelling before the threshold reset the timer. Keeping the press held after the threshold did not resubmit the command. The gate has unit tests and no current production callers. Full travel and numeric targets already used confirmation dialogs. Jog used pointer-down with no delay.

### Android source map

Paths in this table are relative to `app/src/main/java/com/example/solarshadecontroller/`.

| Source | Role |
| --- | --- |
| `data/remote/BenchProtocol.kt`, `model/BenchModels.kt` | Protocol versions, serialization, controller capabilities, individual data sources and command outcomes |
| `data/remote/BenchHttpClient.kt`, `data/remote/BenchWifiConnector.kt` | Local authenticated HTTP and selected-network Wi-Fi routing |
| `data/remote/Esp32ShadeRepository.kt` | Session, heartbeats, telemetry age, command acknowledgments, jog ownership and reconnect behavior |
| `viewmodel/ShadeViewModel.kt`, `ui/ShadeApp.kt`, `MainActivity.kt` | Foreground, source-selection and navigation integration |
| `ui/components/HoldControls.kt`, `ui/control/ControlPolicy.kt`, `ui/screens/` | Confirmations, stable hold-to-jog controls, display and action availability |
| `ui/components/TelemetryReadouts.kt` | Source labels, stale/fault states, relay output commands and inhibition |
| `model/MeasurementUnits.kt`, `data/demo/DemoShadeRepository.kt` | Display-unit conversion and explicitly selected Phone Demo |

Dashboard shows each limit input, sensor, movement source and position confidence. Device shows protocol and firmware identity plus both relay output commands and output inhibition. Controls displays command outcomes. Target & jog keeps each direction's relay command visible while the jog button is held. Values near an endpoint can display `<1%` or `>99%` to preserve the distinction between an estimate and a confirmed endpoint. Android validates the controller's fresh capabilities before submitting a movement and again when it sends the request. A fresh installation starts in disconnected Nano mode. Phone Demo is available through explicit Device selection, which persists as a preference.

### Verification for this upgrade

The baseline wrapper first reported missing Java. From the project root, the baseline build succeeded with Android Studio's bundled JBR and the existing unit test task was up to date.

```powershell
$env:JAVA_HOME = 'E:\Anything Home PC\Android_Studio\jbr'
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --console=plain
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --console=plain --continue
```

| Check | Result |
| --- | --- |
| Debug APK | Assembled and installed for the emulator checks. |
| JVM | 98 passed, 0 failures, 0 errors and 0 skips. This includes firmware-generated v1 JSON, mixed v2 fixtures, network doubles, command and reconnect behavior, units and control policy. |
| Android lint | 0 errors, 20 warnings and 10 hints. An obsolete Lifecycle library lint registry was skipped by the tooling and is recorded as a warning. |
| Emulator | 30 passed, 0 failures, 0 errors and 0 skips on `Medium_Phone_API_37.0` (1080 × 2400 at 420 dpi). Compose instrumentation checked the normal viewport and stable jog button bounds in a 320 × 640 dp fixture with 1.3× font scaling. It also exercised the confirmation dialogs, lifecycle cancellation, unit settings and mixed-source status presentation. A fresh launch of the final APK showed one disconnected notice, firmware unavailable, unknown position and two separate unavailable limits on the Dashboard. |
| JSON in this report | All 30 fenced examples parsed as complete JSON. |

The final combined Gradle run reported **BUILD SUCCESSFUL** in 2 min 40 s on November 20, 2026.

Evidence is under `app/build/test-results/testDebugUnitTest`, `app/build/reports/lint-results-debug.html`, and `app/build/outputs/androidTest-results/connected/debug`.

The first integrated emulator run found that the Stop overlay intercepted a Phone Demo 100% reference tap. The fix placed the connected Nano Stop action in a separate navigation area on Device and Settings and kept Stop clear of the demo reference controls. The same emulator suite was rerun afterward.

The supplied `arduino\tests\Run-BenchHarness.ps1` ran with defaults against a byte-identical copy of the production 0.2.0 sketch in a temporary project layout. The WebAssembly harness passed 4,463 assertions with normal flags, 4,547 with the motor flag set, 25 with sensors disabled and 21 with movement disabled. Its clock, Wi-Fi, HTTP, Serial and RTOS are test doubles. All six regenerated JSON bodies matched the checked-in v1 fixtures. The sketch SHA-256 was `618F39D278D09EF384FE2FCBA9FA9E76AD2F354C7AE4AE140C0C0FF82B8C2D35`. V2 is an Android fixture contract for the next sketch. The v1 harness exercised the existing protocol.

Debug APK path: `E:\Anything Home PC\ShadeController\app\build\outputs\apk\debug\app-debug.apk`. SHA-256 `E2C614B60EDB23AD696920FE9736D90814A1C074BA25CF2EA827568030FE9B7A`.

The operator reported that the Android phone had connected to the Nano, the switches had been exercised separately and the winch had run separately on a car battery. This upgrade used software checks. Full-path physical switch reporting, the temperature chain, relay contacts, physical travel and factory-remote protection remain open.

## 2. Network and API contract

**Existing sketch.** The sketch configures its own WPA2 access point, `SolarShade-ESP32`, at `192.168.4.1/24` and listens on HTTP port 80. The Android client's base URL is `http://192.168.4.1`. On supported Android versions the client binds requests to the selected Wi-Fi network. Join and connect deliberately. Phone Demo makes no board requests.

**Updated app / next sketch.** Keep the same address, routes and `X-Shade-Token` header. The repository discovers the protocol from `GET /api/info`, then uses that integer `protocolVersion` in requests. The existing sketch speaks v1. The v2 additions below require firmware implementation and separate electrical verification.

Every GET has an empty body. Every POST body is UTF-8 JSON with `Content-Type: application/json`. Return JSON with the same content type. The app sends `Accept: application/json` and `Connection: close`. It disables redirects and caches and caps responses at 32,768 bytes. The bench uses local cleartext HTTP. The default development Wi-Fi password is `shade123` and the separate API token is `shade-api`. Keep both out of Serial logs, screenshots and measurement records. The existing sketch caps request bodies at 1,536 bytes and rejects unrecognized v1 POST fields.

| Method and path | Request | Response | Evidence |
| --- | --- | --- | --- |
| `GET /api/info` | None | Device identity, version and boot identity | Verified in v1 sketch and Android fixtures. Next sketch returns v2. |
| `POST /api/session` | `protocolVersion`, `action:"OPEN"` | `protocolVersion`, `accepted`, `reason`, new `sessionId`, `info` and `state` | Implemented in v1. V2 keeps the envelope. |
| `POST /api/session` | `protocolVersion`, `action:"CLOSE"`, `sessionId` | `protocolVersion`, `accepted`, `reason`, `state` | Implemented in v1. V2 must cancel phone ownership and invalidate the session. |
| `GET /api/status` | None | Current status JSON object | Verified in v1 sketch. Implement the v2 status schema in the next sketch. |
| `POST /api/heartbeat` | `protocolVersion`, `sessionId` plus v2 `observedUptimeMs` | `protocolVersion`, `accepted`, `reason`, `state` | Implemented in v1. V2 must enforce session expiry independently of jog. |
| `POST /api/command` | `protocolVersion`, `sessionId`, `commandId`, `type`, operation-specific fields | Matching `commandId`, `accepted`, `reason` and authoritative `state` with the envelope version | V1 operations exist in the sketch. V2 additions below are required in the next sketch. |
| `GET /api/settings` | None | Board settings object | Implemented in v1. Use the same keys if implemented in v2. |
| `POST /api/settings` | `protocolVersion`, `sessionId` and five settings values | `protocolVersion`, `accepted`, `reason`, `settings`, `state` | Implemented in v1. Use the v2 version only when supported. |

Use HTTP 200 for successful processing, 400 for malformed JSON or request fields, 401 for an invalid/missing token, 404 for the wrong route or method, 409 for invalid/conflicting sessions, and 422 for semantic rejection. Android parses JSON envelopes on 200, 400, 409 and 422 and rejects any non-200 envelope claiming `accepted:true`. The app treats 401, redirects and other HTTP errors as transport failures. A parsed command rejection needs `accepted:false`, the matching `commandId` and current valid `state` for Android to show **Rejected**. An uncorrelated or malformed ACK can leave the result **Unknown**. A well-formed ACK with `accepted:true` means the controller accepted the request. Subsequent telemetry, relay contact measurement and observed motion are separate evidence.

With a PC connected to the Nano AP, these read-only requests verify the status paths using the development token:

```powershell
curl.exe --include --max-time 3 -H 'X-Shade-Token: shade-api' -H 'Accept: application/json' http://192.168.4.1/api/info
curl.exe --include --max-time 3 -H 'X-Shade-Token: shade-api' -H 'Accept: application/json' http://192.168.4.1/api/status
```

### Existing firmware v1 example

The status source and hardware mode are always `SIMULATED_ESP32` and `BENCH_SIMULATION`. `motorOutputsEnabled` is always false, including when the sketch's configuration flag is set. All fields shown in this status object are required by the v1 app parser. The existing sketch has no physical switch, sensor, relay or motor GPIO implementation.

```json
{
  "protocolVersion": 1,
  "dataSource": "SIMULATED_ESP32",
  "hardwareMode": "BENCH_SIMULATION",
  "bootId": "b000000000000001",
  "uptimeMs": 4000,
  "controlMode": "MANUAL",
  "motionState": "STOPPED",
  "positionPercent": null,
  "positionKnown": false,
  "positionEstimated": false,
  "calibrated": true,
  "temperatureF": 176.4,
  "temperatureAvailable": true,
  "windMph": 12.5,
  "windAvailable": true,
  "upperLimitActive": false,
  "lowerLimitActive": false,
  "targetPercent": null,
  "motorOutputsEnabled": false,
  "simulatedRelay1": false,
  "simulatedRelay2": false,
  "stopLatched": false,
  "faults": [],
  "allowedCommands": ["STOP", "SET_MODE", "RESET_SIMULATION", "TEST_SCENARIO", "ACK_FAULTS", "FULL_RETRACT"]
}
```

The v1 `positionPercent` and `targetPercent` are finite numbers in 0–100 or null. `positionKnown` agrees with the presence of a position value and `positionEstimated` is true at known interior percentages. The two boolean limit flags are simulated endpoints and agree with known 0%/100%. Both are false while position is unknown. `calibrated` indicates simulation configured. `temperatureF` is in Fahrenheit (app parser accepts −42…302) and `windMph` is in mph (0–200), or null when the matching availability flag is false. `simulatedRelay1` corresponds to simulated Deploy and `simulatedRelay2` to simulated Retract. Both are false while stopped. They describe modeled movement. Physical relay output command telemetry is unavailable in v1. A v1 full retract can establish the simulated upper endpoint from an unknown position.

### Device identity and settings

`GET /api/info` requires `protocolVersion` (integer), `deviceId`, `deviceName`, `firmwareVersion`, `hardwareMode`, `dataSource`, `ipAddress` and `bootId` (nonempty strings), and `uptimeMs` (nonnegative integer milliseconds). Keep `deviceId` stable, `bootId` unique per boot and `ipAddress` equal to `192.168.4.1`. `hardwareMode` and `dataSource` identify the device. Per-feature v2 fields establish the actual sources in use. The v1 info flags `motorOutputsEnabled`, `simulateSensors` and `simulateMovement` are required booleans. V2 can omit them. The v2 app reads output inhibition from status. The nested `info` on successful OPEN must agree with the discovered device, boot and protocol version.

Sample v1 device info:

```json
{
  "protocolVersion": 1,
  "deviceId": "solarshade-001122334455",
  "deviceName": "SolarShade-ESP32",
  "firmwareVersion": "0.2.0",
  "hardwareMode": "BENCH_SIMULATION",
  "dataSource": "SIMULATED_ESP32",
  "motorOutputsEnabled": false,
  "simulateSensors": true,
  "simulateMovement": true,
  "ipAddress": "192.168.4.1",
  "bootId": "b000000000000001",
  "uptimeMs": 4000
}
```

Sample v2 device info:

```json
{
  "protocolVersion": 2,
  "deviceId": "solarshade-001122334455",
  "deviceName": "SolarShade-ESP32",
  "firmwareVersion": "next-bench",
  "hardwareMode": "MIXED_BENCH",
  "dataSource": "ESP32_CONTROLLER",
  "ipAddress": "192.168.4.1",
  "bootId": "b200000000000001",
  "uptimeMs": 4950
}
```

Sample `GET /api/settings` response for v1:

```json
{
  "protocolVersion": 1,
  "deployThresholdF": 177,
  "retractThresholdF": 173,
  "highWindMph": 25,
  "deploySeconds": 20,
  "retractSeconds": 20,
  "jogTimeoutMs": 650,
  "sessionTimeoutMs": 1800
}
```

Sample `POST /api/settings` body for v1:

```json
{
  "protocolVersion": 1,
  "sessionId": "s000000000000001",
  "deployThresholdF": 177,
  "retractThresholdF": 173,
  "highWindMph": 25,
  "deploySeconds": 20,
  "retractSeconds": 20
}
```

Settings numbers are finite. Each threshold is −40 through 300 °F, with deploy at least 0.5 °F above retract. Wind is 1–100 mph. Each duration is 1–300 seconds. `jogTimeoutMs` and `sessionTimeoutMs` are response-only integer milliseconds. Android accepts 500–800 ms and 1,000–2,000 ms respectively in settings responses. The existing sketch's settings are volatile. Accepted settings responses carry the new settings and current status. A semantic rejection returns current settings and its reason. In v2 offer `benchSettings` only for appropriate bench configuration and use version 2 in request and response envelopes. Travel calibration, relay setup and hardware arming remain controller commissioning tasks. Display-unit selection preserves wire units and canonical thresholds.

### Protocol v2 for the next sketch

The v2 app consumes status from session OPEN, heartbeat and command replies. Ordinary polling uses the heartbeat response. `GET /api/status` also exposes status for bench inspection. For v1 the app reads settings before OPEN. For v2 it reads settings only when `capabilities.benchSettings` is true in the OPEN status. The app-side v2 test fixtures are `app/src/test/resources/integration-info.json` and `app/src/test/resources/integration-status.json`.

| Field | JSON type and meaning | Required or unavailable behavior |
| --- | --- | --- |
| `protocolVersion`, `bootId`, `uptimeMs` | Integer `2`, nonempty boot ID string, nonnegative integer milliseconds since boot | Required. Use monotonic uptime within a single boot across session and API responses. A wider uptime counter avoids a backward jump at the native clock rollover. |
| `controlMode`, `motionState` | `MANUAL`/`AUTO` and `STOPPED`/`DEPLOYING`/`RETRACTING` | Required. Report controller state. |
| `upperLimit`, `lowerLimit` | Separate objects, each with `source` (`HARDWARE`/`SIMULATION`) and `active` (boolean or null) | Optional. `true` is asserted, `false` is inactive, null or missing is unavailable. A stale frame cannot establish a current input. |
| `temperature`, `wind` | Separate objects with `source` (`HARDWARE`/`SIMULATION`), `value` (finite number or null) and `validity` (`VALID`/`UNAVAILABLE`/`FAULT`) | Optional. `VALID` requires a recognized source and numeric Fahrenheit or nonnegative mph respectively. `UNAVAILABLE` and `FAULT` use null. Keep the source `HARDWARE` for an identified failed sensor. |
| `relays.deployCommanded`, `relays.retractCommanded` | Independent booleans or null within an optional `relays` object | `true` means an output is commanded on, `false` means commanded off, and null or absence means unavailable. Record measured contact state and motor movement separately. |
| `motorOutputsInhibited` | Boolean or null | `true` means the Nano inhibits physical outputs. `false` means the controller reports no such inhibition. Absence or null means unknown and blocks movement in the app. |
| `movementSource` | `SIMULATION` or `HARDWARE` | Optional, unknown if absent. `SIMULATION` is suitable when outputs are inhibited or when an explicitly configured isolated relay test uses only modeled motion with receiver and winch disconnected. |
| `directions.deployPermitted`, `directions.retractPermitted` | Booleans | Optional, default false. Report interlock permission for each direction, including the current authorized jog direction while it remains permitted. Report start eligibility separately in `allowedCommands` and `motionState`. |
| `capabilities.positionTargets`, `capabilities.jogLease`, `capabilities.autoReady`, `capabilities.benchSettings` | Booleans | Optional, default false. These are separate from `allowedCommands`. Advertise implemented and eligible operations. Only set `autoReady` when required inputs and interlocks are verified. |
| `positionPercent`, `positionKnown`, `positionEstimated`, `calibrated`, `positionReady` | 0–100 finite percent or null and four booleans | Optional, unknown/false by default. For trustworthy interior position use known, calibrated and estimated. Physical targets require `positionTargets:true`, `positionReady:true` and trustworthy position. |
| `targetPercent` | 0–100 finite percent or null | Optional. Null if no target is recorded. |
| `stopLatched` | Boolean | Optional, defaults false. Use true for a controller hold after STOP until a deliberate admissible rearm. |
| `faults` | Array of fault-code strings | Required for movement. Use `[]` when evaluated and clear. Missing, malformed and unknown entries produce an invalid-telemetry fault. |
| `allowedCommands` | Array of operation names | Optional, empty by default. Current permissions can be narrower than installed capabilities. STOP is also available via a verified session independently of this array. |

Known fault codes are `TEMPERATURE_SENSOR`, `WIND_SENSOR`, `INVALID_TELEMETRY`, `CONNECTION_LOST`, `MOVEMENT_TIMEOUT`, `CONFLICTING_COMMANDS`, `CONFLICTING_LIMITS` and `UNEXPECTED_LIMIT`. The app also detects both active limits, both commanded relays, and movement or output reported into an asserted limit. Both arrays support up to 32 strings of up to 64 characters. Status enums and field names are case-sensitive. Send valid telemetry on both success and rejection. Missing or malformed optional telemetry degrades to unavailable or disabled. A bad core status, version mismatch, wrong boot identity or backward uptime prevents normal control.

**Mixed-source status**. Physical upper input asserted, simulated wind and travel, inhibited outputs, unknown position. Only permitted fresh movement away from the upper input is eligible.

```json
{
  "protocolVersion": 2,
  "bootId": "b200000000000001",
  "uptimeMs": 5000,
  "controlMode": "MANUAL",
  "motionState": "STOPPED",
  "upperLimit": {"source":"HARDWARE","active":true},
  "lowerLimit": {"source":"HARDWARE","active":false},
  "temperature": {"source":"HARDWARE","value":176.4,"validity":"VALID"},
  "wind": {"source":"SIMULATION","value":12.5,"validity":"VALID"},
  "relays": {"deployCommanded":false,"retractCommanded":false},
  "motorOutputsInhibited": true,
  "movementSource": "SIMULATION",
  "directions": {"deployPermitted":true,"retractPermitted":false},
  "capabilities": {"positionTargets":false,"jogLease":true,"autoReady":false,"benchSettings":false},
  "positionPercent": null,
  "positionKnown": false,
  "positionEstimated": false,
  "calibrated": false,
  "positionReady": false,
  "stopLatched": false,
  "faults": [],
  "targetPercent": null,
  "allowedCommands": ["STOP","SET_MODE","FULL_DEPLOY","JOG_START"]
}
```

**Faulted status**. Both inputs asserted, a hardware temperature fault, both movement permissions false and outputs commanded off.

```json
{
  "protocolVersion": 2,
  "bootId": "b200000000000001",
  "uptimeMs": 5500,
  "controlMode": "MANUAL",
  "motionState": "STOPPED",
  "upperLimit": {"source":"HARDWARE","active":true},
  "lowerLimit": {"source":"HARDWARE","active":true},
  "temperature": {"source":"HARDWARE","value":null,"validity":"FAULT"},
  "wind": {"source":"SIMULATION","value":12.5,"validity":"VALID"},
  "relays": {"deployCommanded":false,"retractCommanded":false},
  "motorOutputsInhibited": true,
  "movementSource": "SIMULATION",
  "directions": {"deployPermitted":false,"retractPermitted":false},
  "capabilities": {"positionTargets":false,"jogLease":true,"autoReady":false,"benchSettings":false},
  "positionPercent": null,
  "positionKnown": false,
  "positionEstimated": false,
  "calibrated": false,
  "positionReady": false,
  "stopLatched": true,
  "faults": ["CONFLICTING_LIMITS","TEMPERATURE_SENSOR"],
  "targetPercent": null,
  "allowedCommands": ["STOP","SET_MODE"]
}
```

**Calibrated status**. Illustrative commissioning frame. Position is estimated at 38.4%, and percentage targets are ready. Physical Auto still needs its own readiness flag.

```json
{
  "protocolVersion": 2,
  "bootId": "b200000000000001",
  "uptimeMs": 7100,
  "controlMode": "MANUAL",
  "motionState": "STOPPED",
  "upperLimit": {"source":"HARDWARE","active":false},
  "lowerLimit": {"source":"HARDWARE","active":false},
  "temperature": {"source":"HARDWARE","value":176.4,"validity":"VALID"},
  "wind": {"source":"HARDWARE","value":12.5,"validity":"VALID"},
  "relays": {"deployCommanded":false,"retractCommanded":false},
  "motorOutputsInhibited": false,
  "movementSource": "HARDWARE",
  "directions": {"deployPermitted":true,"retractPermitted":true},
  "capabilities": {"positionTargets":true,"jogLease":true,"autoReady":false,"benchSettings":false},
  "positionPercent": 38.4,
  "positionKnown": true,
  "positionEstimated": true,
  "calibrated": true,
  "positionReady": true,
  "stopLatched": false,
  "faults": [],
  "targetPercent": null,
  "allowedCommands": ["STOP","SET_MODE","FULL_DEPLOY","FULL_RETRACT","TARGET_POSITION","JOG_START"]
}
```

### Commands and acknowledgment samples

Each command uses `POST /api/command`. The required envelope is integer `protocolVersion`, strings `sessionId`, `commandId` and `type`. Assign `commandId` in `<sessionId>:<positive increasing integer>` form, starting at 1 for a newly issued session. Payload fields are case-sensitive. The common v2 movement freshness proof is `observedUptimeMs`, a nonnegative integer copied from a recent status frame for that boot. In v1 omit `observedUptimeMs` and `jogId`.

| `type` | Extra request fields | Operation |
| --- | --- | --- |
| `FULL_DEPLOY` | v2 `observedUptimeMs` | Request 100% full travel with explicit permission. |
| `FULL_RETRACT` | v2 `observedUptimeMs` | Request 0% full travel. The controller decides whether unknown-position travel is admissible. |
| `TARGET_POSITION` | `targetPercent` number 0–100 (Android sends whole percent) and v2 `observedUptimeMs` | Use controller-owned calibrated position and direction permission. A target equal to reported position needs no actuation. |
| `SET_MODE` | `mode:"MANUAL"` or `mode:"AUTO"`, plus v2 `observedUptimeMs` for `AUTO` | Controller validates the request, halts prior motion when changing mode and reports selected mode. Physical `AUTO` has its own readiness gate. |
| `STOP` | None | Cancel app/Nano motion and hold AUTO until eligible deliberate rearm. Clear active jog identity. |
| `JOG_START` | `direction:"DEPLOY"` or `"RETRACT"`, plus v2 `observedUptimeMs` | Start one held jog. In v2 use the accepted start `commandId` as the jog identity. |
| `JOG_KEEPALIVE` | v2 `jogId` and `observedUptimeMs` | Renew the currently owned jog lease only. Advertise this operation and keep the active direction permitted while it can be renewed. |
| `JOG_STOP` | None | Existing v1 firmware operation for older clients. The updated app uses STOP on a released or interrupted jog in either protocol. |
| `RESET_SIMULATION` | None | Reset simulation to unknown position and healthy simulated defaults. Expose only with inhibited motor outputs and simulated movement. Preserve physical input readings. |
| `TEST_SCENARIO` | `scenario` string | `NORMAL`, `HOT`, `COOL`, `HIGH_WIND`, `TEMPERATURE_FAILURE`, `WIND_FAILURE`, `UNKNOWN_POSITION`. Expose only with inhibited motor outputs and simulated movement. Apply scenarios only to simulated channels. |
| `ACK_FAULTS` | None | Acknowledge recovered causes. Active faults still inhibit motion. Position confidence requires separate evidence. |

Session examples (`POST /api/session`), then v2 heartbeat (`POST /api/heartbeat`). Replace session and uptime with live values from the board.

```json
{"protocolVersion":2,"action":"OPEN"}
```


```json
{"protocolVersion":2,"action":"CLOSE","sessionId":"s200000000000001"}
```


```json
{"protocolVersion":2,"sessionId":"s200000000000001","observedUptimeMs":5000}
```

Version 1 uses the same OPEN and CLOSE keys with `protocolVersion:1`. Its heartbeat body is `{"protocolVersion":1,"sessionId":"s000000000000001"}`. HTTP 200 OPEN returns the session ID. Ordinary heartbeats and CLOSE return the status envelope without a new ID. OPEN must reject a conflicting active session until it closes or expires.

Sample HTTP 200 OPEN response for v2:

```json
{
  "protocolVersion": 2,
  "accepted": true,
  "reason": "Controller session opened",
  "sessionId": "s200000000000001",
  "info": {
    "protocolVersion": 2,
    "deviceId": "solarshade-001122334455",
    "deviceName": "SolarShade-ESP32",
    "firmwareVersion": "next-bench",
    "hardwareMode": "MIXED_BENCH",
    "dataSource": "ESP32_CONTROLLER",
    "ipAddress": "192.168.4.1",
    "bootId": "b200000000000001",
    "uptimeMs": 4950
  },
  "state": {
    "protocolVersion": 2,
    "bootId": "b200000000000001",
    "uptimeMs": 5000,
    "controlMode": "MANUAL",
    "motionState": "STOPPED",
    "upperLimit": {"source":"HARDWARE","active":true},
    "lowerLimit": {"source":"HARDWARE","active":false},
    "temperature": {"source":"HARDWARE","value":176.4,"validity":"VALID"},
    "wind": {"source":"SIMULATION","value":12.5,"validity":"VALID"},
    "relays": {
      "deployCommanded": false,
      "retractCommanded": false
    },
    "motorOutputsInhibited": true,
    "movementSource": "SIMULATION",
    "directions": {
      "deployPermitted": true,
      "retractPermitted": false
    },
    "capabilities": {
      "positionTargets": false,
      "jogLease": true,
      "autoReady": false,
      "benchSettings": false
    },
    "positionPercent": null,
    "positionKnown": false,
    "positionEstimated": false,
    "calibrated": false,
    "positionReady": false,
    "stopLatched": false,
    "faults": [],
    "targetPercent": null,
    "allowedCommands": ["STOP","SET_MODE","FULL_DEPLOY","JOG_START"]
  }
}
```

Sample HTTP 200 heartbeat response for v2:

```json
{
  "protocolVersion": 2,
  "accepted": true,
  "reason": "Heartbeat accepted",
  "state": {
    "protocolVersion": 2,
    "bootId": "b200000000000001",
    "uptimeMs": 5360,
    "controlMode": "MANUAL",
    "motionState": "STOPPED",
    "upperLimit": {"source":"HARDWARE","active":true},
    "lowerLimit": {"source":"HARDWARE","active":false},
    "temperature": {"source":"HARDWARE","value":176.4,"validity":"VALID"},
    "wind": {"source":"SIMULATION","value":12.5,"validity":"VALID"},
    "relays": {
      "deployCommanded": false,
      "retractCommanded": false
    },
    "motorOutputsInhibited": true,
    "movementSource": "SIMULATION",
    "directions": {
      "deployPermitted": true,
      "retractPermitted": false
    },
    "capabilities": {
      "positionTargets": false,
      "jogLease": true,
      "autoReady": false,
      "benchSettings": false
    },
    "positionPercent": null,
    "positionKnown": false,
    "positionEstimated": false,
    "calibrated": false,
    "positionReady": false,
    "stopLatched": false,
    "faults": [],
    "targetPercent": null,
    "allowedCommands": ["STOP","SET_MODE","FULL_DEPLOY","JOG_START"]
  }
}
```


Sample v2 command bodies. The examples cover every motion and mode operation and show fault acknowledgment. Each code block is a separate request. Use the current session, next sequence and latest uptime. Confirm current eligibility for each operation.
```json
{
  "protocolVersion": 2,
  "sessionId": "s200000000000001",
  "commandId": "s200000000000001:1",
  "type": "FULL_DEPLOY",
  "observedUptimeMs": 5000
}
```


```json
{
  "protocolVersion": 2,
  "sessionId": "s200000000000001",
  "commandId": "s200000000000001:2",
  "type": "FULL_RETRACT",
  "observedUptimeMs": 5200
}
```


```json
{
  "protocolVersion": 2,
  "sessionId": "s200000000000001",
  "commandId": "s200000000000001:3",
  "type": "TARGET_POSITION",
  "targetPercent": 37,
  "observedUptimeMs": 5400
}
```


```json
{
  "protocolVersion": 2,
  "sessionId": "s200000000000001",
  "commandId": "s200000000000001:4",
  "type": "SET_MODE",
  "mode": "MANUAL"
}
```


```json
{
  "protocolVersion": 2,
  "sessionId": "s200000000000001",
  "commandId": "s200000000000001:5",
  "type": "JOG_START",
  "direction": "DEPLOY",
  "observedUptimeMs": 6000
}
```


```json
{
  "protocolVersion": 2,
  "sessionId": "s200000000000001",
  "commandId": "s200000000000001:6",
  "type": "JOG_KEEPALIVE",
  "jogId": "s200000000000001:5",
  "observedUptimeMs": 6210
}
```


```json
{
  "protocolVersion": 2,
  "sessionId": "s200000000000001",
  "commandId": "s200000000000001:7",
  "type": "STOP"
}
```


```json
{
  "protocolVersion": 2,
  "sessionId": "s200000000000001",
  "commandId": "s200000000000001:8",
  "type": "SET_MODE",
  "mode": "AUTO",
  "observedUptimeMs": 7200
}
```


```json
{
  "protocolVersion": 2,
  "sessionId": "s200000000000001",
  "commandId": "s200000000000001:9",
  "type": "ACK_FAULTS"
}
```

Sample v1 diagnostic and jog bodies. Use the same common envelope for other v1 operations, omitting the two v2 fields.
```json
{"protocolVersion":1,"sessionId":"s000000000000001","commandId":"s000000000000001:1","type":"RESET_SIMULATION"}
```


```json
{"protocolVersion":1,"sessionId":"s000000000000001","commandId":"s000000000000001:2","type":"TEST_SCENARIO","scenario":"TEMPERATURE_FAILURE"}
```


```json
{"protocolVersion":1,"sessionId":"s000000000000001","commandId":"s000000000000001:3","type":"ACK_FAULTS"}
```


```json
{"protocolVersion":1,"sessionId":"s000000000000001","commandId":"s000000000000001:4","type":"JOG_START","direction":"RETRACT"}
```


```json
{"protocolVersion":1,"sessionId":"s000000000000001","commandId":"s000000000000001:5","type":"JOG_KEEPALIVE"}
```


```json
{"protocolVersion":1,"sessionId":"s000000000000001","commandId":"s000000000000001:6","type":"JOG_STOP"}
```

**HTTP 200, accepted STOP**. The nested current `state` separately reports the controller stopped and both output commands off.

```json
{
  "protocolVersion": 2,
  "commandId": "s200000000000001:7",
  "accepted": true,
  "reason": "Stopped; AUTO held until explicit SET_MODE",
  "state": {
    "protocolVersion": 2,
    "bootId": "b200000000000001",
    "uptimeMs": 7200,
    "controlMode": "MANUAL",
    "motionState": "STOPPED",
    "upperLimit": {"source":"HARDWARE","active":false},
    "lowerLimit": {"source":"HARDWARE","active":false},
    "temperature": {"source":"HARDWARE","value":176.4,"validity":"VALID"},
    "wind": {"source":"HARDWARE","value":12.5,"validity":"VALID"},
    "relays": {"deployCommanded":false,"retractCommanded":false},
    "motorOutputsInhibited": false,
    "movementSource": "HARDWARE",
    "directions": {"deployPermitted":true,"retractPermitted":true},
    "capabilities": {"positionTargets":true,"jogLease":true,"autoReady":false,"benchSettings":false},
    "positionPercent": 38.4,
    "positionKnown": true,
    "positionEstimated": true,
    "calibrated": true,
    "positionReady": true,
    "stopLatched": true,
    "faults": [],
    "targetPercent": null,
    "allowedCommands": ["STOP","SET_MODE","FULL_DEPLOY","FULL_RETRACT","TARGET_POSITION","JOG_START"]
  }
}
```

**HTTP 422, rejected mode selection**. The matching ID and valid current `state` let Android report the rejection. Mode remains Manual.

```json
{
  "protocolVersion": 2,
  "commandId": "s200000000000001:8",
  "accepted": false,
  "reason": "Physical AUTO prerequisites unavailable",
  "state": {
    "protocolVersion": 2,
    "bootId": "b200000000000001",
    "uptimeMs": 7250,
    "controlMode": "MANUAL",
    "motionState": "STOPPED",
    "upperLimit": {"source":"HARDWARE","active":false},
    "lowerLimit": {"source":"HARDWARE","active":false},
    "temperature": {"source":"HARDWARE","value":176.4,"validity":"VALID"},
    "wind": {"source":"HARDWARE","value":12.5,"validity":"VALID"},
    "relays": {"deployCommanded":false,"retractCommanded":false},
    "motorOutputsInhibited": false,
    "movementSource": "HARDWARE",
    "directions": {"deployPermitted":true,"retractPermitted":true},
    "capabilities": {"positionTargets":true,"jogLease":true,"autoReady":false,"benchSettings":false},
    "positionPercent": 38.4,
    "positionKnown": true,
    "positionEstimated": true,
    "calibrated": true,
    "positionReady": true,
    "stopLatched": true,
    "faults": [],
    "targetPercent": null,
    "allowedCommands": ["STOP","SET_MODE","FULL_DEPLOY","FULL_RETRACT","TARGET_POSITION","JOG_START"]
  }
}
```

## 3. States and timing

### Android controls

Position convention is fully retracted at 0% and fully deployed at 100%. In between, the device must report the estimate as derived from travel time. Before trustworthy calibration or after independent remote movement for which the Nano cannot maintain a trustworthy estimate, report position unknown and withhold position targets. A normally closed switch input can assert when the wire opens. Firmware must inhibit motion in the unsafe direction and independently decide whether a trusted physical reference exists. Android uses the controller's reported confidence.

Phone Demo runs locally after explicit data-source selection. In a Nano session the app displays the board's reported mode and motion. It keeps command acceptance and output commands separate from motion state. STOP remains a single action when a session can carry the request, independent of mode. Position confidence still comes from controller status. Reconnect, app restart and foreground return require a fresh movement request.

| Item | Implemented or measured behavior |
| --- | --- |
| Status poll | Android waits **350 ms** between heartbeat exchanges while a verified session is current. Serializing exchanges and reading the response add elapsed time. `state` in the response is the poll result. |
| HTTP timeout | Android sets **700 ms connect** and **700 ms socket read** as separate socket bounds. A complete exchange can take longer than either bound. Delivery and controller action are unknown if the response is lost. |
| Stale cutoff | **1,000 ms** since Android received the last valid status, using elapsed time. The 100 ms foreground tick invalidates stale display. Command gating checks age at send time. Readings, reported mode/motion, capabilities and target permission go unavailable. STOP remains offered while a verified session can send it. |
| V2 authorization freshness | Android requires a status younger than **650 ms** to send movement or select Auto and carries the last controller timestamp as `observedUptimeMs`. Receipt age on the phone is an additional gate. The Nano checks proof age on its own clock. |
| Jog gesture | Android sends a single `JOG_START` at an eligible pointer-down. **0 ms** hold delay. A hold maintains intent only until release, leaving the button, cancellation, screen/navigation change or app pause. The older **2,000 ms** continuous hold was a one-time confirmation. |
| Jog renewal | Android waits **200 ms** between keepalive exchanges after an accepted start, only while the direction is held and the original session remains current. V2 sends the accepted start ID as `jogId`. |
| Release and background | Android cancels renewals and requests `STOP` for an owned jog, including if release precedes the start ACK. App pause tears down the verified session, requests STOP when motion needs stopping, attempts `CLOSE` and releases Wi-Fi. Wi-Fi selection and permission prompts can pause the Activity before verification. A verified STOP outcome requires a correlated response. |
| Reconnect and boot | New app processes require deliberate connection and a new session. Android discards old intent and rejects changed boot identity or backward uptime. A settled controller-owned Auto mode can continue independently of app session closure, subject to controller rules. |
| v1 firmware timing | Existing 0.2.0 simulation uses **650 ms** jog expiry and **1,800 ms** manual session expiry from controller receipt. The independent control task targets a **10 ms** period. The WebAssembly harness tested the sketch's timing logic. |
| v2 timing for the next sketch | Require valid same-session uptime proof, with age from 0 up to but below **650 ms**, on heartbeat and any v2 request using `observedUptimeMs`. Bound the jog deadline at **observedUptimeMs + 650 ms** and the manual-session/full/target deadline at **observedUptimeMs + 1,200 ms**. The Nano owns both. Never calculate a new full lease from packet arrival. |

In v2, seed the initial session deadline at OPEN from the controller's own uptime. Then reject a proof from the future, a different boot/session, or one already expired. Return fresh current status for normal heartbeat/hold traffic. Fresh heartbeat proof can extend the active manual session deadline. A repeated proof gives the same absolute deadline. Jog renewal is available only while the exact `jogId` is still active and permitted in the current session. Stop at either applicable expiry. A new jog requires its own eligible start and higher sequence. After an ambiguous movement, Auto selection or STOP result, Android requires an accepted STOP or a new deliberate session before additional movement. Status still describes what the controller reports.

**Proposed disconnect timing budget.** A proof emitted before Wi-Fi loss bounds the requested jog lease to **650 ms** and the manual full/target lease to **1,200 ms** after the last valid proof. The design allows **10 ms** for the next controller tick and leaves up to **790 ms** of the **2,000 ms** total for scheduling overrun, output processing, relay release and measurement uncertainty in the longest case. Firmware must enforce the expiry independently of HTTP and verify that delayed traffic cannot extend it. These figures allocate a budget. Cut-to-contact-release latency and boot/reconnect contact behavior require physical measurement.

### Rules owned by the Nano

- Initialize both outputs inactive and maintain startup inhibit until configured interlocks are verified. Guard mutually exclusive outputs and direction changes in the controller's output layer. No command or phone setting can arm hardware, set polarity, or directly drive a pin.
- Enforce direction permissions with real input validity, directional limits, wind, mode, motion conflict and configured safeguards. Android requires recognized data for both limits, an output-inhibit state and a movement source. If relay outputs can energize or motion is physical, it also requires two reported physical limit inputs, both relay-command booleans and valid sensor readings. During isolated Manual testing those sensor readings can be simulated. While both limits are active, report `CONFLICTING_LIMITS`, inhibit both directions and make both outputs inactive. After recovery, permit a fresh request only after the controller reports it allowed.
- Stop safely when a movement deadline, jog lease or manual-session lease expires. Enforce travel watchdogs and limits even when the HTTP handler stalls. After restart, require a fresh session and report unknown physical position until a trustworthy reference is established.
- Apply the wind threshold before temperature demand in Auto. Physical Auto requires verified live inputs, validated calibration and independent protective interlocks. The firmware's `capabilities.autoReady` attests to these prerequisites. Android also checks live hardware limit and sensor sources and reading readiness for physical Auto. `positionReady` specifically gates percentage targets. Keep physical Auto disabled during isolated and mixed simulated bench steps. Simulation AUTO remains available in the existing v1 simulator and Phone Demo where supported.
- Assign lease and sequence checks to the same serialized operation as relay intent. Cached duplicate acknowledgments may describe the original outcome, with current state, and must not reapply it. A fresh STOP clears active jog ownership. A renewal may only extend the still-current jog identified by the accepted start. After Wi-Fi loss, a reconnect or heartbeat must never restore the previous movement.

## 4. Bench matrix

Use an isolated bench setup first. Record phone model and Android version, Nano firmware and boot ID, the actual configuration and time-stamped API/Serial observations. For contact tests, record a separate electrical measurement. Keep the winch and factory receiver disconnected throughout these steps.

| Step | Controller setup | Phone action and expected result | Evidence and current result |
| --- | --- | --- | --- |
| 1. Physical limit switches with simulated motion | Independent physical switch inputs, simulated movement, motor outputs inhibited. Start with both switches released and validate active/inactive polarity. | Connect, read both limits, press upper, then lower, then both. Each input updates independently. Upper blocks retract. Lower blocks deploy. Both report fault and inhibit both. With only one held, a fresh command away from it can run only if direction is still permitted. STOP, then release the switches. Also disconnect a switch input and record what the Nano can detect. | Log each switch condition, `upperLimit`, `lowerLimit`, direction permissions, fault and actual command ACKs. Confirm outputs stay inactive throughout. Mixed-source fixtures cover the app's response to these reports. **Physical bench pending.** |
| 2. Physical temperature | Verify the delivered PT1000 probe and MAX31865 board first. Use a suitable reference for temperature comparison. Keep wind simulated or unavailable with its own reported source. | Read collector temperature with hardware source and valid status. Compare to the reference, switch °F/°C, then simulate a probe fault or remove probe power safely. App shows a sensor fault or unavailable status as reported, never a substitute number. Restore a healthy reading and inspect recovery. | Record hardware part numbers/configuration, reference and reported readings, fault/recovery state and independent wind source. **Bench pending.** |
| 3. Isolated relay channels | Verify relay interface, inactive level and deploy/retract mapping first. Run a bench configuration with only isolated relay contacts available for measurement and with receiver and winch physically disconnected. Configure only this local bench mode to report `motorOutputsInhibited:false` while permitting isolated relay commands. | In Manual, use normal confirmed Deploy/Retract or hold-to-jog when allowed. Compare acceptance and each commanded output with the isolated contact reading. STOP or release/cancel. Check Auto/hardware inhibition and attempts into each active limit. | Record `accepted`, motion/source telemetry, each commanded bit, inhibition and separately measured contacts. Check that opposing contacts never engage together. **Bench pending.** |

### Endpoint direction matrix

This table assumes fresh and valid input reports, Manual selected, no other block, and a fresh request from stopped. Apply the same direction checks to full travel, jog and directional physical targets. A matching controller capability and permission are also required to act.

| Upper/retracted input | Lower/deployed input | Fresh retract | Fresh deploy | Controller result |
| --- | --- | --- | --- | --- |
| Inactive | Inactive | Permit if reported | Permit if reported | Both eligible subject to other safeguards |
| Active | Inactive | Inhibit | Permit only if explicitly reported | Upper limit assertion |
| Inactive | Active | Permit only if explicitly reported | Inhibit | Lower limit assertion |
| Active | Active | Inhibit | Inhibit | `CONFLICTING_LIMITS`, both outputs inactive |
| Unavailable or stale | Any | Inhibit physical motion | Inhibit physical motion | Display stale/unavailable and resolve before fresh actuation |
| Any | Unavailable or stale | Inhibit physical motion | Inhibit physical motion | Display stale/unavailable and resolve before fresh actuation |

### Disconnect acceptance for isolated contacts

1. Verify the contact pair for both directions while idle, and log the controller boot/session IDs. Keep the other channel monitored throughout. Start a permitted hold-to-jog, then cut Wi-Fi while continuing to hold. Record the timestamp of the cut and the physical contact release. Repeat in both directions and across multiple heartbeat/jog phases, including just after a successful renewal.
2. Repeat with app-controlled full/target movement, where calibrated targets are supported on a suitable disconnected-winch fixture. Record worst observed latency against the **2.0 s** target, with timing instrument resolution and the exact firmware configuration. Include any delayed-request or stalled-HTTP scenario the bench can reproduce. Contact timing is pending physical measurement.
3. Let the old session expire and restore connectivity. Both contacts must remain inactive through reconnection, a new session, and release of any previously held touch. Observe the API bits and contacts independently. Start motion only after a fresh deliberate command. Repeat for app background, screen exit, process restart and Nano reboot. Verify no unexpected contact pulse at boot.

## 5. Open hardware inputs for the next .ino

No provisional pin map appears in the Android project's sketch or notes under `docs`. The checked-in .ino sets up Wi-Fi, Serial and simulation only. Record a sourced map for the actual assembled unit before assigning pins.

| Input or design decision | Required bench evidence |
| --- | --- |
| Upper/lower limit inputs | Actual Nano pin numbers and pin-numbering mode, connector map, normally closed contact and pull configuration, active level and debounce. Identify what an open wire, disconnected switch and simultaneous assertions look like. Distinguish safe directional inhibition from a trustworthy calibrated endpoint. |
| Relay interface and direction | Identify output pins, inactive/active polarity, voltage/current/isolation requirements, contact wiring and verified channel-to-direction map. Confirm both outputs off at boot and on guard expiry and prevent simultaneous energization in hardware/controller logic. |
| Collector temperature | Confirm exact received RTD probe and MAX31865 breakout, PT1000 setting/reference resistor, 2/3/4-wire probe configuration, board jumpers, SPI pins and fault reporting. Validate the reading against a reference before use in Auto. |
| Wind | Confirm sensor model, input/interface and pins, conversion to mph, calibration, sample/validity criteria and fault behavior. Simulated wind cannot qualify physical Auto. |
| Travel | Measure deploy and retract times independently under the intended conditions. Define calibration/reference acquisition and when it is invalidated. The old sketch's 20 s/20 s durations and its temperature/wind thresholds are simulation examples. |
| Independent BADLAND factory remote | Its movement, position and output requests are unobservable through the existing sketch. Establish whether the receiver shares each directional limit, cutoff, stop and motion watchdog. Record what happens when the remote is used independently and simultaneously with the Nano. Invalidate position after unobservable remote motion whenever the estimate cannot be trusted. App STOP covers app/Nano-controlled functions only until remote behavior is independently verified. |

### Single-sketch checklist

- Preserve the AP, token, routes and session envelope. Implement v2 response fields and command validation, and collect matching JSON and ACK fixtures before a physical run.
- Separate switch, temperature and wind source settings from the movement simulation setting and from the physical output inhibit. Begin with physical switches, independently simulated temperature/wind as needed, simulated movement and physical outputs inhibited. In a later isolated contact configuration, confirm the Nano owns only the intended relay path and both the receiver and winch remain disconnected.
- Implement and log controller-owned boot/session/jog IDs, actuator ownership, anti-replay sequencing, independent expiry and a safe fault path. Revalidate limits, resources and fault status on every command and control tick.
- Fit the verified hardware map and sensor driver. Confirm polarity with disconnected contacts, then measure the watchdog and direction matrix.
- Keep target motion unavailable until the controller has a reliable reference and validated calibration. Keep physical Auto unavailable until real inputs and interlocks qualify. Commission the independent receiver and winch separately after the isolated bench gates pass.

Report file: `E:\Anything Home PC\ShadeController\EMET4400_App_Firmware_Handoff.md`.
