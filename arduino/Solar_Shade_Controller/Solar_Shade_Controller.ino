/* Solar Shade Controller — Nano ESP32, protocol v3.
 * Based on supplied 0.3.1-relay-bench: D3/D4 NC limits; D5 IN1 retract,
 * D6 IN2 deploy, active HIGH. No simulated runtime values.
 * Live manual control and D7 temperature. Auto requires the installed
 * protective stop paths and a measured wind-disconnect band. Boot is stopped.
 */
#ifndef SHADE_ENABLE_LOADED_OUTPUTS
#define SHADE_ENABLE_LOADED_OUTPUTS 1
#endif
#ifndef SHADE_ENABLE_AUTO
#define SHADE_ENABLE_AUTO 1
#endif
#ifndef SHADE_ENABLE_DS18B20
#define SHADE_ENABLE_DS18B20 1
#endif
#ifndef SHADE_VERIFIED_PROTECTIVE_PATHS
#define SHADE_VERIFIED_PROTECTIVE_PATHS 0
#endif
#ifndef SHADE_VERIFIED_WIND_DISCONNECT
#define SHADE_VERIFIED_WIND_DISCONNECT 0
#endif
// Populate only from a measured unplugged signature separated from normal signals.
#ifndef SHADE_WIND_OPEN_MIN_MV
#define SHADE_WIND_OPEN_MIN_MV 0
#endif
#ifndef SHADE_WIND_OPEN_MAX_MV
#define SHADE_WIND_OPEN_MAX_MV 0
#endif
#include <Arduino.h>
#include <ArduinoJson.h>
#include <WiFi.h>
#include <WebServer.h>
#include <Preferences.h>
#include <OneWire.h>
#include <esp_system.h>
#include <esp_timer.h>
#include <driver/gpio.h>
#include <freertos/FreeRTOS.h>
#include <freertos/semphr.h>
#include <freertos/task.h>
#include <cmath>
#include <cstring>
#include <initializer_list>

// Arduino generates function prototypes before the first function definition.
// Make the sketch's parameter and return types visible to that preprocessor.
enum class Direction : uint8_t;
enum class Purpose : uint8_t;
enum class Stage : uint8_t;
enum class CommandType : uint8_t;
struct SavedSettings;
struct StatusSnapshot;
struct CommandRequest;
struct TemperatureAcquisition;
struct Reply;

constexpr int kProtocolVersion=3;
constexpr char kFirmwareVersion[]="1.1.0-live";
constexpr char kApName[]="SolarShade-ESP32",kApPassword[]="shade123";
constexpr char kTokenHeader[]="X-Shade-Token",kApiToken[]="shade-api";
constexpr size_t kMaxBodyBytes=3072,kWindWindow=32;
constexpr int kUpperPin=D3,kLowerPin=D4,kRetractRelayPin=D5,kDeployRelayPin=D6;
constexpr int kTemperaturePin=D7,kWindPin=A0;
// Optional extra NO contact wires; assign unused Arduino D labels only after
// verifying the SPDT contacts. -1 keeps the original NC-only wiring/profile.
#ifndef SHADE_UPPER_NO_PIN
#define SHADE_UPPER_NO_PIN -1
#endif
#ifndef SHADE_LOWER_NO_PIN
#define SHADE_LOWER_NO_PIN -1
#endif
constexpr int kUpperNoPin=SHADE_UPPER_NO_PIN,kLowerNoPin=SHADE_LOWER_NO_PIN;
constexpr bool validNoPin(int pin) {
  return pin==-1||pin==D0||pin==D1||pin==D2||pin==D3||pin==D4||pin==D5||pin==D6||
    pin==D7||pin==D8||pin==D9||pin==D10||pin==D11||pin==D12||pin==D13;
}
constexpr bool conflictsWithAssignedPin(int pin) {
  return pin>=0&&(pin==kUpperPin||pin==kLowerPin||pin==kRetractRelayPin||
    pin==kDeployRelayPin||pin==kTemperaturePin||pin==kWindPin);
}
static_assert(validNoPin(kUpperNoPin)&&validNoPin(kLowerNoPin),"NO witness pins require Arduino D0..D13 labels or -1");
static_assert(!conflictsWithAssignedPin(kUpperNoPin)&&!conflictsWithAssignedPin(kLowerNoPin),"NO witness pins conflict with assigned controller pins");
static_assert(kUpperNoPin<0||kLowerNoPin<0||kUpperNoPin!=kLowerNoPin,"NO witness pins must differ");
constexpr uint64_t kSwitchReleaseMs=35,kControlPeriodMs=10,kJogLeaseMs=650;
constexpr uint64_t kManualLeaseMs=1200,kRelayChangeoverMs=100,kMaxStrokeMs=45000;
constexpr uint64_t kUncalibratedHomeMs=30000,kSensorStaleMs=1800,kWindPeriodMs=20;
// Commissioning guard, not a measured switch-release time. Verify this bound on
// the actual mechanism before loading outputs; a stuck/open departure NC must stop.
#ifndef SHADE_DEPARTURE_RELEASE_TIMEOUT_MS
#define SHADE_DEPARTURE_RELEASE_TIMEOUT_MS 2000
#endif
constexpr uint64_t kDepartureReleaseMs=SHADE_DEPARTURE_RELEASE_TIMEOUT_MS;
static_assert(kDepartureReleaseMs>kSwitchReleaseMs&&kDepartureReleaseMs<=kMaxStrokeMs,
              "Departure release timeout must be bounded and exceed release debounce");
// Bounded contact transition guards, not measured properties of this mechanism.
constexpr uint64_t kNoStableMs=35,kNoMismatchMs=150,kEndpointWitnessMs=250;
constexpr float kMinimumSignalSpanMv=5;
constexpr bool kOpenWindBandConfigured=SHADE_WIND_OPEN_MIN_MV>0 &&
    SHADE_WIND_OPEN_MAX_MV>SHADE_WIND_OPEN_MIN_MV && SHADE_WIND_OPEN_MAX_MV<=3250;
