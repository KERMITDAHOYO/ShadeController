# Bench HTTP/JSON protocol v1

This is the implemented Android/Nano contract. The Nano owns simulated position, sensors and AUTO decisions. Every HTTP endpoint requires `X-Shade-Token`. HTTP is local plaintext development transport, not end-to-end encrypted. No real motor-output implementation exists.

AP: `SolarShade-ESP32`, development WPA2 password `shade123`, fixed address `192.168.4.1:80`. Separate development API token: `shade-api`. Change both constants for your bench. Neither credential is logged or stored by the Android app; the development defaults are prefilled after app process recreation.

All JSON request bodies include integer `protocolVersion:1`. All responses include it. JSON types, availability flags, source, boot identity and disabled physical outputs are validated by Android. All response bodies are bounded to 32 KiB; no redirect or automatic command retry is allowed.

| Method | Path | Request / response |
|---|---|---|
| GET | `/api/info` | Protected device information object below. No session required. |
| POST | `/api/session` | `{protocolVersion:1,action:"OPEN"}` creates one random server session; returns `{protocolVersion,accepted,reason,sessionId,info,state}`. `action:"CLOSE",sessionId` releases it and halts phone-owned movement, leaving independently owned AUTO behavior intact. |
| GET | `/api/status` | Protected status object. No session required. |
| POST | `/api/heartbeat` | `{protocolVersion:1,sessionId}` -> `{protocolVersion,accepted,reason,state}`. Renews manual-session lease only, never the jog lease. |
| POST | `/api/command` | `{protocolVersion:1,sessionId,commandId,type,...}` -> `{protocolVersion,commandId,accepted,reason,state}`. HTTP delivery and command acceptance are separate. |
| GET | `/api/settings` | Protected settings object below. |
| POST | `/api/settings` | `{protocolVersion:1,sessionId,deployThresholdF,retractThresholdF,highWindMph,deploySeconds,retractSeconds}` -> `{protocolVersion,accepted,reason,settings,state}`. Validate all values before changing any. |

Successful requests use HTTP 200. Malformed JSON uses 400; invalid token 401; invalid/session conflict 409; rejected semantic command 422. Rejected requests include readable reasons. Tokens/passwords never appear in events or Serial logs.

`commandId` is `<sessionId>:<increasing integer>`, starting at 1 per session. A bounded duplicate ACK cache and high-water sequence reject replay beyond the cache. Repeated jog starts/keepalives must not renew their lease through replay. Android never retries or queues commands across reconnection.

Commands:

- `FULL_DEPLOY`, `FULL_RETRACT`, `STOP`.
- `TARGET_POSITION`, with numeric `targetPercent` in 0..100 (Android accepts whole percentages and offers 25,50,75 shortcuts).
- `JOG_START`, with `direction:"DEPLOY"` or `"RETRACT"`; `JOG_KEEPALIVE`; `JOG_STOP`.
- `SET_MODE`, with `mode:"AUTO"` or `"MANUAL"`.
- `RESET_SIMULATION` resets to unknown position with healthy simulated inputs.
- `TEST_SCENARIO`, with `scenario:"NORMAL"`, `"HOT"`, `"COOL"`, `"HIGH_WIND"`, `"TEMPERATURE_FAILURE"`, `"WIND_FAILURE"`, or `"UNKNOWN_POSITION"`.
- `ACK_FAULTS` clears only recovered causes and never creates a position reference.

Info fields: `protocolVersion` integer, `deviceId`, `deviceName`, `firmwareVersion`, `hardwareMode:"BENCH_SIMULATION"`, `dataSource:"SIMULATED_ESP32"`, `motorOutputsEnabled:false`, `simulateSensors`, `simulateMovement`, `ipAddress`, `bootId` (random each boot), `uptimeMs`.

Status fields: `protocolVersion`, `dataSource:"SIMULATED_ESP32"`, `hardwareMode:"BENCH_SIMULATION"`, `bootId`, `controlMode:"MANUAL"|"AUTO"`, `motionState:"STOPPED"|"DEPLOYING"|"RETRACTING"`, `positionPercent:number|null`, `positionKnown`, `positionEstimated`, `calibrated`, `temperatureF:number|null`, `temperatureAvailable`, `windMph:number|null`, `windAvailable`, `upperLimitActive`, `lowerLimitActive`, `targetPercent:number|null`, `motorOutputsEnabled:false`, `simulatedRelay1`, `simulatedRelay2`, `stopLatched`, `faults:[code]`, `allowedCommands:[type]`, `uptimeMs`.

Unknown position requires `positionKnown:false`, `positionPercent:null`, `positionEstimated:false`, both simulated endpoint flags false. Homing retraction may move internally while the exposed position remains unknown; only reaching the simulated upper endpoint establishes 0%. Intermediate percentages remain estimated. Sensor-unavailable values are null, with matching false availability flags. No field represents real collector/wind/limit measurements in this firmware.

Settings fields: `protocolVersion`, `deployThresholdF` (example177), `retractThresholdF` (173), `highWindMph` (25), `deploySeconds` (20), `retractSeconds` (20), `jogTimeoutMs` (650), `sessionTimeoutMs` (1800). Thresholds are examples, not approved operating limits. Board settings are RAM-only this version.

Fault codes: `TEMPERATURE_SENSOR`, `WIND_SENSOR`, `INVALID_TELEMETRY`, `CONNECTION_LOST`, `MOVEMENT_TIMEOUT`, `CONFLICTING_COMMANDS`, `CONFLICTING_LIMITS`, `UNEXPECTED_LIMIT`. Unknown codes fail closed on Android.

Android heartbeat cadence350ms, jog keepalive200ms; firmware defaults session timeout1800ms and jog timeout650ms. Lost sessions stop phone-owned full/target/jog movement; heartbeat cannot keep a released jog moving. AUTO is firmware-owned and remains independent. STOP holds AUTO until an explicit mode selection re-arms it. New app processes always start disconnected, and Android never reconnects automatically. On explicit disconnect, release the Wi-Fi request and session, clear allowed commands and position confidence, and require a new deliberate connection.

Settings validation: thresholds -40..300 °F, deployment at least0.5 °F above retraction; wind1..100 mph; each travel time1..300s. Normal sensor generation stays170..180 °F/10..20 mph; explicit HOT/COOL/HIGH_WIND scenarios can cross that normal range. In MANUAL, high wind inhibits and halts deployment; permitted retraction is deliberate. In AUTO, high wind requests the example retraction response subject to faults and Stop hold.

