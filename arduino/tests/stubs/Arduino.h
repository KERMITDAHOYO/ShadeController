#pragma once
// Host/WASM test doubles only. Production builds use the official board headers.
#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <iomanip>
#include <sstream>
#include <string>
#include <type_traits>
#include <vector>
#include <stdexcept>
#include "freertos/FreeRTOS.h"
#define ARDUINOJSON_ENABLE_ARDUINO_STRING 1
#define ARDUINOJSON_ENABLE_ARDUINO_STREAM 0
#define ARDUINOJSON_ENABLE_ARDUINO_PRINT 0
#define ARDUINOJSON_ENABLE_PROGMEM 0

class String {
  std::string value;
 public:
  String() = default;
  String(const char *text) : value(text ? text : "") {}
  String(const std::string &text) : value(text) {}
  template <typename T, typename = std::enable_if_t<std::is_arithmetic_v<T>>>
  String(T number) { std::ostringstream stream; stream << number; value = stream.str(); }
  String(float number, int digits) { std::ostringstream stream; stream << std::fixed << std::setprecision(digits) << number; value = stream.str(); }
  String &operator=(const char *text) { value = text ? text : ""; return *this; }
  const char *c_str() const { return value.c_str(); }
  size_t length() const { return value.length(); }
  bool concat(const char *text) { value += text ? text : ""; return true; }
  bool startsWith(const String &prefix) const { return value.rfind(prefix.value, 0) == 0; }
  int indexOf(const String &text) const { auto found = value.find(text.value); return found == std::string::npos ? -1 : int(found); }
  void replace(const String &from, const String &to) {
    size_t index = 0;
    while ((index = value.find(from.value, index)) != std::string::npos) { value.replace(index, from.length(), to.value); index += to.length(); }
  }
  void toLowerCase() { std::transform(value.begin(), value.end(), value.begin(), [](unsigned char c) { return std::tolower(c); }); }
  char operator[](size_t index) const { return value[index]; }
  char &operator[](size_t index) { return value[index]; }
  friend bool operator==(const String &a, const String &b) { return a.value == b.value; }
  friend bool operator!=(const String &a, const String &b) { return !(a == b); }
  friend String operator+(const String &a, const String &b) { return String(a.value + b.value); }
};
extern uint32_t testMillis;
constexpr int HIGH=1, LOW=0, INPUT_PULLUP=2, ADC_11db=3;
constexpr int D0=0, D1=1, D2=2, D3=3, D4=4, D5=5, D6=6, D7=7, D8=8, D9=9, D10=10, D11=11, D12=12, D13=13, A0=17;
inline int testUpper=LOW, testLower=LOW, testWindMv=1650;
inline int testUpperNo=HIGH, testLowerNo=HIGH;
inline int digitalRead(int pin) {
  if (pin == D3) return testUpper;
  if (pin == D4) return testLower;
  if (pin == D8) return testUpperNo;
  if (pin == D9) return testLowerNo;
  return HIGH;
}
inline int digitalPinToGPIONumber(int pin) { return pin; }
inline void pinMode(int, int) {}
inline void analogReadResolution(int) {}
inline void analogSetPinAttenuation(int, int) {}
inline int analogReadMilliVolts(int) { return testWindMv; }
inline void delay(uint32_t) {}
inline struct { uint64_t getEfuseMac() { return 123; } } ESP;
inline uint32_t millis() { return testMillis; }
inline void yield() {}
template <typename T> T constrain(T value, T lower, T upper) { return std::min(upper, std::max(lower, value)); }
struct SerialDouble {
  std::vector<std::string> lines;
  std::string pending;
  bool connected = true;
  void begin(int) {}
  template <typename... T> void printf(const char*, T...) {}
  explicit operator bool() const { return connected; }
  int availableForWrite() { return connected ? 64 : 0; }
  void println(const String &text) { if (testStateLockDepth) throw std::runtime_error("Serial I/O while state lock held"); lines.emplace_back(text.c_str()); }
  size_t write(const uint8_t *text, size_t size) {
    if (testStateLockDepth) throw std::runtime_error("Serial I/O while state lock held");
    for (size_t index = 0; index < size; ++index) {
      if (text[index] == '\n') { lines.push_back(pending); pending.clear(); }
      else pending += char(text[index]);
    }
    return size;
  }
};
inline SerialDouble Serial;