static_assert(kDeployRelayPin!=kRetractRelayPin,"Direction pins must differ");
enum class Direction:uint8_t { Stopped,Deploy,Retract };
enum class Validity:uint8_t { Unavailable,Valid,Fault };
enum class Purpose:uint8_t { None,Jog,Rehome,CalDeploy,CalRetract,Full,Automatic };
enum class Stage:uint8_t { Idle,FindUpper,VerifyUpper,DeployReady,Deploying,VerifyLower,RetractReady,Retracting,VerifyReturn,Complete,Aborted,HomeNotFound };
enum class CommandType:uint8_t { Stop,SetMode,FullDeploy,FullRetract,Target,JogStart,JogKeepalive,JogStop,AckFaults,CalBegin,CalAbort,ConfirmEndpoint,Invalid };
enum Fault:uint16_t { FaultTemperature=1u,FaultWind=2u,FaultTelemetry=4u,FaultConnection=8u,FaultTimeout=16u,FaultCommands=32u,FaultLimits=64u,FaultUnexpectedLimit=128u,FaultStorage=256u };
struct Reply { int code;const char* reason;bool accepted() const { return code==200; } };
struct Reading { bool hardware=true;Validity validity=Validity::Unavailable;float value=0; };
struct LimitInput {
  bool known=false,active=false,lowPending=false;uint64_t lowSince=0;
  void sample(bool high,uint64_t now) {
    if(high) { active=true;known=true;lowPending=false;return; }
    if(!lowPending) { lowSince=now;lowPending=true; }
    if(now-lowSince>=kSwitchReleaseMs) { active=false;known=true; }
  }
};
struct NoWitness {
  bool known=false,closed=false,candidate=false,sampling=false;
  bool mismatching=false,mismatch=false,activePair=false;
  uint64_t changedAt=0,mismatchSince=0,activeSince=0;
  void sample(bool rawClosed,const LimitInput& nc,uint64_t now) {
    if(!sampling||candidate!=rawClosed) { sampling=true;candidate=rawClosed;changedAt=now; }
    if(now-changedAt>=kNoStableMs) { known=true;closed=candidate; }
    const bool different=known&&nc.known&&closed!=nc.active;
    if(different) {
      if(!mismatching) { mismatching=true;mismatchSince=now; }
      mismatch=now-mismatchSince>=kNoMismatchMs;
    } else { mismatching=false;mismatch=false; }
    const bool active=known&&nc.known&&nc.active&&closed&&candidate==closed;
    if(active&&!activePair) activeSince=now;
    activePair=active;
  }
  bool stableMatch(const LimitInput& nc) const {
    return known&&nc.known&&candidate==closed&&closed==nc.active&&!mismatching;
  }
  bool corroborates(uint64_t now) const { return activePair&&now-activeSince>=kNoStableMs; }
};
struct Session {
  static constexpr size_t kFrameCount=48;
  char id[24]={};uint64_t deadline=0,sequence=0,emittedUptime[kFrameCount]={};size_t frameNext=0,frameCount=0;
  bool active() const { return id[0]!='\0'; }
  void registerFrame(uint64_t now) {
    if(frameCount&&emittedUptime[(frameNext+kFrameCount-1)%kFrameCount]==now) return;
    emittedUptime[frameNext]=now;frameNext=(frameNext+1)%kFrameCount;if(frameCount<kFrameCount) ++frameCount;
  }
  bool proves(uint64_t observed,uint64_t now) const {
    if(observed>now||now-observed>=kJogLeaseMs) return false;
    for(size_t n=0;n<frameCount;++n) if(emittedUptime[n]==observed) return true;return false;
  }
  void renew(uint64_t observed) { const uint64_t next=observed+kManualLeaseMs;if(next>deadline) deadline=next; }
};
// One versioned NVS blob commits settings and paired travel times together.
// Never persist position or AUTO mode; every boot requires a trusted reference.
struct SavedSettings {
  uint32_t magic=0x53484433,schema=3,revision=0;
  float deployThresholdC=55,retractThresholdC=45,highWindMph=20;
  float highWindMillivolts=0,windZeroMillivolts=0,windMphPerMillivolt=0;
  float windReferenceMillivolts=0,windReferenceMph=0,windCheckMillivolts=0,windCheckMph=0;
  float deploySeconds=0,retractSeconds=0;
  uint8_t windCalibrated=0,calibrated=0,protectivePathsVerified=0,windDisconnectVerified=0;
  uint32_t checksum=0;
};
struct Controller {
  Session session;Direction motion=Direction::Stopped,lastRelay=Direction::Stopped;Purpose purpose=Purpose::None;Stage stage=Stage::Idle;
  bool stopLatched=true,controlTaskReady=false,ioReady=false,automatic=false,positionKnown=false,hasTarget=false;
  bool calActive=false,pendingUpper=false,pendingLower=false,oppositeReleased=false,commitPending=false;
  bool windTrip=false;
  bool autoEndpointPending=false;Direction autoEndpointDirection=Direction::Stopped;
  uint64_t autoEndpointSince=0;
  float position=0,target=0,candidateDeploy=0,candidateRetract=0;uint16_t latchedFaults=0;
  uint64_t lastTick=0,motionStarted=0,travelDeadline=0,jogDeadline=0,relayStoppedAt=0;
  char jogId[48]={};Reading temperature,wind;uint64_t temperatureAt=0,windAt=0;
  bool windSampleValid=false;float windMillivolts=0,windAverage=0,windMin=0,windMax=0;
  size_t windSamples=0;uint64_t windAverageId=0;SavedSettings settings,pendingSettings;
};
struct StatusSnapshot {
  uint64_t uptimeMs=0;Controller state;LimitInput upper,lower;
  bool inhibited=true,deployPermitted=false,retractPermitted=false;uint16_t faults=0;
  const char* autoBlocked="Unavailable";
};
struct CommandRequest {
  const char* id=nullptr;const char* sessionId=nullptr;const char* jogId=nullptr;
  CommandType type=CommandType::Invalid;Direction direction=Direction::Stopped;Purpose purpose=Purpose::Jog;
  bool automatic=false,hasProof=false,upper=false;uint64_t observed=0;float target=0;
};
Controller controller;LimitInput upperSwitch,lowerSwitch;NoWitness upperNo,lowerNo;
SemaphoreHandle_t controllerMutex=nullptr;WebServer server(80);bool serverStarted=false;
char bootId[24]={},deviceId[32]={};OneWire thermometer;
static uint64_t uptimeMs() { return static_cast<uint64_t>(esp_timer_get_time())/1000; }
static bool outputsInhibited() { return !SHADE_ENABLE_LOADED_OUTPUTS||!controller.ioReady||!controller.controlTaskReady||controller.commitPending; }
static uint32_t settingsChecksum(const SavedSettings& s) {
  const auto* bytes=reinterpret_cast<const uint8_t*>(&s);uint32_t crc=2166136261u;
  for(size_t n=0;n<offsetof(SavedSettings,checksum);++n) crc=(crc^bytes[n])*16777619u;return crc;
}
static bool finiteBetween(float x,float low,float high) { return std::isfinite(x)&&x>=low&&x<=high; }
static bool validSettings(const SavedSettings& s) {
  if(s.magic!=0x53484433||s.schema!=3||!finiteBetween(s.deployThresholdC,-40,125)||
     !finiteBetween(s.retractThresholdC,-40,125)||s.deployThresholdC-s.retractThresholdC<0.5f||
     !finiteBetween(s.highWindMph,1,100)||s.calibrated>1||s.windCalibrated>1||s.protectivePathsVerified>1||s.windDisconnectVerified>1) return false;
  if(s.calibrated&&(!finiteBetween(s.deploySeconds,1,45)||!finiteBetween(s.retractSeconds,1,45))) return false;
  if(!s.calibrated&&(s.deploySeconds!=0||s.retractSeconds!=0)) return false;
  if(!s.windCalibrated) return s.highWindMillivolts==0&&s.windZeroMillivolts==0&&s.windMphPerMillivolt==0&&
    s.windReferenceMillivolts==0&&s.windReferenceMph==0&&s.windCheckMillivolts==0&&s.windCheckMph==0&&!s.windDisconnectVerified;
  if(!finiteBetween(s.windZeroMillivolts,1,3200)||!finiteBetween(s.windReferenceMillivolts,1,3250)||
     !finiteBetween(s.windCheckMillivolts,1,3250)||!finiteBetween(s.windReferenceMph,0.5f,100)||
     !finiteBetween(s.windCheckMph,0.5f,100)||std::fabs(s.windReferenceMph-s.windCheckMph)<1||
     !finiteBetween(s.windMphPerMillivolt,0.0001f,100)) return false;
  const float span=s.windReferenceMillivolts-s.windZeroMillivolts,check=s.windCheckMillivolts-s.windZeroMillivolts;
  if(span<kMinimumSignalSpanMv||check<kMinimumSignalSpanMv) return false;
  const float gain=s.windReferenceMph/span,limit=s.windZeroMillivolts+s.highWindMph/gain;
  return std::fabs(gain-s.windMphPerMillivolt)<=fmaxf(0.00001f,gain*0.001f)&&
    std::fabs(check*gain-s.windCheckMph)<=fmaxf(1,s.windCheckMph*0.15f)&&
    finiteBetween(s.highWindMillivolts,1,3250)&&std::fabs(limit-s.highWindMillivolts)<=1;
}
static void loadSettings() {
  Preferences store;SavedSettings loaded;if(!store.begin("solar-shade",true)) return;
  const bool present=store.getBytesLength("config-v3")!=0;
  const bool read=store.getBytesLength("config-v3")==sizeof(loaded)&&store.getBytes("config-v3",&loaded,sizeof(loaded))==sizeof(loaded);store.end();
  if(read&&loaded.checksum==settingsChecksum(loaded)&&validSettings(loaded)) controller.settings=loaded;
  else if(present) controller.latchedFaults|=FaultStorage;
}
// NVS transaction/readback is outside the control mutex; commitPending disarms outputs.
static bool persistSettings(SavedSettings candidate) {
  candidate.checksum=settingsChecksum(candidate);Preferences store;if(!store.begin("solar-shade",false)) return false;
  const bool written=store.putBytes("config-v3",&candidate,sizeof(candidate))==sizeof(candidate);
  SavedSettings readback;const bool read=store.getBytes("config-v3",&readback,sizeof(readback))==sizeof(readback);store.end();
  return written&&read&&memcmp(&candidate,&readback,sizeof(candidate))==0&&validSettings(readback);
}
static void initializeOutputs() {
  const auto deploy=static_cast<gpio_num_t>(digitalPinToGPIONumber(kDeployRelayPin)),retract=static_cast<gpio_num_t>(digitalPinToGPIONumber(kRetractRelayPin));
  // Inactive latch precedes output direction, as in the attached working sketch.
  const bool a=gpio_set_level(deploy,LOW)==ESP_OK,b=gpio_set_level(retract,LOW)==ESP_OK;
  const bool c=gpio_set_direction(deploy,GPIO_MODE_OUTPUT)==ESP_OK,d=gpio_set_direction(retract,GPIO_MODE_OUTPUT)==ESP_OK;
  controller.ioReady=a&&b&&c&&d;if(!controller.ioReady) controller.latchedFaults|=FaultTelemetry;
}
static bool writeRelays(Direction direction) {
  const auto deploy=static_cast<gpio_num_t>(digitalPinToGPIONumber(kDeployRelayPin)),retract=static_cast<gpio_num_t>(digitalPinToGPIONumber(kRetractRelayPin));
  const bool a=gpio_set_level(deploy,LOW)==ESP_OK,b=gpio_set_level(retract,LOW)==ESP_OK;
  if(!a||!b) return false;if(direction==Direction::Stopped) return true;if(outputsInhibited()) return false;
  return gpio_set_level(direction==Direction::Deploy?deploy:retract,HIGH)==ESP_OK;
}
static void stopMovement(uint64_t now) {
  if(controller.motion!=Direction::Stopped) { controller.lastRelay=controller.motion;controller.relayStoppedAt=now; }
  if(!writeRelays(Direction::Stopped)) controller.latchedFaults|=FaultTelemetry;
  controller.motion=Direction::Stopped;controller.purpose=Purpose::None;controller.jogId[0]='\0';
  controller.jogDeadline=0;controller.travelDeadline=0;controller.hasTarget=false;
}
static bool strokeInProgress() { return controller.stage==Stage::Deploying||controller.stage==Stage::Retracting; }
static void abortCalibration() {
  if(controller.calActive||strokeInProgress()) {
    controller.stage=Stage::Aborted;controller.calActive=false;controller.candidateDeploy=0;controller.candidateRetract=0;
    controller.pendingUpper=false;controller.pendingLower=false;controller.positionKnown=false;
  }
}
static void safeHold(uint64_t now,bool abort=true) {
  controller.autoEndpointPending=false;
  if(abort&&(strokeInProgress()||controller.purpose==Purpose::Rehome)) {
    if(controller.purpose==Purpose::Rehome&&!controller.calActive) controller.stage=Stage::Aborted;
    abortCalibration();controller.positionKnown=false;
  }
  stopMovement(now);controller.stopLatched=true;
}
static uint16_t currentFaults() {
  uint16_t faults=controller.latchedFaults;if(!controller.controlTaskReady||!controller.ioReady) faults|=FaultTelemetry;
  if(upperSwitch.known&&lowerSwitch.known&&upperSwitch.active&&lowerSwitch.active) faults|=FaultLimits;
  if((kUpperNoPin>=0&&upperNo.mismatch)||(kLowerNoPin>=0&&lowerNo.mismatch)) faults|=FaultUnexpectedLimit;
  if(controller.temperature.validity!=Validity::Valid) faults|=FaultTemperature;
  if(!controller.windSampleValid) faults|=FaultWind;return faults;
}
static bool windDisconnectBandIsSeparate(const SavedSettings& settings) {
  if (!kOpenWindBandConfigured) return false;
  const float highest = fmaxf(settings.highWindMillivolts,
      fmaxf(settings.windReferenceMillivolts, settings.windCheckMillivolts));
  return SHADE_WIND_OPEN_MAX_MV <= settings.windZeroMillivolts - kMinimumSignalSpanMv ||
      SHADE_WIND_OPEN_MIN_MV >= highest + kMinimumSignalSpanMv;
}
static const char* autoBlockedReason() {
  if(!SHADE_ENABLE_LOADED_OUTPUTS) return "Output commissioning required";
  if(!SHADE_ENABLE_AUTO) return "Auto disabled in firmware";
  if(!SHADE_VERIFIED_PROTECTIVE_PATHS) return "Verify protective stop paths";
  if(!SHADE_VERIFIED_WIND_DISCONNECT||!kOpenWindBandConfigured) return "Measure wind cable-disconnect voltage";
  if(!controller.settings.windCalibrated) return "Wind calibration needed";
  if(!windDisconnectBandIsSeparate(controller.settings)) return "Wind disconnect band overlaps calibrated range";
  if(!controller.settings.calibrated) return "Winch calibration needed";
  if(!controller.positionKnown) return "Re-home needed";
  if(controller.motion==Direction::Stopped&&
     ((kUpperNoPin>=0&&!upperNo.stableMatch(upperSwitch))||
      (kLowerNoPin>=0&&!lowerNo.stableMatch(lowerSwitch)))) return "Endpoint contact verification needed";
  if(controller.temperature.validity!=Validity::Valid) return "Temperature unavailable";
  if(!controller.windSampleValid||controller.wind.validity!=Validity::Valid) return "Wind unavailable";
  if(currentFaults()) return "Controller fault";
  if(controller.calActive||controller.commitPending) return "Calibration or save active";return nullptr;
}
static bool directionPermitted(Direction d,bool supervised=false) {
  const uint16_t blocking=currentFaults()&~(FaultTemperature|FaultWind);
  if(outputsInhibited()||blocking||!upperSwitch.known||!lowerSwitch.known) return false;
  if(d==Direction::Deploy&&lowerSwitch.active) return false;if(d==Direction::Retract&&upperSwitch.active) return false;
  if(d==Direction::Stopped) return false;
  if(!supervised&&d==Direction::Deploy) {
    if(!controller.settings.windCalibrated||controller.wind.validity!=Validity::Valid) return false;
    if(controller.windTrip) return false;
  }return true;
}
static bool mayStart(Direction d,bool supervised,uint64_t now) {
  return controller.motion==Direction::Stopped&&directionPermitted(d,supervised)&&
    (controller.lastRelay==Direction::Stopped||d==controller.lastRelay||now-controller.relayStoppedAt>=kRelayChangeoverMs);
}
static void invalidateSession(uint64_t now,bool expired) {
  if(controller.autoEndpointPending) { safeHold(now,false);controller.positionKnown=false; }
  if(controller.purpose!=Purpose::Automatic&&controller.motion!=Direction::Stopped) {
    if(expired) controller.latchedFaults|=FaultConnection;safeHold(now);
  }
  if(controller.calActive) abortCalibration();
  // An unconfirmed NC assertion belongs to its originating operator session.
  if (controller.pendingUpper || controller.pendingLower) controller.stage=Stage::Aborted;
  controller.pendingUpper=false;controller.pendingLower=false;controller.session=Session{};
}
static void reachedLimit(uint64_t now) {
  const Purpose purpose=controller.purpose;const Direction motion=controller.motion;
  const float seconds=static_cast<float>(now-controller.motionStarted)/1000;
  stopMovement(now);
  // A single NC input cannot distinguish an endpoint from broken continuity.
  // Elapsed position and commissioning flags are not independent endpoint proof.
  // Pause AUTO and use the existing physical-verification flow before rearming.
  controller.stopLatched=true;controller.positionKnown=false;
  controller.pendingUpper=motion==Direction::Retract;controller.pendingLower=motion==Direction::Deploy;
  if(purpose==Purpose::Automatic&&
     ((motion==Direction::Retract&&kUpperNoPin>=0)||(motion==Direction::Deploy&&kLowerNoPin>=0))) {
    // Keep both outputs off while the optional second contact settles. Only a
    // continuously corroborated pair may retain AUTO's reference and arm state.
    controller.autoEndpointPending=true;controller.autoEndpointDirection=motion;controller.autoEndpointSince=now;
  }
  if(purpose==Purpose::CalDeploy||purpose==Purpose::CalRetract) {
    if(!finiteBetween(seconds,1,45)) { controller.latchedFaults|=FaultUnexpectedLimit;abortCalibration();return; }
    if(purpose==Purpose::CalDeploy) { controller.candidateDeploy=seconds;controller.stage=Stage::VerifyLower; }
    else { controller.candidateRetract=seconds;controller.stage=Stage::VerifyReturn; }
  } else controller.stage=motion==Direction::Retract?Stage::VerifyUpper:Stage::VerifyLower;
}
static void startAutomatic(uint64_t now,Direction direction);
// Independent control task; no sockets, flash, conversion waits or Serial work.
static void controllerTick(uint64_t now) {
  upperSwitch.sample(digitalRead(kUpperPin)==HIGH,now);lowerSwitch.sample(digitalRead(kLowerPin)==HIGH,now);
  if(kUpperNoPin>=0) upperNo.sample(digitalRead(kUpperNoPin)==LOW,upperSwitch,now);
  if(kLowerNoPin>=0) lowerNo.sample(digitalRead(kLowerNoPin)==LOW,lowerSwitch,now);
  if(controller.temperatureAt==0||now-controller.temperatureAt>=kSensorStaleMs) controller.temperature.validity=Validity::Unavailable;
  if(controller.windAt==0||now-controller.windAt>=kSensorStaleMs) { controller.windSampleValid=false;controller.wind.validity=Validity::Unavailable; }
  if (controller.wind.validity==Validity::Valid && controller.settings.windCalibrated) {
    const float limit=controller.settings.highWindMillivolts;
    if (controller.windMillivolts>=limit) controller.windTrip=true;
    else if (controller.windMillivolts<=limit-fmaxf(5.0f,(limit-controller.settings.windZeroMillivolts)*0.05f))
      controller.windTrip=false;
  }
  if(controller.session.active()&&now>=controller.session.deadline) invalidateSession(now,true);
  const uint64_t elapsed=controller.lastTick?now-controller.lastTick:0;controller.lastTick=now;
  if((kUpperNoPin>=0&&upperNo.mismatch)||(kLowerNoPin>=0&&lowerNo.mismatch)) {
    controller.latchedFaults|=FaultUnexpectedLimit;safeHold(now);controller.positionKnown=false;
    controller.pendingUpper=false;controller.pendingLower=false;return;
  }
  if(controller.autoEndpointPending) {
    const bool upper=controller.autoEndpointDirection==Direction::Retract;
    const bool asserted=upper?upperSwitch.known&&upperSwitch.active:lowerSwitch.known&&lowerSwitch.active;
    const NoWitness& witness=upper?upperNo:lowerNo;
    if(!asserted||!controller.automatic||outputsInhibited()||currentFaults()) {
      if(!asserted) controller.latchedFaults|=FaultUnexpectedLimit;
      safeHold(now);controller.positionKnown=false;
      controller.pendingUpper=false;controller.pendingLower=false;return;
    }
    if(witness.corroborates(now)) {
      controller.position=upper?0:100;controller.positionKnown=true;controller.stopLatched=false;
      controller.pendingUpper=false;controller.pendingLower=false;controller.stage=Stage::Idle;
      controller.autoEndpointPending=false;return;
    }
    if(now-controller.autoEndpointSince>=kEndpointWitnessMs) {
      controller.latchedFaults|=FaultUnexpectedLimit;safeHold(now);controller.positionKnown=false;
      controller.pendingUpper=false;controller.pendingLower=false;
    }
    return;
  }
  if(controller.motion!=Direction::Stopped) {
    const bool matching=controller.motion==Direction::Deploy?lowerSwitch.active:upperSwitch.active;
    const bool opposite=controller.motion==Direction::Deploy?upperSwitch.active:lowerSwitch.active;
    if(!opposite) controller.oppositeReleased=true;
    const bool departureStuck=opposite&&!controller.oppositeReleased&&
        now-controller.motionStarted>=kDepartureReleaseMs;
    const uint16_t blocking=currentFaults()&~(FaultTemperature|FaultWind);
    if(blocking||departureStuck||(opposite&&controller.oppositeReleased)) {
      if(departureStuck||(opposite&&controller.oppositeReleased)) controller.latchedFaults|=FaultUnexpectedLimit;
      safeHold(now);controller.positionKnown=false;
      controller.pendingUpper=false;controller.pendingLower=false;return;
    }
    if(matching) { reachedLimit(now);return; }
    if(controller.jogId[0]&&now>=controller.jogDeadline) { controller.latchedFaults|=FaultConnection;safeHold(now);return; }
    if(now>=controller.travelDeadline) {
      const bool home=controller.purpose==Purpose::Rehome;controller.latchedFaults|=FaultTimeout;safeHold(now);controller.positionKnown=false;
      if(home) controller.stage=Stage::HomeNotFound;return;
    }
    if(controller.purpose==Purpose::Automatic&&autoBlockedReason()) { safeHold(now);return; }
    if (controller.purpose==Purpose::Automatic && controller.motion==Direction::Deploy && controller.windTrip) {
      // Keep AUTO armed so its retract decision runs after the reversal delay.
      stopMovement(now);
      return;
    }
    const bool supervised=controller.purpose==Purpose::Rehome||controller.purpose==Purpose::CalDeploy||controller.purpose==Purpose::CalRetract;
    if(!supervised&&!directionPermitted(controller.motion,false)) { safeHold(now);return; }
    if(controller.positionKnown&&controller.settings.calibrated) {
      const float duration=controller.motion==Direction::Deploy?controller.settings.deploySeconds:controller.settings.retractSeconds;
      controller.position=fmaxf(0.001f,fminf(99.999f,controller.position+(controller.motion==Direction::Deploy?1:-1)*elapsed/(duration*10)));
      // An endpoint cannot be established by elapsed time or an NC assertion alone.
      if(controller.hasTarget&&controller.target>0&&controller.target<100&&
         ((controller.motion==Direction::Deploy&&controller.position>=controller.target)||
          (controller.motion==Direction::Retract&&controller.position<=controller.target))) {
        controller.position=controller.target;stopMovement(now);
      }
    }
  }
  if (controller.motion==Direction::Stopped && controller.positionKnown &&
      ((upperSwitch.active && controller.position!=0) || (lowerSwitch.active && controller.position!=100) ||
       (controller.position==0 && !upperSwitch.active) || (controller.position==100 && !lowerSwitch.active))) {
    controller.positionKnown=false;
    controller.stopLatched=true;
    controller.latchedFaults|=FaultUnexpectedLimit;
    return;
  }
  if(controller.automatic&&!controller.stopLatched&&controller.motion==Direction::Stopped) {
    if(autoBlockedReason()) { safeHold(now);return; }
    Direction intent=Direction::Stopped;
    if(controller.windTrip) intent=Direction::Retract;
    else if(controller.temperature.value>=controller.settings.deployThresholdC) intent=Direction::Deploy;
    else if(controller.temperature.value<=controller.settings.retractThresholdC) intent=Direction::Retract;
    if(intent!=Direction::Stopped) startAutomatic(now,intent);
  }
}
static Reply beginMotion(Direction d,Purpose purpose,uint64_t observed,const char* jogId,uint64_t now,float target) {
  const bool supervised=purpose==Purpose::Rehome||purpose==Purpose::CalDeploy||purpose==Purpose::CalRetract;
  if(!mayStart(d,supervised,now)) return {422,"Direction unavailable, not commissioned, or reversal wait"};
  uint64_t maximum=kMaxStrokeMs;
  if(purpose==Purpose::Rehome) maximum=controller.settings.calibrated?static_cast<uint64_t>(fminf(45000,controller.settings.retractSeconds*1200)):kUncalibratedHomeMs;
  else if(!supervised&&controller.settings.calibrated) maximum=static_cast<uint64_t>(fminf(45000,(d==Direction::Deploy?controller.settings.deploySeconds:controller.settings.retractSeconds)*1200));
  controller.motion=d;controller.purpose=purpose;controller.motionStarted=now;controller.travelDeadline=now+maximum;
  controller.autoEndpointPending=false;
  controller.oppositeReleased=!(d==Direction::Deploy?upperSwitch.active:lowerSwitch.active);
  controller.hasTarget=purpose==Purpose::Full||purpose==Purpose::Automatic;controller.target=target;controller.stopLatched=false;
  if(jogId) { snprintf(controller.jogId,sizeof(controller.jogId),"%s",jogId);controller.jogDeadline=observed+kJogLeaseMs; }
  if(!writeRelays(d)) { controller.latchedFaults|=FaultTelemetry;safeHold(now);return {422,"Relay command failed"}; }
  if(purpose!=Purpose::Automatic) controller.session.renew(observed);return {200,"Movement accepted"};
}
static void startAutomatic(uint64_t now,Direction d) {
  if(mayStart(d,false,now)) beginMotion(d,Purpose::Automatic,now,nullptr,now,d==Direction::Deploy?100:0);
}
static StatusSnapshot buildStatus(uint64_t now) {
  StatusSnapshot result;result.uptimeMs=now;result.state=controller;result.upper=upperSwitch;result.lower=lowerSwitch;
  result.inhibited=outputsInhibited();result.faults=currentFaults();result.autoBlocked=autoBlockedReason();
  const bool stopped=controller.motion==Direction::Stopped;
  const bool calDeploy=controller.calActive&&(controller.stage==Stage::DeployReady||controller.stage==Stage::Deploying);
  result.deployPermitted=stopped?mayStart(Direction::Deploy,calDeploy,now):directionPermitted(Direction::Deploy,calDeploy);
  result.retractPermitted=stopped?mayStart(Direction::Retract,true,now):directionPermitted(Direction::Retract,true);return result;
}
static const char* stageName(Stage stage) {
  constexpr const char* names[]={"IDLE","FIND_UPPER","VERIFY_UPPER","DEPLOY_READY","DEPLOYING","VERIFY_LOWER","RETRACT_READY","RETRACTING","VERIFY_RETURN","COMPLETE","ABORTED","HOME_NOT_FOUND"};return names[static_cast<unsigned>(stage)];
}
static Reply applyCommand(const CommandRequest& r,uint64_t now) {
  if(r.hasProof&&!controller.session.proves(r.observed,now)) return {422,"Observed uptime proof stale or unissued"};
  switch(r.type) {
    case CommandType::Stop:safeHold(now);abortCalibration();return {200,"Stopped; Auto paused"};
    case CommandType::JogStop:if(controller.jogId[0]) safeHold(now);return {200,"Held movement stopped"};
    case CommandType::SetMode:
      if(r.automatic&&autoBlockedReason()) return {422,autoBlockedReason()};
      safeHold(now);abortCalibration();controller.automatic=r.automatic;controller.stopLatched=!r.automatic;
      if(r.automatic) { controller.session.renew(r.observed);controllerTick(now); }return {200,r.automatic?"Auto enabled":"Manual selected"};
    case CommandType::AckFaults:
      if(controller.motion!=Direction::Stopped) return {422,"Stop before acknowledging"};
      if(controller.autoEndpointPending) safeHold(now,false);
      controller.latchedFaults&=FaultTelemetry|FaultStorage;
      if(currentFaults()&~(FaultTemperature|FaultWind)) return {422,"Fault cause remains"};return {200,"Recovered motion faults acknowledged; select mode deliberately"};
    case CommandType::CalBegin:
      if(controller.automatic||controller.motion!=Direction::Stopped||controller.commitPending||outputsInhibited()) return {422,"Commission outputs, select Manual and stop first"};
      controller.calActive=true;controller.stage=Stage::FindUpper;controller.positionKnown=false;
      controller.candidateDeploy=0;controller.candidateRetract=0;controller.pendingUpper=false;controller.pendingLower=false;
      return {200,"Hold Re-home, then verify physical top"};
    case CommandType::CalAbort:safeHold(now);abortCalibration();return {200,"Calibration aborted; previous saved pair retained"};
    case CommandType::ConfirmEndpoint: {
      if(controller.motion!=Direction::Stopped||controller.commitPending) return {422,"Stop before endpoint verification"};
      const bool active=r.upper?upperSwitch.known&&upperSwitch.active:lowerSwitch.known&&lowerSwitch.active;
      if(!active||(upperSwitch.active&&lowerSwitch.active)||!(r.upper?controller.pendingUpper:controller.pendingLower)) return {422,"Matching endpoint assertion required; inspect NC continuity"};
      if(currentFaults()&~(FaultTemperature|FaultWind)) return {422,"Resolve motion fault before confirming endpoint"};
      controller.autoEndpointPending=false;
      controller.position=r.upper?0:100;controller.positionKnown=true;controller.pendingUpper=false;controller.pendingLower=false;
      if(controller.calActive&&controller.stage==Stage::VerifyReturn&&r.upper) {
        if(!finiteBetween(controller.candidateDeploy,1,45)||!finiteBetween(controller.candidateRetract,1,45)) return {422,"Both complete strokes required"};
        controller.pendingSettings=controller.settings;controller.pendingSettings.deploySeconds=controller.candidateDeploy;
        controller.pendingSettings.retractSeconds=controller.candidateRetract;controller.pendingSettings.calibrated=1;
        controller.pendingSettings.revision=controller.settings.revision+1;controller.commitPending=true;
      } else if(controller.calActive&&controller.stage==Stage::VerifyUpper&&r.upper) controller.stage=Stage::DeployReady;
      else if(controller.calActive&&controller.stage==Stage::VerifyLower&&!r.upper) controller.stage=Stage::RetractReady;
      else { controller.stage=Stage::Idle;controller.calActive=false; }return {200,"Physical endpoint confirmed"};
    }
    case CommandType::JogKeepalive:
      if(!controller.jogId[0]||strcmp(controller.jogId,r.jogId)!=0||controller.motion==Direction::Stopped) return {422,"Held command expired; cannot restart"};
      if(r.observed+kJogLeaseMs>controller.jogDeadline) controller.jogDeadline=r.observed+kJogLeaseMs;
      controller.session.renew(r.observed);return {200,"Held command renewed"};
    case CommandType::JogStart: {
      if(controller.automatic||outputsInhibited()) return {422,"Commission outputs and select Manual"};
      if(r.purpose==Purpose::Rehome) {
        if(r.direction!=Direction::Retract||controller.motion!=Direction::Stopped) return {422,"Re-home retracts only from stopped"};
        if(controller.calActive&&controller.stage!=Stage::FindUpper&&controller.stage!=Stage::VerifyUpper) return {422,"Abort stroke calibration before Re-home"};
        if(upperSwitch.known&&upperSwitch.active) {
          if(lowerSwitch.active) return {422,"Both limits asserted"};stopMovement(now);controller.positionKnown=false;
          controller.pendingUpper=true;controller.pendingLower=false;controller.stage=Stage::VerifyUpper;return {200,"Upper asserted; relay off. Verify physical top"};
        }
        controller.positionKnown=false;controller.pendingUpper=false;controller.pendingLower=false;controller.stage=Stage::FindUpper;
      } else if(r.purpose==Purpose::CalDeploy) {
        if(!controller.calActive||controller.stage!=Stage::DeployReady||!controller.positionKnown||!upperSwitch.active||r.direction!=Direction::Deploy) return {422,"Confirm physical upper before deployment stroke"};
      } else if(r.purpose==Purpose::CalRetract) {
        if(!controller.calActive||controller.stage!=Stage::RetractReady||!controller.positionKnown||!lowerSwitch.active||r.direction!=Direction::Retract) return {422,"Confirm physical lower before retraction stroke"};
      } else if(controller.calActive) return {422,"Use the guided calibration hold"};
      const Reply reply=beginMotion(r.direction,r.purpose,r.observed,r.id,now,r.direction==Direction::Deploy?100:0);
      if(reply.accepted()&&r.purpose==Purpose::CalDeploy) controller.stage=Stage::Deploying;
      if(reply.accepted()&&r.purpose==Purpose::CalRetract) controller.stage=Stage::Retracting;return reply;
    }
    case CommandType::FullDeploy:case CommandType::FullRetract:case CommandType::Target: {
      if(controller.automatic||controller.calActive||!controller.settings.calibrated||!controller.positionKnown) return {422,"Calibrated position and Manual mode required"};
      const float target=r.type==CommandType::FullDeploy?100:r.type==CommandType::FullRetract?0:r.target;
      if(target==controller.position) return {200,"Already at requested position"};
      return beginMotion(target>controller.position?Direction::Deploy:Direction::Retract,Purpose::Full,r.observed,nullptr,now,target);
    }
    default:return {400,"Unsupported command"};
  }
}
static const char* commandName(CommandType c) {
  constexpr const char* names[]={"STOP","SET_MODE","FULL_DEPLOY","FULL_RETRACT","TARGET_POSITION","JOG_START","JOG_KEEPALIVE","JOG_STOP","ACK_FAULTS","CAL_BEGIN","CAL_ABORT","CONFIRM_ENDPOINT"};return c==CommandType::Invalid?nullptr:names[static_cast<unsigned>(c)];
}
static void writeSettings(JsonObject o,const SavedSettings& s) {
  o["protocolVersion"]=kProtocolVersion;o["revision"]=s.revision;
  o["deployThresholdC"]=s.deployThresholdC;o["retractThresholdC"]=s.retractThresholdC;o["highWindMph"]=s.highWindMph;
  o["highWindMillivolts"]=s.highWindMillivolts;o["windZeroMillivolts"]=s.windZeroMillivolts;o["windMphPerMillivolt"]=s.windMphPerMillivolt;
  o["windReferenceMillivolts"]=s.windReferenceMillivolts;o["windReferenceMph"]=s.windReferenceMph;
  o["windCheckMillivolts"]=s.windCheckMillivolts;o["windCheckMph"]=s.windCheckMph;
  o["windCalibrated"]=bool(s.windCalibrated);o["protectivePathsVerified"]=bool(s.protectivePathsVerified);o["windDisconnectVerified"]=bool(s.windDisconnectVerified);
  o["deploySeconds"]=s.deploySeconds;o["retractSeconds"]=s.retractSeconds;o["calibrated"]=bool(s.calibrated);
  o["jogTimeoutMs"]=kJogLeaseMs;o["sessionTimeoutMs"]=kManualLeaseMs;
}
static void writeInfo(JsonObject o,uint64_t now) {
  o["protocolVersion"]=kProtocolVersion;o["deviceId"]=deviceId;o["deviceName"]=kApName;o["firmwareVersion"]=kFirmwareVersion;
  o["hardwareMode"]="LIVE_CONTROLLER";o["dataSource"]="REAL_HARDWARE";o["ipAddress"]="192.168.4.1";o["bootId"]=bootId;o["uptimeMs"]=now;
  o["motorOutputsEnabled"]=bool(SHADE_ENABLE_LOADED_OUTPUTS);o["temperatureDriverEnabled"]=bool(SHADE_ENABLE_DS18B20);
}
static void writeStatus(JsonObject o,const StatusSnapshot& snapshot) {
  const Controller& s=snapshot.state;
  o["protocolVersion"]=kProtocolVersion;o["bootId"]=bootId;o["uptimeMs"]=snapshot.uptimeMs;o["controlMode"]=s.automatic?"AUTO":"MANUAL";
  o["motionState"]=s.motion==Direction::Deploy?"DEPLOYING":s.motion==Direction::Retract?"RETRACTING":"STOPPED";
  const auto limit=[](JsonObject j,const LimitInput& x) { j["source"]="HARDWARE";if(x.known) j["active"]=x.active;else j["active"]=nullptr; };
  limit(o["upperLimit"].to<JsonObject>(),snapshot.upper);limit(o["lowerLimit"].to<JsonObject>(),snapshot.lower);
  const auto reading=[](JsonObject j,const Reading& r,const char* unit) {
    j["source"]="HARDWARE";j["unit"]=unit;j["validity"]=r.validity==Validity::Valid?"VALID":r.validity==Validity::Fault?"FAULT":"UNAVAILABLE";
    if(r.validity==Validity::Valid) j["value"]=r.value;else j["value"]=nullptr;
  };
  reading(o["temperature"].to<JsonObject>(),s.temperature,"CELSIUS");reading(o["wind"].to<JsonObject>(),s.wind,"MPH");
  o["windSampleValid"]=s.windSampleValid;if(s.windSampleValid) o["windMillivolts"]=s.windMillivolts;else o["windMillivolts"]=nullptr;
  o["windAverageSamples"]=s.windSamples;o["windAverageId"]=s.windAverageId;
  if(s.windSamples==kWindWindow) { o["windAverageMillivolts"]=s.windAverage;o["windAverageMinMillivolts"]=s.windMin;o["windAverageMaxMillivolts"]=s.windMax; }
  else { o["windAverageMillivolts"]=nullptr;o["windAverageMinMillivolts"]=nullptr;o["windAverageMaxMillivolts"]=nullptr; }
  JsonObject relays=o["relays"].to<JsonObject>();relays["deployCommanded"]=!snapshot.inhibited&&s.motion==Direction::Deploy;relays["retractCommanded"]=!snapshot.inhibited&&s.motion==Direction::Retract;
  o["motorOutputsInhibited"]=snapshot.inhibited;o["movementSource"]="HARDWARE";o["outputsCommissioned"]=bool(SHADE_ENABLE_LOADED_OUTPUTS);o["autoCommissioned"]=bool(SHADE_ENABLE_AUTO);
  JsonObject directions=o["directions"].to<JsonObject>();directions["deployPermitted"]=snapshot.deployPermitted;directions["retractPermitted"]=snapshot.retractPermitted;
  const bool ready=s.settings.calibrated&&s.positionKnown;
  JsonObject caps=o["capabilities"].to<JsonObject>();caps["positionTargets"]=ready&&!snapshot.inhibited;caps["jogLease"]=true;caps["autoReady"]=snapshot.autoBlocked==nullptr;
  caps["benchSettings"]=false;caps["settings"]=true;caps["winchCalibration"]=true;caps["windCalibration"]=true;
  o["positionKnown"]=s.positionKnown;o["positionReady"]=ready;o["calibrated"]=bool(s.settings.calibrated);o["positionEstimated"]=s.positionKnown&&s.position>0&&s.position<100;
  if(s.positionKnown) o["positionPercent"]=s.position;else o["positionPercent"]=nullptr;
  if(s.hasTarget) o["targetPercent"]=s.target;else o["targetPercent"]=nullptr;
  o["stopLatched"]=s.stopLatched;o["settingsRevision"]=s.settings.revision;
  if(snapshot.autoBlocked) o["autoBlockedReason"]=snapshot.autoBlocked;else o["autoBlockedReason"]=nullptr;
  JsonObject cal=o["calibration"].to<JsonObject>();cal["stage"]=stageName(s.stage);
  cal["message"]=s.stage==Stage::HomeNotFound?"Home not found":s.stage==Stage::Aborted?"Interrupted; previous calibration retained":stageName(s.stage);
  if(s.pendingUpper) cal["endpointPending"]="UPPER";else if(s.pendingLower) cal["endpointPending"]="LOWER";else cal["endpointPending"]=nullptr;
  if(s.candidateDeploy>0) cal["candidateDeploySeconds"]=s.candidateDeploy;else cal["candidateDeploySeconds"]=nullptr;
  if(s.candidateRetract>0) cal["candidateRetractSeconds"]=s.candidateRetract;else cal["candidateRetractSeconds"]=nullptr;
  constexpr struct { uint16_t mask;const char* name; } faults[]={ {FaultTemperature,"TEMPERATURE_SENSOR"},{FaultWind,"WIND_SENSOR"},{FaultTelemetry,"INVALID_TELEMETRY"},{FaultConnection,"CONNECTION_LOST"},{FaultTimeout,"MOVEMENT_TIMEOUT"},{FaultCommands,"CONFLICTING_COMMANDS"},{FaultLimits,"CONFLICTING_LIMITS"},{FaultUnexpectedLimit,"UNEXPECTED_LIMIT"},{FaultStorage,"STORAGE"} };
  JsonArray list=o["faults"].to<JsonArray>();for(const auto& f:faults) if(snapshot.faults&f.mask) list.add(f.name);
  JsonArray allowed=o["allowedCommands"].to<JsonArray>();allowed.add("STOP");allowed.add("JOG_STOP");allowed.add("SET_MODE");allowed.add("ACK_FAULTS");allowed.add("CAL_ABORT");
  const bool stopped=s.motion==Direction::Stopped;
  if(stopped&&!s.automatic&&!s.commitPending&&!snapshot.inhibited) {
    if(!s.calActive) allowed.add("CAL_BEGIN");
    if(s.pendingUpper||s.pendingLower) allowed.add("CONFIRM_ENDPOINT");
  }
  if(!snapshot.inhibited&&!s.automatic&&!s.commitPending) {
    if(stopped) {
      allowed.add("JOG_START");
      if(ready&&!s.calActive) { if(snapshot.deployPermitted) allowed.add("FULL_DEPLOY");if(snapshot.retractPermitted) allowed.add("FULL_RETRACT");allowed.add("TARGET_POSITION"); }
    } else if(s.jogId[0]) allowed.add("JOG_KEEPALIVE");
  }
}

