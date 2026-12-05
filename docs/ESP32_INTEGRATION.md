# ESP32 integration status

The USB-powered **ESP32 Simulation** transport and single-file firmware are now implemented. The previous proposal has been replaced by the matching [BENCH_PROTOCOL](BENCH_PROTOCOL.md), [setup instructions](BENCH_SETUP.md), and [physical test checklist](BENCH_TEST_CHECKLIST.md).

This is real local HTTP/session code for a genuine Nano ESP32, with simulated board sensors/movement and permanently unavailable motor outputs. It is separate from the preserved Phone Demo simulator. The current [engineering report](BENCH_ENGINEERING_REPORT.md) distinguishes compiled/emulated/behavioral verification from physical phone-to-board checks.

## What remains before real hardware

A later expressly approved implementation must establish device provisioning and stronger authenticated encrypted transport, verified low-current factory winch-controller interface, electrical isolation/protection, safe output states, real sensor and travel calibration, fail-safe limit wiring and debounce/polarity, direction interlocks, hardware motor disconnect, movement/stall detection, command/watchdog behavior on real hardware, and independent factory-remote position invalidation.

Do not connect or drive the BADLAND motor directly from Android or treat the bench code as approved hardware protection. Real operating thresholds and wind response must be validated for the actual mechanism. No real-hardware data mode or motor GPIO implementation is enabled by this version.
