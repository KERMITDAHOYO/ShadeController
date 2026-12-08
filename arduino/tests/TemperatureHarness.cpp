#include <iostream>
#include <stdexcept>
#include "../Solar_Shade_Controller/Solar_Shade_Controller.ino"

uint32_t testMillis = 0;
static unsigned checks = 0;
static void check(bool result, const char* message) {
  ++checks;
  if (!result) throw std::runtime_error(message);
}
static void resetProbe(float measured = 25.0f, uint8_t eepromHigh = 0x4b, uint8_t eepromLow = 0x46) {
  testMillis = 10;
  thermometer = OneWire();
  thermometer.present = true;
  thermometer.measuredCelsius = measured;
  thermometer.eeprom[0] = eepromHigh;
  thermometer.eeprom[1] = eepromLow;
  thermometer.powerCycle();
  temperatureAcquisition = TemperatureAcquisition();
  controller.temperature = Reading();
  controller.temperatureAt = 0;
}
static void start() { serviceTemperature(testMillis); }
static void finish() {
  testMillis = static_cast<uint32_t>(temperatureAcquisition.next);
  serviceTemperature(testMillis);
}
static void mustFault(const char* explanation) {
  check(controller.temperature.validity == Validity::Fault, explanation);
  check((currentFaults() & FaultTemperature) != 0, "Invalid temperature remains an Auto fault input");
}
int main() {
  try {
    check(SHADE_ENABLE_DS18B20 == 1, "Compile temperature harness with DS18B20 enabled");
    setup();

    resetProbe(25.125f);
    start();
    check(temperatureAcquisition.converting, "Verified conversion starts");
    check(controller.temperature.validity == Validity::Unavailable, "Startup POR value is never published before conversion");
    check(thermometer.convertCommands == 1, "One conversion per acquisition");
    check(thermometer.scratch[2] != thermometer.eeprom[0] && thermometer.scratch[3] != thermometer.eeprom[1],
        "Volatile marker differs from actual EEPROM pair");
    testMillis = static_cast<uint32_t>(temperatureAcquisition.next - 1);
    serviceTemperature(testMillis);
    check(controller.temperature.validity == Validity::Unavailable, "Wait complete 12-bit conversion interval");
    finish();
    check(controller.temperature.validity == Validity::Valid && controller.temperature.value == 25.125f,
        "Fresh CRC-proven temperature is reported");
    check(thermometer.skipCommands == 0 && thermometer.selectCommands > 0, "Sensor reads use identified ROM, not broadcast");
    check(thermometer.copyCommands == 0 && thermometer.poweredWrites == 0, "No EEPROM writes or parasite-power drive");
    check(thermometer.eeprom[0] == 0x4b && thermometer.eeprom[1] == 0x46, "Alarm EEPROM is unchanged");

    resetProbe(85.0f);
    start(); finish();
    check(controller.temperature.validity == Validity::Valid && controller.temperature.value == 85.0f,
        "A genuine fresh 85 C conversion remains valid");
    testMillis += 100; start(); finish();
    check(controller.temperature.validity == Validity::Valid && controller.temperature.value == 85.0f,
        "Repeated genuine 85 C readings are not blanket-rejected");

    resetProbe(30.0f);
    thermometer.ignoreConvert = true;
    start();
    check(!temperatureAcquisition.converting, "A lost Convert command cannot establish conversion proof");
    mustFault("CRC-valid 85 C POR register is rejected when no busy phase occurs");

    resetProbe(30.0f);
    start();
    thermometer.powerCycle(); // Probe reset during the in-flight conversion, Nano did not reset.
    finish();
    mustFault("Probe POR during conversion loses marker and cannot publish default 85 C");

    resetProbe(60.0f);
    start();
    testMillis = static_cast<uint32_t>(temperatureAcquisition.next);
    check(thermometer.read_bit() == 1, "Physical conversion completed before later POR");
    check(thermometer.scratch[0] == 0xc0 && thermometer.scratch[1] == 0x03, "Completed register had genuine 60 C");
    thermometer.powerCycle();
    serviceTemperature(testMillis);
    mustFault("Probe POR after completed conversion but before readout cannot become Auto input");

    resetProbe(85.0f, 0xa5, 0x5a);
    start(); finish();
    check(thermometer.recallCommands == 2, "Alternate probe handles EEPROM equal to first marker");
    check(controller.temperature.validity == Validity::Valid && controller.temperature.value == 85.0f,
        "EEPROM marker coincidence does not reject a proved genuine 85 C");
    check(thermometer.copyCommands == 0, "Marker coincidence recovery never copies to EEPROM");

    resetProbe(85.0f);
    thermometer.ignoreRecall = true;
    start();
    check(!temperatureAcquisition.converting && thermometer.convertCommands == 0,
        "A missed EEPROM Recall cannot make an old RAM marker a trusted baseline");
    mustFault("No verified EEPROM baseline fails closed");

    resetProbe();
    thermometer.ignoreWrite = true;
    start();
    mustFault("Unacknowledged volatile scratchpad write fails closed");

    resetProbe();
    thermometer.stuckBusy = true;
    start(); finish();
    mustFault("Conversion still busy at its deadline fails closed");

    resetProbe();
    start();
    thermometer.badScratchCrc = true;
    finish();
    mustFault("Completed conversion with corrupt scratchpad CRC fails closed");

    resetProbe();
    start();
    thermometer.scratch[2] ^= 1;
    thermometer.updateCrc();
    finish();
    mustFault("CRC-valid changed volatile marker still invalidates the conversion");

    resetProbe();
    thermometer.badRomCrc = true;
    start();
    mustFault("Corrupt device ROM is rejected");
    check(thermometer.convertCommands == 0, "Corrupt ROM is never converted");

    resetProbe();
    thermometer.address[0] = 0x10;
    thermometer.address[7] = OneWire::crc8(thermometer.address, 7);
    start();
    mustFault("Wrong 1-Wire sensor family is rejected");

    resetProbe();
    thermometer.secondDevice = true;
    start();
    mustFault("Ambiguous multi-device commissioned bus is rejected");
    check(thermometer.convertCommands == 0, "Ambiguous bus receives no conversion command");

    resetProbe();
    thermometer.externallyPowered = false;
    start();
    mustFault("External VDD is required; no parasite fallback");
    check(thermometer.convertCommands == 0 && thermometer.poweredWrites == 0, "Unsupported power mode receives no strong pull-up");

    resetProbe();
    thermometer.present = false;
    start();
    mustFault("Disconnected probe reports fault");

    resetProbe(126.0f);
    start(); finish();
    mustFault("CRC-valid temperature outside DS18B20 range is rejected");

    resetProbe(-55.0f);
    start(); finish();
    check(controller.temperature.validity == Validity::Valid && controller.temperature.value == -55.0f,
        "Negative range endpoint is retained");

    std::cout << "DS18B20 acquisition regression checks passed: " << checks << "\n";
    return 0;
  } catch (const std::exception& error) {
    std::cerr << "DS18B20 regression failed: " << error.what() << "\n";
    return 1;
  }
}
