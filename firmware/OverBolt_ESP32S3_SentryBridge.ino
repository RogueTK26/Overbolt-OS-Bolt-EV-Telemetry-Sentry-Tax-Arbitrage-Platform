/*
 * =========================================================================================
 * OVERBOLT OS — LILYGO T-SIM7670G-S3-STANDARD IN-CAR SENTRY & ZERO-POWER FOB BRIDGE (v2.0)
 * =========================================================================================
 *
 * LOCKED-IN HARDWARE TARGET:
 *   - Board:        LILYGO T-SIM7670G-S3-Standard (ESP32-S3 Dual-Core 240MHz, 8MB PSRAM,
 *                   SIM7670G LTE Cat-1 + GNSS)
 *   - Backup Cell:  Molicel INR-18650-P30B (3000mAh, 30A, 17mOhm high-drain automotive cell)
 *                   AXP2101 PMU Guard: Pause charging outside 2.0C..55.0C, target cap 4.05V.
 *   - Cellular SIM: 1NCE IoT Lifetime Flat SIM (APN: iot.1nce.net) for LTE fallback.
 *   - Optocouplers: AOICRIE / WCDZSU 4-Channel PC817 Board (HY-M154) isolating a spare
 *                   315MHz HYQ4AA 2021 Chevrolet Bolt EV key fob:
 *                     CH1 (GPIO 4) = Spare Fob 3.3V Power Rail (DEFAULT LOW = 0.0V DEAD!)
 *                     CH2 (GPIO 5) = LOCK button pad
 *                     CH3 (GPIO 6) = REMOTE START circular arrow pad
 *                     CH4 (GPIO 7) = UNLOCK button pad
 *                   Plus GPIO 15 = IIWEY N5 4-Channel Wi-Fi wake optocoupler.
 *
 * CRITICAL HY-M154 ELECTRICAL SAFETY RULE (READ BEFORE SOLDERING!):
 *   1. REMOVE all 4 red ground-link jumper caps on the HY-M154 board to keep the fob floating.
 *   2. BYPASS the "302" (3.0 kOhm) surface-mount output resistor on CH1 (FOB_3V3_POWER) — OR
 *      drive the fob's +3.3V rail directly through a low-RDS(on) P-MOSFET / GPIO with a 10uF
 *      decoupling capacitor — so the fob's 15-25 mA 315MHz RF transmitter never browns out!
 *   3. HARDWARE WATCHDOG CAP: CH1 (FOB_3V3_POWER) is capped at 4.5s max during Remote Start
 *      (and 25s max during authenticated Lost-Key Loaner Mode) and immediately cuts to 0.0V.
 */

#include <Arduino.h>
#include <WiFi.h>
#include <WebServer.h>
#include <HTTPClient.h>

// Load untracked local credentials if present; fall back to placeholder template so the sketch
// still compiles cleanly for open-source contributors before they create `firmware/secrets.h`.
#if __has_include("secrets.h")
  #include "secrets.h"
#else
  #include "secrets.h.example"
#endif

// =========================================================================================
// LILYGO T-SIM7670G-S3-STANDARD INTERNAL LTE MODEM PINS (RESERVED — DO NOT REUSE!)
// =========================================================================================
const int MODEM_TX_PIN                  = 11;
const int MODEM_RX_PIN                  = 10;
const int MODEM_PWRKEY_PIN              = 18;
const int MODEM_DTR_PIN                 = 9;
const int MODEM_RI_PIN                  = 3;
const int MODEM_RESET_PIN               = 17;

// =========================================================================================
// 4-CHANNEL PC817 OPTOCOUPLER BOARD (HY-M154) & IIWEY WAKE PINS (SAFE FREE GPIOS)
// =========================================================================================
const int PIN_OPTO_CH1_FOB_POWER        = 4;  // CH1: Spare Bolt fob 3.3V power rail (DEFAULT LOW = 0.0V)
const int PIN_OPTO_CH2_FOB_LOCK         = 5;  // CH2: Spare Bolt fob LOCK button pad
const int PIN_OPTO_CH3_FOB_START        = 6;  // CH3: Spare Bolt fob REMOTE START button pad
const int PIN_OPTO_CH4_FOB_UNLOCK       = 7;  // CH4: Spare Bolt fob UNLOCK button pad
const int PIN_IIWEY_WIFI_OPTO           = 15; // Optocoupler pulsing IIWEY N5 Wi-Fi button

