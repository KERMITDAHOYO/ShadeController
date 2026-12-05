#pragma once
#include "Arduino.h"
#include <map>
#include <functional>
enum HTTPMethod { HTTP_GET, HTTP_POST };
class WebServer {
 public:
  std::map<std::string, String> requestHeaders;
  String body, responseBody;
  int responseCode = 0;
  std::map<std::pair<std::string, int>, std::function<void()>> routes;
  std::function<void()> onBodyRead, onSend;
  WebServer(int) {}
  String header(const char *name) { if (testStateLockDepth) throw std::runtime_error("Socket/header read while state lock held"); return requestHeaders[name]; }
  String arg(const char *) { if (testStateLockDepth) throw std::runtime_error("Socket/body read while state lock held"); if (onBodyRead) onBodyRead(); return body; }
  void send(int code, const char *, const String &text) { if (testStateLockDepth) throw std::runtime_error("Socket write while state lock held"); responseCode = code; responseBody = text; if (onSend) onSend(); }
  void sendHeader(const char *, const char *) { if (testStateLockDepth) throw std::runtime_error("Socket write while state lock held"); }
  void collectHeaders(const char **, int) {}
  template <typename F> void on(const char *path, HTTPMethod method, F handler) { routes[{path, method}] = handler; }
  void invoke(const char *path, HTTPMethod method) { routes.at({path, method})(); }
  template <typename F> void onNotFound(F) {}
  void begin() {}
  void handleClient() {}
};
