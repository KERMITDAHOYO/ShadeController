# USB-powered Nano ESP32 bench setup

This version connects the Android app to a **USB-powered Arduino Nano ESP32** and exchanges simulated telemetry and movement commands over the Nano's own Wi-Fi access point. All sensors, movement and endpoint states on the board are simulated. **No relay, motor, limit switch, sensor or other external wiring is required or supported by this firmware.**

Keep only the USB-C cable attached to the board. The sketch contains no motor/relay GPIO actuation path, even if a configuration flag is edited. Network Stop is a software request and is not a physical emergency stop.

## 1. Install the official Nano ESP32 tools

1. Open Arduino IDE 2. On this PC it is installed at `C:\Users\jeff5\AppData\Local\Programs\Arduino IDE`.
2. Open **Tools → Board → Boards Manager**. Search for **Arduino ESP32 Boards** by **Arduino** and install **2.0.18-arduino.5**. This is the official Nano ESP32 package used for this project; retain the existing AVR package if present.
3. In **Tools → Board → Arduino ESP32 Boards**, select **Arduino Nano ESP32**. Do not select the classic AVR Nano or an arbitrary ESP32-S3 development board.
4. Open Library Manager, search for **ArduinoJson** by Benoit Blanchon, and install **7.4.2**. WiFi, WebServer, Arduino core and ESP32 system headers come from the board package; no separate Wi-Fi library is needed.
5. Leave the board's default USB mode (**Normal mode / TinyUSB**) and pin numbering selected. The verified board definition enables USB CDC at startup.

