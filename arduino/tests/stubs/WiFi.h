#pragma once
#include "Arduino.h"
enum WiFiEvent_t { ARDUINO_EVENT_WIFI_AP_STACONNECTED, ARDUINO_EVENT_WIFI_AP_STADISCONNECTED };
const int WIFI_AP = 1;
class IPAddress {
 public:
  IPAddress(int a, int b, int c, int d) : text(String(a) + "." + String(b) + "." + String(c) + "." + String(d)) {}
  String toString() const { return text; }
 private: String text;
};
struct WiFiDouble {
  template <typename F> void onEvent(F) {}
  void mode(int) {}
  bool softAPConfig(IPAddress, IPAddress, IPAddress) { return true; }
  bool softAP(const char *, const char *) { return true; }
  IPAddress softAPIP() { return IPAddress(192, 168, 4, 1); }
  String softAPmacAddress() { return "AA:BB:CC:11:22:33"; }
};
inline WiFiDouble WiFi;
