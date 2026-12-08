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

static void heartbeat() {
  auto request = postBase();
  request["observedUptimeMs"] = observed;
  auto reply = exchange("/api/heartbeat", HTTP_POST, request);
  check(reply["accepted"].as<bool>(), "Current status proof renews the session");
  observed = reply["state"]["uptimeMs"].as<uint64_t>();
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
      testUpperNo = LOW;
      timeTo(710);
      check(command("CAL_BEGIN")["accepted"].as<bool>(), "Start guided calibration");
      check(command("JOG_START", true, "direction", "RETRACT", "purpose", "REHOME")["accepted"].as<bool>(), "Asserted upper enters verification");
      check(pinLevels[D5] == LOW && !controller.positionKnown && controller.pendingUpper, "NC assertion does not energize or prove home");
      check(command("JOG_STOP", false)["accepted"].as<bool>() && controller.pendingUpper, "Release preserves verified-step prompt");
      check(command("CONFIRM_ENDPOINT", true, "endpoint", "UPPER")["accepted"].as<bool>(), "Operator confirms top");
      auto start = command("JOG_START", true, "direction", "DEPLOY", "purpose", "CAL_DEPLOY");
      check(start["accepted"].as<bool>() && pinLevels[D6] == HIGH, "Deploy starts on clear lower path");
      const std::string deployId = start["commandId"].as<const char*>();
      timeTo(750);
      testUpper = LOW;
      testUpperNo = HIGH;
      timeTo(900);
      for (uint32_t when : {910u,1110u,1310u,1510u,1710u}) {
        timeTo(when);
        check(command("JOG_KEEPALIVE", true, "jogId", deployId.c_str())["accepted"].as<bool>(), "Current hold renews");
      }
      testLower = HIGH;
      testLowerNo = LOW;
      timeTo(1910);
      check(pinLevels[D6] == LOW && controller.stage == Stage::VerifyLower, "Lower immediately stops Deploy and stages verification");
      check(command("JOG_STOP", false)["accepted"].as<bool>() && controller.pendingLower, "Release preserves lower step");
      check(command("CONFIRM_ENDPOINT", true, "endpoint", "LOWER")["accepted"].as<bool>(), "Operator confirms bottom");
      timeTo(2020);
      start = command("JOG_START", true, "direction", "RETRACT", "purpose", "CAL_RETRACT");
      check(start["accepted"].as<bool>() && pinLevels[D5] == HIGH, "Retract starts on clear upper path");
      const std::string retractId = start["commandId"].as<const char*>();
      testLower = LOW;
      testLowerNo = HIGH;
      timeTo(2210);
      for (uint32_t when : {2220u,2420u,2620u,2820u,3020u}) {
        timeTo(when);
        check(command("JOG_KEEPALIVE", true, "jogId", retractId.c_str())["accepted"].as<bool>(), "Retract renews");
      }
      testUpper = HIGH;
      testUpperNo = LOW;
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
      check(command("JOG_START", true, "direction", "RETRACT", "purpose", "REHOME")["accepted"].as<bool>(), "Re-home keeps saved timing");
      check(command("CONFIRM_ENDPOINT", true, "endpoint", "UPPER")["accepted"].as<bool>(), "Reestablish 0 percent after abort");
      // Position uses the same elapsed time for held jog and a later percentage target.
      controller.settings.windCalibrated = 1;
      controller.settings.windZeroMillivolts = 1000;
      controller.settings.windMphPerMillivolt = 0.04f;
      controller.settings.highWindMillivolts = 1500;
      testWindMv = 1200;
      timeTo(3330);
      serviceWind(3330);
      auto jog = command("JOG_START", true, "direction", "DEPLOY", "purpose", "JOG");
      check(jog["accepted"].as<bool>() && pinLevels[D6] == HIGH, "Calibrated manual jog starts");
      testUpper = LOW;
      testUpperNo = HIGH;
      timeTo(3360);
      timeTo(3410);
      timeTo(3606);
      check(command("JOG_STOP", false)["accepted"].as<bool>() &&
            fabsf(controller.position - 23) < 0.2f, "Jog stop preserves the estimated 23 percent position");
      auto target = postBase();
      target["type"] = "TARGET_POSITION";
      const std::string targetId = session + ":" + std::to_string(++sequence);
      target["commandId"] = targetId.c_str();
      target["observedUptimeMs"] = observed;
      target["targetPercent"] = 50;
      const auto targetAck = exchange("/api/command", HTTP_POST, target);
      observed = targetAck["state"]["uptimeMs"].as<uint64_t>();
      check(targetAck["accepted"].as<bool>() && pinLevels[D6] == HIGH, "50 percent target starts from the jog estimate");
      timeTo(3940);
      check(pinLevels[D6] == LOW && controller.positionKnown && controller.position == 50, "Target stops at 50 percent");
      testUpper = LOW;
      timeTo(4070);
      heartbeat();
      check(command("JOG_START", true, "direction", "RETRACT", "purpose", "REHOME")["accepted"].as<bool>(), "Bounded re-home starts");
      timeTo(4730);
      check(pinLevels[D5] == LOW && controller.motion == Direction::Stopped, "Independent expired jog turns off relay");
      check(!command("JOG_KEEPALIVE", true, "jogId", "stale")["accepted"].as<bool>(), "Stale renewal cannot restart motion");
      testUpper = HIGH;
      testLower = HIGH;
      testUpperNo = LOW;
      testLowerNo = LOW;
      timeTo(4780);
      check((currentFaults() & FaultLimits) && pinLevels[D5] == LOW && pinLevels[D6] == LOW, "Conflicting limits inhibit both outputs");

      // Renewed commands cannot overrule a departure limit that stays asserted.
      controller = Controller{};
      controller.controlTaskReady = controller.ioReady = true;
      upperSwitch = LimitInput{};
      lowerSwitch = LimitInput{};
      upperNo = NoWitness{};
      lowerNo = NoWitness{};
      testUpper = HIGH;
      testLower = LOW;
      testUpperNo = LOW;
      testLowerNo = HIGH;
      timeTo(5000);
      timeTo(5050);
      openSession();
      check(command("CAL_BEGIN")["accepted"].as<bool>(), "Start another supervised calibration");
      check(command("JOG_START", true, "direction", "RETRACT", "purpose", "REHOME")["accepted"].as<bool>(), "Verify at asserted upper");
      check(command("CONFIRM_ENDPOINT", true, "endpoint", "UPPER")["accepted"].as<bool>(), "Confirm departure endpoint");
      const auto departing = command("JOG_START", true, "direction", "DEPLOY", "purpose", "CAL_DEPLOY");
      check(departing["accepted"].as<bool>(), "Moving away from an endpoint gets time for it to release");
      const std::string departingId = departing["commandId"].as<const char*>();
      for (uint32_t when = 5250; when < 5050 + SHADE_DEPARTURE_RELEASE_TIMEOUT_MS; when += 200) {
        timeTo(when);
        check(command("JOG_KEEPALIVE", true, "jogId", departingId.c_str())["accepted"].as<bool>(), "Departure hold renews");
      }
      timeTo(5050 + SHADE_DEPARTURE_RELEASE_TIMEOUT_MS);
      check(pinLevels[D6] == LOW && !controller.positionKnown &&
            (currentFaults() & FaultUnexpectedLimit), "A limit that never releases stops motion and invalidates position");
    }
    if (SHADE_ENABLE_AUTO) {
      controller = Controller{};
      controller.controlTaskReady = true;
      controller.ioReady = true;
      upperSwitch = LimitInput{};
      lowerSwitch = LimitInput{};
      upperNo = NoWitness{};
      lowerNo = NoWitness{};
      testUpper = testLower = LOW;
      testUpperNo = testLowerNo = HIGH;
      timeTo(5000);
      timeTo(5050);
      controller.positionKnown = true;
      controller.position = 42;
      auto& s = controller.settings;
      s.calibrated = s.windCalibrated = 1;
      s.deploySeconds = s.retractSeconds = 20;
      s.windZeroMillivolts = 1000;
      s.windMphPerMillivolt = 0.04f;
      s.highWindMillivolts = 1500;
      s.windReferenceMillivolts = 1250;
      s.windCheckMillivolts = 1450;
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
      serviceWind(5350);
      timeTo(5350);
      check(pinLevels[D6] == LOW && controller.stopLatched, "Recovery does not rearm Auto");

      s.highWindMillivolts = SHADE_WIND_OPEN_MIN_MV;
      check(autoBlockedReason() && !windDisconnectBandIsSeparate(s), "Auto blocks a wind threshold in the disconnect band");
      s.highWindMillivolts = 1500;
      check(command("SET_MODE", true, "mode", "AUTO")["accepted"].as<bool>() && pinLevels[D6] == HIGH,
            "Valid inputs permit rearm after wind recovery");
      publishTemperature(5350, false, 0);
      timeTo(5351);
      check(pinLevels[D6] == LOW && controller.stopLatched, "Invalid temperature stops and latches Auto");
      publishTemperature(5351, true, 60);
      timeTo(5352);
      check(pinLevels[D6] == LOW && controller.stopLatched, "Recovered temperature does not restart Auto");
      controller.position = 90.2f;
      check(command("SET_MODE", true, "mode", "AUTO")["accepted"].as<bool>() && pinLevels[D6] == HIGH, "Fresh, valid inputs permit deliberate rearm");
      testLower = HIGH;
      timeTo(5360);
      check(pinLevels[D6] == LOW && !controller.positionKnown, "NC opens near expected arrival and stops without certifying position");
      if (kLowerNoPin < 0) {
        check(controller.pendingLower && controller.stopLatched && !controller.autoEndpointPending,
              "NC-only arrival requires operator verification");
        check(command("SET_MODE", false, "mode", "MANUAL")["accepted"].as<bool>(), "Paused Auto can switch to Manual");
        check(command("CONFIRM_ENDPOINT", true, "endpoint", "LOWER")["accepted"].as<bool>() &&
              controller.positionKnown && controller.position == 100, "Manual physical verification restores endpoint");
      } else {
        check(controller.autoEndpointPending, "Configured witness gets a bounded verification window");
        timeTo(5520);
        check(!controller.autoEndpointPending && controller.stopLatched && !controller.positionKnown &&
              (currentFaults() & FaultUnexpectedLimit), "Open NC alone faults while outputs stay off");
        testLower = LOW;
        timeTo(5530);
        timeTo(5570);
        check(command("ACK_FAULTS", false)["accepted"].as<bool>(), "Recovered contact fault can be acknowledged");
        controller.positionKnown = true;
        controller.position = 90.2f;
        check(command("SET_MODE", true, "mode", "AUTO")["accepted"].as<bool>() && pinLevels[D6] == HIGH, "Auto rearms after a restored reference");
        testLower = HIGH;
        testLowerNo = LOW;
        timeTo(5580);
        check(pinLevels[D6] == LOW && controller.autoEndpointPending && !controller.positionKnown, "NC stops before corroboration");
        timeTo(5620);
        timeTo(5660);
        check(controller.positionKnown && controller.position == 100 && !controller.stopLatched, "Matching settled contact pair verifies 100 percent");
        publishTemperature(5660, true, 40);
        timeTo(5690);
        check(pinLevels[D5] == HIGH && pinLevels[D6] == LOW, "Cool input starts next Auto stroke after verified arrival");
        testLower = LOW;
        testLowerNo = HIGH;
        timeTo(5700);
        timeTo(5740);
        testUpper = HIGH;
        testUpperNo = LOW;
        timeTo(5760);
        timeTo(5800);
        timeTo(5840);
        check(pinLevels[D5] == LOW && controller.positionKnown && controller.position == 0 && !controller.stopLatched,
              "Matching upper contact verifies 0 percent and Auto remains armed");
      }
    }
    std::cout << "PASS " << checks << " checks\n";
    return 0;
  } catch (const std::exception& error) {
    std::cerr << "FAIL " << error.what() << "\n";
    return 1;
  }
}

