#include <iostream>
#include <stdexcept>
#include "../Solar_Shade_Controller/Solar_Shade_Controller.ino"

uint32_t testMillis = 0;
static int checks = 0;
static void check(bool result, const char* explanation) {
  ++checks;
  if (!result) throw std::runtime_error(explanation);
}

static JsonDocument exchange(const char* path, HTTPMethod method, const JsonDocument& body = JsonDocument()) {
  server.requestHeaders[kTokenHeader] = kApiToken;
  server.requestHeaders["Content-Type"] = "application/json";
  server.body = "";
  if (!body.isNull()) serializeJson(body, server.body);
  server.invoke(path, method);
  JsonDocument response;
  check(!deserializeJson(response, server.responseBody.c_str()), "Response should be valid JSON");
  return response;
}

static std::string session;
static uint64_t sequence = 0;
static uint64_t observed = 0;

static JsonDocument postBase() {
  JsonDocument d;
  d["protocolVersion"] = 3;
  d["sessionId"] = session.c_str();
  return d;
}

static void openSession() {
  JsonDocument request;
  request["protocolVersion"] = 3;
  request["action"] = "OPEN";
  auto reply = exchange("/api/session", HTTP_POST, request);
  check(reply["accepted"].as<bool>(), "Session opens");
  session = reply["sessionId"].as<const char*>();
  sequence = 0;
  observed = reply["state"]["uptimeMs"].as<uint64_t>();
}

static JsonDocument command(const char* type, bool proof = true,
                            const char* field = nullptr, const char* value = nullptr,
                            const char* extra = nullptr, const char* extraValue = nullptr) {
  JsonDocument body = postBase();
  const std::string id = session + ":" + std::to_string(++sequence);
  body["type"] = type;
  body["commandId"] = id.c_str();
  if (proof) body["observedUptimeMs"] = observed;
  if (field) body[field] = value;
  if (extra) body[extra] = extraValue;
  auto reply = exchange("/api/command", HTTP_POST, body);
  observed = reply["state"]["uptimeMs"].as<uint64_t>();
  check(strcmp(reply["commandId"].as<const char*>(), id.c_str()) == 0, "ACK correlates");
  return reply;
}

static void timeTo(uint32_t time) {
  testMillis = time;
  controllerTick(time);
}

static void fixture(const char* name, const JsonDocument& json) {
  String wire;
  serializeJson(json, wire);
  std::cout << "FIXTURE:" << name << ":" << wire.c_str() << "\n";
}

