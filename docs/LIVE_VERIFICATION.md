# Verification record · December 5, 2026

The installed Android project and the Nano ESP32 sketch now speak live protocol v3. The supplied sketch, identified as 0.3.1-relay-bench, supplied the pin assignments, active-HIGH relay convention and session and hold design. It contained simulated measurements and a disabled optional MAX31865 driver. The v3 delivery therefore starts in an inhibited commissioning configuration. The D7 DS18B20 driver is present, with activation awaiting probe and pull-up verification.

| Check | Observed result |
| --- | --- |
| Android build | Installable debug APK, application ID `com.example.solarshadecontroller`, version 3.0, minimum API 26. |
| JVM tests | 30 passed. Coverage includes generated sketch frames and save ACK, mismatched protocol, command correlation, lost and rejected command handling, no movement replay, and settings readback. |
| API 37 emulator | 33 passed with zero failures or skips. Coverage includes offline launch, preference persistence, all three tabs, mode and movement confirmation, exact targets, stable jog controls at compact size and larger type, guided calibration and diagnostics. Connected actions used fixture-backed state. |
| Installed APK offline walk | Opened Dashboard, Control, Target & jog, Device, Winch Calibration, Wind Calibration and Diagnostics on the emulator. Captures are in `build/reports/live-ui`. |
| Android lint | 0 errors and 20 warnings. See the generated lint report. |
| Nano compile | Target `arduino:esp32:nano_nora`, board package 2.0.18-arduino.5, ArduinoJson 7.4.3 and OneWire 2.3.8. Sketch used 776,365 bytes of flash and 57,960 bytes of global RAM. |
| Actual sketch harness | 29 diagnostic, 87 motion and 97 Auto assertions passed with test doubles. Covered startup, leases, relay direction exclusion, endpoint confirmation, aborted-run retention, atomic paired travel save, settings persistence, stale revision rejection, high-wind priority and Auto hold after a simulated unplugged signal. |
| Hardware inventory | The Android device list contained the API 37 emulator. The Arduino CLI listed COM1 and no Nano. The Wi-Fi scan did not show `SolarShade-ESP32`. |
| Connected rig commissioning | Pending actual Nano and phone, de-energized terminal evidence and the assembled rig. See the [wiring and pinout](LIVE_WIRING.md) and [test sequence](LIVE_SETUP.md). |

The firmware harness executes the real sketch's serializers, routes and controller functions. Timing, GPIO, ADC and flash behavior come from test doubles. The app uses captured sketch-generated JSON and injected controller frames for its live-state checks. Physical Wi-Fi, live probes, contact release, travel and the receiver and remote scope require checks on the prototype. No upload or powered test was performed.

The build evidence is in `live-verified-android.log`, `live-wire-verified.log`, `live-nano-final.log` and `live-harness-final.log`.

- Android APK SHA-256 `9514469c9f144f863275ff3e49614c6e35c630d3107c2e02269a6eee493d676b`
- Nano sketch SHA-256 `3292b520e25d809bc0e81dc6b50e6481222a2cc1a458daee52d58dea8f282f96`