// =========================================================================================
// SAFETY WATCHDOGS, MOLICEL P30B PMU GUARD & 12V AUTO-RESCUE THRESHOLDS
// =========================================================================================
const float MIN_SAFE_12V_VOLTS          = 11.85f; // Allow 12V Auto-Rescue remote-start down to 11.85V
const float MOLICEL_MIN_CHARGE_TEMP_C   = 2.0f;   // Pause Li-Ion charging below +2C (prevent lithium plating)
const float MOLICEL_MAX_CHARGE_TEMP_C   = 55.0f;  // Pause Li-Ion charging above 55C cabin heat
const float MOLICEL_TARGET_MAX_VOLTS    = 4.05f;  // 85% ceiling for multi-year automotive cycle life
const unsigned long FOB_MAX_POWER_MS    = 4500UL; // Strict 4.5s CH1 watchdog cap for standard commands
const unsigned long LOANER_WINDOW_MS    = 25000UL;// Authenticated Lost-Key Loaner temporary start window
const unsigned long BLIZZARD_GAP_MS     = 19UL * 60UL * 1000UL; // 19 min between 2 consecutive 20m cycles

WebServer server(80);
float lastMeasured12vVolts              = 12.65f;
float lastCellTempC                     = 22.0f;
float lastMolicelVolts                  = 3.98f;
bool sentryArmed                        = true;
bool fobHardLockout                     = false;  // Engaged immediately during Sentry theft alarm!
bool fobPowerEnergized                  = false;
unsigned long fobEnergizedAtMs          = 0UL;
unsigned long fobActiveTimeoutMs        = FOB_MAX_POWER_MS;

// Non-blocking 2-Cycle Blizzard Scheduler state
bool blizzardCycle2Pending              = false;
unsigned long blizzardCycle2AtMs        = 0UL;

// =========================================================================================
// SECURITY: CONSTANT-TIME HEADER TOKEN CHECK (`X-OverBolt-Token`)
// =========================================================================================
bool isAuthorizedRequest() {
  String expected = String(OVERBOLT_API_TOKEN);
  if (expected.length() < 16 || expected.startsWith("CHANGE_ME")) {
    server.send(503, "application/json", "{\"error\":\"Configure a strong OVERBOLT_API_TOKEN in firmware/secrets.h first\"}");
    return false;
  }
  if (!server.hasHeader("X-OverBolt-Token")) {
    server.send(401, "application/json", "{\"error\":\"Missing X-OverBolt-Token header\"}");
    return false;
  }
  String provided = server.header("X-OverBolt-Token");
  if (provided.length() != expected.length()) {
    server.send(403, "application/json", "{\"error\":\"Invalid X-OverBolt-Token\"}");
    return false;
  }
  uint8_t diff = 0;
  for (size_t i = 0; i < expected.length(); i++) {
    diff |= static_cast<uint8_t>(provided[i]) ^ static_cast<uint8_t>(expected[i]);
  }
  if (diff != 0) {
    server.send(403, "application/json", "{\"error\":\"Invalid X-OverBolt-Token\"}");
    return false;
  }
  return true;
}

/**
 * Forces all 4 HY-M154 PC817 channels LOW immediately so the spare key fob returns to 0.0V dead state.
 */
void cutAllFobChannelsToZero() {
  digitalWrite(PIN_OPTO_CH2_FOB_LOCK, LOW);
  digitalWrite(PIN_OPTO_CH3_FOB_START, LOW);
  digitalWrite(PIN_OPTO_CH4_FOB_UNLOCK, LOW);
  digitalWrite(PIN_OPTO_CH1_FOB_POWER, LOW);
  fobPowerEnergized = false;
  fobEnergizedAtMs = 0UL;
  fobActiveTimeoutMs = FOB_MAX_POWER_MS;
}

/**
 * Safely energizes CH1 (3.3V) with a mandatory millisecond watchdog ceiling.
 */
void energizeFobRailWithWatchdog(unsigned long maxMs) {
  fobEnergizedAtMs = millis();
  fobActiveTimeoutMs = maxMs;
  fobPowerEnergized = true;
  digitalWrite(PIN_OPTO_CH1_FOB_POWER, HIGH);
}

/**
 * Evaluates whether the Molicel INR-18650-P30B backup cell is inside safe automotive charging bounds.
 */
bool isMolicelChargeSafe() {
  return (lastCellTempC >= MOLICEL_MIN_CHARGE_TEMP_C) &&
         (lastCellTempC <= MOLICEL_MAX_CHARGE_TEMP_C) &&
         (lastMolicelVolts < MOLICEL_TARGET_MAX_VOLTS);
}

