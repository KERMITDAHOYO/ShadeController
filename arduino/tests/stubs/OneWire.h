#pragma once
// Test-only DS18B20/OneWire emulator. Production uses OneWire 2.3.8.
#include <cstdint>
#include <cstring>
#include <vector>

extern uint32_t testMillis;
struct OneWire {
  bool present = false, externallyPowered = true, secondDevice = false;
  bool badRomCrc = false, badScratchCrc = false;
  bool ignoreConvert = false, ignoreRecall = false, ignoreWrite = false, stuckBusy = false;
  uint8_t eeprom[3] = {0x4b, 0x46, 0x7f};
  uint8_t address[8] = {0x28, 0x12, 0x34, 0x56, 0x78, 0x9a, 0xbc, 0};
  uint8_t scratch[9] = {};
  float measuredCelsius = 25.0f;
  unsigned convertCommands = 0, copyCommands = 0, selectCommands = 0, skipCommands = 0;
  unsigned recallCommands = 0, writeCommands = 0, poweredWrites = 0;
  bool conversionActive = false;
  uint32_t conversionStarted = 0;
  uint8_t lastCommand = 0, readIndex = 0, writeIndex = 0, searchIndex = 0;
  bool selected = false, writing = false;
  std::vector<uint8_t> commands;

  OneWire() {
    address[7] = crc8(address, 7);
    powerCycle();
  }
  void begin(uint8_t) {}
  static uint8_t crc8(const uint8_t* bytes, uint8_t count) {
    uint8_t crc = 0;
    while (count--) {
      uint8_t next = *bytes++;
      for (uint8_t bit = 0; bit < 8; ++bit) {
        const bool mix = (crc ^ next) & 1;
        crc >>= 1;
        if (mix) crc ^= 0x8c;
        next >>= 1;
      }
    }
    return crc;
  }
  void updateCrc() { scratch[8] = crc8(scratch, 8); }
  void setRawTemperature(float celsius) {
    const int16_t raw = static_cast<int16_t>(celsius * 16.0f);
    scratch[0] = uint8_t(raw);
    scratch[1] = uint8_t(uint16_t(raw) >> 8);
    updateCrc();
  }
  void powerCycle() {
    scratch[2] = eeprom[0]; scratch[3] = eeprom[1]; scratch[4] = eeprom[2];
    scratch[5] = 0xff; scratch[6] = 0x0c; scratch[7] = 0x10;
    setRawTemperature(85.0f); // Genuine DS18B20 power-on register, CRC included.
    conversionActive = false; selected = false; writing = false; lastCommand = 0;
  }
  void update() {
    if (conversionActive && !stuckBusy && uint32_t(testMillis - conversionStarted) >= 750) {
      setRawTemperature(measuredCelsius);
      conversionActive = false;
    }
  }
  uint8_t reset() {
    update();
    selected = false; writing = false; lastCommand = 0; readIndex = 0;
    return present ? 1 : 0;
  }
  void reset_search() { searchIndex = 0; }
  bool search(uint8_t* found, bool = true) {
    if (!present || searchIndex >= (secondDevice ? 2 : 1)) return false;
    std::memcpy(found, address, 8);
    if (searchIndex == 1) { found[1] ^= 0x40; found[7] = crc8(found, 7); }
    if (badRomCrc) found[7] ^= 1;
    ++searchIndex;
    return true;
  }
  void select(const uint8_t* requested) {
    ++selectCommands;
    selected = present && std::memcmp(requested, address, 8) == 0;
  }
  void skip() { ++skipCommands; selected = present; }
  void write(uint8_t value, uint8_t power = 0) {
    if (power) ++poweredWrites;
    if (!selected) return;
    if (writing) {
      if (!ignoreWrite) scratch[2 + writeIndex] = value;
      if (++writeIndex == 3) { writing = false; updateCrc(); }
      return;
    }
    commands.push_back(value);
    lastCommand = value;
    if (value == 0x4e) { ++writeCommands; writing = true; writeIndex = 0; }
    else if (value == 0xbe) readIndex = 0;
    else if (value == 0xb8) {
      ++recallCommands;
      if (!ignoreRecall) {
        scratch[2] = eeprom[0]; scratch[3] = eeprom[1]; scratch[4] = eeprom[2];
        updateCrc();
      }
    } else if (value == 0x44) {
      ++convertCommands;
      if (!ignoreConvert && externallyPowered) {
        conversionActive = true;
        conversionStarted = testMillis;
      }
    } else if (value == 0x48) {
      ++copyCommands;
      eeprom[0] = scratch[2]; eeprom[1] = scratch[3]; eeprom[2] = scratch[4];
    }
  }
  uint8_t read_bit() {
    update();
    if (!present || !selected) return 1; // Undriven pull-up is not conversion proof.
    if (lastCommand == 0xb4) return externallyPowered ? 1 : 0;
    if (lastCommand == 0x44) return conversionActive ? 0 : 1;
    return 1;
  }
  uint8_t read() {
    update();
    if (!present || !selected || lastCommand != 0xbe || readIndex >= 9) return 0xff;
    const uint8_t at = readIndex++;
    return scratch[at] ^ ((badScratchCrc && at == 8) ? 1 : 0);
  }
};
