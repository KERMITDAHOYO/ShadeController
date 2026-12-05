#pragma once
#include <cstdint>
struct OneWire {
  void begin(uint8_t) {}
  bool reset() { return false; }
  void skip() {}
  void write(uint8_t, uint8_t = 0) {}
  uint8_t read() { return 0; }
  static uint8_t crc8(const uint8_t*, uint8_t) { return 1; }
};