static bool authorized() {
  if (server.header(kTokenHeader) == kApiToken) return true;
  server.send(401, "application/json", "{\"accepted\":false,\"reason\":\"Unauthorized\"}");
  return false;
}

static void sendJson(int code, const JsonDocument& document) {
  String body;
  serializeJson(document, body);
  server.sendHeader("Cache-Control", "no-store");
  server.send(code, "application/json", body);
}

struct RequestReader {
  const char* next;
  const char* end;
  int read() { return next == end ? -1 : static_cast<unsigned char>(*next++); }
  size_t readBytes(char* buffer, size_t length) {
    const size_t available = static_cast<size_t>(end - next);
    const size_t count = length < available ? length : available;
    memcpy(buffer, next, count);
    next += count;
    return count;
  }
};

static bool readRequest(JsonDocument& document) {
  const String contentType = server.header("Content-Type");
  const String body = server.arg("plain");
  if ((contentType != "application/json" && !contentType.startsWith("application/json;")) ||
      body.length() == 0 || body.length() > kMaxBodyBytes) return false;
  RequestReader reader{body.c_str(), body.c_str() + body.length()};
  if (deserializeJson(document, reader, DeserializationOption::NestingLimit(2)) ||
      !document.is<JsonObject>()) return false;
  for (int c = reader.read(); c != -1; c = reader.read()) {
    if (c != ' ' && c != '\t' && c != '\r' && c != '\n') return false;
  }
  return true;
}
static bool onlyFields(JsonObjectConst object, std::initializer_list<const char*> fields) {
  for (JsonPairConst field : object) {
    bool match = false;
    for (const char* name : fields) {
      if (field.key().size() == strlen(name) && strcmp(field.key().c_str(), name) == 0) {
        match = true;
        break;
      }
    }
    if (!match) return false;
  }
  return true;
}
static const char* stringField(JsonObjectConst object, const char* name, size_t maximum) {
  const JsonString value = object[name].as<JsonString>();
  const char* text = value.c_str();
  return text && value.size() > 0 && value.size() <= maximum && strlen(text) == value.size() ? text : nullptr;
}
static bool versionMatches(JsonObjectConst object) {
  return object["protocolVersion"].is<int>() && object["protocolVersion"].as<int>() == kProtocolVersion;
}
static bool hasSession(const char* id) {
  return id && controller.session.active() && strcmp(controller.session.id, id) == 0;
}
static bool parseSequence(const char* id, const char* session, uint64_t& sequence) {
  if (!id || !session) return false;
  const size_t length = strlen(session);
  if (strlen(id) <= length + 1 || strncmp(id, session, length) || id[length] != ':' ||
      id[length + 1] < '1' || id[length + 1] > '9') return false;
  sequence = 0;
  for (const char* digit = id + length + 1; *digit; ++digit) {
    if (*digit < '0' || *digit > '9' || sequence > (UINT64_MAX - (*digit - '0')) / 10) return false;
    sequence = sequence * 10 + (*digit - '0');
  }
  return true;
}

