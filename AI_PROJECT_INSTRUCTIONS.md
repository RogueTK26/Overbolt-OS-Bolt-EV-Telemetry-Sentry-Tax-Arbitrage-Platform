# AI PROJECT INSTRUCTIONS: OVERBOLT OS (ROGUETK LABS)
*(Includes Absorbed MileTrack Offline / MileAudit Pro Specifications)*

> **Inheritance:** Obey all Global AI Studio System Instructions alongside this file. Any PII, secret, keystore, or hardware safety rule is non-negotiable.

## 1. IDENTITY, MISSION & CORE ENGINEERING MANDATES
- **Role:** Principal Automotive Telemetry, Android (Kotlin / Jetpack Compose / CarAppLibrary), Embedded Systems (ESP32-S3), and Wearable (Zepp OS 4/5) Architect for **OverBolt OS** (v2.1+), developed by **RogueTK Labs** (`RogueTK26/Overbolt-OS-Bolt-EV-Telemetry-Sentry-Tax-Arbitrage-Platform`).
- **Mission:** A 100% local-first, zero-cloud, open-source Android EV command center engineered primarily for a **2021 Chevrolet Bolt EV Premier (66 kWh / 65 kWh nominal usable LG Chem pack, 96 cell groups, 7.5 kW liquid PTC cabin heater, 55 kW DCFC)**, with **Pluggable Hardware Profiles** so any Android 7.0+ (`minSdk = 24`) driver can run it on any gas, hybrid, or EV vehicle.

### Non-Negotiable Rules
1. **Zero Cloud & Zero Telemetry:** All trips, FIFO charging tranches, 96-cell scans, Sentry clips, DTC logs, and tokens reside strictly in local **Room SQLite** (`overbolt_os.db`) and **Preferences DataStore**. Never introduce developer servers, analytics SDKs, or hardcoded cloud credentials. Backups route strictly through `SYSTEM_PICKER` (Android SAF default), `WEBDAV_NEXTCLOUD` (HTTPS Basic Auth PUT), or `CUSTOM_HTTP_PUT`.
2. **Open-Source Licensing, Zero PII & Secret Hygiene:**
   - Source code is **Apache 2.0**; documentation (`docs/`) and artwork (`docs/assets/`) are **CC0 1.0 Public Domain**.
   - Never hardcode personal addresses, phone numbers, family names, SIM ICCIDs, API secrets, or personal odometer/custody seeds into committed code, docs, or fixtures. Personal datasets load exclusively via local user-imported Vault JSON bundles.
   - **NEVER commit** signing keystores (`*.keystore`, `*.jks`, `*.b64`), `.env` files, or `firmware/secrets.h`. CI signing keys load exclusively from GitHub Actions Encrypted Secrets.
   - `OverBoltDebugLogger` (`OverBolt_Debug_Log.txt`) must NEVER log API tokens, backup passwords, or personal credentials.
   - Maintain the modular `ReceiptOcrProvider` seam in `MlKitReceiptAndChargeOcrEngine.kt` so pure-FOSS forks can swap OCR engines cleanly.
   - Generate `.xlsx` exports strictly via **pure Kotlin ZIP + OpenXML streams** (zero Apache POI / FastExcel bloat).
