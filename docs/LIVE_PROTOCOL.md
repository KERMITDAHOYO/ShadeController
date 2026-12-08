# Nano controller protocol v3

The Android app connects to the selected Nano Wi-Fi network at `192.168.4.1`, using authenticated HTTP on port 80. GET requests are bodyless. POST requests use UTF-8 `application/json`. Every route requires the separate `X-Shade-Token` header. The app rejects v1, v2 and any board that fails live v3 identity checks. Connection requires operator action.

| Method and route | Request | Response |
| --- | --- | --- |
| GET `/api/info` | Empty | `protocolVersion:3`, `deviceId`, `deviceName`, `firmwareVersion`, `hardwareMode:"LIVE_CONTROLLER"`, `dataSource:"REAL_HARDWARE"`, `motorOutputsEnabled`, `ipAddress`, `bootId`, `uptimeMs` |
| GET `/api/status` | Empty | Current status object |
| POST `/api/session` | `protocolVersion`, `action:"OPEN"` or `action:"CLOSE"` plus current `sessionId` for CLOSE | ACK with `state`. OPEN includes `info` and a new `sessionId`. |
| POST `/api/heartbeat` | `protocolVersion`, `sessionId`, `observedUptimeMs` | ACK with `state` |
| POST `/api/command` | `protocolVersion`, `sessionId`, `commandId`, `type` and command fields | ACK with `state` and matching `commandId` |
| GET `/api/settings` | Empty | Current persisted thresholds, wind calibration, travel pair and revision |
| POST `/api/settings` | `protocolVersion`, `sessionId`, `observedUptimeMs`, `revision` and complete editable settings fields | ACK with authoritative settings and state |

An ACK includes `protocolVersion`, boolean `accepted`, `reason` and `state`. The client validates session and boot identity, ordered request IDs and capability state. A transport failure can leave a requested physical outcome unconfirmed. A control response is never evidence of relay contact position or verified physical placement.

## Commands

All commands use a strictly increasing `commandId` of the form `<sessionId>:<sequence>`. A command requiring proof carries an `observedUptimeMs` emitted by the current session and still within the controller's freshness window. The Nano owns the timers and interlocks.

| Type | Additional fields |
| --- | --- |
| `STOP` | None. Stops Nano-owned motion and latches the Auto pause. |
| `SET_MODE` | `mode:"MANUAL"` or `"AUTO"`. AUTO additionally needs proof and board readiness. |
| `FULL_DEPLOY`, `FULL_RETRACT` | Proof |
| `TARGET_POSITION` | Proof and integer `targetPercent` from 0 through 100 |
| `JOG_START` | Proof, `direction:"DEPLOY"` or `"RETRACT"`, `purpose:"JOG"`, `"REHOME"`, `"CAL_DEPLOY"` or `"CAL_RETRACT"` |
| `JOG_KEEPALIVE` | Proof plus `jogId` equal to the active JOG_START command ID |
| `JOG_STOP` | Ends the held move. It cannot start another move. |
| `CAL_BEGIN` | Proof and stopped Manual. Begins a staged full-stroke run. |
| `CONFIRM_ENDPOINT` | Proof and `endpoint:"UPPER"` or `"LOWER"` matching the pending controller stage |
| `CAL_ABORT` | Discards the staged run and keeps the saved calibration pair. |
| `ACK_FAULTS` | Requests clearing resolved faults. |

The response provides the current movement and separately the commanded outputs. `positionPercent` is null until an endpoint is trusted. An interior percentage is an estimate based on Nano travel timing. A held Re-home with the upper switch asserted requests physical verification without energizing a relay. Completing verification of the upper return after both strokes updates the travel pair together.

## Status and settings

The status object includes `bootId`, `uptimeMs`, `controlMode`, `motionState`, `positionPercent`, `positionKnown`, `positionEstimated`, `calibrated`, `positionReady`, `targetPercent`, and `stopLatched`. The two limit records each carry `source:"HARDWARE"` and `active` (boolean or null). The temperature record carries `unit:"CELSIUS"`, and wind carries `unit:"MPH"`. Both include `source:"HARDWARE"`, `validity` and nullable `value`. The raw wind fields are `windMillivolts`, `windSampleValid`, `windAverageMillivolts`, `windAverageSamples`, `windAverageMinMillivolts`, `windAverageMaxMillivolts` and `windAverageId`.

The remaining groups are `relays` (deploy/retract commanded bits), `directions` (deploy/retract permission), `capabilities` (position targets, jog lease, Auto and settings), `motorOutputsInhibited`, `movementSource`, `autoBlockedReason`, `outputsCommissioned`, `autoCommissioned`, `settingsRevision`, `faults` and `allowedCommands`. `calibration` includes the current `stage`, nullable `endpointPending`, a short `message` and nullable candidate stroke durations in seconds.

The writable settings are:

- `deployThresholdC`, `retractThresholdC`, `highWindMph`, `highWindMillivolts`
- `windZeroMillivolts`, `windMphPerMillivolt`
- `windReferenceMillivolts`, `windReferenceMph`, `windCheckMillivolts`, `windCheckMph`
- `windCalibrated`, `protectivePathsVerified`, `windDisconnectVerified`

Android computes gain as measured reference mph divided by the difference between reference and zero voltage. It checks a second speed and calculates the high-wind voltage from the saved gain. The firmware validates the record and owns persistent storage. Settings readback includes `revision`, `deploySeconds`, `retractSeconds`, `calibrated`, `jogTimeoutMs` and `sessionTimeoutMs`. The two travel times are only written by the verified endpoints workflow. The two verification booleans are retained in v3 settings and read back unchanged on a successful save. Auto authorization uses the firmware commissioning flags, measured disconnect band and live eligibility.

The independent Nano limits are 650 ms for the active hold and 1200 ms for the manual session. The normal Android heartbeat renews the manual session. It does not renew the held action. App stop, release and close are bounded by delivery. Expiry is enforced by the firmware control task.