static bool parseCommand(JsonObjectConst object, CommandRequest& r) {
  r.id = stringField(object, "commandId", sizeof(controller.jogId) - 1);
  r.sessionId = stringField(object, "sessionId", sizeof(controller.session.id) - 1);
  const char* type = stringField(object, "type", 32);
  if (!versionMatches(object) || !r.id || !r.sessionId || !type) return false;
  for (unsigned i = 0; i < static_cast<unsigned>(CommandType::Invalid); ++i) {
    const auto command = static_cast<CommandType>(i);
    if (strcmp(type, commandName(command)) == 0) { r.type = command; break; }
  }
  r.hasProof = object["observedUptimeMs"].is<uint64_t>();
  r.observed = object["observedUptimeMs"].as<uint64_t>();
  switch (r.type) {
    case CommandType::FullDeploy:
    case CommandType::FullRetract:
    case CommandType::CalBegin:
      return r.hasProof && onlyFields(object, {"protocolVersion","sessionId","commandId","type","observedUptimeMs"});
    case CommandType::Target:
      r.target = object["targetPercent"].as<int>();
      return r.hasProof && object["targetPercent"].is<int>() && r.target >= 0 && r.target <= 100 &&
          onlyFields(object, {"protocolVersion","sessionId","commandId","type","observedUptimeMs","targetPercent"});
    case CommandType::SetMode: {
      const char* mode = stringField(object, "mode", 8);
      if (!mode) return false;
      r.automatic = strcmp(mode, "AUTO") == 0;
      if (r.automatic) return r.hasProof && onlyFields(object, {"protocolVersion","sessionId","commandId","type","mode","observedUptimeMs"});
      return strcmp(mode, "MANUAL") == 0 && onlyFields(object, {"protocolVersion","sessionId","commandId","type","mode"});
    }
    case CommandType::JogStart: {
      const char* direction = stringField(object, "direction", 8);
      const char* purpose = stringField(object, "purpose", 12);
      if (!direction || !purpose || !r.hasProof) return false;
      if (strcmp(direction, "DEPLOY") == 0) r.direction = Direction::Deploy;
      else if (strcmp(direction, "RETRACT") == 0) r.direction = Direction::Retract;
      else return false;
      if (strcmp(purpose, "JOG") == 0) r.purpose = Purpose::Jog;
      else if (strcmp(purpose, "REHOME") == 0) r.purpose = Purpose::Rehome;
      else if (strcmp(purpose, "CAL_DEPLOY") == 0) r.purpose = Purpose::CalDeploy;
      else if (strcmp(purpose, "CAL_RETRACT") == 0) r.purpose = Purpose::CalRetract;
      else return false;
      return onlyFields(object, {"protocolVersion","sessionId","commandId","type","observedUptimeMs","direction","purpose"});
    }
    case CommandType::JogKeepalive:
      r.jogId = stringField(object, "jogId", sizeof(controller.jogId) - 1);
      return r.hasProof && r.jogId &&
          onlyFields(object, {"protocolVersion","sessionId","commandId","type","observedUptimeMs","jogId"});
    case CommandType::ConfirmEndpoint: {
      const char* endpoint = stringField(object, "endpoint", 6);
      if (!endpoint) return false;
      r.upper = strcmp(endpoint, "UPPER") == 0;
      return r.hasProof && (r.upper || strcmp(endpoint, "LOWER") == 0) &&
          onlyFields(object, {"protocolVersion","sessionId","commandId","type","observedUptimeMs","endpoint"});
    }
    case CommandType::Invalid:
      return false;
    default:
      return onlyFields(object, {"protocolVersion","sessionId","commandId","type"});
  }
}

