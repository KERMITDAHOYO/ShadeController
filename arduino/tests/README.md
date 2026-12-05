# Firmware software checks

Run the live harness from the project root:

```powershell
.\arduino\tests\Run-LiveHarness.ps1
```

The harness compiles the production sketch with the installed ArduinoJson library to WebAssembly. Its Arduino clock, ADC, GPIO, Wi-Fi, HTTP, NVS and FreeRTOS interfaces are test doubles. The diagnostic configuration, loaded-output configuration and Auto configuration are exercised in separate processes. The Auto variant uses an artificial disconnect band for the test only. The production sketch derives its band from verified hardware evidence and ships with Auto inhibited.

The diagnostic run emits `live-info.json`, `live-status.json`, `live-settings.json`, `live-rejection-ack.json` and `live-settings-ack.json` from the sketch serializers and handlers. The Android JVM tests use those files to check the wire contract. Set `-EmscriptenRoot` and `-ArduinoJsonInclude` if needed. The older `Run-BenchHarness.ps1` and bench fixtures record the v1 test workflow and require its original sketch.

A separate Arduino CLI compile uses the official `arduino:esp32:nano_nora` target. The harness checks control logic, protocol replies and GPIO commands in software. Relay release, mechanical travel, independent stops, fault response and timing on the assembled prototype require their own observations.

