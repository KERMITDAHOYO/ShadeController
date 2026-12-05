# Solar Shade Controller

Android Studio app and Arduino Nano ESP32 firmware for the EMET 4400 solar shade. The Nano reports live switch, relay command, sensor and position state over local Wi-Fi. Manual and Auto share that controller.

- Open this directory in Android Studio. The app uses Kotlin, Compose and Material 3. The minimum Android version is API 26.
- The Nano entry point is [Solar_Shade_Controller.ino](arduino/Solar_Shade_Controller/Solar_Shade_Controller.ino). Use the Arduino Nano ESP32 board target.
- Use the [setup guide](docs/LIVE_SETUP.md), [verification record](docs/LIVE_VERIFICATION.md), [v3 protocol](docs/LIVE_PROTOCOL.md) and [pinout and wiring trace](docs/LIVE_WIRING.md) for this version. The older bench reports and screenshots show previous builds.

The checked-in commissioning build reports live inputs with movement outputs and Auto inhibited. See the wiring trace for the exact evidence still needed from the prototype.

## Open on another computer

Clone the repository and open the cloned root folder in Android Studio. Let Studio set up its local Android SDK path, install Android SDK Platform 37 if prompted, and sync using the included Gradle wrapper and Java 25 toolchain. The app, resources, tests, and Nano sketch are all in the checkout.

To build an APK, run `gradlew.bat :app:assembleDebug` on Windows or `./gradlew :app:assembleDebug` on macOS or Linux. The APK appears at `app/build/outputs/apk/debug/app-debug.apk`. For the Nano board package and Arduino library versions, see the [setup guide](docs/LIVE_SETUP.md).