static void sendEnvelope(Reply reply, const StatusSnapshot& snapshot,
                         const char* commandId, const char* newSession, bool includeSettings) {
  JsonDocument document;
  JsonObject root = document.to<JsonObject>();
  root["protocolVersion"] = kProtocolVersion;
  root["accepted"] = reply.accepted();
  root["reason"] = reply.reason;
  if (commandId) root["commandId"] = commandId;
  if (newSession) {
    root["sessionId"] = newSession;
    writeInfo(root["info"].to<JsonObject>(), snapshot.uptimeMs);
  }
  if (includeSettings) writeSettings(root["settings"].to<JsonObject>(), snapshot.state.settings);
  writeStatus(root["state"].to<JsonObject>(), snapshot);
  sendJson(reply.code, document);
}
static void handleInfo() {
  if (!authorized()) return;
  JsonDocument document;
  writeInfo(document.to<JsonObject>(), uptimeMs());
  sendJson(200, document);
}
static void handleStatus() {
  if (!authorized()) return;
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  const StatusSnapshot snapshot = buildStatus(uptimeMs());
  xSemaphoreGive(controllerMutex);
  JsonDocument document;
  writeStatus(document.to<JsonObject>(), snapshot);
  sendJson(200, document);
}
static void handleSession() {
  if (!authorized()) return;
  JsonDocument request;
  const bool valid = readRequest(request);
  const JsonObjectConst object = request.as<JsonObjectConst>();
  const char* action = stringField(object, "action", 8);
  const char* session = stringField(object, "sessionId", sizeof(controller.session.id) - 1);
  Reply reply{400, "Invalid session request"};
  char newSession[sizeof(controller.session.id)] = {};
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  const uint64_t now = uptimeMs();
  controllerTick(now);
  if (valid && action && versionMatches(object)) {
    if (strcmp(action, "OPEN") == 0 && onlyFields(object, {"protocolVersion","action"})) {
      if (controller.session.active()) reply = {409, "Controller already has a session"};
      else {
        snprintf(newSession, sizeof(newSession), "s%08lx%08lx",
                 static_cast<unsigned long>(esp_random()), static_cast<unsigned long>(esp_random()));
        snprintf(controller.session.id, sizeof(controller.session.id), "%s", newSession);
        controller.session.deadline = now + kManualLeaseMs;
        controller.session.registerFrame(now);
        reply = {200, "Controller session opened"};
      }
    } else if (strcmp(action, "CLOSE") == 0 && session && onlyFields(object, {"protocolVersion","action","sessionId"})) {
      if (!hasSession(session)) reply = {409, "Session unavailable"};
      else { invalidateSession(now, false); reply = {200, "Controller session closed"}; }
    }
  }
  const StatusSnapshot snapshot = buildStatus(now);
  xSemaphoreGive(controllerMutex);
  sendEnvelope(reply, snapshot, nullptr, newSession[0] ? newSession : nullptr, false);
}
static void handleHeartbeat() {
  if (!authorized()) return;
  JsonDocument request;
  const bool valid = readRequest(request);
  const JsonObjectConst object = request.as<JsonObjectConst>();
  const char* session = stringField(object, "sessionId", sizeof(controller.session.id) - 1);
  const uint64_t seen = object["observedUptimeMs"].as<uint64_t>();
  Reply reply{400, "Invalid heartbeat"};
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  const uint64_t now = uptimeMs();
  controllerTick(now);
  if (valid && versionMatches(object) && session && object["observedUptimeMs"].is<uint64_t>() &&
      onlyFields(object, {"protocolVersion","sessionId","observedUptimeMs"})) {
    if (!hasSession(session)) reply = {409, "Session unavailable"};
    else if (!controller.session.proves(seen, now)) reply = {422, "Observed uptime proof stale or unissued"};
    else { controller.session.renew(seen); reply = {200, "Heartbeat accepted"}; }
  }
  if (hasSession(session)) controller.session.registerFrame(now);
  const StatusSnapshot snapshot = buildStatus(now);
  xSemaphoreGive(controllerMutex);
  sendEnvelope(reply, snapshot, nullptr, nullptr, false);
}

