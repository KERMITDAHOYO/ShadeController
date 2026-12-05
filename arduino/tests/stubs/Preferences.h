#pragma once
#include <cstring>
#include <vector>
#include "Arduino.h"
struct Preferences {
  static inline std::vector<uint8_t> bytes;
  static inline bool failWrites = false;
  bool begin(const char*, bool) { return true; }
  void end() {}
  size_t getBytesLength(const char*) { return bytes.size(); }
  size_t putBytes(const char*, const void* data, size_t size) {
    if (testStateLockDepth) throw std::runtime_error("NVS write under control lock");
    if (failWrites) return 0;
    const auto* b = static_cast<const uint8_t*>(data);
    bytes.assign(b, b + size);
    return size;
  }
  size_t getBytes(const char*, void* target, size_t size) {
    if (testStateLockDepth) throw std::runtime_error("NVS read under control lock");
    if (bytes.size() != size) return 0;
    memcpy(target, bytes.data(), size);
    return size;
  }
};