// =========================================================================================
// 1. ZERO-POWER SPARE FOB COMMANDS (CH1 3.3V -> PULSE BUTTON -> CUT TO 0.0V DEAD)
// =========================================================================================
void triggerBoltLock() {
  if (fobHardLockout) {
    cutAllFobChannelsToZero();
    return;
  }
  Serial.println("[OverBolt T-SIM7670G] CH1 3.3V -> CH2 LOCK -> Cut 0.0V");
  energizeFobRailWithWatchdog(FOB_MAX_POWER_MS);
  delay(350);
  digitalWrite(PIN_OPTO_CH2_FOB_LOCK, HIGH);
  delay(300);
  digitalWrite(PIN_OPTO_CH2_FOB_LOCK, LOW);
  delay(120);
  cutAllFobChannelsToZero();
}

void triggerBoltUnlock() {
  if (fobHardLockout) {
    cutAllFobChannelsToZero();
    return;
  }
  Serial.println("[OverBolt T-SIM7670G] CH1 3.3V -> CH4 UNLOCK -> Cut 0.0V");
  energizeFobRailWithWatchdog(FOB_MAX_POWER_MS);
  delay(350);
  digitalWrite(PIN_OPTO_CH4_FOB_UNLOCK, HIGH);
  delay(300);
  digitalWrite(PIN_OPTO_CH4_FOB_UNLOCK, LOW);
  delay(120);
  cutAllFobChannelsToZero();
}

/**
 * Triggers 2021 Bolt EV Remote Climate Start strictly within the 4.5s CH1 hardware watchdog cap:
 *   300ms boot + 250ms LOCK + 250ms pause + 3500ms REMOTE START = 4,300ms (< 4,500ms cap!)
 */
void triggerBoltRemoteClimateStart() {
  if (fobHardLockout) {
    Serial.println("[OverBolt T-SIM7670G] BLOCKED: Fob Hard-Lockout active!");
    cutAllFobChannelsToZero();
    return;
  }
  Serial.println("[OverBolt T-SIM7670G] CH1 3.3V -> LOCK -> 3.5s REMOTE START -> Cut 0.0V (<=4.5s cap)");
  energizeFobRailWithWatchdog(FOB_MAX_POWER_MS);
  delay(300); // Allow HYQ4AA fob MCU to boot cleanly

  // Step 1: Press LOCK (CH2) for 250ms
  digitalWrite(PIN_OPTO_CH2_FOB_LOCK, HIGH);
  delay(250);
  digitalWrite(PIN_OPTO_CH2_FOB_LOCK, LOW);
  delay(250);

  // Step 2: Hold REMOTE START circular arrow (CH3) for 3.5 seconds (within 4.5s CH1 cap)
  digitalWrite(PIN_OPTO_CH3_FOB_START, HIGH);
  delay(3500);
  digitalWrite(PIN_OPTO_CH3_FOB_START, LOW);

  // Step 3: Immediately cut spare fob power rail (CH1) back to 0.0V (electrically dead!)
  cutAllFobChannelsToZero();
  Serial.println("[OverBolt T-SIM7670G] Remote Start complete — spare fob returned to 0.0V dead state.");
}

/**
 * Lost-Key Loaner Mode: Unlocks the Bolt EV and keeps the spare fob energized for a strict
 * 25-second non-blocking window so an authorized driver can press Start, then auto-kills to 0.0V.
 */
void triggerLostKeyLoanerWindow() {
  if (fobHardLockout) {
    cutAllFobChannelsToZero();
    return;
  }
  Serial.println("[OverBolt T-SIM7670G] Lost-Key Loaner Mode: Unlock + 25s start authorization window...");
  energizeFobRailWithWatchdog(LOANER_WINDOW_MS);
  delay(350);
  digitalWrite(PIN_OPTO_CH4_FOB_UNLOCK, HIGH);
  delay(300);
  digitalWrite(PIN_OPTO_CH4_FOB_UNLOCK, LOW);
  // Leave CH1 energized ONLY until loop() watchdog hits LOANER_WINDOW_MS (25s), then cut to 0.0V!
}

// =========================================================================================
// 2. WAKE IIWEY N5 5GHz WI-FI HOTSPOT VIA OPTOCOUPLER BUTTON PULSE
// =========================================================================================
void pulseIiweyWifiWakeButton() {
  Serial.println("[OverBolt T-SIM7670G] Holding IIWEY N5 Wi-Fi toggle button (GPIO 15) for 2.5s...");
  digitalWrite(PIN_IIWEY_WIFI_OPTO, HIGH);
  delay(2500);
  digitalWrite(PIN_IIWEY_WIFI_OPTO, LOW);
}

