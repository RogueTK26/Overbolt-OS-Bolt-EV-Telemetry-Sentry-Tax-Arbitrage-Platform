# OverBolt OS

![OverBolt OS Banner](docs/assets/overbolt_github_banner.jpg)

**Open-source Android EV & automotive command center: 2021 Chevrolet Bolt EV dual-radio OBD2 cockpit (Classic SPP priority + BLE 5.2 failover, multi-ECU 7E4/7E1/7E2/241/7DF polling, plus Pluggable Hardware Profiles for any Android phone, car & dash cam), native Android Auto CarAppLibrary dash app with 10.2" Dash Video Theater (signed-in YouTube MediaProjection + zero-permission WebView fallback), Fuel Efficiency & 6-Tab IRS Tax Ledger, FIFO energy pool, Driver Safety/TOU/Gig/Sensory AAC suite, on-demand 96-cell battery health & auto-advancing OBD baseline vault, Adaptive Sentry Mode, Passenger Care & Guest Speaker Mode, Biometric Police Traffic Stop Shield, Always-On Diagnostic Flight Recorder, hardened LILYGO T-SIM7670G-S3 firmware, and Amazfit Balance 2 watch companion.**

[![Status](https://img.shields.io/badge/Status-Early_Alpha_%2F_Active_Testing-FF9100.svg)](#early-alpha-status--testing-notice)
[![Code License](https://img.shields.io/badge/Code_License-Apache_2.0-blue.svg)](LICENSE)
[![Art & Docs License](https://img.shields.io/badge/Art_%26_Docs-CC0_1.0_Public_Domain-00E676.svg)](docs/assets/LICENSE-ART-CC0.txt)
[![Platform](https://img.shields.io/badge/Android-API_24%2B-3DDC84.svg)](#building-the-android-app)
[![Hardware](https://img.shields.io/badge/Default_Profile-2021_Bolt_EV_%2B_Pluggable_Profiles-00E5FF.svg)](#pluggable-hardware--vehicle-profiles)

---

## Early Alpha Status & Testing Notice

> **EARLY ALPHA — IN ACTIVE DEVELOPMENT & BENCH TESTING**
>
> OverBolt OS is currently in **Early Alpha**. The entire Android application compiles cleanly, uses real Android hardware/network APIs (CameraX, BiometricPrompt, BLE GATT, Room SQLite, DataStore, OkHttp, ZXing QR, AudioManager, GPS/Accelerometer), and contains zero hardcoded secrets—however, **many hardware-dependent flows have not yet been fully road-tested end-to-end across every device combination**.
>
> Expect rough edges, evolving screens, and occasional bug fixes as live testing progresses. Always bench-test OBD2 polling, ESP32-S3 wiring, Sentry triggers, and Traffic Stop Practice Drills while **safely parked** before relying on any feature on the road.

---

## How This Project Was Built (AI-Authored Codebase)

In the spirit of complete open-source transparency: **OverBolt OS was built almost entirely by an AI software engineering assistant**—covering the Kotlin & Jetpack Compose Android application, Room SQLite database, DataStore preferences, BLE OBD2 client, CameraX Sentry & Traffic Stop pipelines, pluggable dash cam adapters, ESP32-S3 C++ firmware, Amazfit Zepp OS watch companion, GitHub Actions CI/CD workflows, and documentation.

The repository owner served as product director and architect—defining real-world requirements for their personal 2021 Chevrolet Bolt EV + 7-device hardware stack, specifying edge cases, safety guards, and UX flows, and folding an earlier unreleased personal EV project into OverBolt OS. Because the codebase is AI-generated and in **Early Alpha**, contributors and tinkerers are warmly encouraged to **read the beginner-friendly inline comments, review the code, open issues, and fork freely**.

---

> **Comprehensive Illustrated Handbook & Technical Manual (24-Page Two-Section PDF):** View [`docs/OverBolt_OS_Showcase.pdf`](docs/OverBolt_OS_Showcase.pdf) (also mirrored at [`OverBolt_OS_Showcase.pdf`](OverBolt_OS_Showcase.pdf) and bundled offline inside **Vault → Download OverBolt OS Handbook (PDF)** — dedicated to the public domain under **CC0 1.0**). **Section 1 (Pages 1–5)** delivers the crisp executive overview, 6-tab navigation map, 7-device topology, and complete v2.1 changelog; **Section 2 (Pages 6–24)** is a deep 19-chapter technical & power-user operations manual detailing every 2021 Bolt EV CAN header/hex formula, Android Auto 10.2" Video Theater mode, user setting, ESP32-S3 pinout, and troubleshooting recipe.
>
> **Hardware Assembly & Connection Guide (Public Companion PDF):** View [`docs/OverBolt_OS_Hardware_Assembly_Manual_v2.2_Public.pdf`](docs/OverBolt_OS_Hardware_Assembly_Manual_v2.2_Public.pdf) — complete 2021 Bolt EV workbench BOM, Step 1 / Step 1B key-fob programming procedures (console pocket, 2-key door-cylinder fast-track, and 1-key 30-minute full relearn), LILYGO T-SIM7670G-S3 (H802) + HiLetgo 4-channel PC817 wiring schematic, stealth cabin power routing, and rooted in-car node setup.
>
> **Gemini Neon Live-Camera Hardware Coach & Disaster-Prevention Handoff (PDF + Prompt):** View [`docs/OverBolt_OS_Gemini_Neon_Live_Camera_Hardware_Coach.pdf`](docs/OverBolt_OS_Gemini_Neon_Live_Camera_Hardware_Coach.pdf) and [`docs/GEMINI_NEON_LIVE_CAMERA_HARDWARE_PROMPT.md`](docs/GEMINI_NEON_LIVE_CAMERA_HARDWARE_PROMPT.md) (also bundled offline inside **Vault → Neon Live Coach (PDF) / Copy Prompt** under **CC0 1.0**) — ready-to-paste Live Camera system prompt teaching first-time builders step-by-step with 7 multimeter gates and 12 visual red-alert stops.

---

## Pluggable Hardware & Vehicle Profiles

![Pluggable Hardware & Vehicle Profiles](docs/assets/hero_hardware_profiles.jpg)

OverBolt OS ships with **2021 Chevy Bolt EV Reference Rig** as the **default profile**, while giving anyone who forks or installs the app a built-in **Hardware & Vehicle Profile Builder** (`Vault → Hardware & Vehicle Profile`) so it runs on virtually **any Android 7.0+ phone** and lets tinkerers experiment with their own vehicles and dash cams:

| Profile Preset | Target Setup | What Works Out of the Box |
| :--- | :--- | :--- |
| **2021 Bolt EV Reference Rig (Default)** | 2021 Chevrolet Bolt EV (66 kWh), OnePlus 13 + optional **OnePlus 9 Pro** in-car spare phone (wired USB-C or 10W–15W MagSafe/Qi wireless pad with 42°C Thermal Guard), Vgate BLE OBD2, AAWireless TWO+, IIWEY N5 4-Ch Wi-Fi cam, LILYGO ESP32-S3 + 1NCE SIM, Amazfit Balance 2 | Full 29-bit GM CAN PIDs, 96-cell battery health, IIWEY N5 Novatek HTTP sync, ESP32-S3 remote climate & key-fob lockout, Zepp OS watch companion, plus all camera & financial modes. |
| **Universal Android & Any Car** | Any Android phone & any gas, hybrid, or EV | Phone GPS trips, Fuel Efficiency & IRS Tax Ledger (Estimate), ML Kit OCR receipts, Adaptive Sentry Mode (CameraX + GPS tow drift + shock), Passenger Care Guest Audio, Police Traffic Stop Mode + Social Auto-Poster, and Car Theater—with **zero extra hardware required**. |
| **Custom Hardware Profile (Tinkerer)** | Your own vehicle + custom Wi-Fi dash cam + optional OBD2 / ESP32 / watch | Choose your vehicle name, pack kWh, speaker label, OBD protocol (`GM Bolt 29-bit`, `Standard OBD-II SAE J1979`, or `GPS Only`), and pluggable Dash Cam driver (**Novatek/IIWEY/VIOFO**, **BlackVue HTTP**, **Generic Custom HTTP/DIY**, or **Phone Cameras Only**). |

---

## Complete Feature Breakdown

### 1. Live EV Cockpit, Dual-Radio Vgate 2S OBD2 & 12V Sleep Guard
- **Dual-Radio Vgate iCar Pro 2S Engine (v2.1 Upgraded):** Prioritizes paired **Bluetooth Classic SPP (`Android-Vlink`, RFCOMM `00001101`)** first for rock-solid Android 14–17 stability, with seamless **BLE 5.2 (`IOS-Vlink`, GATT `0x18F0` → notify `0x2AF0` / write `0x2AF1`, MTU 512)** support, automatic HCI `status=147/8/19` failover, preferred MAC persistence, and thread-safe Mutex `ATZ`/`ATI` handshakes.
- **Verified Multi-ECU 2021 Chevrolet Bolt EV CAN Dictionary (v2.1 Upgraded):** Locks `ATSP6` / `ATST96` with strict Mode 22 (`62xxxx`) and Mode 01 (`41xx`) echo validation and Cycle-0 auto-discovery across all 5 Bolt buses: **BECM (`7E4→7EC`)** SoC/HD SoC/Capacity Ah `2245F9`/Pack Temp `22434F`/AC Wall V&A/Batt Heat/Lifetime kWh/96-Cell Scan, **HPCM2 (`7E1→7E9`)** HV Volts `222885`/`222429`, HV Amps `222414`, Gear `22193E`, Hydraulic Brake `222815`, **HVAC (`7E2→7EA`)** 7.5 kW Cabin Heater `224200`/`222887`, A/C `224201`/`222487`, Cabin Temp `221450`, **BCM (`241→641` & `741→749`)** 4-Wheel TPMS, and **`7DF`** broadcast Speed/Ambient/Odometer.
- **Parked 12V CAN-Wakeup Guard & Auto-Rescue:** Automatically switches to passive `ATRV` polling when parked & unplugged below `12.85V` so the Bolt sleeps cleanly, and triggers ESP32-S3 Remote Climate rescue if Pin 16 drops below `11.85V`.
- **FIFO Blended Battery Pool & Prius 50 MPG Comparison:** Tracks free public/workplace charging vs. paid Home TOU kWh in FIFO order and compares every drive against a 50 MPG Prius and a 28 MPG gas car with optional Bluetooth voice readout.

### 2. Native Android Auto 10.2" Dash App, Dash Video Theater & Driver Safety Suite
- **Android Auto CarAppLibrary + 10.2" Dash Video Theater (v2.1 Upgraded):** Registers natively in the 2021 Bolt EV's 10.2" Android Auto app launcher (`OverBoltCarAppService`, Car API Level 1+) with 5 distraction-optimized screens: (1) Live Bolt Telemetry & TOU Guard, (2) **Dash Video Theater (Parked)** (`NavigationTemplate` + `SurfaceCallback` rendering live `881x451` video via Mode A `DashProjectionService` signed-in YouTube `MediaProjection` or Mode B zero-permission `VirtualDisplay` WebView with dash touch forwarding + >5 mph safety interlock), (3) Recent IRS Trips with 1-tap reclassification, (4) EV Chargers & TOU Peak Status, and (5) ESP32-S3 Remote Start / 2-Cycle Blizzard / Loaner Unlock.
- **Weekday TOU Peak Charging Guard:** Checks saved `UtilityTouRateEntity` `ON_PEAK` schedules (default Mon–Fri 15:00–19:00) and warns before expensive peak-rate charging across Cockpit, Charge, and Android Auto.
- **Dawn Photophobia Amber Glare Guard:** Detects low-angle sunrise (5:30–8:45 AM) and dusk (4:45–7:45 PM) glare windows and applies a touch-passthrough warm amber blue-light filter overlay.
- **200Hz Z-Axis Pothole & Impact Logger:** Monitors `Sensor.TYPE_LINEAR_ACCELERATION` at `SENSOR_DELAY_FASTEST` (~200Hz on OnePlus 13) to log vertical suspension shocks `>= 2.2G` (`MODERATE` / `SEVERE`).
- **Gig Offer Net-Profit & IRS Tax Screener:** Instant `STRONG_ACCEPT` / `BORDERLINE` / `DECLINE` math combining live FIFO blended `$/kWh`, Bolt efficiency, and active IRS mileage rate (`$0.725/mi`).

### 3. IRS Schedule C Tax Ledger, 6-Tab `.xlsx`, Dry-Run Schema v2.0.0 & MRE 902(14) PDF
- **Trip, Odometer & FLSA/Custody Vault:** Classify Business, Commute, Personal, Medical, and Charity drives with dynamic IRS mileage rate sync ([`docs/irs_mileage_rates.json`](docs/irs_mileage_rates.json)) and manual overrides, plus generic PII-free local FLSA pre-shift timewarp audit and Multi-Gate Timing Firewall checklist.
- **Time-Machine Catch-Up Importers:** Low-RAM streaming Google `Timeline.json` importer, ABRP/charging CSV importer, and 100% on-device **ML Kit OCR** for charger/gig screenshots (swappable via `ReceiptOcrProvider` for pure-FOSS F-Droid forks).
- **6-Tab `.xlsx` Workbook, Dry-Run JSON v2.0.0 & Certified PDF (Updated):** Pure-Kotlin 6-tab Excel export (`Trips`, `Charging`, `BatteryHealth`, `OdometerVault`, `FLSA ShiftAudit`, `CustodyEvidence`), two-step SHA-256 dry-run validated `.overbolt.json` backup/restore, and tamper-evident **MRE 902(14)** certified PDF generator — exported via Android SAF Save Picker or optional WebDAV/NAS with zero hardcoded cloud accounts.

### 4. 96-Cell Battery Health, Auto-Advancing Baseline Vault, DCFC Cliffs & Frost Coach
- **On-Demand 96-Cell BECM Scanner & Honest SOH (v2.1 Upgraded):** Dedicated **"Scan All 96 Bolt Cells (BECM 7E4)"** trigger with live `0..96` progress sweep (`0x4001`/`0x4041`), millivolt spread alerting, honest `2245F9` Ah SOH (`-- %` until BECM replies), plain-English GM DTC decoder/clearer, and **Independent EV Mechanic Finder** (Maps, EV Repair Directory, EV Service Guide, GetEVCar).
- **Auto-Advancing OBD-II Baseline Mileage Vault (v2.1 Upgraded):** Permanently protects your untouched dash trip meter and automatically advances it from live ECU odometer deltas (`LiveTrip = SavedTrip + (LiveOdo - SavedOdo)`), while auto-filling real BECM lifetime AC, DCFC, Discharged, and Regen kWh counters (`2243A0..A3`).
- **DCFC 55%/68% Taper Cliffs & 7.5 kW Frost Coach:** Custom local MP3/WAV cliff alerts + Amazfit watch haptics, Visited Charger Directory, 4-wheel Virtual TPMS rotation matrix (`BCM 241/741`), and Open-Meteo windshield frost thaw estimates.

### 5. Adaptive Sentry Mode, 42°C Thermal Guard & Hardened LILYGO T-SIM7670G-S3 Firmware

![Adaptive Sentry Mode](docs/assets/hero_adaptive_sentry.jpg)

- **Multi-Sensor Perimeter Defense & Spare Phone Node:** Combines CameraX optical motion, accelerometer shock/tow, GPS geofence drift, and OBD2 wake detection, plus 10.2" PIN-locked Delivery Placard, 10-Min Family Pass, Trusted BLE allowlist, 42°C Wireless Thermal Guard, and Global High-Bandwidth Unlimited SIM Data Mode (with Wi-Fi-First default and cellular emergency override).
- **Hardened LILYGO T-SIM7670G-S3-Standard (H802) Bridge (`firmware/OverBolt_ESP32S3_SentryBridge.ino`, Updated):** Uses canonical H802 QSPI N16R2 pinout (`MODEM 4/5/6/7/8/42/46` reserved, `TPS63020 GPIO 42 HIGH`, `PWRKEY GPIO 46 >= 1000ms` pulse, `OVERBOLT_HAS_AXP2101_PMU=0` with GPIO 8 ADC software guard), isolates a spare 315MHz HYQ4AA Bolt EV fob via an HY-M154 PC817 board (`CH1 GPIO 15` = Direct Fob +3.3V Rail DEFAULT LOW `0.0V` with compile-time `static_assert` **4.5s hardware watchdog**, `CH2 GPIO 16` Lock, `CH3 GPIO 35` Remote Start, `CH4 GPIO 36` Unlock, `GPIO 38` IIWEY N5 Wi-Fi wake). Adds Molicel P30B cell protection, 1NCE LTE fallback (`iot.1nce.net`), constant-time `X-OverBolt-Token` auth, Sentry Fob Hard Lockout, `/api/blizzard-cycle` (2x 20m defrost), and `/api/loaner-unlock` (25s authenticated lost-key start window).

### 6. Passenger Care, Sensory-Safe AAC Board, BLE Guardian Tag & Police Traffic Stop Shield

![Passenger Care & Guest Audio Mode](docs/assets/hero_passenger_care.jpg)

- **Passenger Care & Guest Speaker Handoff:** Full-screen 10.2" cabin comfort placard with live temp/SoC/runtime hours, guided Bluetooth handoff, media deck, and 1-tap Driver Returned reclaim.
- **Sensory-Safe Comfort Mode, Nonverbal AAC Board & BLE Guardian Tag (New):** Low-stimulation cabin toggle, visual `"FIRST → THEN"` transition banner (`Drive`, `School`, `Therapy`, `Store`, `Park`, `Snack`, `Home`), 6 high-contrast 56dp tap-to-speak TTS AAC tiles, and opt-in BLE Guardian Tag RSSI proximity monitor (`SAFE_IN_RANGE` / `WEAK_SIGNAL` / `OUT_OF_RANGE_ALERT`).

![Police Traffic Stop Live Evidence Shield](docs/assets/hero_traffic_stop.jpg)

- **Biometric-Locked Police Traffic Stop Shield:** 1-tap trigger (Cockpit, Stop screen, NavRail, or Amazfit watch) locks the full-screen dash with a legal recording notice and scannable ZXing public livestream QR code, preserves the 5-minute rolling pre-stop buffer + continuous video/audio + IIWEY N5 dash cam clips, fires optional multi-platform social alerts (Bluesky, Threads, Facebook, X, Reddit, Instagram, Telegram, Discord, custom webhooks), requires Primary Phone `BiometricPrompt` to stop, and includes a safe Practice Test Drill with a strict social-broadcast firewall.

### 7. Car Display Theater (10.2" Android Auto Mirroring + Phone-Account Chrome Tabs), IIWEY N5 & Watch
- **Car Display Theater & 10.2" Dash Mirroring (v2.1 Upgraded):** Cast your real signed-in YouTube app/Chrome tab directly onto the Bolt's 10.2" Android Auto screen via Android 14–17 compliant `DashProjectionService` (`MediaProjection`), or use zero-permission `VirtualDisplay` WebView fallback with direct dash touch forwarding. Explicitly binds **Chrome Custom Tabs** (`CustomTabsClient.getPackageName`) so Android 12+ App Links never hijack `YouTube (Phone Account)` out of Chrome. Includes `-1000ms..+1000ms` lip-sync + Auto-Fix, Right-Side Kid Split, and >5 mph audio-only safety interlock.
- **IIWEY N5 4-Channel Studio & Amazfit Balance 2 Watch Companion:** Direct 5GHz Wi-Fi (`192.168.1.254`) dash cam studio plus real Zepp OS 5 watch companion (`watch/amazfit-balance-2/`, local `127.0.0.1:8765` loopback), built-in native 480x480 circular Compose Watch Simulator (`Cockpit → Watch`), and CI-built `.zab`/`.zpk` + `zpkd1://` preview QR codes.

### 8. Always-On Diagnostic Flight Recorder (`OverBolt_Debug_Log.txt`) (New)
- **Complete Real-World Event Logging:** Automatically records every UI button tap, tab switch, Vgate BLE/SPP scan/connect/MTU/handshake step, raw ELM327 command + exact Bolt EV hex reply, Theater/Cast action, and status outcome (capped cleanly at 1.5 MB on disk / 600 live lines in memory; zero secrets logged).
- **1-Tap Share & Inspection:** Access **Share Log (.txt)** (via `FileProvider`), **Save .txt**, **Copy**, and the live inline log drawer directly from **Cockpit** (Vgate card) or **Vault** (top card).

---

## System Architecture

```text
┌────────────────────────────────────────────────────────────────────────────┐
│                         OVERBOLT OS v2.0 MONOREPO                          │
├──────────────────────────────┬─────────────────────┬───────────────────────┤
│   ANDROID APP (app/)         │  ESP32-S3 BRIDGE    │  WATCH COMPANION      │
│   Kotlin • Jetpack Compose   │  (firmware/)        │  (watch/)             │
│                              │                     │                       │
│  • Dual-Radio Vgate BLE+SPP  │  • T-SIM7670G-S3    │  • Zepp OS 5 App      │
│  • Verified 2021 Bolt PIDs   │  • 1NCE LTE SIM     │  • 480x480 Simulator  │
│  • Android Auto CarAppLib    │  • Molicel P30B PMU │  • DCFC 55%/68% Buzz  │
│  • Room + DataStore + DryRun │  • X-OverBolt-Token │  • Quick Trip Classify│
│  • 6-Tab .xlsx & MRE 902 PDF │  • HY-M154 4.5s WD  │  • 10m Family Pass    │
│  • TOU/Glare/200Hz Pothole   │  • Zero-Power Fob   │  • Traffic Stop Trigger│
│  • Sentry + Sensory AAC/BLE  │  • Blizzard 2-Cycle │  • Auto .zpk QR CI    │
│  • Traffic Stop + Social API │  • Loaner 25s Mode  │                       │
│  • Phone-Acct YT + Cast      │  • IIWEY Wi-Fi Wake │                       │
│  • Always-On Debug Recorder  │                     │                       │
└──────────────────────────────┴─────────────────────┴───────────────────────┘
```

---

## Quick Start

### 1. Automatic GitHub Builds & Seamless In-Place APK Updates (No Play Store Needed!)
Every push to `main` automatically runs `.github/workflows/android-build.yml`, increments `versionCode`, signs releases exclusively from encrypted GitHub Actions Secrets (`OVERBOLT_KEYSTORE_B64`, `OVERBOLT_KEYSTORE_PASSWORD`, `OVERBOLT_KEY_ALIAS`, `OVERBOLT_KEY_PASSWORD` — with an ephemeral generated debug keystore fallback on fork PRs where secrets are unavailable), builds both the **Android APK** (with the Amazfit Balance 2 `.zpk` pre-bundled inside) and standalone watch files, and publishes them to the rolling **`latest`** GitHub Release:
- **1-Tap In-Place Update:** Download `OverBolt-OS-latest-release.apk` (once `OVERBOLT_KEYSTORE_*` secrets are configured for consistent in-place signing) or `OverBolt-OS-latest-debug.apk` from **Releases → `latest`** and tap **Update**. Because the signing key stays identical and `versionCode` increases every push, Android updates OverBolt OS in-place without uninstalling—preserving all Room SQLite trips, charging history, and settings!
- **Auto-Update App (Obtainium):** Install the free open-source Android app **Obtainium**, paste your OverBolt OS GitHub repository URL, and toggle **Include prereleases** ON. Obtainium will automatically check every new GitHub build and update OverBolt OS with 1 tap!
- Tagged releases (`v*`) also publish stable versioned APKs, `.aab` bundles, and Watch `.zpk` archives under **Releases**.

### 2. Building the Android App Locally
Prerequisites: **JDK 21**, **Android SDK 36**, and Android Studio (or command-line Gradle). **No signing keystores are committed to Git.**

```bash
# 1. Generate a local untracked debug keystore once (already gitignored)
keytool -genkeypair -v -keystore debug.keystore -storepass android \
  -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
  -validity 10000 -dname "CN=Android Debug,O=Android,C=US"

# 2. Build the installable Debug APK
./gradlew :app:assembleDebug
```

The resulting APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### 3. Flashing the ESP32-S3 Sentry Bridge & Building the Watch App
- ESP32-S3 firmware & wiring (including the zero-power key-fob MOSFET rail): see [`firmware/README.md`](firmware/README.md) and [`firmware/OverBolt_ESP32S3_SentryBridge.ino`](firmware/OverBolt_ESP32S3_SentryBridge.ino).
- Amazfit Balance 2 Zepp OS companion: see [`watch/amazfit-balance-2/README.md`](watch/amazfit-balance-2/README.md).

---

## Fork & Adaptation Map (For Other Phones, Cars & Dash Cams)

Want to adapt OverBolt OS for a different EV, gas car, dash cam brand, or smartwatch? See [`CONTRIBUTING.md`](CONTRIBUTING.md) for step-by-step extension recipes, or jump straight to these modular seams:

| What You Want to Customize | Module Location |
| :--- | :--- |
| **Hardware Profiles & Presets** (Default Bolt EV, Generic Car, Custom Rig) | `app/src/main/java/com/example/overbolt/profiles/OverBoltHardwareProfile.kt` |
| **Pluggable Dash Cam Drivers** (`DashCamProvider` — Novatek/IIWEY, BlackVue, Generic HTTP, Phone-Only) | `app/src/main/java/com/example/overbolt/profiles/PluggableDashCamAdapter.kt` |
| **Verified 2021 Bolt EV CAN-Bus PIDs & Strict Echo Validation** | `app/src/main/java/com/example/overbolt/obd/BoltObdPidDictionary.kt` |
| **Dual-Radio Vgate 2S BLE 5.2 + Classic SPP OBD2 Client & 12V Guard** | `app/src/main/java/com/example/overbolt/obd/BoltObdBleClient.kt` |
| **Native Android Auto CarAppLibrary Service & Dash Screens** | `app/src/main/java/com/example/overbolt/auto/OverBoltCarAppService.kt` & `OverBoltCarScreens.kt` |
| **Always-On Diagnostic Flight Recorder (`OverBolt_Debug_Log.txt`)** | `app/src/main/java/com/example/overbolt/diagnostics/OverBoltDebugLogger.kt` |
| **Driver Safety, TOU Peak Guard, Dawn Glare, 200Hz Pothole & Gig Screener** | `app/src/main/java/com/example/overbolt/domain/OverBoltDriverSafetyAndCareEngine.kt` |
| **Universal Dry-Run Schema v2.0.0 Import/Export & MRE 902(14) PDF** | `app/src/main/java/com/example/overbolt/export/OverBoltUniversalImportExportEngine.kt` |
| **Sentry, High-Bandwidth Data Cap, Care, AAC & Traffic Stop Engine** | `app/src/main/java/com/example/overbolt/sentry/OverBoltSecurityCoordinator.kt` |
| **Car Display Theater & 10.2" Dash MediaProjection Bridge** | `app/src/main/java/com/example/overbolt/theater/DashProjectionService.kt`, `CarTheaterEngine.kt` & `CarTheaterScreen.kt` |
| **Automated Multi-Platform Social Broadcaster** | `app/src/main/java/com/example/overbolt/sentry/SocialBroadcastDispatcher.kt` |
| **IRS Rate, FIFO Pool & Prius/ICE Comparison Math** | `app/src/main/java/com/example/overbolt/domain/FifoEnergyAndTaxArbitrageEngine.kt` |
| **Receipt OCR Provider Seam (for pure-FOSS F-Droid builds)** | `app/src/main/java/com/example/overbolt/importers/MlKitReceiptAndChargeOcrEngine.kt` |
| **Hardened T-SIM7670G-S3 Optocoupler, Blizzard & Loaner Firmware** | `firmware/OverBolt_ESP32S3_SentryBridge.ino` |
| **Amazfit Watch Companion UI & Actions** | `watch/amazfit-balance-2/page/index.js` & `actions.js` |

---

## Safety, Trademark & Legal Disclaimers

- **Early Alpha Warning:** Provided **AS-IS** without warranty of any kind. Test thoroughly while parked before relying on Sentry, Traffic Stop, OBD2, or ESP32-S3 hardware features.
- **Recording & Traffic Stop Laws:** Audio/video recording, livestreaming, and dash-display laws vary by jurisdiction (one-party vs. two-party consent, windshield mounting laws, etc.). You are solely responsible for complying with all local laws and platform Terms of Service.
- **Driving Safety:** Never interact with phone screens or watch video while driving. OverBolt OS includes an OBD2 **> 5 mph Audio-Only Safety Interlock** enabled by default.
- **Trademark & Non-Affiliation Disclaimer:** OverBolt OS is an independent, non-commercial open-source project and is **not affiliated with, endorsed by, or sponsored by** General Motors / Chevrolet, Toyota, Google / YouTube, OnePlus, Vgate, AAWireless, IIWEY, BlackVue, VIOFO, LILYGO, 1NCE, Mint Mobile, Iternio (ABRP), Meta, X, Bluesky, Reddit, TikTok, or Zepp Health / Amazfit.
- **Tax & Weather Disclaimers:** IRS Schedule C mileage logs and `.xlsx` exports are informational tools, not tax or legal advice. Frost forecasts use [Open-Meteo](https://open-meteo.com/) weather data (**CC BY 4.0**, free for non-commercial use).

---

## Privacy, Security & Dual Licensing

- **Privacy Policy:** 100% local-first Room & DataStore storage with zero developer cloud servers, zero ads, and zero telemetry — read [`PRIVACY_POLICY.md`](PRIVACY_POLICY.md).
- **Security Policy:** Report vulnerabilities privately — read [`SECURITY.md`](SECURITY.md).
- **Contributing & Fork Guide:** Read [`CONTRIBUTING.md`](CONTRIBUTING.md) and [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md).
- **Code License:** **[Apache License, Version 2.0](LICENSE)**.
- **Showcase PDF & Brand Artwork License:** **[CC0 1.0 Universal (Public Domain)](docs/assets/LICENSE-ART-CC0.txt)** (matching [`docs/LICENSE-DOCS-CC0.txt`](docs/LICENSE-DOCS-CC0.txt)).
