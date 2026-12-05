# Architecture and bench control boundaries

## State ownership

`ShadeViewModel` selects one source through the existing `ShadeRepository`: `DemoShadeRepository` for Phone Demo, or `Esp32ShadeRepository` for a deliberately initiated Nano bench session. `ShadeState` is immutable and distinguishes Phone Demo from `SIMULATED_ESP32`. Connected board identity is separate from simulated sensor/movement provenance. Real hardware is unavailable.

The Activity owns permission prompts and launches Android's supported Wi-Fi request only after a user action. The Wi-Fi adapter is inert on construction; observing its StateFlow does not request a network. SDK 29+ uses WifiNetworkSpecifier, API26–28 uses an explicit system Wi-Fi fallback. SDK33+ nearby permissions and SDK37 local-network permission are requested only from Find/Connect. No startup connection or auto-reconnect exists.

`BenchNetwork` wraps the selected Android Network. Every HTTP operation uses that Network's openConnection; no process-wide binding or default/cellular routing is assumed. Cleartext and the client URL are constrained to192.168.4.1. Tokens/passwords stay in memory and out of saved state, DataStore and diagnostics.

## Android flow

Four primary destinations share one ViewModel. Target & jog is a child of Controls. Screens dispatch events; no screen owns movement timers. Phone Demo's existing pure Kotlin ShadeEngine uses monotonic elapsed time and the ViewModel's single cancellable tick loop. Remote tick is deliberately inert: board-reported frames alone change remote position, mode and motion.

Bench connection phases are disconnected, requesting Wi-Fi, Wi-Fi ready, verifying, connected and error. Wi-Fi selection is not board authentication. Verification checks protocol v1, device identity/boot ID, BENCH_SIMULATION, SIMULATED_ESP32, disabled physical outputs, settings and a fresh authenticated session. Bad JSON, contradictory state, unsafe configuration, lost network or reboot invalidate telemetry/capabilities. They never trigger an automatic retry or replay.

One serialized exchange mutex orders command ACKs and heartbeats. Commands carry session-bound increasing IDs and are never retried automatically. Separate local pending-request state deduplicates in-flight commands/settings saves without replacing controller state. Stop changes the movement epoch so older queued movement/mode intents cannot send later. Jog keepalive awaits each bounded exchange rather than accumulating a backlog. Stop/Jog Stop can be sent even before a start ACK has advertised a jog capability. HTTP delivery and accepted commands are distinct; the app never optimistically claims movement or Stop completion.

Full Deploy, Retract, exact targets and Manual/Automatic selection use one shared confirmation-dialog state. Cancel sends no proposed command; Confirm rechecks current interlocks before submitting once. Target input accepts whole percentages from 0 through 100; shortcuts only populate it. Stop, navigation, backgrounding, connection/source changes and invalid interlocks dismiss stale proposals. Jog alone remains press-and-hold: a shared cancellation epoch, pointer release/cancellation/out-of-bounds handling and lifecycle changes terminate it. A fixed-height status area and stable readout/button geometry prevent status updates from moving the held jog controls. Leaving a verified session's foreground releases it; firmware remains responsible for bounded expiry. OS approval dialogs during network selection are not treated as an active motor session.

## Nano ownership and deadlines

The complete production program is one `.ino`. WiFi/WebServer/ArduinoJson provide local AP HTTP/JSON. A10ms FreeRTOS control task and recursive engine mutex own simulated integration, AUTO policy and lease expiry. HTTP body parsing and socket/Serial writes occur outside the state lock. A bounded nonblocking log queue prevents closed Serial Monitor or slow USB output from freezing control updates.

The public initial position is UNKNOWN, while an internal plant variable enables deterministic homing. Full simulated retraction uses its full configured duration before exposing confirmed0%. No intermediate unknown estimate is displayed. Known travel integrates direction-specific millis elapsed time, clamps endpoints and retains interior estimated position on Stop. Sensor values originate on the Nano at approximately1Hz and are explicitly simulated Fahrenheit/mph values.

Blocking faults/invalid sensors take priority over Stop hold, wind, endpoints and AUTO hysteresis. Manual high wind inhibits/halts deployment and requires explicit permitted retraction. AUTO high wind requests the example retraction response, subject to faults/Stop. Temperature hysteresis preserves prior intent between thresholds. Phone full/target movement needs an authenticated live lease (default1800ms); jog has an independent650ms lease that ordinary heartbeat cannot refresh. AUTO is firmware-owned and does not need phone presence. Closing/losing a phone session stops only phone-owned movement; AUTO remains independent unless the operator explicitly issues Stop.

Duplicate ACK caching plus a high-water command counter reject replay even after cache eviction. Duplicate jog/session commands cannot renew leases. Recovered fault acknowledgment does not invent a reference. Reset returns Nano simulation to UNKNOWN.

## Persistence and future hardware

DataStore retains non-sensitive app preferences, including °F/°C and mph/km/h selections, and Phone Demo settings. Threshold editors and readings use the selected units; canonical values retain full precision when display units change. Local temperature thresholds/state use Celsius and wind uses mph. Nano telemetry and settings remain Fahrenheit/mph at the wire boundary, with explicit conversion for display/editing. Connected Nano settings use a separate validated HTTP update and remain volatile on the board. Calibration changes stop movement and invalidate intermediate references as needed. Protocol details are in [BENCH_PROTOCOL](BENCH_PROTOCOL.md); UI changes are documented in [UI_CONTROL_UPDATES](UI_CONTROL_UPDATES.md).

No pin initialization, digital/PWM output or relay implementation exists in the firmware. motorOutputsEnabled remains false even if ENABLE_MOTOR_OUTPUTS is edited. Unavailable sensors are null when SIMULATE_SENSORS=false; movement commands are rejected when SIMULATE_MOVEMENT=false. Real electrical interfaces, sensors, limit switches, stall detection and hardware disconnects remain future work. Neither software deadlines nor an unwired limit switch constitute hardware protection.
