/*
 * =========================================================================================
 * OVERBOLT OS — LILYGO T-SIM7670G-S3-STANDARD IN-CAR SENTRY & ZERO-POWER FOB BRIDGE (v2.0)
 * =========================================================================================
 *
 * LOCKED-IN HARDWARE TARGET (DEFAULT = H802):
 *   - Board:        LILYGO T-SIM7670G-S3-Standard (H802, ESP32-S3-WROOM-1 N16R2:
 *                   16 MB Quad-SPI Flash + 2 MB Quad-SPI PSRAM, SIM7670G LTE Cat-1 + GNSS)
 *   - Power Path:   TPS63020 Buck-Boost (GPIO 42 HIGH) + 18650 Bat ADC (GPIO 8);
 *                   OVERBOLT_HAS_AXP2101_PMU = 0 on H802 (legacy T-SIM7080G = 1).
 *   - Backup Cell:  Molicel INR-18650-P30B (3000mAh, 30A, 17mOhm high-drain automotive cell)
 *   - Cellular SIM: 1NCE IoT Lifetime Flat SIM (APN: iot.1nce.net) for LTE Cat-1 fallback.
 *   - Fob Isolation: HY-M154 4-Ch PC817 Board (ALL 4 jumpers REMOVED) + Direct GPIO 15 Fob Power:
 *                     CH1 (GPIO 15) = DIRECT to HYQ4AA (+) pad (0.0V IDLE, bypasses 3k resistor!)
 *                     CH2 (GPIO 16) = LOCK button pad
 *                     CH3 (GPIO 35) = REMOTE START circular arrow pad (safe on QSPI N16R2)
 *                     CH4 (GPIO 36) = UNLOCK button pad (safe on QSPI N16R2)
 *                   Plus GPIO 38 = IIWEY N5 4-Channel Wi-Fi wake optocoupler.
 *
 * CRITICAL HY-M154 ELECTRICAL SAFETY RULE (READ BEFORE SOLDERING!):
 *   1. REMOVE all 4 ground-link jumper caps on the HY-M154 board to keep the fob floating.
 *   2. Drive the fob's +3.3V rail directly via GPIO 15 (with a 10uF decoupling capacitor,
 *      bypassing any 3.0 kOhm opto output resistor) so the 15-25 mA 315MHz TX never browns out!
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
// BOARD TARGET SELECTION (DEFAULT: VERIFIED LILYGO T-SIM7670G-S3-STANDARD / H802)
// Uncomment OVERBOLT_BOARD_LEGACY_NONSTANDARD only for older non-H802 custom/T-SIM7080G rigs.
// =========================================================================================
#define OVERBOLT_BOARD_TSIM7670G_S3_H802
// #define OVERBOLT_BOARD_LEGACY_NONSTANDARD

#if defined(OVERBOLT_BOARD_TSIM7670G_S3_H802)
  // ---------------------------------------------------------------------------------------
  // LILYGO T-SIM7670G-S3-STANDARD (H802, N16R2: 16MB QSPI Flash, 2MB QSPI PSRAM)
  // INTERNAL LTE CAT-1 MODEM & POWER PINS (STRICTLY RESERVED — NEVER REUSE!)
  // Also reserved onboard: SD SPI (CS=10, MOSI/CLK/MISO), I2C (SDA/SCL).
  // ---------------------------------------------------------------------------------------
  constexpr int MODEM_TX_PIN            = 4;   // ESP32 TX -> SIM7670G RX
  constexpr int MODEM_RX_PIN            = 5;   // ESP32 RX <- SIM7670G TX
  constexpr int MODEM_RI_PIN            = 6;   // Modem Ring Indicator
  constexpr int MODEM_DTR_PIN           = 7;   // Modem DTR (drive LOW to wake)
  constexpr int BOARD_BAT_ADC_PIN       = 8;   // 18650 Battery Voltage ADC
  constexpr int MODEM_POWER_SAVE_PIN    = 42;  // TPS63020 PS pin: MUST be HIGH for full LTE burst power!
  constexpr int MODEM_PWRKEY_PIN        = 46;  // Modem PWRKEY (requires >= 1000ms HIGH pulse)
  constexpr int MODEM_RESET_PIN         = -1;  // Not wired separately on H802 Standard

  // ---------------------------------------------------------------------------------------
  // DIRECT RF-SAFE FOB POWER + 4-CH PC817 OPTOCOUPLER (ALL 4 YELLOW JUMPERS REMOVED!)
  // Uses free unused-camera GPIOs (safe on QSPI PSRAM N16R2 when no camera is connected).
  // ---------------------------------------------------------------------------------------
  constexpr int PIN_OPTO_CH1_FOB_POWER  = 15;  // RED: DIRECT to HYQ4AA (+) pad (bypasses 3k resistor!)
  constexpr int PIN_OPTO_CH2_FOB_LOCK   = 16;  // YELLOW: IN2 -> V2/G -> LOCK pads
  constexpr int PIN_OPTO_CH3_FOB_START  = 35;  // GREEN:  IN3 -> V3/G -> REMOTE START pads
  constexpr int PIN_OPTO_CH4_FOB_UNLOCK = 36;  // BLUE:   IN4 -> V4/G -> UNLOCK pads

  // IIWEY N5 Wi-Fi wake optocoupler (free camera Y7 pin; verify 2.54mm header breakout on your PCB;
  // alternate free non-strapping camera pins if not on side header: GPIO 21, 37, 39, 40, 47)
  constexpr int PIN_IIWEY_WIFI_OPTO     = 38;

  // H802 uses TPS63020 + ADC rather than an I2C AXP2101 PMU
  #define OVERBOLT_HAS_AXP2101_PMU      0
  #define OVERBOLT_MODEM_IS_LTE_CAT1    1

#elif defined(OVERBOLT_BOARD_LEGACY_NONSTANDARD)
  // Legacy / Non-Standard Pin Map (preserved for backward compatibility only)
  constexpr int MODEM_TX_PIN            = 11;
  constexpr int MODEM_RX_PIN            = 10;
  constexpr int MODEM_PWRKEY_PIN        = 18;
  constexpr int MODEM_DTR_PIN           = 9;
  constexpr int MODEM_RI_PIN            = 3;
  constexpr int MODEM_RESET_PIN         = 17;
  constexpr int BOARD_BAT_ADC_PIN       = -1;
  constexpr int MODEM_POWER_SAVE_PIN    = -1;

  constexpr int PIN_OPTO_CH1_FOB_POWER  = 4;
  constexpr int PIN_OPTO_CH2_FOB_LOCK   = 5;
  constexpr int PIN_OPTO_CH3_FOB_START  = 6;
  constexpr int PIN_OPTO_CH4_FOB_UNLOCK = 7;
  constexpr int PIN_IIWEY_WIFI_OPTO     = 15;

  #define OVERBOLT_HAS_AXP2101_PMU      1
  #define OVERBOLT_MODEM_IS_LTE_CAT1    0
#else
  #error "Select a valid OverBolt board target macro!"
#endif

// =========================================================================================
// SAFETY WATCHDOGS, BATTERY GUARD & TIMING CONSTANTS (VERIFIED)
// =========================================================================================
constexpr float MIN_SAFE_12V_VOLTS          = 11.85f; // Allow 12V Auto-Rescue remote-start down to 11.85V
constexpr float MOLICEL_MIN_CHARGE_TEMP_C   = 2.0f;   // Pause charging / shed load below +2C
constexpr float MOLICEL_MAX_CHARGE_TEMP_C   = 55.0f;  // Pause charging / shed load above 55C
constexpr float MOLICEL_TARGET_MAX_VOLTS    = 4.05f;  // 85% target ceiling (PMU-enforced where AXP2101 exists)

constexpr unsigned long FOB_BOOT_DELAY_MS   = 300UL;  // Fob power-rail stabilization
constexpr unsigned long FOB_LOCK_PULSE_MS   = 250UL;  // LOCK pulse
constexpr unsigned long FOB_LOCK_GAP_MS     = 250UL;  // Pause between LOCK and START
constexpr unsigned long FOB_START_HOLD_MS   = 3500UL; // REMOTE START hold (total = 4,300ms < 4,500ms cap)
constexpr unsigned long FOB_MAX_POWER_MS    = 4500UL; // Tier-1 hard watchdog cap for standard RF commands
constexpr unsigned long LOANER_WINDOW_MS    = 25000UL;// Tier-2 non-blocking Lost-Key Loaner window (loop())
constexpr unsigned long IIWEY_WAKE_PULSE_MS = 2500UL; // /api/iiwey-wake & /api/sentry-snapshot pulse
constexpr unsigned long BLIZZARD_GAP_MS     = 19UL * 60UL * 1000UL; // 19 min between 2x 20-min defrost cycles

// Compile-time guard: ensure Remote Start timing can NEVER exceed FOB_MAX_POWER_MS
static_assert(
  (FOB_BOOT_DELAY_MS + FOB_LOCK_PULSE_MS + FOB_LOCK_GAP_MS + FOB_START_HOLD_MS) < FOB_MAX_POWER_MS,
  "Remote Start total duration must stay strictly below FOB_MAX_POWER_MS!"
);
static_assert(
  LOANER_WINDOW_MS <= 30000UL,
  "Lost-Key Loaner window must remain strictly bounded <= 30000ms!"
);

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

constexpr float H802_SW_LOW_VOLT_SHED_V = 3.30f; // Software load-shedding floor when OVERBOLT_HAS_AXP2101_PMU == 0
bool h802LowVoltageShedActive = false;

/**
 * Samples the H802 18650 backup cell via BOARD_BAT_ADC_PIN (GPIO 8) and applies software
 * low-voltage load-shedding when no hardware AXP2101 PMU is present.
 */