// Call only while commitPending disarms outputs. Never hold the control mutex across NVS I/O.
static Reply finishCommit(SavedSettings candidate, bool calibration) {
  const bool persisted = persistSettings(candidate);
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  if (persisted) {
    controller.settings = candidate;
    if (calibration) {
      controller.stage = Stage::Complete;
      controller.calActive = false;
    }
  } else {
    controller.latchedFaults |= FaultStorage;
    if (calibration) abortCalibration();
  }
  controller.commitPending = false;
  xSemaphoreGive(controllerMutex);
  if (!persisted) return {422, "Controller could not verify storage"};
  return {200, calibration ? "Both stroke times saved and read back" : "Settings saved and read back"};
}
static void handleCommand() {
  if (!authorized()) return;
  JsonDocument request;
  const bool read = readRequest(request);
  CommandRequest command;
  const bool valid = parseCommand(request.as<JsonObjectConst>(), command) && read;
  uint64_t sequence = 0;
  Reply reply{400, "Invalid command fields"};
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  const uint64_t now = uptimeMs();
  controllerTick(now);
  if (valid && parseSequence(command.id, command.sessionId, sequence)) {
    if (!hasSession(command.sessionId)) reply = {409, "Session unavailable"};
    else if (sequence <= controller.session.sequence) reply = {409, "Command sequence used or superseded"};
    else {
      controller.session.sequence = sequence;
      reply = applyCommand(command, now);
    }
  }
  const bool commit = reply.accepted() && controller.commitPending;
  const SavedSettings candidate = controller.pendingSettings;
  xSemaphoreGive(controllerMutex);
  if (commit) reply = finishCommit(candidate, true);
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  const uint64_t replyAt = uptimeMs();
  if (hasSession(command.sessionId)) controller.session.registerFrame(replyAt);
  const StatusSnapshot snapshot = buildStatus(replyAt);
  xSemaphoreGive(controllerMutex);
  sendEnvelope(reply, snapshot, command.id, nullptr, false);
}