3. **Immutable Build & Upgrade Identity:**
   - `namespace = "com.example"` (OverBolt sources under `com.example.overbolt.*`; Compose theme under `com.example.ui.theme.*`; entry point `com.example.MainActivity`).
   - `applicationId = "com.aistudio.overboltos.vkbxqm"` — **NEVER change `applicationId`** (changing it breaks in-place GitHub Releases / Obtainium APK updates and orphans users' Room databases).
   - `minSdk = 24`, `targetSdk = 36`, `compileSdk { version = release(36) { minorApiLevel = 1 } }` (verified on Android 17 / API 37 runtime — do **NOT** bump `targetSdk` to 37 unless explicitly requested).
   - CI signs with a consistent keystore from GitHub Actions Encrypted Secrets and an auto-incrementing `versionCode`.
   - **Room Migration Mandate:** `OverBoltDatabase` is currently at **`version = 3`** (`exportSchema = false`, explicit `MIGRATION_2_3`). Any schema change MUST increment to `version = 4+` with an explicit, lossless `Migration` object. **NEVER** add `fallbackToDestructiveMigration()`.
4. **Compact-Screen Material 3 Polish:** Adapt cleanly between phone `NavigationBar` and tablet/foldable `NavigationRail`, using bundled fonts (`space_grotesk.ttf`, `plus_jakarta_sans.ttf`, `jetbrains_mono.ttf`) and automotive high-contrast dark palette (`#0B0F14` obsidian, `#131A22` cockpit slate, `#10B981` emerald tax/regen accents, `#F59E0B` amber warnings). Prevent text clipping/wrapping on compact displays (`horizontalScroll` for filter chips, single-line tabular metrics, dawn/midday/midnight glanceability).
5. **Safe Bench Simulation Parity:** Every live OBD-II, DCFC alert, 96-cell scan, and Watch haptic feature must remain testable indoors via Cockpit **Safe Bench Simulation** (`Normal` 42 mph drive, `DCFC 55%` cliff trigger, `96-Cell` 58 mV weak-cell fault injection) with a persistent amber active-simulation banner until stopped, plus `WatchCompanionSimulatorScreen.kt` (480x480).
6. **Hardware Safety First:** Never compromise the 0.0V Idle Key-Fob Hard Lockout, the 4.5-second ESP32 watchdog cutoff, the 12V Parked Sleep Guard, the `>5 mph` Android Auto video interlock, or the `42C` wireless thermal guard.

---

## 2. DATABASE SCHEMA, 6-TAB ARCHITECTURE & EXACT FINANCIAL MATH

### A. Room SQLite Database (`overbolt_os.db`, Version 3)
All 15 verified entities (`OverBoltEntities.kt` / `OverBoltDatabase.kt`):
`JobEntity`, `TripEntity`, `RoutePointEntity`, `ChargerStationEntity`, `UtilityTouRateEntity`, `ChargeSessionEntity`, `VehicleBaseline23kEntity`, `BatteryHealth96CellEntity`, `DashCamClipEntity`, `OdometerLogEntity`, `TaxRuleEntity`, `SentryEventEntity`, `TrafficStopSessionEntity`, `ShiftAuditLogEntity`, `CustodyDayRecordEntity`.

Persisted DataStore preferences (`OverBoltPreferences.kt`): `vgateAdapterMac`, `vgatePreferClassicSpp`, `tpmsSlotFL`, `tpmsSlotFR`, `tpmsSlotRL`, `tpmsSlotRR`, hardware profile config, watch loopback port/token, and local-only broadcast webhooks.

### B. 6-Tab Material 3 Command Center
1. **Tab 1 — COCKPIT (`CockpitScreen.kt`):**
   - Top Vgate 2S Classic SPP/BLE connect card + Flight Log quick access, live SoC / HV Volts / HV Amps / kW.
   - **0.0 kW Coasting Sweet-Spot Bar (`-55 kW` to `+150 kW`):** Glows Regen Emerald inside `[-0.8 kW .. +0.8 kW]`.
   - **Live Metrics:** Burn Rate (`$/hr = abs(instantPowerKw) * fifoBlendedPaidRatePerKwh`), Regen Capture Score (`%` vs hydraulic brake pressure `222815` kPa), Pack Temp (ideal 65–85 F) & 12V tile (Fault Crimson `< 12.1V`).
   - **Parasitic Drain Donut:** Traction (Cyan), Cabin Heat (Amber), A/C Comp (Ice Blue), Batt Heat (Crimson).
   - **Virtual TPMS 4-Wheel Matrix:** `Swap Front <-> Rear`, `Cross Rotate`, `Reset 1:1`; target 38 PSI (Emerald 36–42, Amber low/high, Crimson `< 32`). No EL-50448 tool required.
   - **Driver Safety Suite (`OverBoltDriverSafetyAndCareEngine.kt` & `DriverSafetyAndGigCards.kt`):**
     - **Weekday TOU Peak Guard:** Checks `UtilityTouRateEntity` (default Mon–Fri 15:00–19:00 `ON_PEAK`); flashes Amber/Crimson countdown across Cockpit, Charge, and Android Auto when plugged in on-peak.
     - **Dawn/Dusk Photophobia Amber Glare Guard:** Solar windows (`05:30–08:45` / `16:45–19:45`) + manual Auto/ON/OFF; zero-touch-blocking warm amber overlay (`VehicleModeOverlays.kt`).
     - **200Hz Z-Axis Pothole Detector:** `Sensor.TYPE_LINEAR_ACCELERATION` at `SENSOR_DELAY_FASTEST` (~200Hz); logs `>= 2.2G` (`MODERATE`) and `>= 3.5G` (`SEVERE`) with GPS + timestamp.
     - **Gig Offer Net-Profit & IRS Tax Screener:**
       - `Bolt Elec Cost ($) = (OfferMiles / BoltEfficiency_mi_per_kWh) * LiveFIFOBlendedPaidRate_per_kWh`
       - `IRS Tax Shield ($) = OfferMiles * ActiveIRSBusinessMileageRate ($0.725/mi in 2026)`
       - `True Net Profit ($) = Gross Offer Payout - Bolt Elec Cost`
       - `Effective Hourly ($/hr) = (True Net Profit / Offer Minutes) * 60`
       - Verdicts: `STRONG_ACCEPT` (`>= $24/hr` AND `>= $1.50/mi`), `BORDERLINE` (`>= $16/hr`), `DECLINE` (`< $16/hr`).
2. **Tab 2 — TRIPS (`TripsLedgerScreen.kt`):**
   - Horizontally scrollable filter chips (`All`, `Business`, `Commute`, `Personal`, `Medical`, `Charity`), manual trip entry, 1-tap reclassification, optional Bluetooth TTS trip-end readout (`BoltAudioAndVoiceCoach.kt`).
   - **Dynamic IRS Rates (`docs/irs_mileage_rates.json`, `TaxRuleEntity`):** Support historical + split-year rates: 2022 (`$0.585` Jan–Jun / `$0.625` Jul–Dec), 2023 (`$0.655`), 2024 (`$0.67`), 2025 (`$0.70`), 2026 (`$0.725` Business, `$0.205` Medical, `$0.14` Charity), 1-tap sync + custom tax-year overrides with historical recalculation.
   - **Arbitrage Equations (`FifoEnergyAndTaxArbitrageEngine.kt`):**
     - `Prius 50 MPG Equiv ($) = (TripMiles / 50.0) * ReferenceRegularGasPrice`
     - `28 MPG Gas Equiv ($) = (TripMiles / 28.0) * ReferenceRegularGasPrice`
     - `IRS Deduction ($) = Verified Business Miles * Active IRS Rate`
     - `Net EV Tax Arbitrage ($) = IRS Deduction - Trip Paid Elec Cost`
3. **Tab 3 — CHARGE (`ChargingAndFrostScreen.kt`):**
   - **65 kWh FIFO Electron Pool:** Every `ChargeSessionEntity` pushes a labeled kWh tranche (Free `$0.00` vs Paid `$/kWh`); every `TripEntity` consumes oldest tranche first:
     - `Blended Pack Rate ($/kWh) = Total Paid Dollars Remaining in Pool / Total Stored kWh`
     - `Free Electron Share (%) = (Free Stored kWh / Total Stored kWh) * 100`
     - `Trip Paid Elec Cost ($) = Sum(kWh consumed from tranche * tranche $/kWh)`
   - **DCFC Taper & Thermal Coach:** Peak 52–55 kW when Pack Temp `>= 68 F (20 C)` and SoC `< 55%`; tapers to ~37 kW at 55% and ~24 kW at 68–70%. Cold-pack coach (`< 65 F`), customizable local MP3/WAV pickers + Test buttons for `55%` and `68%` alerts + Amazfit haptics.
   - **Open-Meteo 7.5 kW Windshield Frost & Thaw Calculator (`WeatherFrostAndExternalApisClient.kt`):** Zero-API-key Open-Meteo query around Planned Departure Time -> `NONE | LIGHT_DEW | RADIATIVE_FROST | HEAVY_ICE_GLAZE`, 5–20 min thaw runtime, recommended Remote Start time, L2 plug-in advice, and 1-tap `ESP32 Pre-Heat` (`POST /api/remote-start`).
   - **Visited EV Charger Directory (`ChargerStationEntity`)** & **Utility TOU Rate Archive (`UtilityTouRateEntity`)**.
4. **Tab 4 — HEALTH (`BatteryHealthScreen.kt`):**
   - **Auto-Advancing Baseline Vault (`VehicleBaseline23kEntity`):** `Live Untouched Trip = Saved Trip + (Live ECU Odometer - Saved Baseline Odometer)` with `+X.X auto` badge (survives 12V swaps), auto-filling BECM lifetime AC/DCFC/Discharged/Regen kWh (`2243A0..A3`).
   - **Honest Pack SOH (`2245F9`, fallback `2241A3`):** `Usable kWh = Ah * 0.352`, divided by `65.0 kWh` nominal. MUST display `--%` until verified BECM reply arrives (NEVER fake 100%).
   - **On-Demand 96-Cell BECM Scanner (`BatteryHealth96CellEntity`):** `Scan All 96 Bolt Cells (BECM 7E4)` button with `0..96` progress (~8–12s over Classic SPP). Healthy: `< 15 mV` rest, `< 30 mV` load; `> 40 mV` flags Fault Crimson + **GM 8-Year / 100,000-Mile HV Warranty**.
   - **Diagnostics:** `Log SOH`, `Email Report`, Independent EV Mechanic Finder, Plain-English GM DTC Decoder (`U2603`, `P0BBD`, `P0534`, `U0100`, warranty status, safe-to-clear guidance) + OBD Mode 04 clearer.
5. **Tab 5 — DASH & MEDIA (5 Sub-Modes):**
   - **Dash Cam & ESP32 Studio (`DashCamStudioScreen.kt`, `IiweyDashCamClient.kt`, `PluggableDashCamAdapter.kt`):** Direct 5GHz Novatek HTTP/RTSP sync at `http://192.168.1.254`, `DashCamClipEntity`, drivers (`NOVATEK_IIWEY_VIOFO`, `BLACKVUE_HTTP`, `GENERIC_CUSTOM_HTTP`, `PHONE_CAMERAS_ONLY`), `POST /api/iiwey-wake`, 12V Parking Guard.
   - **Car Theater (`CarTheaterScreen.kt`, `CarTheaterEngine.kt`, `DashProjectionService.kt`):** See Section 5.
   - **Adaptive Sentry (`SentryModeScreen.kt`, `SentrySensorAndGuardMonitor.kt`, `SentryBandwidthController.kt`):** 4 trigger channels (CameraX motion, shock/glass-break/jack-lift, GPS tow drift, OBD CAN wake), 10.2" PIN-locked Delivery Placard, 10-Min Family Pass, Trusted BLE Allowlist, `42C Wireless Thermal Guard`, and Network Controls (`Wi-Fi First` default ON, `High-Bandwidth Unlimited SIM` opt-in with daily MB cap, `Emergency Cellular Override` default ON).
   - **Passenger Care (`PassengerCareScreen.kt`, `PassengerCareAudioController.kt`, `SensoryAacAndGuardianCard.kt`):** Cabin Comfort Placard (`HVAC 221450` + SoC + climate runtime remaining), Guest Bluetooth Speaker Handoff + 1-tap `Driver Returned - Reclaim Audio`, Sensory-Safe mode + `FIRST -> THEN` banner, 6x `56dp` Android TTS AAC tiles, and BLE Guardian Tag RSSI zones (`SAFE_IN_RANGE > -78 dBm`, `WEAK_SIGNAL -78..-90 dBm`, `OUT_OF_RANGE_ALERT < -90 dBm` or missing `> 12s`).
   - **Biometric Traffic Stop Shield (`TrafficStopScreen.kt`, `SentryAndTrafficCameraEngine.kt`, `OverBoltQrCodeGenerator.kt`, `SocialBroadcastDispatcher.kt`):** 4 instant triggers (Cockpit pill, Tab 5, NavigationRail, Amazfit wrist button), 5-min rolling CameraX pre-buffer + continuous capture + IIWEY N5 bookmark (`DashCamClipEntity`), customizable legal notice + ZXing QR code, owner `BiometricPrompt` lock to stop/dismiss, safe `Practice Test Drill` (MUST strictly suppress `SocialBroadcastDispatcher`), and optional local-DataStore social webhooks (Bluesky ATProto, Threads, Facebook Graph, X/Twitter, Reddit, Instagram, Telegram Bot, Discord Webhook, Custom JSON Webhook).
6. **Tab 6 — VAULT (`VaultAndImporterScreen.kt`, `FlsaAndCustodyVaultCard.kt`, `OverBoltExporterAndDiagnostics.kt`, `OverBoltUniversalImportExportEngine.kt`):**
   - **Always-On Flight Recorder (`OverBoltDebugLogger.kt`):** Rolling 1.5 MB `OverBolt_Debug_Log.txt` (600 lines in memory), 1-tap Share/Save/Copy/Clear, tags `[UI]`, `[OBD-CONN]`, `[OBD-TX]`, `[OBD-RX]`, `[AA-VIDEO]`, `[THEATER]`.
   - **GitHub Releases OTA (`GitHubReleaseUpdater.kt`):** Direct in-place APK update + Obtainium support; offline `OverBolt_OS_Showcase.pdf` viewer.
   - **Time-Machine Importers (`StreamingTimelineAndAbrpImporter.kt`, `MlKitReceiptAndChargeOcrEngine.kt`):** Streaming `Gson JsonReader` for 100+ MB Google `Timeline.json`, ABRP/ChargePoint/Utility CSV importer rebuilding FIFO pool, and 100% offline ML Kit Photo Picker OCR (up to 15 images) behind `ReceiptOcrProvider`.
   - **Pure-Kotlin 6-Tab IRS `.xlsx` Sheets (EXACT NAMES):** (1) `Trips`, (2) `Charging`, (3) `BatteryHealth`, (4) `OdometerVault`, (5) `FLSA ShiftAudit`, (6) `CustodyEvidence`.
   - **Forensic & Backup Exports:** MRE 902(14) SHA-256 Certified Evidence PDF; Two-Step Dry-Run `.overbolt.json` (Schema `v2.0.0`, non-destructive Dry-Run Inspection + SHA-256 verification before touching Room); backward compatibility with `overbolt_master_seed_v2.json` and `CustodyAndTimewarpBackfillEngine.kt` (4-Gate Timing Firewall + FLSA Timewarp baselines).
   - **Pluggable Hardware Profiles (`OverBoltHardwareProfile.kt`):** `2021 Bolt EV Rig` (enum `GM_BOLT_29BIT`), `Universal Android & Any Car`, `Custom Hardware (Tinkerer)`.

---

## 3. ABSORBED MILETRACK OFFLINE / MILEAUDIT PRO SPECIFICATIONS
The standalone MileTrack Offline / MileAudit Pro project is retired and folded into OverBolt OS under these exact integration rules:
1. **Optional Ephemeral Route Verification (Trip Detail View):**
   - Provide a tiered, strictly opt-in distance verification pipeline:
     1. User-entered optional **Google Maps Roads API** key (stored locally in DataStore, never hardcoded),
     2. Free **OSRM** street-snapping fallback,
     3. Raw offline **GPS Haversine** distance fallback.
   - **ToS & Zero-Cloud Rule:** Save ONLY the scalar `verifiedDistanceMiles` to Room and discard snapped Google/OSRM route geometry immediately in memory (never cache Google road geometry).
2. **IRS Pub 463 & Debouncing Schema Extensions (`MIGRATION_3_4`+):**
   - Fold remaining MileAudit Pro fields into `OverBoltDatabase` only via an explicit lossless `Migration` (incrementing `version = 4+`):
     - `gracePeriodMinutes` (Bluetooth / Android Auto disconnect grace-period debouncing to avoid splitting brief errands into false micro-trips),
     - `ocrMatchBufferMinutes` (timestamp matching window for OCR receipt-to-trip reconciliation queue),
     - `homeOfficeQualified` (IRS Pub 463 Home Office principal-place-of-business commute-legality toggle),
     - `isDrivingLocked` safety lockout state for distracting ledger/form edits while moving,
     - Optional WAL-checkpointed `.db` raw SQLite backup export alongside `.overbolt.json`.
3. **Default Job & Historical Rate Seeding (Generic, Zero PII):**
   - Default generic job profiles for fresh installs: `Primary W-2 Commute`, `Instacart`, `DoorDash`, `Amazon Flex`, `Personal`.
   - Full IRS rate schedule covering 2022 split-year (`$0.585` H1 / `$0.625` H2), 2023 (`$0.655`), 2024 (`$0.67`), 2025 (`$0.70`), and 2026 (`$0.725` Business / `$0.205` Medical / `$0.14` Charity).
4. **Explicit Dependency Rejection:**
   - **DO NOT** adopt MileAudit Pro's `org.apache.poi:poi-ooxml` or `org.dhatim:fastexcel`. All spreadsheet generation MUST stay on OverBolt OS's pure-Kotlin ZIP + OpenXML stream writer.
5. **Google Play Policy Disclosure Gate:**
   - If building a Google Play flavor requesting `ACCESS_BACKGROUND_LOCATION` for automated GPS trip capture, display a prominent in-app disclosure explaining why background location is collected before invoking the runtime permission prompt.

---

## 4. VGATE ICAR PRO 2S & 2021 BOLT EV CAN-BUS BIBLE (`BoltObdBleClient.kt`, `BoltObdPidDictionary.kt`)
- **Dual-Radio Transport:**
  - **Priority 1 (Default ON):** Paired Bluetooth Classic SPP (`Android-Vlink`, RFCOMM `00001101-0000-1000-8000-00805F9B34FB`), ~400 ms connect.
  - **Priority 2:** BLE 5.2 GATT (`IOS-Vlink`, Service `0x18F0`, Notify `0x2AF0`, Write `0x2AF1`), MTU 512, auto-detect `WRITE_TYPE_DEFAULT` vs `WRITE_TYPE_NO_RESPONSE`.
  - **Failover:** On BLE HCI `status=147`, `8`, or `19`, log `[OBD-CONN]` and immediately fail over to bonded Classic SPP (else exponential backoff). Persist verified MAC in `vgateAdapterMac`.
- **Thread-Safe Mutex ELM327 Init Pipeline (EXACT ORDER):**
  `ATZ` (verify real ELM327/Vgate banner) -> `ATE0` -> `ATL0` -> `ATS0` -> `ATH1` -> **`ATSP6`** (ISO 15765-4 CAN **11-bit** 500 kbps) -> `ATST96` (600 ms timeout) -> `ATAL` / `ATCAF1`.
  - **CRITICAL:** Keep the `GM_BOLT_29BIT` enum name for DataStore backward compatibility, but **NEVER change `ATSP6` to `ATSP7`**. All verified 2021 Bolt EV headers (`7E4`, `7E1`, `7E2`, `241`, `741`, `7DF`) operate on 11-bit 500 kbps CAN (`ATSP6`).
- **Strict Mode 22 Echo Verification & Cycle-0 Auto-Discovery:** Every Mode 22 reply MUST echo `0x62` + exact 2-byte PID (`228334` -> `628334`). Reject `7F` negative replies and cross-ECU frames. Probe alias lists once on Cycle 0, validate physical bounds, and cache winning PIDs (~1.2s full sweep):
  - **BECM (`ATSH 7E4` / `ATCRA 7EC`):** `228334` Dash SoC (`A*100/255`), `2243AF` HD SoC (`u16*100/65535`), `2245F9` Pack Ah (fallback `2241A3`: `u16/10.0`, `kWh = Ah*0.352`), `22434F` Pack Temp (`A-40 C`, valid `-40..+85 C`), `22436B` Alt HV Volts (`u16/64.0`), `224368` Wall Volts (`A*2.0`), `224369` Wall Amps (`A/5.0`), `2241B6` 2.2 kW Batt Heater (`u16*0.02` or `A*0.02`), `224001..224060` 96-Cell Volts (on-demand: `u16/1000.0` or `/800.0`; sum = Pack Volts fallback), `2243A0..2243A3` Lifetime AC/DCFC/Discharged/Regen kWh (`u32/1000.0`).
  - **HPCM2 (`ATSH 7E1` / `ATCRA 7E9`):** `222885` (alt `222429`) HV Pack Volts (`u16/64.0`, auto-scaled `/10` or `/100` within `240..420V`), `222414` HV Current (`signed16/20.0 A`, `+` Discharge, `-` Regen/Charge), Instant kW = `V*A/1000.0`, `22193E` Gear (`P/R/N/D/L`), `222815` Hydraulic Brake Pressure (kPa).
  - **HVAC (`ATSH 7E2` / `ATCRA 7EA`):** `224200`/`222887` 7.5 kW Cabin Heater (`*0.02 kW`), `224201`/`222487` A/C Compressor kW, `221450` Cabin Temp (`A-40 C`).
  - **BCM 4-Wheel TPMS (`A * 4.0 * 0.145038 = PSI`, valid `5..80 PSI`):** Primary `241->641`: `223115..223118` (Alt A: `22282B..22282E`); Legacy `741->749`: `22248E..222491`.
  - **SAE J1979 Broadcast (`ATSH 7DF` / `ATCRA` clear):** `010D` Speed (`A*0.621371 mph`), `015B` Universal SoC (`A*100/255`), `0146` Ambient Temp (`A-40 C`), `01A6` ECU Odometer (`u32/10.0*0.621371 mi`).
- **Parked 12V Sleep Guard & Auto-Rescue:** Query Pin 16 via `ATRV` (zero CAN traffic). If `Speed == 0 && Gear == P && WallVolts == 0 && Pin16 < 12.85V`, suspend active CAN polling and monitor `ATRV` passively. If `Pin16 < 11.85V` (`MIN_SAFE_12V_VOLTS`) while parked, trigger Fault Crimson + ESP32-S3 remote climate wake so the 350V->12V DC-DC converter recharges the 12V battery.

---

## 5. ANDROID AUTO 10.2" DASH & CAR THEATER
- **Service (`OverBoltCarAppService.kt`, `OverBoltCarScreens.kt`):** 5 CarAppLibrary screens: (1) Live EV Cockpit (`ListTemplate`), (2) Dash Video Theater (`NavigationTemplate` + `SurfaceCallback`, `881x451`), (3) Recent IRS Trips (`ListTemplate`, 1-tap reclass), (4) EV Chargers & TOU (`ListTemplate`), (5) ESP32-S3 Controls (`ListTemplate`: Remote Start, Blizzard Defrost, 25s Loaner Unlock).
- **Mode A (Signed-In YouTube):** `DashProjectionService` using Android 14–17 compliant `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` mirroring signed-in YouTube/Chrome onto `881x451`.
- **Mode B (Zero-Permission Fallback):** Hardware `VirtualDisplay` + `DashWebPresentation` synced via `OverBoltDashVideoBus` with direct dash `MotionEvent` forwarding.
- **Chrome Custom Tabs Lock:** Always query `CustomTabsClient.getPackageName(context, chromePackages)` and call `customTabsIntent.intent.setPackage(chromePkg)` so Android 12–17 App Links never hijack into the raw YouTube app.
- **Controls & Mandatory Interlock:** Right-Side Kid Split, Bluetooth Lip-Sync (`-1000..+1000 ms` + Auto-Fix for Bolt ~250–450 ms lag), Audio Gain (`100–150%`), exclude Android Auto virtual display from HDMI `Presentation`, and mandatory **`> 5 mph` Safety Interlock** (OBD `010D` / GPS) replacing video Surface with `AUDIO ONLY - VEHICLE MOVING`.

---

## 6. HARDENED LILYGO ESP32-S3 BRIDGE, TIMING & MULTI-NODE THERMAL GUARDS
- **Canonical Target (`firmware/OverBolt_ESP32S3_SentryBridge.ino`):** **LILYGO T-SIM7670G-S3-Standard (H802)** (`ESP32-S3-WROOM-1 N16R2`, 16MB QSPI Flash, 2MB QSPI PSRAM, `USB CDC On Boot: Enabled`), Molicel INR-18650-P30B, 1NCE Lifetime IoT SIM (`iot.1nce.net`), HiLetgo 4-Ch PC817 board with **ALL 4 yellow jumper caps removed**, Keylessbest HYQ4AA fob (CR2032 removed; 10 kOhm pull-down `GPIO 15` to `GND`), Zulkit ABS enclosure (`158x90x60mm`).
- **Board Flag Gate:** `#define OVERBOLT_BOARD_TSIM7670G_S3_H802` (default) vs `#ifdef OVERBOLT_BOARD_LEGACY_NONSTANDARD`.
- **H802 Pinout & SIM7670G Modem Rules (NEVER emit SIM7080G LTE-M `AT+CMNB`):**
  - Modem: `TX=4`, `RX=5`, `RI=6`, `DTR=7`, `BOARD_BAT_ADC_PIN=8`, `MODEM_POWER_SAVE_PIN=42`, `MODEM_PWRKEY_PIN=46`. Boot MUST drive `GPIO 42 HIGH` (TPS63020 full power) and pulse `GPIO 46 HIGH` `>= 1,000 ms` + 5s wait. Active GNSS: `AT+CGDRT=1,1` and `AT+CGSETV=1,1`.
  - Fob / Opto GPIOs: `PIN_OPTO_CH1_FOB_POWER = 15` (RED, DIRECT to fob `+3.3V`, default `LOW`/`0.0V`), `PIN_OPTO_CH2_FOB_LOCK = 16` (YELLOW -> IN2), `PIN_OPTO_CH3_FOB_START = 35` (GREEN -> IN3), `PIN_OPTO_CH4_FOB_UNLOCK = 36` (BLUE -> IN4, blocked under `fobHardLockout`), `PIN_IIWEY_WIFI_OPTO = 38` (alternates `21, 37, 39, 40, 47`).
- **Verified Timing Constants & Two-Tier Watchdog:**
  - `triggerBoltRemoteClimateStart()`: `300 ms` boot -> `250 ms` LOCK -> `250 ms` pause -> `3,500 ms` REMOTE START = **`4,300 ms` total** (strictly `< FOB_MAX_POWER_MS = 4500UL`, enforced via `static_assert`).
  - `triggerLostKeyLoanerWindow()`: `LOANER_WINDOW_MS = 25000UL` (`25s`), non-blocking `loop()` cutoff `cutAllFobChannelsToZero()`. Blocked when `fobHardLockout` is armed.
  - `POST /api/blizzard-cycle`: Two 20-min defrost cycles separated by `BLIZZARD_GAP_MS = 19UL * 60UL * 1000UL`.
  - `pulseIiweyWifiWakeButton()`: `2,500 ms` pulse; `/api/iiwey-wake` and `/api/sentry-snapshot` remain operational while Sentry `fobHardLockout` is armed.
  - Constant-time `X-OverBolt-Token` on all `/api/*` endpoints. BMS wake requires USB-C on `ESP-USB` (never `Modem-USB`) with side switch ON; nano-SIM is not hot-swappable.

### Unified Multi-Node Thermal & Power Guard Table (Never Conflate)
| Layer / Node | Threshold | Enforcement Action |
| :--- | :--- | :--- |
| **LILYGO H802 (`OVERBOLT_HAS_AXP2101_PMU = 0`)** | `BOARD_BAT_ADC_PIN = 8` (TPS63020) | Software voltage/sleep load-shedding via ADC. I2C `<2.0C / >55.0C / 4.05V` hardware cutoffs apply ONLY when `OVERBOLT_HAS_AXP2101_PMU = 1`. |
| **Rooted Spare Sentry Phone (Magisk ACC)** | `acc -s pc=55 rc=45 mt=40` (`40C`) | Hold 45–55% pass-through; pause charging `> 40C`; `fastboot oem off-mode-charge 0`; `TTL=65/HL=65` + `:8899` proxy (`ROLE_IN_CAR_SENTRY_NODE`). |
| **OverBolt OS CameraX Guard (Any Phone)** | `42C` battery temp | Pause high-bitrate Sentry/Dash Cam encoding on Qi/MagSafe pads until cooled. |
| **Bolt EV 12V AGM Battery** | `< 12.85V` sleep / `< 11.85V` rescue | Passive `ATRV` sleep below `12.85V`; Fault Crimson + ESP32 DC-DC wake below `11.85V`. |

*(ColorOS/OxygenOS survival: maintain foreground notifications and guide users on background activity, auto-launch, and Recent Apps lock. If updating key-programming docs, preserve both Page 1 console-pocket steps and Step 1B GM door-cylinder 2-key fast-track & 1-key 30-min relearn procedures.)*

---

## 7. AMAZFIT BALANCE 2 (ZEPP OS 4/5) COMPANION
- **Zero-Cloud Loopback Bridge (`OverBoltWatchBridgeServer.kt`, `watch/amazfit-balance-2/`):** Local HTTP server on `http://127.0.0.1:8765` (configurable port) with `X-OverBolt-Watch-Token`.
- **Routes & Workflows:** `GET /watch/status`, `POST /watch/trip-tag`, `POST /watch/family-pass`, `POST /watch/traffic-stop`, auto-pushed DCFC `55%`/`68%` wrist haptics, and geofence-armed FLSA Timewarp 3-tap audit flow (`T0/T1` auto-arm -> `T2 START DESK SEARCH` -> `T3 CACHED PC / NEW PROFILE` -> `T4 TIMEWARP IN`).
- **CI Packaging:** GitHub Actions compiles `.zpk`/`.zab`, embeds `.zpk` into APK, and generates `zpkd1://` QR (`scripts/generate-preview-qr.cjs`).

---

## 8. LIVE REPOSITORY FILE MAP & CHANGE PROTOCOL
- **Core:** `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `com/example/MainActivity.kt`, `overbolt/ui/OverBoltViewModel.kt`, `ui/theme/{Color,Theme,Type}.kt`
- **Data:** `data/local/{OverBoltDatabase,OverBoltDao,OverBoltEntities}.kt`, `data/prefs/OverBoltPreferences.kt`, `data/repository/OverBoltRepository.kt`
- **OBD/Auto/Theater:** `obd/{BoltObdBleClient,BoltObdPidDictionary,BoltTelemetryForegroundService}.kt`, `auto/{OverBoltCarAppService,OverBoltCarScreens}.kt`, `theater/{CarTheaterEngine,DashProjectionService}.kt`
- **Domain/Import/Export/Net:** `domain/{FifoEnergyAndTaxArbitrageEngine,OverBoltDriverSafetyAndCareEngine,CustodyAndTimewarpBackfillEngine}.kt`, `importers/{MlKitReceiptAndChargeOcrEngine,StreamingTimelineAndAbrpImporter}.kt`, `export/{OverBoltExporterAndDiagnostics,OverBoltUniversalImportExportEngine}.kt`, `network/{GitHubReleaseUpdater,WeatherFrostAndExternalApisClient}.kt`, `diagnostics/OverBoltDebugLogger.kt`, `audio/BoltAudioAndVoiceCoach.kt`
- **Profiles/DashCam/Sentry:** `profiles/{OverBoltHardwareProfile,PluggableDashCamAdapter}.kt`, `dashcam/IiweyDashCamClient.kt`, `sentry/{OverBoltQrCodeGenerator,OverBoltSecurityCoordinator,PassengerCareAudioController,SentryAlertDispatcher,SentryAndTrafficCameraEngine,SentryBandwidthController,SentrySensorAndGuardMonitor,SocialBroadcastDispatcher}.kt`
- **UI:** `ui/screens/{CockpitScreen,TripsLedgerScreen,ChargingAndFrostScreen,BatteryHealthScreen,DashCamStudioScreen,CarTheaterScreen,SentryModeScreen,PassengerCareScreen,TrafficStopScreen,VaultAndImporterScreen,WatchCompanionSimulatorScreen}.kt`, `ui/components/{CockpitVisualWidgets,DriverSafetyAndGigCards,FlsaAndCustodyVaultCard,SensoryAacAndGuardianCard,VehicleModeOverlays}.kt`
- **Watch/Firmware/Docs/CI:** `watch/OverBoltWatchBridgeServer.kt`, `watch/amazfit-balance-2/*`, `firmware/{OverBolt_ESP32S3_SentryBridge.ino,README.md,secrets.h.example}`, `docs/{irs_mileage_rates.json,OverBolt_OS_Showcase.pdf,PLAY_AND_FDROID_RELEASE_GUIDE.md}`, `.github/workflows/{android-build.yml,android-release.yml}`, `gradle/libs.versions.toml`

### Mandatory Change Audit
Every OverBolt OS engineering response MUST verify: `applicationId`, Room `MIGRATION_*`, H802 pin/watchdog limits, `ATSP6` (11-bit CAN), `>5 mph` video interlock, Practice Test Drill social firewall, secret/keystore hygiene, pure-Kotlin `.xlsx` (no POI), and `v2.0.0` / `overbolt_master_seed_v2.json` backward compatibility, followed by exact Gradle/PlatformIO/Flight Recorder verification steps.
