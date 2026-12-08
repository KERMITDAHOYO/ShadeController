# Live controller setup and verification

## Prepare the software

Open the existing Android Studio project and use the installed Studio JBR. The debug APK is built at `app/build/outputs/apk/debug/app-debug.apk`.

```powershell
$env:JAVA_HOME = 'E:\Anything Home PC\Android_Studio\jbr'
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --console=plain
```

Select **Arduino Nano ESP32** (`arduino:esp32:nano_nora`) in Arduino IDE. The installed board package is Arduino ESP32 Boards 2.0.18-arduino.5, with ArduinoJson 7.4.3 and OneWire 2.3.8. The single sketch uses the core's Wi-Fi, WebServer and Preferences libraries. Keep Arduino Core Debug Level at None so request headers are not emitted.

The current v3 sketch starts stopped in Manual. Before using it with winch power connected, use the existing rig's isolated test setup to check both switches, relay polarity and release, and the physical stop paths against the [wiring trace](LIVE_WIRING.md). The D7 temperature reader expects one externally powered DS18B20 with a 3.3 V data pull-up. Set `SHADE_ENABLE_LOADED_OUTPUTS` to `0` for an input-only build.

Auto requires `SHADE_ENABLE_AUTO`, `SHADE_VERIFIED_PROTECTIVE_PATHS`, `SHADE_VERIFIED_WIND_DISCONNECT` and the measured unplugged range in `SHADE_WIND_OPEN_MIN_MV` and `SHADE_WIND_OPEN_MAX_MV`. Record the actual board's readings with the cable unplugged and across its normal operating range. A divider estimate does not establish a disconnect band. The firmware checks the configured band against the saved zero, reference, check and trip voltages on every Auto eligibility check. The Android app can still save calibration and thresholds using the existing v3 settings format.

The travel direction toward an asserted NC input stops immediately. The input at the departure end must release within `SHADE_DEPARTURE_RELEASE_TIMEOUT_MS`. The 2,000 ms default is a guard to verify against the mechanism's measured release time. A timeout latches a motion fault and invalidates the position.

With the existing NC-only wiring, Auto pauses at each endpoint for physical verification. Select Manual, verify the endpoint in **Winch Calibration**, then select Auto again. If the limit switches also have verified normally open (NO) contacts, `SHADE_UPPER_NO_PIN` and `SHADE_LOWER_NO_PIN` support optional separate inputs. Each switch keeps COM at Nano GND and its existing NC input. Connect its NO terminal to a verified unused 3.3 V Nano digital input and set the matching macro to that Arduino pin label. Both macros default to `-1`. When enabled, Auto can continue across strokes once the endpoint is corroborated by the NC and NO pair. The NC still stops the relay before verification. A contact disagreement pauses Auto and latches a fault. The contacts share a mechanism and complement the independently verified protective stop paths.

## Connect and inspect

1. In Device, press **Connect** and approve Android's local Wi-Fi request. The default Wi-Fi credentials and API token come from the sketch when building the APK. Use **Connection details** to edit and save overrides if the uploaded Nano sketch uses different values. Android 8–9 uses the legacy Wi-Fi settings path where required. The Nano AP is `SolarShade-ESP32` at `192.168.4.1`. The APK starts offline and waits for Connect.
2. Verify the firmware version, D3/D4, A0 voltage and commanded relay states in **Device → Diagnostics**. **Firmware update needed** means the app received an unsupported version and did not start a command session.
3. With winch power isolated, record each switch independently, the physical inactive signal and relay release for both channels, and the readings after unplugging the wind sensor. Relay status is a GPIO command. A meter or measured indicator at the actual contacts is needed to establish physical release.

## Calibrate when ready

- **Winch Calibration.** Use Manual. Select **Begin calibration**, hold **Re-home** to the upper limit and verify the actual top position. If the upper input is asserted already, the controller waits for physical verification with the relay off. Hold **Deploy** to the lower switch and verify the endpoint. Observe the required winch rest before holding **Retract** to the upper switch. Confirm the physical return endpoint to save both travel times together. A failed or interrupted run keeps the last saved pair. Use the standalone **Re-home** button after controller restart or motion made outside the Nano's tracking.
- **Wind Calibration.** Confirm the A0 voltage changes when the cups spin. Capture **Set zero** with the cups still and the average settled. Measure the same steady airflow with a reference meter and capture its mph. Repeat with a distinct second speed. The app checks the computed slope against the second reading and sends the calibration and high-wind trip point as one save. Board acknowledgment and readback establish whether the save succeeded.
- **Control.** Choose display units under Device. Save hot deploy, cool retract and high wind under Auto settings. Enable Auto only when the Nano reports readiness and the travel path is safe. Stop pauses Auto until you deliberately select Auto again. App Stop controls Nano-owned motion. Confirm the scope of any independent remote and the installed cutoff during commissioning.

## Acceptance record

| Check | Evidence to record |
| --- | --- |
| APK and sketch | Build target, package/library versions, test counts, APK/sketch hashes. |
| Local Wi-Fi | Real phone and Nano versions, connection over the Nano AP, reported live state, deliberate reconnect with no replay. |
| Isolated electrical checks | Input states, output inactive on startup, actual relay release on Stop/release/loss, no simultaneous contacts, measured timeout. |
| Windows/emulator | Offline state, three tabs, target/mode confirmations, calibration screen steps, held controls with compact size and larger text. |
| Travel | Observed upper/lower direction, complete stroke times, interrupted-run retention, persistence after reboot, Re-home, approximate midpoint after a 50% command. |
| Sensors | DS18B20 versus reference, A0 response, zero/reference/check captures, actual unplugged voltage and inhibit result. |
| Auto and remote | Confirmed threshold readback, high-wind priority, safe hold on invalid sensing, Stop latch and remote/cutoff scope. |

See [as-built evidence and open terminals](LIVE_WIRING.md) before commissioning. Record powered observations only after the isolated checks pass. Apply the duty cycle in the manual for the installed winch.

