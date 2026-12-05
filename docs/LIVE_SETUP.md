# Live controller setup and verification

## Prepare the software

Open the existing Android Studio project and use the installed Studio JBR. The debug APK is built at `app/build/outputs/apk/debug/app-debug.apk`.

```powershell
$env:JAVA_HOME = 'E:\Anything Home PC\Android_Studio\jbr'
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --console=plain
```

Select **Arduino Nano ESP32** (`arduino:esp32:nano_nora`) in Arduino IDE. The installed board package is Arduino ESP32 Boards 2.0.18-arduino.5, with ArduinoJson 7.4.3 and OneWire 2.3.8. The single sketch uses the core's Wi-Fi, WebServer and Preferences libraries. Keep Arduino Core Debug Level at None so request headers are not emitted.

Use the checked-in commissioning configuration for live input diagnostics with the winch power isolated. The D7 DS18B20 reader requires the confirmed probe, powered 3.3 V supply and pull-up. Match the loaded-output and Auto commissioning decisions to the recorded protection and wiring evidence. See the [wiring trace](LIVE_WIRING.md).

The commissioning flags are in the sketch. `SHADE_ENABLE_DS18B20` requires verification of the D7 probe circuit. `SHADE_ENABLE_LOADED_OUTPUTS` requires verification of the output wiring, physical stop paths and inactive reset state. Auto additionally requires `SHADE_ENABLE_AUTO`, `SHADE_VERIFIED_PROTECTIVE_PATHS`, `SHADE_VERIFIED_WIND_DISCONNECT` and a measured disconnect range in `SHADE_WIND_OPEN_MIN_MV` and `SHADE_WIND_OPEN_MAX_MV`. If unplugged and normal voltages overlap, keep Auto inhibited until the signal or independent continuity sensing can discriminate them. After recording the evidence, the authenticated settings transaction must also carry the matching true verification flags. A wind recalibration clears the saved wind-disconnect verification and requires another recorded check before Auto can be ready.

## Connect and inspect

1. In Device, enter the sketch's Wi-Fi credentials and separate API token. Press **Connect** and approve Android's local Wi-Fi request. Android 8–9 uses the legacy Wi-Fi settings path where required. The Nano AP is `SolarShade-ESP32` at `192.168.4.1`. The APK starts offline and waits for Connect.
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

