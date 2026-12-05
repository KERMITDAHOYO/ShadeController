// Actual sketch + real ArduinoJson, with clock/network/Serial doubles.
// These tests prove software behavior only, never RF, USB, GPIO, or physical safety.
#include <iostream>
#include <stdexcept>
#include <functional>
#include "BenchUnderTest.ino"
uint32_t testMillis = 0;
int checks = 0;
uint64_t clientCounter = 0;

void check(bool condition, const char *message) {
  ++checks;
  if (!condition) throw std::runtime_error(message);
}
void fixture(const char *name, const JsonDocument &document) {
  String text; serializeJson(document, text);
  std::cout << "FIXTURE:" << name << ":" << text.c_str() << "\n";
}
JsonDocument response() {
  JsonDocument document;
  check(!deserializeJson(document, server.responseBody), "Firmware response must be JSON");
  return document;
}
void request(const JsonDocument &document, const std::function<void()> &handler) {
  server.requestHeaders["X-Shade-Token"] = API_TOKEN;
  server.requestHeaders["Content-Type"] = "application/json";
  serializeJson(document, server.body); server.responseCode = 0;
  handler();
}
void openSession() {
  JsonDocument document; document["protocolVersion"] = 1; document["action"] = "OPEN";
  request(document, handleSession);
  check(server.responseCode == 200, "Session OPEN should succeed");
  auto reply = response(); check(reply["accepted"].as<bool>(), "OPEN acceptance");
  check(reply["sessionId"].as<String>() == sessionId, "OPEN returns its server session");
  clientCounter = 0;
}
JsonDocument command(const char *type, const std::function<void(JsonDocument &)> &parameters = [](JsonDocument &) {}) {
  JsonDocument document; document["protocolVersion"] = 1; document["sessionId"] = sessionId;
  document["commandId"] = sessionId + ":" + String(++clientCounter); document["type"] = type;
  parameters(document); request(document, handleCommand); return response();
}
void scenario(const char *name) { command("TEST_SCENARIO", [name](JsonDocument &d) { d["scenario"] = name; }); }
void advance(uint32_t duration, bool heartbeat = true, bool jogKeepalive = false) {
  for (uint32_t elapsed = 0; elapsed < duration; elapsed += 50) {
    testMillis += 50;
    if (heartbeat && sessionId.length()) lastSession = testMillis; // Equivalent accepted periodic heartbeat, without HTTP/JSON overhead.
    if (jogKeepalive && sessionId.length() && testMillis - lastJog >= 200) command("JOG_KEEPALIVE");
    tick();
    check(!(motion == DEPLOYING && motion == RETRACTING), "Direction enum must be exclusive");
  }
}
void fresh() {
  sessionId = ""; resetSimulation(); openSession();
  check(!positionKnown, "Fresh simulation starts UNKNOWN");
}
void home() {
  auto reply = command("FULL_RETRACT");
  check(reply["accepted"].as<bool>(), "Unknown full retraction is permitted");
  advance(19'000);
  check(!positionKnown, "Homing must remain UNKNOWN until full travel duration");
  advance(1'000);
  check(positionKnown && plantPercent == 0 && motion == STOPPED, "Homing establishes upper 0% endpoint");
}
void verifySchema() {
  JsonDocument info, state, config;
  writeInfo(info.to<JsonObject>()); writeStatus(state.to<JsonObject>()); writeSettings(config.to<JsonObject>());
  check(info["protocolVersion"].is<int>() && info["protocolVersion"] == 1, "Info version integer");
  check(info["hardwareMode"] == "BENCH_SIMULATION" && info["dataSource"] == "SIMULATED_ESP32", "Unmistakable source");
  check(!info["motorOutputsEnabled"].as<bool>() && !state["motorOutputsEnabled"].as<bool>(), "Physical outputs always disabled");
  check(state["positionPercent"].isNull() && !state["positionKnown"].as<bool>() && !state["positionEstimated"].as<bool>(), "Unknown schema null/false");
  check(!state["upperLimitActive"].as<bool>() && !state["lowerLimitActive"].as<bool>(), "Unknown endpoints both inactive");
  check(config["jogTimeoutMs"] == 650 && config["sessionTimeoutMs"] == 1800, "Timeout contract exact");
  for (const auto &line : Serial.lines) {
    check(line.find(WIFI_PASSWORD) == std::string::npos && line.find(API_TOKEN) == std::string::npos, "No credentials in logs");
  }
}
void runTests() {
  setup();
  for (int index = 0; index < 12; ++index) drainLogs();
  verifySchema();
  if (SIMULATE_SENSORS && SIMULATE_MOVEMENT && !ENABLE_MOTOR_OUTPUTS) {
    JsonDocument info, unknown, config;
    writeInfo(info.to<JsonObject>()); writeStatus(unknown.to<JsonObject>()); writeSettings(config.to<JsonObject>());
    fixture("info", info); fixture("unknown-status", unknown); fixture("settings", config);
  }
  if (!SIMULATE_SENSORS || !SIMULATE_MOVEMENT) {
    openSession(); auto reply = command("FULL_RETRACT");
    check(server.responseCode == 422 && !reply["accepted"].as<bool>(), "Disabled simulation flags must reject movement");
    check(motion == STOPPED && !positionKnown, "Disabled simulation must not invent travel");
    if (!SIMULATE_SENSORS) {
      JsonDocument state; writeStatus(state.to<JsonObject>());
      check(state["temperatureF"].isNull() && state["windMph"].isNull(), "Disabled sensors serialize null");
      check(!state["temperatureAvailable"].as<bool>() && !state["windAvailable"].as<bool>(), "Disabled sensor availability false");
    }
    return;
  }
  fresh();
  JsonDocument heartbeat; heartbeat["protocolVersion"] = 1; heartbeat["sessionId"] = sessionId;
  uint32_t previousJogLease = lastJog; testMillis += 100;
  request(heartbeat, [] { server.invoke("/api/heartbeat", HTTP_POST); });
  auto heartbeatReply = response();
  check(server.responseCode == 200 && heartbeatReply["accepted"].as<bool>(), "Actual registered heartbeat route accepts valid session");
  check(lastSession == testMillis && lastJog == previousJogLease, "Heartbeat renews session but never jog lease");
  heartbeat["sessionId"] = "different-phone";
  request(heartbeat, [] { server.invoke("/api/heartbeat", HTTP_POST); });
  auto wrongPhone = response();
  check(server.responseCode == 409 && wrongPhone["state"].is<JsonObject>(), "Wrong session fails with current state and cannot renew lease");
  auto rejected = command("TARGET_POSITION", [](JsonDocument &d) { d["targetPercent"] = 50; });
  check(server.responseCode == 422 && !rejected["accepted"].as<bool>(), "UNKNOWN presets rejected");
  command("FULL_RETRACT"); advance(5'000); command("STOP");
  check(!positionKnown && motion == STOPPED, "Stopping during homing preserves UNKNOWN");
  home();
  if (!ENABLE_MOTOR_OUTPUTS) { JsonDocument homed; writeStatus(homed.to<JsonObject>()); fixture("homed-status", homed); }
  for (int percent : {25, 50, 75, 100}) {
    auto reply = command("TARGET_POSITION", [percent](JsonDocument &d) { d["targetPercent"] = percent; });
    check(reply["accepted"].as<bool>(), "Known preset accepted");
    if (percent == 25 && !ENABLE_MOTOR_OUTPUTS) {
      fixture("command-ack", reply); advance(1'000);
      JsonDocument moving; writeStatus(moving.to<JsonObject>()); fixture("moving-status", moving); advance(4'000);
    } else advance(5'000);
    check(fabsf(plantPercent - percent) < .01 && motion == STOPPED, "Preset reaches expected estimate");
  }
  JsonDocument endpoint; writeStatus(endpoint.to<JsonObject>());
  check(endpoint["lowerLimitActive"].as<bool>() && !endpoint["upperLimitActive"].as<bool>(), "Lower endpoint schema");
  command("FULL_RETRACT"); advance(20'000);
  check(plantPercent == 0 && positionKnown, "Retraction reaches known upper endpoint");
  command("FULL_DEPLOY"); advance(4'000); command("STOP"); float stoppedAt = plantPercent;
  advance(3'000); check(fabsf(plantPercent - stoppedAt) < .001, "STOP retains intermediate estimate");

  command("JOG_START", [](JsonDocument &d) { d["direction"] = "DEPLOY"; });
  Serial.connected = false;
  for (int index = 0; index < 200; ++index) logLine("Closed USB stress: bounded log queue must drop without waiting");
  advance(600); check(motion == DEPLOYING, "Jog remains active before deadline");
  advance(100); check(motion == STOPPED && stopLatched, "Jog expires independently of session heartbeats");
  Serial.connected = true;
  command("JOG_START", [](JsonDocument &d) { d["direction"] = "DEPLOY"; });
  advance(1'500, true, true); check(motion == DEPLOYING, "Fresh periodic jog keepalive sustains motion");
  command("JOG_STOP"); check(motion == STOPPED, "Release stops jog");

  command("JOG_START", [](JsonDocument &d) { d["direction"] = "DEPLOY"; });
  String duplicateStart = server.body; advance(600);
  server.body = duplicateStart; handleCommand(); advance(100);
  check(motion == STOPPED, "Duplicate jog start must not renew jog lease or restart motion");
  auto oldId = clientCounter;
  for (int index = 0; index < 15; ++index) command("STOP");
  JsonDocument stale; deserializeJson(stale, duplicateStart); request(stale, handleCommand);
  check(server.responseCode == 422 && clientCounter > oldId, "Old command rejected beyond ACK cache");

  command("FULL_DEPLOY"); advance(1'000); advance(2'000, false);
  check(!sessionId.length() && motion == STOPPED && (faults & (1 << 3)), "Phone lease loss stops phone-owned full movement");
  openSession(); command("ACK_FAULTS");
  scenario("HOT"); command("SET_MODE", [](JsonDocument &d) { d["mode"] = "AUTO"; });
  advance(2'000, false); check(!sessionId.length() && autoMode && motion == DEPLOYING, "AUTO continues without phone session");
  openSession(); command("STOP"); advance(2'000);
  check(motion == STOPPED && stopLatched, "STOP holds AUTO despite hot readings");
  scenario("HIGH_WIND"); command("SET_MODE", [](JsonDocument &d) { d["mode"] = "AUTO"; });
  check(motion == RETRACTING, "AUTO high wind requests safe simulated retraction");
  scenario("WIND_FAILURE");
  check(motion == STOPPED && faults && !windAvailable, "Missing wind cannot be interpreted as safe");
  command("ACK_FAULTS"); check(server.responseCode == 422 && faults, "Active fault cannot be acknowledged away");
  scenario("NORMAL"); command("ACK_FAULTS"); check(faults == 0 && motion == STOPPED && stopLatched, "Recovered fault clears without automatic resume");

  // A second phone must not receive the existing session secret.
  JsonDocument second; second["protocolVersion"] = 1; second["action"] = "OPEN";
  request(second, handleSession); auto conflict = response();
  check(server.responseCode == 409 && conflict["sessionId"].isNull(), "Conflicting OPEN does not disclose active session ID");
  server.requestHeaders["X-Shade-Token"] = "wrong"; server.body = "{}"; handleCommand();
  check(server.responseCode == 401, "Wrong API credential rejected");
  server.requestHeaders["X-Shade-Token"] = API_TOKEN; server.body = "{not JSON}"; handleCommand();
  check(server.responseCode == 400, "Malformed JSON rejected");
  command("TARGET_POSITION", [](JsonDocument &d) { d["targetPercent"] = 101; });
  check(server.responseCode == 422, "Out-of-range target rejected");
  JsonDocument settingsRequest;
  settingsRequest["protocolVersion"] = 1; settingsRequest["sessionId"] = sessionId;
  settingsRequest["deployThresholdF"] = 170; settingsRequest["retractThresholdF"] = 180;
  settingsRequest["highWindMph"] = 25; settingsRequest["deploySeconds"] = 20; settingsRequest["retractSeconds"] = 20;
  float previousThreshold = settings.deployF;
  request(settingsRequest, handleSettings); check(server.responseCode == 422 && settings.deployF == previousThreshold, "Settings rejected atomically");
  fresh(); home(); command("FULL_DEPLOY"); advance(1'000);
  JsonDocument close; close["protocolVersion"] = 1; close["action"] = "CLOSE"; close["sessionId"] = sessionId;
  request(close, handleSession);
  check(server.responseCode == 200 && !sessionId.length() && motion == STOPPED && stopLatched, "CLOSE halts phone-owned movement and releases session");
  openSession(); scenario("HOT"); command("SET_MODE", [](JsonDocument &d) { d["mode"] = "AUTO"; });
  close["sessionId"] = sessionId; request(close, handleSession);
  check(server.responseCode == 200 && !sessionId.length() && motion == DEPLOYING && autoMode, "CLOSE leaves independently owned AUTO moving");

  fresh(); home(); command("FULL_DEPLOY");
  // Interleave the actual control tick while the fake HTTP body reader is stalled.
  // This verifies lock boundaries and expiry logic, not a real RTOS scheduling bound.
  server.onBodyRead = [] { testMillis += 2'000; tick(); };
  command("STOP"); server.onBodyRead = nullptr;
  check(server.responseCode == 409 && motion == STOPPED && !sessionId.length(), "Control deadline expires independently of a stalled HTTP body read");
  openSession(); command("ACK_FAULTS");
  server.onSend = [] { testMillis += 2'000; tick(); };
  command("FULL_DEPLOY"); server.onSend = nullptr;
  check(motion == STOPPED && !sessionId.length(), "Control deadline expires independently of a stalled HTTP response write");
  fresh(); home(); command("FULL_DEPLOY"); advance(2'000);
  settingsRequest["sessionId"] = sessionId; settingsRequest["deployThresholdF"] = 177; settingsRequest["retractThresholdF"] = 173;
  settingsRequest["deploySeconds"] = 30;
  request(settingsRequest, handleSettings);
  check(server.responseCode == 200 && settings.deployS == 30, "Valid board settings accepted");
  check(motion == STOPPED && !positionKnown && stopLatched, "Changed travel calibration invalidates intermediate estimate and stops");
  for (const char *credential : {API_TOKEN, WIFI_PASSWORD}) {
    for (int index = 0; index < 20; ++index) drainLogs();
    size_t firstLine = Serial.lines.size();
    auto rejectedCredential = command(credential);
    check(server.responseCode == 422 && !rejectedCredential["accepted"].as<bool>(), "Credential supplied as command type must be rejected");
    for (int index = 0; index < 20; ++index) drainLogs();
    bool sawRedaction = false;
    for (size_t index = firstLine; index < Serial.lines.size(); ++index) {
      check(Serial.lines[index].find(API_TOKEN) == std::string::npos && Serial.lines[index].find(WIFI_PASSWORD) == std::string::npos, "Command logging must redact echoed credentials");
      sawRedaction |= Serial.lines[index].find("[redacted]") != std::string::npos;
    }
    check(sawRedaction, "Regression must observe the redacted command log, not merely a dropped queue entry");
  }
  command("BAD\nINJECT\rTYPE\t");
  for (int index = 0; index < 20; ++index) drainLogs();
  for (const auto &line : Serial.lines) for (unsigned char character : line)
    check(character >= 32 && character != 127, "Control characters must not inject Serial log lines");
  const char *originalToken = API_TOKEN;
  for (const char *invalidToken : {"", "short"}) {
    API_TOKEN = invalidToken; server.requestHeaders["X-Shade-Token"] = invalidToken;
    check(!authorize() && server.responseCode == 401, "Empty or too-short configured API token must fail closed");
  }
  API_TOKEN = originalToken;
  server.requestHeaders["X-Shade-Token"] = "wrong";
  for (const char *path : {"/api/info", "/api/status", "/api/settings"}) {
    server.invoke(path, HTTP_GET); check(server.responseCode == 401, "Every GET route is protected");
  }
  JsonDocument state; writeStatus(state.to<JsonObject>());
  check(!state["motorOutputsEnabled"].as<bool>(), "Outputs remain disabled after all commands");
  check(testStateLockDepth == 0, "All recursive engine locks released after HTTP handlers");
  for (int index = 0; index < 20; ++index) drainLogs();
}
int main() {
  try { runTests(); std::cout << "PASS: " << checks << " actual-sketch checks (WASM; network/clock/Serial doubled)\n"; return 0; }
  catch (const std::exception &error) { std::cerr << "FAIL after " << checks << " checks: " << error.what() << "\n"; return 1; }
}