static bool parseSettings(JsonObjectConst object, SavedSettings& s) {
  if (!onlyFields(object, {"protocolVersion","sessionId","observedUptimeMs","revision",
      "deployThresholdC","retractThresholdC","highWindMph","highWindMillivolts",
      "windZeroMillivolts","windMphPerMillivolt","windReferenceMillivolts","windReferenceMph",
      "windCheckMillivolts","windCheckMph","windCalibrated","protectivePathsVerified","windDisconnectVerified"})) return false;
  struct Field { const char* name; float SavedSettings::*target; };
  const Field fields[] = {
    {"deployThresholdC",&SavedSettings::deployThresholdC}, {"retractThresholdC",&SavedSettings::retractThresholdC},
    {"highWindMph",&SavedSettings::highWindMph}, {"highWindMillivolts",&SavedSettings::highWindMillivolts},
    {"windZeroMillivolts",&SavedSettings::windZeroMillivolts}, {"windMphPerMillivolt",&SavedSettings::windMphPerMillivolt},
    {"windReferenceMillivolts",&SavedSettings::windReferenceMillivolts}, {"windReferenceMph",&SavedSettings::windReferenceMph},
    {"windCheckMillivolts",&SavedSettings::windCheckMillivolts}, {"windCheckMph",&SavedSettings::windCheckMph},
  };
  for (const Field& f : fields) {
    if (!object[f.name].is<float>()) return false;
    s.*f.target = object[f.name].as<float>();
  }
  if (!object["windCalibrated"].is<bool>() || !object["protectivePathsVerified"].is<bool>() ||
      !object["windDisconnectVerified"].is<bool>()) return false;
  s.windCalibrated = object["windCalibrated"].as<bool>();
  s.protectivePathsVerified = object["protectivePathsVerified"].as<bool>();
  s.windDisconnectVerified = object["windDisconnectVerified"].as<bool>();
  return validSettings(s);
}
static void handleSettingsGet() {
  if (!authorized()) return;
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  const SavedSettings settings = controller.settings;
  xSemaphoreGive(controllerMutex);
  JsonDocument document;
  writeSettings(document.to<JsonObject>(), settings);
  sendJson(200, document);
}
static void handleSettingsPost() {
  if (!authorized()) return;
  JsonDocument request;
  const bool read = readRequest(request);
  const JsonObjectConst object = request.as<JsonObjectConst>();
  const char* session = stringField(object, "sessionId", sizeof(controller.session.id) - 1);
  const uint64_t seen = object["observedUptimeMs"].as<uint64_t>();
  Reply reply{400, "Invalid settings fields"};
  bool commit = false;
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  const uint64_t now = uptimeMs();
  controllerTick(now);
  SavedSettings candidate = controller.settings;
  if (read && versionMatches(object) && session && object["observedUptimeMs"].is<uint64_t>() &&
      object["revision"].is<uint32_t>()) {
    if (!hasSession(session)) reply = {409, "Session unavailable"};
    else if (!controller.session.proves(seen, now)) reply = {422, "Observed uptime proof stale or unissued"};
    else if (object["revision"].as<uint32_t>() != controller.settings.revision) reply = {409, "Settings changed; read back and retry"};
    else if (controller.motion != Direction::Stopped || controller.commitPending || controller.calActive)
      reply = {422, "Stop motion and finish or cancel travel calibration"};
    else if (!parseSettings(object, candidate)) reply = {422, "Thresholds or wind calibration are invalid"};
    else if ((candidate.protectivePathsVerified && !SHADE_VERIFIED_PROTECTIVE_PATHS) ||
             (candidate.windDisconnectVerified && !SHADE_VERIFIED_WIND_DISCONNECT))
      reply = {422, "Hardware evidence required for protective path flags"};
    else {
      const SavedSettings& old = controller.settings;
      const bool changedWind = old.windZeroMillivolts != candidate.windZeroMillivolts ||
          old.windMphPerMillivolt != candidate.windMphPerMillivolt ||
          old.windCheckMillivolts != candidate.windCheckMillivolts ||
          old.windReferenceMillivolts != candidate.windReferenceMillivolts;
      if (changedWind && candidate.windDisconnectVerified) reply = {422, "Recalibration requires repeating the disconnect check"};
      else {
        safeHold(now, false);
        candidate.revision++;
        controller.commitPending = true;
        commit = true;
      }
    }
  }
  xSemaphoreGive(controllerMutex);
  if (commit) reply = finishCommit(candidate, false);
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  const uint64_t replyAt = uptimeMs();
  if (hasSession(session)) controller.session.registerFrame(replyAt);
  const StatusSnapshot snapshot = buildStatus(replyAt);
  xSemaphoreGive(controllerMutex);
  sendEnvelope(reply, snapshot, nullptr, nullptr, true);
}

static void controlTask(void*) {
  TickType_t previous = xTaskGetTickCount();
  const TickType_t period = pdMS_TO_TICKS(kControlPeriodMs);
  for (;;) {
    xSemaphoreTake(controllerMutex, portMAX_DELAY);
    controllerTick(uptimeMs());
    xSemaphoreGive(controllerMutex);
    vTaskDelayUntil(&previous, period ? period : 1);
  }
}

static void publishTemperature(uint64_t now, bool valid, float celsius) {
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  controller.temperatureAt = now;
  controller.temperature.validity = valid ? Validity::Valid : Validity::Fault;
  controller.temperature.value = celsius;
  xSemaphoreGive(controllerMutex);
}
struct TemperatureAcquisition {
  bool converting = false;
  uint64_t next = 0;
  uint8_t address[8] = {}, markerHigh = 0, markerLow = 0;
};
static TemperatureAcquisition temperatureAcquisition;