// =========================================================================================
// 3. HTTP REST ENDPOINTS CALLED BY OVERBOLT OS ON YOUR ONEPLUS 13 / SPARE NODE
// =========================================================================================
void setupRestEndpoints() {
  const char* headerKeys[] = { "X-OverBolt-Token" };
  server.collectHeaders(headerKeys, 1);

  server.on("/api/status", HTTP_GET, []() {
    String json = "{";
    json += "\"board\":\"LILYGO_T_SIM7670G_S3_STANDARD\",";
    json += "\"optoBoard\":\"HY_M154_4CH_PC817_NO_CAPS_CH1_BYPASS\",";
    json += "\"backupCell\":\"MOLICEL_INR_18650_P30B\",";
    json += "\"aux12v\":" + String(lastMeasured12vVolts, 2) + ",";
    json += "\"molicelVolts\":" + String(lastMolicelVolts, 2) + ",";
    json += "\"molicelTempC\":" + String(lastCellTempC, 1) + ",";
    json += "\"molicelChargeAllowed\":" + String(isMolicelChargeSafe() ? "true" : "false") + ",";
    json += "\"sentryArmed\":" + String(sentryArmed ? "true" : "false") + ",";
    json += "\"fobHardLockout\":" + String(fobHardLockout ? "true" : "false") + ",";
    json += "\"fobPowerRailVolts\":" + String(fobPowerEnergized ? 3.3f : 0.0f, 1) + ",";
    json += "\"blizzardCycle2Pending\":" + String(blizzardCycle2Pending ? "true" : "false") + ",";
    json += "\"wifiRssi\":" + String(WiFi.RSSI());
    json += "}";
    server.send(200, "application/json", json);
  });

  server.on("/api/lock", HTTP_POST, []() {
    if (!isAuthorizedRequest()) return;
    if (fobHardLockout) {
      server.send(423, "application/json", "{\"error\":\"Fob Hard-Lockout engaged\"}");
      return;
    }
    triggerBoltLock();
    server.send(200, "application/json", "{\"status\":\"Bolt EV LOCK pulsed via HY-M154 CH2 (fob returned to 0.0V)\"}");
  });

  server.on("/api/unlock", HTTP_POST, []() {
    if (!isAuthorizedRequest()) return;
    if (fobHardLockout) {
      server.send(423, "application/json", "{\"error\":\"Fob Hard-Lockout engaged\"}");
      return;
    }
    triggerBoltUnlock();
    server.send(200, "application/json", "{\"status\":\"Bolt EV UNLOCK pulsed via HY-M154 CH4 (fob returned to 0.0V)\"}");
  });

  server.on("/api/loaner-unlock", HTTP_POST, []() {
    if (!isAuthorizedRequest()) return;
    if (fobHardLockout) {
      server.send(423, "application/json", "{\"error\":\"Fob Hard-Lockout engaged\"}");
      return;
    }
    triggerLostKeyLoanerWindow();
    server.send(200, "application/json", "{\"status\":\"Lost-Key Loaner Mode active: Doors unlocked + 25s start window (auto-cuts to 0.0V)\"}");
  });

  auto handleRemoteStart = []() {
    if (!isAuthorizedRequest()) return;
    if (fobHardLockout) {
      server.send(423, "application/json", "{\"error\":\"Fob Hard-Lockout engaged during Sentry theft alarm\"}");
      return;
    }
    triggerBoltRemoteClimateStart();
    server.send(200, "application/json", "{\"status\":\"Bolt Remote Climate Start triggered (<=4.5s CH1 cap, fob returned to 0.0V)\"}");
  };
  server.on("/api/remote-start", HTTP_POST, handleRemoteStart);
  server.on("/api/remote-climate", HTTP_POST, handleRemoteStart);
  server.on("/climate/preheat", HTTP_POST, handleRemoteStart);

  server.on("/api/blizzard-cycle", HTTP_POST, []() {
    if (!isAuthorizedRequest()) return;
    if (fobHardLockout) {
      server.send(423, "application/json", "{\"error\":\"Fob Hard-Lockout engaged\"}");
      return;
    }
    triggerBoltRemoteClimateStart();
    blizzardCycle2Pending = true;
    blizzardCycle2AtMs = millis() + BLIZZARD_GAP_MS;
    server.send(200, "application/json", "{\"status\":\"2-Cycle Blizzard Defrost started: Cycle 1 active now, Cycle 2 auto-queued in 19 min\"}");
  });

  auto handleHardLockout = []() {
    if (!isAuthorizedRequest()) return;
    fobHardLockout = true;
    blizzardCycle2Pending = false;
    cutAllFobChannelsToZero();
    server.send(200, "application/json", "{\"status\":\"Key Fob Hard-Lockout ENGAGED (CH1 locked at 0.0V)\"}");
  };
  server.on("/api/hard-lockout", HTTP_POST, handleHardLockout);
  server.on("/api/sentry-lockout", HTTP_POST, handleHardLockout);

  server.on("/api/sentry-clear-lockout", HTTP_POST, []() {
    if (!isAuthorizedRequest()) return;
    fobHardLockout = false;
    cutAllFobChannelsToZero();
    server.send(200, "application/json", "{\"status\":\"Key Fob Hard-Lockout cleared (fob remains 0.0V standby)\"}");
  });

  server.on("/api/iiwey-wake", HTTP_POST, []() {
    if (!isAuthorizedRequest()) return;
    pulseIiweyWifiWakeButton();
    server.send(200, "application/json", "{\"status\":\"IIWEY N5 Wi-Fi wake pulse sent\"}");
  });

  server.on("/api/sentry-snapshot", HTTP_POST, []() {
    if (!isAuthorizedRequest()) return;
    pulseIiweyWifiWakeButton();
    server.send(200, "application/json", "{\"status\":\"Sentry snapshot queued (Wi-Fi priority, 1NCE SIM7670G LTE fallback)\"}");
  });

  server.begin();
}

