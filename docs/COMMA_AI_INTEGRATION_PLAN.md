# OverBolt OS + Latest-Gen comma.ai (`comma four` / `openpilot`) Integration Architecture & Feature Plan

> **Status:** Future Architecture Blueprint (Planning Document — No Code Implemented Yet)  
> **License:** CC0 1.0 Universal (Public Domain) — Zero PII / Zero Developer Cloud  
> **Target Vehicle:** 2021 Chevrolet Bolt EV Premier (Driver Confidence II LKAS + Pedal Interceptor for longitudinal/regen control) — plus pluggable support for 2022–2023 Bolt EV/EUV (native CAN-FD/ACC) and any openpilot-supported vehicle.  
> **Target Comma Hardware:** **comma four** (Snapdragon 845 MAX, 1.9" 300 PPI OLED, 128 GB storage, Dual 360° + Narrow Telephoto + IR Night-Vision Cabin Driver-Monitoring Camera, 3D IMU, High-Precision GPS, Mic, Native CAN FD, Wi-Fi + LTE, **AGNOS** + **openpilot 1.0+**) + **GM Car Harness** + optional **comma power** OBD-II cable.

---

## 1. Why Integrate `comma four` into OverBolt OS?

OverBolt OS is already the **nervous system and financial/telemetry brain** of the 2021 Chevrolet Bolt EV (multi-ECU 11-bit CAN polling, FIFO electron pool, 6-Tab IRS `.xlsx` ledger, MRE 902(14) certified exports, Adaptive Sentry, Biometric Traffic Stop Shield, Passenger Care AAC, LILYGO ESP32-S3 H802 zero-power key-fob bridge, and Amazfit Balance 2 watch haptics).

Integrating a **comma four** adds **three missing physical senses and an onboard AI co-pilot** that a smartphone and OBD-II dongle alone can never achieve:
1. **360° + Long-Range Road Vision + Interior IR Night-Vision Cabin Monitoring** (replacing battery-draining windshield phone cameras and covering blind-spot/interior Sentry angles cleanly).
2. **Real-Time High-Speed Raw CAN / CAN-FD Frame Bus Access** (`100 Hz+` vs `1.2s` ELM327 request-response polling over Vgate Bluetooth), plus direct steering torque (`LKAS`) and **Pedal Interceptor** regenerative acceleration/braking telemetry.
3. **Always-On AGNOS Linux Robotics Compute Node (`128 GB` local ring buffer)** running right at the top of the windshield behind the rearview mirror.

Crucially, because **OverBolt OS mandates 100% local-first / zero-developer-cloud**, all communication between the `comma four` and OverBolt OS runs **strictly peer-to-peer on the car's local Wi-Fi / hotspot LAN** (OnePlus 13 / In-Car OnePlus 9 Pro hotspot or USB-C RNDIS Ethernet, using a local read-only **OverBolt AGNOS Sidecar Daemon** speaking REST + WebSocket/JSON or Cereal frames—never routing telemetry through third-party cloud servers unless the user explicitly enables Comma Connect).

---

## 2. 2021 Chevrolet Bolt EV Physical & Network Topology

Unlike the 2022–2023 Bolt EV/EUV (which have factory Adaptive Cruise Control and connect directly via the standard GM harness), a **2021 Bolt EV Premier** (1st-gen platform, 2017–2021) has factory Lane Keep Assist (`Driver Confidence II`) **without factory ACC**:

| Component | Role in Integrated Rig | Critical Compatibility / Wiring Note |
| :--- | :--- | :--- |
| **comma four** | End-to-end neural driving, 360°/narrow/IR cameras, IMU/GPS, CAN FD, AGNOS sidecar (`:8780` local REST/WS) | Mounts behind rearview mirror; zero thermal throttling via MAX cooling. |
| **GM Car Harness + Harness Box** | Taps factory ADAS forward camera bus behind mirror | Verify exact 2021 Bolt EV Driver Confidence II harness pinout before ordering. |
| **Pedal Interceptor** (e.g., BearTech Workshop) + **RJ45 Cable** | Intercepts accelerator pedal sensor so openpilot commands acceleration & **One-Pedal Regen Braking** down to `0 mph` | Required on 2017–2021 Bolt EV because factory ACC radar/ECU is absent. |
| **Community Fork** (`StarPilot` / `FrogPilot` Bolt build) | Lateral LKAS + longitudinal pedal-interceptor tuning | Stock mainline openpilot lacks 2017–2021 Bolt longitudinal support. |
| **comma power** (OBD-II Y-Split or Smart Relay) | Keeps `comma four` online briefly offroad for local Wi-Fi log sync to OverBolt OS | **MUST obey OverBolt 12V AGM Guard:** auto-hibernate comma offroad if Bolt Pin 16 drops `< 12.45V` (well above the `11.85V` ESP32 rescue threshold). |
| **Vgate iCar Pro 2S (Optional Redundancy)** | Diagnostic Mode 22 queries (`96-cell scan`, `2245F9 Ah`, `TPMS`) | Can plug into an OBD-II Y-splitter *or* OverBolt can read passive BECM/HPCM2 frames directly via `comma` Panda CAN relay (zero OBD dongle collision!). |

> **Golden Bus Rule:** Never let two devices (Vgate ELM327 *and* Comma Panda) flood the diagnostic `7E4/7E1` Mode 22 request IDs simultaneously. Either use passive CAN sniffing via Panda (`read-only`) while Vgate handles Mode 22 scans, OR route Mode 22 diagnostics exclusively through an arbitrated OverBolt Panda Bridge.

---

## 3. Most Practical High-Value Features

1. **Zero-Dongle 100 Hz Passive Telemetry Stream (Instant Coasting & Regen Precision):**
   - Replace `~1.2s` Bluetooth ELM327 polling lag with `50–100 Hz` real-time wheel speeds, steering angle, HV voltage/current, hydraulic brake pressure, and pedal-interceptor regen commands streamed over local WebSocket from the `comma four` Panda to OverBolt's Cockpit.
2. **Dual-Layer End-to-End Dash & Evidence Video Vault (360° + Narrow + Cabin IR):**
   - Automatically pull lossless 60-second `comma four` segments (`qcamera.ts`, `fcamera.hevc`, `ecamera.hevc` 360° wide, and `dcamera.hevc` IR night-vision cabin) straight into OverBolt's `DashCamClipEntity` over `5 GHz` Wi-Fi—completing blind-spot and interior evidence alongside the IIWEY N5 4-channel dash cam.
3. **One-Tap Comma Route ↔ IRS Schedule C Trip & MRE 902(14) Forensic Pairing:**
   - Every drive segment recorded by openpilot has millimeter-grade high-precision GPS, exact drive start/stop timestamps, and cryptographic route hashes. OverBolt auto-imports exact road geometry into `TripEntity` + `RoutePointEntity` (eliminating GPS urban-canyon jitter and cutting Google Roads API dependency to zero).
4. **Engaged vs. Manual Driving Efficiency & Friction-Brake Audit:**
   - Log the exact percentage of miles driven with `openpilot` engaged vs. manual foot control, comparing `mi/kWh`, coasting sweet-spot adherence, and hydraulic brake kPa waste (`StarPilot` smooth regen vs. human driver) inside the Trips & Health tabs.
5. **12V AGM Smart Offroad Power Coordination (Comma ↔ OverBolt ↔ ESP32-S3):**
   - OverBolt acts as the 12V arbiter: if parked with `comma power` enabled and the Bolt's 12V AGM voltage falls toward `12.45V`, OverBolt commands the `comma four` AGNOS sidecar to flush logs to the in-car phone and enter deep shutdown (`0 mA`), leaving `11.85V` emergency headroom strictly for the ESP32-S3 DC-DC climate rescue trigger.
6. **Direct AGNOS Diagnostics, Lockout & Fork Sync Manager in Vault Tab:**
   - Manage `comma four` Wi-Fi pairing, view CPU/NPU temperature, free GB of the `128 GB` ring buffer, toggle fork driving personalities (Eco/Chill/Normal), and pull `rlog` diagnostics straight from OverBolt OS without opening SSH terminals on a laptop.

---

## 4. Creative & Unconventional Features ("Cool Ideas Most Folks Wouldn't Think Of")

1. **Automated "Friction-Brake vs. Regen" Coaching Replay Clips:**
   - Whenever you mash the hydraulic brake pedal hard enough to waste >`250 kPa` (or take an intersection too hot for 1-pedal regen), OverBolt flags that 15-second `comma four` front + wide clip and calculates the exact **kWh and cents wasted vs. what openpilot's smooth coast-down curve would have captured**.
2. **Real-Time Pothole Computer-Vision + Z-Axis IMU Ground-Truth Crowd Map (Local):**
   - Pair OverBolt's `200 Hz` Z-axis phone pothole detector (`>= 2.2G / 3.5G`) with `comma four`'s synchronized `fcamera`/`ecamera` road frame + high-precision GPS. Next time you approach that exact stretch of Michigan road, OverBolt gives a gentle **"Severe pothole 250 ft ahead — reduce speed"** voice/watch alert *and* attaches timestamped photo proof if you ever file a municipal tire/wheel damage claim.
3. **IR Night-Vision Interior Passenger Check & Medical/Sensory Fatigue Alert:**
   - Using `comma four`'s interior **infrared driver/cabin camera** (zero privacy leak—100% on-device inference), detect driver drowsiness/microsleep or passenger distress in pitch darkness and escalate gently via Amazfit Balance 2 wrist vibration, cabin climate adjustment, or Sensory-Safe calming cues.
4. **Live Charger Stall & Snow/ICE-Spot Visual Scouting:**
   - As you roll into a public ChargePoint/DCFC lot, the `comma four` narrow telephoto camera sees whether stalls are iced/snowed-in or occupied by a non-EV vehicle *before* you commit to pulling in, saving local thumbnails into `ChargerStationEntity` notes for future winter routing.
5. **Windshield Frost Optical Verification Loop (Open-Meteo + Actual Camera Proof):**
   - OverBolt's Frost Predictor currently estimates ice from Open-Meteo dew-point math. With `comma four` mounted on the glass, OverBolt grabs a 1-frame snapshot when the car wakes during `ESP32 Pre-Heat`, verifies visually whether the windshield wiper/camera zone is still frosted over, and automatically triggers a **second 20-minute ESP32 Blizzard Defrost cycle** only if ice remains!
6. **Zero-Touch Pedal-Interceptor Calibration & Drag/Aero Health Fingerprinting:**
   - Because `comma four` tracks exact longitudinal pitch (IMU grade), throttle torque, and coast-down deceleration curves across thousands of miles, OverBolt can detect subtle tire pressure drag, sticking brake calipers, roof-rack/winter-tire aero penalties, and HV pack sag under full acceleration automatically.

---

## 5. High-Impact Edge-Case Ideas & Fail-Safes

1. **Dual-Master OBD-II Arbitration Lock (Preventing CAN Bus Collisions):**
   - *Edge Case:* If `Vgate iCar Pro 2S` is running an 8-second `96-Cell BECM Scan (7E4)` at the exact instant `openpilot` or `comma power` queries CAN IDs, ISO-TP multi-frame `7EC` responses can collide or trigger a dashboard `Service Stabilitrak` warning.
   - *Fix:* OverBolt enters **`COMMA_BUS_ACTIVE` mode** whenever the `comma four` Wi-Fi bridge is reachable: OverBolt yields active CAN polling to Comma Panda passive frames while driving and schedules heavy `7E4` 96-cell scans ONLY when **shifted into Park (`P`)** or bridged through a single mutex queue.
2. **Traffic Stop Shield + IR Interior Witness + 360° Exterior Auto-Lockdown:**
   - *Edge Case:* A police traffic stop happens at night when your phone camera cannot see through tinted rear glass or glare around the officer's flashlight.
   - *Fix:* Triggering **Biometric Traffic Stop Shield** (from phone, NavRail, or Amazfit Balance 2) simultaneously sends a local `POST :8780/preserve-incident` call to `comma four`, **hardware-pinning the last 5 minutes + ongoing forward, 360° wide, telephoto, cabin IR night-vision, and internal microphone recordings** in protected non-overwriting storage so the ring buffer can never delete them.
3. **Pedal Interceptor / Watchdog Asymmetric Failure Detection:**
   - *Edge Case:* In a 2021 Bolt EV running a community Pedal Interceptor, if the interceptor harness loosens or throws a pedal plausibility fault (`DTC P2138` / regen drop), the driver needs immediate plain-English recovery advice.
   - *Fix:* OverBolt's Health & Voice Coach monitors Comma Panda's `gasInterceptorDetected` / fault state alongside `HPCM2` / `OBD DTC` codes and immediately announces `"Pedal interceptor disengaged — foot control active, pull over safely to inspect RJ45 connector"` while auto-logging the fault snapshot + CAN freeze-frame to the Vault.
4. **Garage / Underground Structure Dead-Reckoning & Midnight Boundary Split:**
   - *Edge Case:* Parking underground loses GPS for IRS start/end geofences and crosses midnight during a long delivery shift.
   - *Fix:* Fuse `comma four`'s 3D accelerometer/gyroscope + wheel-speed odometry for sub-meter indoor dead reckoning back to the garage entrance, and cleanly split multi-day openpilot segments across `00:00` boundaries for audit-proof Tax & FLSA logs.

---

## 6. How `comma four` Upgrades Every Existing OverBolt OS Feature

| Existing OverBolt OS Module | Current Capability (Today) | Upgraded Capability with `comma four` Integration |
| :--- | :--- | :--- |
| **Tab 1: Live EV Cockpit** | `1.2s` Vgate 2S SPP/BLE polling, Coasting Sweet-Spot bar, Virtual TPMS, 200Hz phone pothole, Gig Screener | **`100 Hz` Panda telemetry stream** (`0` BT lag); live `openpilot` Engaged/Disengaged pill & lead-vehicle distance; vision-verified pothole + hydraulic-brake coaching |
| **Tab 2: IRS Trips & Tax Ledger** | GPS/OBD trip logging, Bluetooth + Geofence auto-trip, 6-Tab `.xlsx`, `RoutePointEntity` | **Exact Comma route import** (meter-accurate path, zero urban canyon drift), "Miles Assisted vs. Manual" IRS metadata column, automatic dash-clip thumbnails per trip |
| **Tab 3: Charging & Frost Coach** | FIFO 65 kWh pool, DCFC `55%/68%` cliffs, Open-Meteo frost prediction, `ESP32 Pre-Heat` | **Optical windshield frost confirmation** via forward cam during ESP32 pre-heat; automatic lot/charger occupancy notes captured by narrow cam |
| **Tab 4: Battery Health & Mechanics** | On-demand 96-cell scan (`7E4`), auto-advancing 23k baseline, GM DTC decoder | **Coast-down & full-throttle voltage-sag health index** correlating Pedal Interceptor torque with real-time HV pack drop + scheduled Park-only `7E4` scans |
| **Tab 5A: Dash Cam Studio** | IIWEY N5 4-Ch Wi-Fi (`192.168.1.254`) + pluggable drivers | **Dual-NVR sync:** treat `comma four` (`360° + Narrow + Cabin IR`) as a first-class `DashCamDriverType.COMMA_AGNOS_HTTP` driver alongside IIWEY N5 |
| **Tab 5B: Car Theater (10.2" AA)** | Cast YouTube / Chrome Custom Tabs onto 10.2" dash + `> 5 mph` interlock | Display live `comma four` 360° parking assist / blind-spot camera feed onto the Bolt's 10.2" dash screen when parking (`< 5 mph` or Reverse `R`)! |
| **Tab 5C: Adaptive Sentry Mode** | Phone CameraX + shock/GPS/OBD triggers, `42°C` thermal guard, 1NCE/Mint cellular | **Ultra-durable windshield optical Sentry:** `comma four` (`MAX` heatsink + wide 360° + IR night-vision) handles hot-car/night perimeter watch while spare phones stay cool/asleep |
| **Tab 5D: Passenger Care & AAC** | Guest audio handoff, Sensory `FIRST -> THEN`, 6x `56dp` TTS AAC tiles, BLE Guardian Tag | **IR Cabin Comfort & Rear-Seat Monitor:** Glanceable IR check of sleeping passengers/pets in the dark without turning on blinding dome lights |
| **Tab 5E: Biometric Traffic Stop** | 5-min phone CameraX buffer + IIWEY wake + QR legal screen + social webhooks | **4-Camera Synched Stop Archive:** Pin `comma` 360°, front narrow, cabin IR night-vision, and mic audio instantaneously alongside phone + IIWEY evidence |
| **Tab 6: Vault & MRE 902(14) PDF** | 6-tab `.xlsx`, `.overbolt.json` dry-run v2.0.0, MRE 902(14) SHA-256 PDF | Certify & hash **openpilot driving logs + multi-angle video keyframes** into MRE 902(14) PDF packages (for accident defense or municipal pothole claims) |
| **Amazfit Balance 2 Watch** | `127.0.0.1:8765` telemetry, DCFC haptics, trip tags, FLSA Timewarp | Add **Steering/Engagement Takeover & Lead-Car Departure** subtle wrist taps + 1-tap `Pin Comma Incident Clip` directly from wrist |

---

## 7. Phased Implementation Plan & Modular Android Code Seams

### Phase 1 — Read-Only Local Wi-Fi Bridge (Zero Risk to Vehicle Control)
1. **AGNOS Sidecar (`comma` device, user-space Python/FastAPI on port `8780`):** Subscribes read-only to local `cereal` (`carState`, `controlsState`, `longitudinalPlan`, `gpsLocationExternal`, `deviceState`, `driverMonitoringState`) and serves JSON/WebSocket + `/DCIM`-style clip download endpoints exclusively on local LAN (`X-OverBolt-Comma-Token`).
2. **Android Driver (`DashCamDriverType.COMMA_AGNOS_HTTP`):** Register inside `PluggableDashCamAdapter.kt` so Dash Cam Studio downloads `fcamera`/`ecamera`/`dcamera` clips identically to IIWEY N5.
3. **Comma State Client (`CommaAgnosBridgeClient.kt`):** New client feeding `CommaTelemetryState` into `OverBoltViewModel` (Cockpit openpilot badge, engaged miles counter, and 12V arbitration lock).

### Phase 2 — Incident Preservation, Pothole Vision & 12V Power Arbitration
1. **Traffic Stop & Sentry Incident Pinning:** Wire `SecurityCoordinator` to invoke `POST http://<comma-ip>:8780/preserve-incident` on Traffic Stop trigger or `>= 2.2G` pothole impact.
2. **Room `v4 -> v5` Migration (Strict Lossless Mandate):** Add `commaEngagedMiles`, `commaRouteId`, and `commaBranchName` columns to `TripEntity` via explicit `MIGRATION_4_5` (`ALTER TABLE trips ADD COLUMN ...`) — **never** `fallbackToDestructiveMigration()`.
3. **OBD-II Arbitration & 12V Coordination:** Suspend Vgate polling collisions when `COMMA_BUS_ACTIVE`, and coordinate `comma power` shutdown `< 12.45V` via `BoltObdBleClient` + `Esp32SentryClient`.

### Phase 3 — Watch Haptics, Frost Verification & Pedal Interceptor Health
1. **Frost Pre-Heat Vision Loop:** Query a single snapshot from `comma four` 10 minutes into an `ESP32 Pre-Heat` cycle to verify windshield clarity.
2. **Pedal Interceptor Telemetry Card:** Surface regen brake request vs. physical pedal angle in Cockpit & Battery Health, with instant DTC P2138 / harness alert guidance.