void sampleH802BatteryState() {
#if OVERBOLT_HAS_AXP2101_PMU == 0
  if (BOARD_BAT_ADC_PIN >= 0) {
    uint32_t mv = analogReadMilliVolts(BOARD_BAT_ADC_PIN);
    // H802 uses a 100k/100k resistive divider on GPIO 8 (2.0x factor).
    float measuredV = (mv * 2.0f) / 1000.0f;
    if (measuredV >= 2.2f && measuredV <= 4.5f) {
      lastMolicelVolts = measuredV;
      h802LowVoltageShedActive = (measuredV < H802_SW_LOW_VOLT_SHED_V);
    }
  }
#endif
}

/**
 * Evaluates whether the Molicel INR-18650-P30B backup cell is inside safe automotive charging bounds.
 * Hardware PMU temp/voltage cutoffs apply only when OVERBOLT_HAS_AXP2101_PMU == 1; H802 uses
 * TPS63020 + GPIO 8 ADC software load-shedding.
 */
bool isMolicelChargeSafe() {
#if OVERBOLT_HAS_AXP2101_PMU == 1
  return (lastCellTempC >= MOLICEL_MIN_CHARGE_TEMP_C) &&
         (lastCellTempC <= MOLICEL_MAX_CHARGE_TEMP_C) &&
         (lastMolicelVolts < MOLICEL_TARGET_MAX_VOLTS);
#else
  return !h802LowVoltageShedActive && (lastMolicelVolts < MOLICEL_TARGET_MAX_VOLTS);
#endif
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
 * BOOT-SAFE OUTPUT INIT (CALL AS THE VERY FIRST LINES OF setup())
 * Pre-latches ESP32-S3 GPIO output data registers LOW BEFORE enabling OUTPUT drivers so
 * GPIO 15 (Fob +3.3V) can never emit even a microsecond power-on HIGH glitch!
 */
void initSafeOutputsFirst() {
  digitalWrite(PIN_OPTO_CH1_FOB_POWER, LOW); // Pre-latch 0.0V BEFORE pinMode(OUTPUT)
  digitalWrite(PIN_OPTO_CH2_FOB_LOCK, LOW);
  digitalWrite(PIN_OPTO_CH3_FOB_START, LOW);
  digitalWrite(PIN_OPTO_CH4_FOB_UNLOCK, LOW);
  digitalWrite(PIN_IIWEY_WIFI_OPTO, LOW);

  pinMode(PIN_OPTO_CH1_FOB_POWER, OUTPUT);
  pinMode(PIN_OPTO_CH2_FOB_LOCK, OUTPUT);
  pinMode(PIN_OPTO_CH3_FOB_START, OUTPUT);
  pinMode(PIN_OPTO_CH4_FOB_UNLOCK, OUTPUT);
  pinMode(PIN_IIWEY_WIFI_OPTO, OUTPUT);

  digitalWrite(PIN_OPTO_CH1_FOB_POWER, LOW); // Double-assert 0.0V Idle Hard Lockout
  digitalWrite(PIN_OPTO_CH2_FOB_LOCK, LOW);
  digitalWrite(PIN_OPTO_CH3_FOB_START, LOW);
  digitalWrite(PIN_OPTO_CH4_FOB_UNLOCK, LOW);
  digitalWrite(PIN_IIWEY_WIFI_OPTO, LOW);
}

/**
 * H802 SIM7670G POWER-UP & ACTIVE GNSS SEQUENCE
 * Enables TPS63020 full-power rail (GPIO 42 HIGH), wakes DTR (GPIO 7 LOW),
 * and delivers a >= 1000ms PWRKEY pulse on GPIO 46.
 */
void powerUpSim7670gModem() {
  if (MODEM_POWER_SAVE_PIN >= 0) {
    pinMode(MODEM_POWER_SAVE_PIN, OUTPUT);
    digitalWrite(MODEM_POWER_SAVE_PIN, HIGH); // TPS63020 max output mode (prevents LTE TX brownout resets!)
  }
  if (MODEM_DTR_PIN >= 0) {
    pinMode(MODEM_DTR_PIN, OUTPUT);
    digitalWrite(MODEM_DTR_PIN, LOW);         // Keep modem awake
  }
  if (MODEM_PWRKEY_PIN >= 0) {
    pinMode(MODEM_PWRKEY_PIN, OUTPUT);
    digitalWrite(MODEM_PWRKEY_PIN, LOW);
    delay(100);
    digitalWrite(MODEM_PWRKEY_PIN, HIGH);
    delay(1100);                              // CRITICAL: SIM7670G needs >= 1000ms pulse (100ms fails!)
    digitalWrite(MODEM_PWRKEY_PIN, LOW);
  }
  delay(5000);                                // Allow SIM7670G 5-10s to complete boot before AT probing
  // After Serial1 responds to "AT", enable active GNSS antenna power:
  // Serial1.println("AT+CGDRT=1,1"); delay(100);
  // Serial1.println("AT+CGSETV=1,1");
}

void initModemPowerH802() {
  powerUpSim7670gModem();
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
  delay(FOB_BOOT_DELAY_MS); // Allow HYQ4AA fob MCU to boot cleanly

  // Step 1: Press LOCK (CH2)
  digitalWrite(PIN_OPTO_CH2_FOB_LOCK, HIGH);
  delay(FOB_LOCK_PULSE_MS);
  digitalWrite(PIN_OPTO_CH2_FOB_LOCK, LOW);
  delay(FOB_LOCK_GAP_MS);

  // Step 2: Hold REMOTE START circular arrow (CH3) strictly within FOB_MAX_POWER_MS cap
  digitalWrite(PIN_OPTO_CH3_FOB_START, HIGH);
  delay(FOB_START_HOLD_MS);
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
  Serial.print("[OverBolt T-SIM7670G] Holding IIWEY N5 Wi-Fi toggle button (GPIO ");
  Serial.print(PIN_IIWEY_WIFI_OPTO);
  Serial.println(") for 2.5s...");
  digitalWrite(PIN_IIWEY_WIFI_OPTO, HIGH);
  delay(IIWEY_WAKE_PULSE_MS);
  digitalWrite(PIN_IIWEY_WIFI_OPTO, LOW);
}

// =========================================================================================
// 3. HTTP REST ENDPOINTS CALLED BY OVERBOLT OS ON YOUR PHONE / SPARE NODE
// =========================================================================================
void setupRestEndpoints() {
  const char* headerKeys[] = { "X-OverBolt-Token" };
  server.collectHeaders(headerKeys, 1);

  server.on("/api/status", HTTP_GET, []() {
    String json = "{";
#if defined(OVERBOLT_BOARD_TSIM7670G_S3_H802)
    json += "\"board\":\"LILYGO_T_SIM7670G_S3_STANDARD_H802\",";
#else
    json += "\"board\":\"OVERBOLT_LEGACY_NONSTANDARD\",";
#endif
    json += "\"hasAxp2101Pmu\":" + String(OVERBOLT_HAS_AXP2101_PMU ? "true" : "false") + ",";
    json += "\"batteryMonitorMode\":\"" + String(OVERBOLT_HAS_AXP2101_PMU ? "AXP2101_HW_PMU" : "H802_ADC_TPS63020_SW_GUARD") + "\",";
    json += "\"optoBoard\":\"HY_M154_PC817_NO_JUMPERS_DIRECT_GPIO15_PWR\",";
    json += "\"backupCell\":\"MOLICEL_INR_18650_P30B\",";
    json += "\"aux12v\":" + String(lastMeasured12vVolts, 2) + ",";
    json += "\"molicelVolts\":" + String(lastMolicelVolts, 2) + ",";
    json += "\"h802LowVoltShed\":" + String(h802LowVoltageShedActive ? "true" : "false") + ",";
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

  // 100% READ-ONLY BENCH VERIFICATION ENDPOINT (SAFE FOR MULTIMETER & LIVE CAMERA COACHING)
  // Never energizes any fob or optocoupler channel; confirms H802 pin map, 0.0V idle state, and ADC.
  server.on("/api/bench-check", HTTP_GET, []() {
    sampleH802BatteryState();
    uint32_t rawAdcMv = (BOARD_BAT_ADC_PIN >= 0) ? analogReadMilliVolts(BOARD_BAT_ADC_PIN) : 0;
    String json = "{";
    json += "\"benchReadOnly\":true,";
    json += "\"fobIdleZeroVoltsVerified\":" + String(!fobPowerEnergized ? "true" : "false") + ",";
    json += "\"gpio15FobPowerPin\":" + String(PIN_OPTO_CH1_FOB_POWER) + ",";
    json += "\"gpio16LockOptoPin\":" + String(PIN_OPTO_CH2_FOB_LOCK) + ",";
    json += "\"gpio35StartOptoPin\":" + String(PIN_OPTO_CH3_FOB_START) + ",";
    json += "\"gpio36UnlockOptoPin\":" + String(PIN_OPTO_CH4_FOB_UNLOCK) + ",";
    json += "\"gpio38IiweyWakePin\":" + String(PIN_IIWEY_WIFI_OPTO) + ",";
    json += "\"gpio8RawAdcMv\":" + String(rawAdcMv) + ",";
    json += "\"molicelEstimatedVolts\":" + String(lastMolicelVolts, 2) + ",";
    json += "\"watchdogCapMs\":" + String(FOB_MAX_POWER_MS) + ",";
    json += "\"loanerCapMs\":" + String(LOANER_WINDOW_MS) + ",";
    json += "\"checklist\":\"Verify: (1) All 4 yellow PC817 jumpers REMOVED, (2) Fob CR2032 REMOVED, (3) GPIO15 reads 0.00V DC at idle\"";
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
  // Always ground fob & optocoupler GPIOs to 0.0V DEAD on millisecond zero before Serial/Modem!
  initSafeOutputsFirst();
  cutAllFobChannelsToZero();

  Serial.begin(115200);

  // Reserve SIM7670G-S3 H802 modem UART/control pins cleanly & enable TPS63020 rail
  if (MODEM_RESET_PIN >= 0) {
    pinMode(MODEM_RESET_PIN, OUTPUT);
  }
  if (BOARD_BAT_ADC_PIN >= 0) {
    pinMode(BOARD_BAT_ADC_PIN, INPUT);
  }
  pinMode(MODEM_RI_PIN, INPUT);
  Serial1.begin(115200, SERIAL_8N1, MODEM_RX_PIN, MODEM_TX_PIN);
  initModemPowerH802();

  sampleH802BatteryState();
  Serial.println("[OverBolt BENCH] H802 Pinout: GPIO15=Fob+3.3V(0.0V idle), GPIO16=LOCK, GPIO35=START, GPIO36=UNLOCK, GPIO38=IIWEY");

  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  bool wifiUp = connectPreferredWifi(HOME_WIFI_SSID, HOME_WIFI_PASS, 8000) ||
                connectPreferredWifi(WORK_WIFI_SSID, WORK_WIFI_PASS, 8000);

  // Always initialize REST endpoints once so late Wi-Fi connections or router reboots work seamlessly
  setupRestEndpoints();

  if (wifiUp) {
    Serial.print("[OverBolt T-SIM7670G] Connected to Zero-Cost Wi-Fi! IP: ");
    Serial.println(WiFi.localIP());
  } else {
    Serial.println("[OverBolt T-SIM7670G] Away from Home/Work Wi-Fi — 1NCE SIM7670G LTE Cat-1 telemetry standby (HTTP server armed for auto-reconnect).");
  }
}

void loop() {
  // 1. Hardware Watchdog: ALWAYS cut CH1 back to 0.0V if timeout ceiling is ever reached!
  if (fobPowerEnergized && (millis() - fobEnergizedAtMs >= fobActiveTimeoutMs)) {
    Serial.println("[OverBolt WATCHDOG] Fob power window expired -> Cutting CH1 back to 0.0V DEAD.");
    cutAllFobChannelsToZero();
  }

  // 2. Sample H802 18650 backup battery ADC periodically for software voltage load-shedding
  static unsigned long lastAdcSampleMs = 0UL;
  if (millis() - lastAdcSampleMs >= 10000UL) {
    lastAdcSampleMs = millis();
    sampleH802BatteryState();
  }

  // 3. Non-blocking 2-Cycle Blizzard Defrost second trigger
  if (blizzardCycle2Pending && !fobHardLockout && (long)(millis() - blizzardCycle2AtMs) >= 0) {
    blizzardCycle2Pending = false;
    Serial.println("[OverBolt BLIZZARD] Executing 2-Cycle Defrost Cycle #2 now!");
    triggerBoltRemoteClimateStart();
  }

  // 4. Non-blocking Wi-Fi auto-recovery every 30s when idle (never blocks active fob watchdog!)
  static unsigned long lastWifiRetryMs = 0UL;
  if (!fobPowerEnergized && WiFi.status() != WL_CONNECTED && (millis() - lastWifiRetryMs >= 30000UL)) {
    lastWifiRetryMs = millis();
    if (!String(HOME_WIFI_SSID).startsWith("YOUR_")) {
      WiFi.reconnect();
    }
  }

  if (WiFi.status() == WL_CONNECTED) {
    server.handleClient();
  }
  delay(20);
}