Arduino's [Nano ESP32 guide](https://docs.arduino.cc/tutorials/nano-esp32/getting-started/) identifies the official board-package workflow. See [ArduinoJson's installation guide](https://arduinojson.org/v7/how-to/install-arduinojson/) for Library Manager; explicitly select the project's pinned 7.4.2 version rather than changing versions during a demonstration.

The installed CLI identifies the board as `arduino:esp32:nano_nora`, maintained by Arduino, with USB VID `2341` / PID `0070`. On this PC the following targeted installs were performed successfully:

```powershell
$taskArduinoCli = 'C:\Users\jeff5\AppData\Local\Programs\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe'
& $taskArduinoCli core install arduino:esp32@2.0.18-arduino.5 --no-overwrite
& $taskArduinoCli lib install ArduinoJson@7.4.2
& $taskArduinoCli board details --fqbn arduino:esp32:nano_nora
```

## 2. Open, inspect and upload the single sketch

Open this complete single-file sketch in Arduino IDE:

`E:\Anything Home PC\ShadeController\arduino\Solar_Shade_Controller\Solar_Shade_Controller.ino`

The folder and `.ino` basename match Arduino's sketch naming requirement. It is a reference subfolder of the existing Android project and is not a Gradle module.

Check the configuration near the top before uploading:

| Setting | Bench value |
| --- | --- |
| `SIMULATE_SENSORS` | `true` |
| `SIMULATE_MOVEMENT` | `true` |
| `ENABLE_MOTOR_OUTPUTS` | `false` |
| `SERIAL_DEBUG` | `true` |
| Wi-Fi SSID | `SolarShade-ESP32` |
| Development Wi-Fi password | `shade123` |
| Separate development API token | `shade-api` |
| AP address / HTTP port | `192.168.4.1` / `80` |

The Wi-Fi password and API token are separate credentials. These defaults are development examples. If changed in the sketch, enter the matching values in the app's Device screen. Do not print credentials in Serial Monitor or save them in diagnostic screenshots. They must be changed and the communication security reviewed before any future physical integration. HTTP headers and bodies lack end-to-end encryption even though access-point Wi-Fi is password protected.

Connect the Nano by a USB **data** cable, select its actual USB port in Arduino IDE, click **Verify**, then **Upload**. Upload replaces the board's currently running sketch; identify the intended Nano first. COM1 and Bluetooth COM ports are not evidence of a Nano. If no USB port appears, check the data cable and Arduino's board/USB troubleshooting guidance before attempting recovery or erasing anything. This development run does not upload or erase a board.

A compile-only command, requiring no connected board, is:

```powershell
& $taskArduinoCli compile --fqbn arduino:esp32:nano_nora 'E:\Anything Home PC\ShadeController\arduino\Solar_Shade_Controller'
```

## 3. Confirm board startup in Serial Monitor

Open Serial Monitor at **115200 baud**, then briefly reset the uploaded board if the startup banner has already passed. The program continues running with Serial Monitor closed.

Check the reported firmware version, simulation flags, **motor outputs disabled**, AP SSID, actual AP IP, and server startup result. Use the reported IP in the app; a failed AP/server startup is not a successful board connection. The expected default IP is `192.168.4.1`.

The example board model uses temperature **170–180 °F**, wind **10–20 mph**, and gradual deterministic variation about once a second. Initial example policy thresholds are deploy **177 °F**, retract **173 °F**, and high wind above **25 mph**. Deployment and retraction examples are **20 s** each. These values are not measured collector limits or winch calibration.

## 4. Build and open the Android app

Open the existing Android project at `E:\Anything Home PC\ShadeController`, sync Gradle, and run the `app` configuration on an Android phone. The existing package remains `com.example.solarshadecontroller` and minimum SDK remains 26.

```powershell
$env:JAVA_HOME = 'E:\Anything Home PC\Android_Studio\jbr'
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
```

**PHONE DEMO** is the local Android simulator; it can be used without Wi-Fi or a board. **ESP32 SIMULATION** is board-generated simulation and requires a deliberately established, verified board session. **REAL HARDWARE — FUTURE** remains unavailable. Opening or restarting the app never initiates board Wi-Fi connection or resumes a prior movement command.

## 5. Deliberately connect from Device

1. In the app's **Device** screen, select **ESP32 Simulation**. Enter the AP password and separate API token. Keep the configured address at **192.168.4.1** and confirm the board reports that same address. This bench build deliberately allows cleartext HTTP only to that fixed AP address; using another IP requires a coordinated firmware, Android protocol and network-security configuration change. Credentials are held in app memory, not written to diagnostics or persistent settings.
2. Tap **Find Nearby Device**. On Android 10+ the app uses the system Wi-Fi request/approval flow for `SolarShade-ESP32`; it does not run a custom scan at startup. Approve the intended board. If Android warns that the network has no internet, keep the local connection for this bench session.
3. Grant permissions when explicitly requested by that action. Android 13+ uses **Nearby Wi-Fi devices**; older supported request APIs require location permission where the OS requires it. On Android 17/API 37 the app also requests **local-network access** before direct board communication. Permission denial must leave the app disconnected and explain the problem. [Android Wi-Fi permissions](https://developer.android.com/develop/connectivity/wifi/wifi-permissions), [local-network permission](https://developer.android.com/privacy-and-security/local-network-permission).
4. Tap **Connect** to authenticate/verify the board if the selected Wi-Fi is ready. Wi-Fi association alone is not an authenticated Arduino session. Confirm matching device name, firmware, uptime and `BENCH_SIMULATION` / `SIMULATED_ESP32` indicators before using controls.
5. On Android 8–9/API 26–28, follow the app's manual Wi-Fi Settings fallback: join the board AP in Android Settings, return, and deliberately tap **Connect**. Do not assume a saved OS Wi-Fi association authorizes this app.

Board HTTP requests use the explicitly selected Android `Network`, so cellular internet cannot silently take the place of the local Wi-Fi route. The app releases its network request and stops polling/heartbeats on explicit **Disconnect**. A new connection always requires another deliberate action; there is no automatic reconnect or command replay.

## 6. Exercise commands and see them arrive

Select **Manual** and confirm any requested mode change. Firmware initially reports **position unknown**, with no reliable percentage. Tap **Retract**, then **Confirm**. Let the simulated full retraction finish to establish the upper endpoint and known 0% reference. Percentage targets remain disabled until that reference exists.

Open **Target & jog** from Controls. Enter a whole percentage from **0 to 100**, tap **Set Position**, and confirm the selected percentage. The **25%**, **50%** and **75%** shortcuts populate the entry without sending a request. Tap **Deploy**, then confirm, for full deployment. **Cancel** submits no proposed movement command; Confirm submits once. Compare app telemetry with Serial Monitor's accepted command, movement and target/end messages. **Stop** needs one tap. Switching between **Manual** and **Automatic** also requires confirmation; the displayed mode remains the mode reported by the Nano.

Hold **Deploy Jog** or **Retract Jog** to move only while the control is held; jogs do not use confirmation dialogs. Release, cancel the touch or move outside to request `JOG_STOP`; keepalives maintain only the active held jog. Navigating away, app backgrounding or a dropped network cancels the phone's control activity. The board independently expires jog movement after the configured **650 ms** keepalive timeout and phone-initiated full/target movement after the configured **1800 ms** manual-session timeout. AUTO policy remains on the Nano and is independent of phone presence.

In **Settings**, select **°F/°C** and **mph/km/h** and save preferences. Readings and both temperature/wind threshold editors use those selections. Readings display one decimal; switching units preserves the full-precision physical thresholds. Preferences survive app restart. The Nano still exchanges Fahrenheit/mph fields; its settings remain RAM-only, separate from the persisted local app settings.

Serial diagnostics report accepted/rejected commands and reasons, state changes, endpoints, simulated position and timeout events without flooding every status poll. A separate 10 ms FreeRTOS control task owns simulation/watchdog updates; network and USB output run outside its state lock, with bounded log buffering. The app waits for board acknowledgments/state and does not label an HTTP delivery success as accepted motion. Actual board scheduling and timeout margins still require the physical checks below.

Use [the bench checklist](BENCH_TEST_CHECKLIST.md) to exercise failures and record physical results. API paths, exact fields and authentication are defined by [BENCH_PROTOCOL.md](BENCH_PROTOCOL.md) and matching source; a desktop test server is not a Nano and must not be reported as physical communication evidence.

## If a bench step fails

- **No Nano USB port:** use a USB data cable and identify the official Nano port. Do not upload to the Bluetooth or ACPI ports listed in the development inventory.
- **No nearby AP / permission denied:** confirm the board's startup reports a successful AP, keep Wi-Fi enabled, grant the requested OS permission, then deliberately retry Find or Connect. API 29–32 devices may also require Android location services for their Wi-Fi request flow.
- **Wi-Fi connected but no verified API:** use `192.168.4.1`, check the separate API token, and retain the local network despite its lack of internet. Wi-Fi approval alone never verifies firmware or an authenticated session.
- **Another session still active:** disconnect the other phone or wait beyond the 1800 ms session expiry, then tap Connect again. The app intentionally does not reconnect or replay commands automatically.
- **Unknown position / interrupted homing:** clear recovered fault causes and acknowledgments as shown in Device, select MANUAL, and complete a new full retraction while the app remains foregrounded. An incomplete retraction does not manufacture a known reference.
- **Board reboot / incompatible firmware:** reconnect deliberately after checking firmware/protocol information. Do not override a rejection that reports real outputs or an incompatible schema.

## Verification status for this development run

Arduino IDE 2.3.10 and bundled Arduino CLI 1.5.1 are available. Official Arduino ESP32 Boards 2.0.18-arduino.5 and ArduinoJson 7.4.2 were installed and the official Nano board definition was verified. The final complete sketch, including its independent FreeRTOS control task, **compiled successfully** for `arduino:esp32:nano_nora` with exit code 0: **770,653 bytes / 24% flash**, **57,512 bytes / 17% global RAM**, with 270,168 bytes reported available for locals. Evidence: `arduino-compile-final.log`.

The earlier bench-integration Android run passed **57 JVM tests** and **19 API 37 emulator tests**, with lint reporting **0 errors and 18 warnings**. That run predates the current dialog/unit UI changes; see [UI_CONTROL_UPDATES](UI_CONTROL_UPDATES.md) and current Gradle reports for the newer implementation/validation. All four actual-sketch WASM harness configurations passed in the bench-integration run, totaling **9,056 assertion checks** with network, clock, Serial and FreeRTOS test doubles. These checks do not establish physical phone-to-Nano communication or real watchdog timing. See [the earlier engineering report](BENCH_ENGINEERING_REPORT.md) for those results and limitations.

Initial USB/CLI inventory identified no Nano ESP32: COM1 is the ACPI communications port, and COM3/COM4 are Bluetooth serial links. No sketch has been uploaded, and no physical phone-to-Nano or Serial Monitor command reception is claimed. Compilation, local simulator tests, JSON tests and desktop HTTP fixtures are separate evidence from an actual USB-powered Nano bench pass.