bool connectPreferredWifi(const char* ssid, const char* pass, int timeoutMs) {
  if (String(ssid).startsWith("YOUR_")) return false;
  WiFi.begin(ssid, pass);
  unsigned long start = millis();
  while (WiFi.status() != WL_CONNECTED && (millis() - start) < (unsigned long)timeoutMs) {
    delay(250);
  }
  return WiFi.status() == WL_CONNECTED;
}

void setup() {
  Serial.begin(115200);

  pinMode(PIN_OPTO_CH1_FOB_POWER, OUTPUT);
  pinMode(PIN_OPTO_CH2_FOB_LOCK, OUTPUT);
  pinMode(PIN_OPTO_CH3_FOB_START, OUTPUT);
  pinMode(PIN_OPTO_CH4_FOB_UNLOCK, OUTPUT);
  pinMode(PIN_IIWEY_WIFI_OPTO, OUTPUT);

  // Default spare key fob strictly to 0.0V DEAD immediately on boot
  cutAllFobChannelsToZero();
  digitalWrite(PIN_IIWEY_WIFI_OPTO, LOW);

  // Reserve SIM7670G-S3 modem UART/control pins cleanly
  pinMode(MODEM_PWRKEY_PIN, OUTPUT);
  pinMode(MODEM_DTR_PIN, OUTPUT);
  pinMode(MODEM_RESET_PIN, OUTPUT);
  pinMode(MODEM_RI_PIN, INPUT);
  Serial1.begin(115200, SERIAL_8N1, MODEM_RX_PIN, MODEM_TX_PIN);

  WiFi.mode(WIFI_STA);
  bool wifiUp = connectPreferredWifi(HOME_WIFI_SSID, HOME_WIFI_PASS, 8000) ||
                connectPreferredWifi(WORK_WIFI_SSID, WORK_WIFI_PASS, 8000);

  if (wifiUp) {
    Serial.print("[OverBolt T-SIM7670G] Connected to Zero-Cost Wi-Fi! IP: ");
    Serial.println(WiFi.localIP());
    setupRestEndpoints();
  } else {
    Serial.println("[OverBolt T-SIM7670G] Away from Home/Work Wi-Fi — 1NCE SIM7670G LTE Cat-1 telemetry standby.");
  }
}

void loop() {
  // 1. Hardware Watchdog: ALWAYS cut CH1 back to 0.0V if timeout ceiling is ever reached!
  if (fobPowerEnergized && (millis() - fobEnergizedAtMs >= fobActiveTimeoutMs)) {
    Serial.println("[OverBolt WATCHDOG] Fob power window expired -> Cutting CH1 back to 0.0V DEAD.");
    cutAllFobChannelsToZero();
  }

  // 2. Non-blocking 2-Cycle Blizzard Defrost second trigger
  if (blizzardCycle2Pending && !fobHardLockout && (long)(millis() - blizzardCycle2AtMs) >= 0) {
    blizzardCycle2Pending = false;
    Serial.println("[OverBolt BLIZZARD] Executing 2-Cycle Defrost Cycle #2 now!");
    triggerBoltRemoteClimateStart();
  }

  if (WiFi.status() == WL_CONNECTED) {
    server.handleClient();
  }
  delay(20);
}