int main() {
  try {
    setup();
    check(controller.controlTaskReady, "Control task installed");
    check(pinLevels[D5] == LOW && pinLevels[D6] == LOW, "Startup outputs inactive");
    check(!controller.positionKnown && !controller.automatic && controller.stopLatched, "Startup requires deliberate reference and mode");
    timeTo(10);
    timeTo(60);
    check(upperSwitch.known && lowerSwitch.known, "Initial released limits sampled");
    if (SHADE_ENABLE_AUTO) testWindMv = 1200;
    for (uint32_t n = 80; n <= 700; n += 20) serviceWind(n);
    timeTo(700);
    check(controller.windSamples == 32 && controller.windAverage == testWindMv, "Full ADC window and mean");
    check(controller.wind.validity == Validity::Unavailable, "Uncalibrated wind has no mph");
    openSession();
    const auto info = exchange("/api/info", HTTP_GET);
    const auto status = exchange("/api/status", HTTP_GET);
    const auto settings = exchange("/api/settings", HTTP_GET);
    if (!SHADE_ENABLE_LOADED_OUTPUTS) {
      fixture("live-info", info);
      fixture("live-status", status);
      fixture("live-settings", settings);
      auto ack = command("JOG_START", true, "direction", "DEPLOY", "purpose", "JOG");
      check(!ack["accepted"].as<bool>() && pinLevels[D6] == LOW, "Diagnostic build blocks motion");
      fixture("live-rejection-ack", ack);
      check(!command("SET_MODE", true, "mode", "AUTO")["accepted"].as<bool>(), "Auto commissioning gate");
      check(!command("CAL_BEGIN")["accepted"].as<bool>(), "Diagnostic build blocks travel calibration");
      auto save = postBase();
      save["observedUptimeMs"] = observed;
      save["revision"] = 0;
      save["deployThresholdC"] = 60;
      save["retractThresholdC"] = 48;
      save["highWindMph"] = 25;
      save["highWindMillivolts"] = 1625;
      save["windZeroMillivolts"] = 1000;
      save["windMphPerMillivolt"] = 0.04;
      save["windReferenceMillivolts"] = 1250;
      save["windReferenceMph"] = 10;
      save["windCheckMillivolts"] = 1500;
      save["windCheckMph"] = 20;
      save["windCalibrated"] = true;
      save["protectivePathsVerified"] = false;
      save["windDisconnectVerified"] = false;
      auto saved = exchange("/api/settings", HTTP_POST, save);
      check(saved["accepted"].as<bool>() && saved["settings"]["revision"] == 1, "Settings and wind fit commit together");
      fixture("live-settings-ack", saved);
      check(!exchange("/api/settings", HTTP_POST, save)["accepted"].as<bool>(), "Stale revision cannot overwrite settings");
      save["revision"] = 1;
      save["protectivePathsVerified"] = true;
      check(!exchange("/api/settings", HTTP_POST, save)["accepted"].as<bool>(), "API cannot self-certify protection");
      save["protectivePathsVerified"] = false;
      save["highWindMillivolts"] = 1500;
      check(!exchange("/api/settings", HTTP_POST, save)["accepted"].as<bool>(), "Inconsistent voltage trip rejected");
      controller.settings = SavedSettings{};
      loadSettings();
      check(controller.settings.revision == 1 && controller.settings.windCalibrated &&
            controller.settings.deployThresholdC == 60 && controller.settings.highWindMillivolts == 1625,
            "Settings read back from NVS");
    } else {
      testUpper = HIGH;
      timeTo(710);
      check(command("CAL_BEGIN")["accepted"].as<bool>(), "Start guided calibration");
      check(command("JOG_START", true, "direction", "RETRACT", "purpose", "REHOME")["accepted"].as<bool>(), "Asserted upper enters verification");
      check(pinLevels[D5] == LOW && !controller.positionKnown && controller.pendingUpper, "NC assertion does not energize or prove home");
      check(command("JOG_STOP", false)["accepted"].as<bool>() && controller.pendingUpper, "Release preserves verified-step prompt");
      check(command("CONFIRM_ENDPOINT", true, "endpoint", "UPPER")["accepted"].as<bool>(), "Operator confirms top");
      auto start = command("JOG_START", true, "direction", "DEPLOY", "purpose", "CAL_DEPLOY");
      check(start["accepted"].as<bool>() && pinLevels[D6] == HIGH, "Deploy starts on clear lower path");
      const std::string deployId = start["commandId"].as<const char*>();
      testUpper = LOW;
      for (uint32_t when : {910u,1110u,1310u,1510u,1710u}) {
        timeTo(when);
        check(command("JOG_KEEPALIVE", true, "jogId", deployId.c_str())["accepted"].as<bool>(), "Current hold renews");
      }
      testLower = HIGH;
      timeTo(1910);
      check(pinLevels[D6] == LOW && controller.stage == Stage::VerifyLower, "Lower immediately stops Deploy and stages verification");
      check(command("JOG_STOP", false)["accepted"].as<bool>() && controller.pendingLower, "Release preserves lower step");
      check(command("CONFIRM_ENDPOINT", true, "endpoint", "LOWER")["accepted"].as<bool>(), "Operator confirms bottom");
      timeTo(2020);
      start = command("JOG_START", true, "direction", "RETRACT", "purpose", "CAL_RETRACT");
      check(start["accepted"].as<bool>() && pinLevels[D5] == HIGH, "Retract starts on clear upper path");
      const std::string retractId = start["commandId"].as<const char*>();
      testLower = LOW;
      for (uint32_t when : {2220u,2420u,2620u,2820u,3020u}) {
        timeTo(when);
        check(command("JOG_KEEPALIVE", true, "jogId", retractId.c_str())["accepted"].as<bool>(), "Retract renews");
      }
      testUpper = HIGH;
      timeTo(3220);
      check(pinLevels[D5] == LOW && controller.stage == Stage::VerifyReturn, "Upper stops Retract");
      check(command("CONFIRM_ENDPOINT", true, "endpoint", "UPPER")["accepted"].as<bool>(), "Paired calibration ACK after write");
      check(controller.settings.calibrated && controller.settings.deploySeconds >= 1 && controller.settings.retractSeconds >= 1,
            "Both full stroke times saved together");
      const uint32_t revision = controller.settings.revision;
      check(command("CAL_BEGIN")["accepted"].as<bool>(), "Start another calibration");
      check(command("CAL_ABORT", false)["accepted"].as<bool>() && controller.settings.revision == revision, "Abort retains prior pair");
      controller.settings = SavedSettings{};
      loadSettings();
      check(controller.settings.calibrated && controller.settings.revision == revision, "NVS readback retains both durations");
      testUpper = LOW;
      timeTo(3260);
      timeTo(3310);
      check(command("JOG_START", true, "direction", "RETRACT", "purpose", "REHOME")["accepted"].as<bool>(), "Bounded re-home starts");
      timeTo(3970);
      check(pinLevels[D5] == LOW && controller.motion == Direction::Stopped, "Independent expired jog turns off relay");
      check(!command("JOG_KEEPALIVE", true, "jogId", "stale")["accepted"].as<bool>(), "Stale renewal cannot restart motion");
      testUpper = HIGH;
      testLower = HIGH;
      timeTo(4020);
      check((currentFaults() & FaultLimits) && pinLevels[D5] == LOW && pinLevels[D6] == LOW, "Conflicting limits inhibit both outputs");
    }
    if (SHADE_ENABLE_AUTO) {
      controller = Controller{};
      controller.controlTaskReady = true;
      controller.ioReady = true;
      upperSwitch = LimitInput{};
      lowerSwitch = LimitInput{};
      testUpper = testLower = LOW;
      timeTo(5000);
      timeTo(5050);
      controller.positionKnown = true;
      controller.position = 42;
      auto& s = controller.settings;
      s.calibrated = s.windCalibrated = s.protectivePathsVerified = s.windDisconnectVerified = 1;
      s.deploySeconds = s.retractSeconds = 20;
      s.windZeroMillivolts = 1000;
      s.windMphPerMillivolt = 0.04f;
      s.highWindMillivolts = 1500;
      publishTemperature(5050, true, 60);
      testWindMv = 1200;
      serviceWind(5050);
      openSession();
      check(command("SET_MODE", true, "mode", "AUTO")["accepted"].as<bool>(), "Verified paths permit Auto");
      check(pinLevels[D6] == HIGH, "Hot input starts deploy");
      testWindMv = 1520;
      serviceWind(5100);
      timeTo(5100);
      check(pinLevels[D6] == LOW && pinLevels[D5] == LOW, "Wind trip stops deploy before changeover");
      timeTo(5210);
      check(pinLevels[D5] == HIGH, "Wind priority retracts after changeover");
      testWindMv = SHADE_WIND_OPEN_MIN_MV + 1;
      serviceWind(5240);
      timeTo(5240);
      check(!controller.windSampleValid && controller.stopLatched && pinLevels[D5] == LOW,
            "Configured unplugged band invalidates wind and latches Auto off");
      testWindMv = 1200;
      serviceWind(5280);
      timeTo(5280);
      check(pinLevels[D6] == LOW && controller.stopLatched, "Recovery does not rearm Auto");
    }
    std::cout << "PASS " << checks << " checks\n";
    return 0;
  } catch (const std::exception& error) {
    std::cerr << "FAIL " << error.what() << "\n";
    return 1;
  }
}

