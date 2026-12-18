# OverBolt OS — LILYGO T-SIM7670G-S3-Standard (H802) Sentry & Zero-Power Fob Bridge

Open-source Arduino/ESP32-S3 firmware enabling zero-subscription Wi-Fi-first (with 1NCE LTE Cat-1 fallback via SIM7670G) remote climate pre-heating, zero-power spare key-fob isolation, Lost-Key Loaner Mode, 2-Cycle Blizzard Defrost, and IIWEY N5 dashcam Wi-Fi wake triggers for the **2021 Chevrolet Bolt EV**.

> **Electrical Safety Disclaimer:** Always use properly rated inline fuses when tapping 12V vehicle power, remove all 4 ground jumpers on the HY-M154 PC817 board, bypass any 3.0 kΩ series output resistor on `CH1` (Fob Power), and drive the spare fob's +3.3V rail directly via `GPIO 15` so the 315MHz RF transmitter never browns out. Provided **AS-IS** under the Apache 2.0 License.

---

## Hardware Pinout (`LILYGO T-SIM7670G-S3-Standard / H802, N16R2 QSPI`)

| ESP32-S3 GPIO | Function | Hardware Isolation / Notes |
| :--- | :--- | :--- |
| **GPIO 4, 5, 6, 7, 8, 42, 46** | **RESERVED** Internal SIM7670G LTE Cat-1 + Power | `TX=4`, `RX=5`, `RI=6`, `DTR=7`, `BAT_ADC=8`, `TPS63020_PS=42` (`HIGH`!), `PWRKEY=46` (`>= 1000ms` pulse) — **never reuse!** |
| **GPIO 15** | Spare Bolt Key Fob `+3.3V` Power Rail (`CH1`) | Direct RF-safe power feed to HYQ4AA `(+)`, defaults `0.0V LOW` with `4.5s` watchdog cap (`25s` loaner window) |
| **GPIO 16** | Spare Bolt Key Fob `LOCK` (`CH2`) | HY-M154 IN2 → PC817 optocoupler across `LOCK` pad |
| **GPIO 35** | Spare Bolt Key Fob `REMOTE START` (`CH3`) | HY-M154 IN3 → PC817 optocoupler across `START` pad (free on QSPI N16R2 without camera) |
| **GPIO 36** | Spare Bolt Key Fob `UNLOCK` (`CH4`) | HY-M154 IN4 → PC817 optocoupler across `UNLOCK` pad (free on QSPI N16R2 without camera) |
| **GPIO 38** | IIWEY N5 Dashcam Wi-Fi button hold (`2.5 s`) | PC817 optocoupler across IIWEY N5 Wi-Fi button (alt non-strapping camera pins: `21, 37, 39, 40, 47`) |

*(Uncomment `#define OVERBOLT_BOARD_LEGACY_NONSTANDARD` in `OverBolt_ESP32S3_SentryBridge.ino` only if compiling for legacy non-H802 / AXP2101 boards.)*

---

## Setup & Flashing Steps

1. **Create Your Untracked Secrets File:**
   ```bash
   cp firmware/secrets.h.example firmware/secrets.h
   ```
   Edit `firmware/secrets.h` (which is gitignored) and fill in:
   - `HOME_WIFI_SSID` / `HOME_WIFI_PASS` (and optional `WORK_WIFI_SSID` / `WORK_WIFI_PASS`)
   - `OVERBOLT_API_TOKEN` — generate a random 24+ character secret (e.g., `openssl rand -hex 24`).
2. **Flash via Arduino IDE (or PlatformIO):**
   - Select board **ESP32S3 Dev Module** (`Flash Mode: QIO 80MHz`, `PSRAM: QSPI PSRAM` for N16R2 H802, `USB CDC On Boot: Enabled`).
   - Open `firmware/OverBolt_ESP32S3_SentryBridge.ino` and upload.
3. **Pair with the Android App:**
   - Open **OverBolt OS → Vault → Hardware Endpoints**.
   - Enter the ESP32's local IP (e.g., `http://192.168.1.180`) and paste the exact same `OVERBOLT_API_TOKEN` into **ESP32-S3 Bridge Auth Token**.

---

## REST API Endpoints

| Method | Endpoint | Auth Header Required | Description |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/status` | No | Returns H802 board/PMU status, `12V` reading, fob rail voltage (`0.0V`/`3.3V`), sentry & Wi-Fi RSSI |
| `POST` | `/api/remote-start` | `X-OverBolt-Token` | Pulses `CH1` 3.3V → `LOCK` → `3.5s` `START` → cuts to `0.0V` strictly inside `4.5s` watchdog |
| `POST` | `/api/blizzard-cycle` | `X-OverBolt-Token` | Triggers Cycle 1 pre-heat immediately + schedules Cycle 2 (`20m` defrost) `19 min` later |
| `POST` | `/api/lock` / `/api/unlock` | `X-OverBolt-Token` | Single-shot Lock or Unlock pulse, then cuts fob rail to `0.0V` |
| `POST` | `/api/loaner-unlock` | `X-OverBolt-Token` | Unlocks doors + leaves spare fob energized for `25s` Lost-Key Loaner window, then cuts `0.0V` |
| `POST` | `/api/hard-lockout` | `X-OverBolt-Token` | Latches `fobHardLockout = true` and keeps fob at `0.0V` during Sentry alarm |
| `POST` | `/api/iiwey-wake` | `X-OverBolt-Token` | Pulses IIWEY N5 Wi-Fi toggle (`GPIO 38`) for `2.5s` |
| `POST` | `/api/sentry-snapshot` | `X-OverBolt-Token` | Wakes IIWEY N5 Wi-Fi and queues a compressed Sentry snapshot |

> **Security Note:** Keep the ESP32 on a trusted LAN or behind a private VPN/WireGuard tunnel. Never port-forward raw HTTP port 80 directly to the public internet.