static bool selectTemperatureDevice(const uint8_t address[8]) {
  if (!thermometer.reset()) return false;
  thermometer.select(address);
  return true;
}
static bool readTemperatureScratchpad(const uint8_t address[8], uint8_t scratch[9]) {
  if (!selectTemperatureDevice(address)) return false;
  thermometer.write(0xBE); // Read Scratchpad, including its CRC.
  for (unsigned i = 0; i < 9; ++i) scratch[i] = thermometer.read();
  return OneWire::crc8(scratch, 8) == scratch[8] && scratch[5] == 0xff &&
      scratch[6] == 0x0c && scratch[7] == 0x10;
}
static bool writeTemperatureMarker(const uint8_t address[8], uint8_t high, uint8_t low) {
  if (!selectTemperatureDevice(address)) return false;
  // TH/TL are unused by this controller. Write RAM only; NEVER Copy Scratchpad (0x48).
  // The actual Auto thresholds remain the Nano's separate persisted settings.
  thermometer.write(0x4E);
  thermometer.write(high);
  thermometer.write(low);
  thermometer.write(0x7F); // Explicit 12-bit conversion, maximum 750 ms.
  uint8_t scratch[9];
  return readTemperatureScratchpad(address, scratch) && scratch[2] == high &&
      scratch[3] == low && scratch[4] == 0x7f;
}
static bool prepareTemperatureConversion(TemperatureAcquisition& acquisition) {
  thermometer.reset_search();
  uint8_t other[8];
  if (!thermometer.search(acquisition.address) || acquisition.address[0] != 0x28 ||
      OneWire::crc8(acquisition.address, 7) != acquisition.address[7] || thermometer.search(other))
    return false; // Exactly one CRC-identified DS18B20; never broadcast a reading.
  if (!selectTemperatureDevice(acquisition.address)) return false;
  thermometer.write(0xB4); // Read Power Supply: this build requires external VDD.
  if (thermometer.read_bit() != 1) return false;

  // A power-on reset restores TH/TL/config from EEPROM along with the 85 C default.
  // First prove Recall E2 actually changed verified RAM, so a missed command cannot
  // make an old RAM marker masquerade as the EEPROM baseline. Two different probes
  // also handle an EEPROM alarm pair that happens to equal one of the probes.
  constexpr uint8_t probes[2][2] = {{0xa5, 0x5a}, {0x3c, 0xc3}};
  bool baselineKnown = false;
  uint8_t scratch[9];
  for (const auto& probe : probes) {
    if (!writeTemperatureMarker(acquisition.address, probe[0], probe[1]) ||
        !selectTemperatureDevice(acquisition.address)) return false;
    thermometer.write(0xB8); // Recall only; no EEPROM wear or persistent alarm edit.
    bool recalled = false;
    for (unsigned slot = 0; slot < 32; ++slot) {
      if (thermometer.read_bit() == 1) { recalled = true; break; }
    }
    if (!recalled || !readTemperatureScratchpad(acquisition.address, scratch)) return false;
    if (scratch[2] != probe[0] || scratch[3] != probe[1]) { baselineKnown = true; break; }
  }
  if (!baselineKnown) return false;
  acquisition.markerHigh = scratch[2] ^ 0x80;
  acquisition.markerLow = scratch[3] ^ 0x80;
  if (!writeTemperatureMarker(acquisition.address, acquisition.markerHigh, acquisition.markerLow) ||
      !selectTemperatureDevice(acquisition.address)) return false;
  thermometer.write(0x44, 0); // Externally powered conversion; DQ is not held high.
  // A ready bit alone could mean the Convert command never arrived. Observe busy
  // first, then require completion plus the same volatile marker and valid CRC.
  return thermometer.read_bit() == 0;
}
static void serviceTemperature(uint64_t now) {
  if (!SHADE_ENABLE_DS18B20 || now < temperatureAcquisition.next) return;
  auto& acquisition = temperatureAcquisition;
  if (!acquisition.converting) {
    if (!prepareTemperatureConversion(acquisition)) {
      publishTemperature(now, false, 0);
      acquisition.next = now + 750;
      return;
    }
    acquisition.converting = true;
    acquisition.next = uptimeMs() + 750; // Start timing after bus setup, not before it.
    return;
  }
  uint8_t scratch[9] = {};
  const bool completed = thermometer.read_bit() == 1;
  const bool intact = completed && readTemperatureScratchpad(acquisition.address, scratch) &&
      scratch[2] == acquisition.markerHigh && scratch[3] == acquisition.markerLow && scratch[4] == 0x7f;
  const int16_t raw = static_cast<int16_t>(uint16_t(scratch[0]) | (uint16_t(scratch[1]) << 8));
  const float celsius = static_cast<float>(raw) / 16.0f;
  // Genuine 85 C is accepted only after this proved conversion. A reset's 85 C
  // cannot satisfy the marker check because EEPROM contains a different pair.
  publishTemperature(now, intact && finiteBetween(celsius, -55, 125), celsius);
  acquisition.converting = false;
  acquisition.next = now + 100;
}
static void serviceWind(uint64_t now) {
  static uint64_t next = 0;
  static unsigned count = 0;
  static float sum = 0, low = 0, high = 0;
  if (now < next) return;
  // Start a new complete window after a long sampling gap.
  const bool gap = next && now - next > 2 * kWindPeriodMs;
  if (gap) count = 0;
  next = now + kWindPeriodMs;
  const float mv = analogReadMilliVolts(kWindPin);
  const bool openWire = kOpenWindBandConfigured &&
      finiteBetween(mv, SHADE_WIND_OPEN_MIN_MV, SHADE_WIND_OPEN_MAX_MV);
  const bool valid = finiteBetween(mv, 1, 3250) && !openWire;
  if (!valid) count = 0;
  else {
    if (count == 0) { sum = 0; low = mv; high = mv; }
    sum += mv;
    low = fminf(low, mv);
    high = fmaxf(high, mv);
    ++count;
  }
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  controller.windAt = now;
  controller.windMillivolts = mv;
  controller.windSampleValid = valid;
  if (!valid || gap) controller.windSamples = 0;
  if (count == kWindWindow) {
    controller.windAverage = sum / kWindWindow;
    controller.windMin = low;
    controller.windMax = high;
    controller.windSamples = count;
    ++controller.windAverageId;
    count = 0;
  }
  controller.wind.validity = !valid ? Validity::Fault :
      controller.settings.windCalibrated ? Validity::Valid : Validity::Unavailable;
  controller.wind.value = fmaxf(0, (mv - controller.settings.windZeroMillivolts) * controller.settings.windMphPerMillivolt);
  if (controller.wind.value > 200) controller.wind.validity = Validity::Fault;
  xSemaphoreGive(controllerMutex);
}
static void sensorTask(void*) {
  for (;;) {
    const uint64_t now = uptimeMs();
    serviceWind(now);
    serviceTemperature(now);
    vTaskDelay(pdMS_TO_TICKS(10) ? pdMS_TO_TICKS(10) : 1);
  }
}

void setup() {
  initializeOutputs();
  pinMode(kUpperPin, INPUT_PULLUP);
  pinMode(kLowerPin, INPUT_PULLUP);
  if(kUpperNoPin>=0) pinMode(kUpperNoPin, INPUT_PULLUP);
  if(kLowerNoPin>=0) pinMode(kLowerNoPin, INPUT_PULLUP);
  analogReadResolution(12);
  analogSetPinAttenuation(kWindPin, ADC_11db);
  if (SHADE_ENABLE_DS18B20) thermometer.begin(digitalPinToGPIONumber(kTemperaturePin));
  Serial.begin(115200);
  loadSettings();
  controllerMutex = xSemaphoreCreateMutex();
  if (!controllerMutex) return;
  snprintf(deviceId, sizeof(deviceId), "solarshade-%012llx",
           static_cast<unsigned long long>(ESP.getEfuseMac() & UINT64_C(0xffffffffffff)));
  snprintf(bootId, sizeof(bootId), "b%08lx%08lx",
           static_cast<unsigned long>(esp_random()), static_cast<unsigned long>(esp_random()));
  const IPAddress ip(192, 168, 4, 1);
  const IPAddress mask(255, 255, 255, 0);
  WiFi.mode(WIFI_AP);
  if (!WiFi.softAPConfig(ip, ip, mask) || !WiFi.softAP(kApName, kApPassword)) return;
  xSemaphoreTake(controllerMutex, portMAX_DELAY);
  controller.controlTaskReady = xTaskCreate(controlTask, "shade-control", 4096, nullptr, 3, nullptr) == pdPASS;
  xSemaphoreGive(controllerMutex);
  if (xTaskCreate(sensorTask, "shade-sensors", 4096, nullptr, 1, nullptr) != pdPASS)
    Serial.println("Sensor task could not start");
  const char* headers[] = {kTokenHeader, "Content-Type"};
  server.collectHeaders(headers, sizeof(headers) / sizeof(headers[0]));
  server.on("/api/info", HTTP_GET, handleInfo);
  server.on("/api/status", HTTP_GET, handleStatus);
  server.on("/api/session", HTTP_POST, handleSession);
  server.on("/api/heartbeat", HTTP_POST, handleHeartbeat);
  server.on("/api/command", HTTP_POST, handleCommand);
  server.on("/api/settings", HTTP_GET, handleSettingsGet);
  server.on("/api/settings", HTTP_POST, handleSettingsPost);
  server.onNotFound([] { server.send(404, "application/json", "{\"accepted\":false,\"reason\":\"Route unavailable\"}"); });
  server.begin();
  serverStarted = true;
  Serial.printf("Solar Shade Controller %s · protocol %d\n", kFirmwareVersion, kProtocolVersion);
}
void loop() {
  if (serverStarted) server.handleClient();
  delay(2);
}


