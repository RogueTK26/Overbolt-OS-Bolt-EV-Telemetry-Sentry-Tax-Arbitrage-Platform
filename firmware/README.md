# OverBolt OS — LILYGO T-SIM7080G ESP32-S3 Sentry & Remote Climate Bridge

Open-source Arduino/ESP32-S3 firmware enabling zero-subscription Wi-Fi-first (with 1NCE LTE Cat-M1 fallback) remote climate pre-heating and IIWEY N5 dashcam Wi-Fi wake triggers for the **2021 Chevrolet Bolt EV**.

> **Electrical Safety Disclaimer:** Always use properly rated inline fuses when tapping 12V vehicle power and use galvanic isolation (PC817 / LTV-817 optocouplers with 330Ω current-limiting resistors) when bridging spare key-fob or dashcam button pads. Provided **AS-IS** under the Apache 2.0 License.

---

## Hardware Pinout (`LILYGO T-SIM7080G-S3`)

| ESP32-S3 GPIO | Function | Hardware Isolation |
| :--- | :--- | :--- |
| **GPIO 12** | Spare Bolt Key Fob `LOCK` pulse (350 ms) | 330Ω resistor → PC817 optocoupler across `LOCK` pad |
| **GPIO 13** | Spare Bolt Key Fob `REMOTE START` hold (4.2 s) | 330Ω resistor → PC817 optocoupler across `START` pad |
| **GPIO 14** | IIWEY N5 Dashcam Wi-Fi button hold (2.5 s) | 330Ω resistor → PC817 optocoupler across Wi-Fi button |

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
   - Select board **ESP32S3 Dev Module** (PSRAM: `OPI PSRAM`, USB CDC On Boot: `Enabled`).
   - Open `firmware/OverBolt_ESP32S3_SentryBridge.ino` and upload.
3. **Pair with the Android App:**
   - Open **OverBolt OS → Vault → Hardware Endpoints**.
   - Enter the ESP32's local IP (e.g., `http://192.168.1.180`) and paste the exact same `OVERBOLT_API_TOKEN` into **ESP32-S3 Bridge Auth Token**.

---

## REST API Endpoints

| Method | Endpoint | Auth Header Required | Description |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/status` | No | Returns board model, resting `12V` reading, sentry armed state, and Wi-Fi RSSI |
| `POST` | `/api/remote-start` | `X-OverBolt-Token` | Enforces `>= 12.20V` guard, then triggers Bolt `LOCK` → 4.2s `REMOTE START` |
| `POST` | `/api/iiwey-wake` | `X-OverBolt-Token` | Pulses IIWEY N5 Wi-Fi toggle for 2.5 seconds |
| `POST` | `/api/sentry-snapshot` | `X-OverBolt-Token` | Wakes IIWEY N5 Wi-Fi and queues a compressed Sentry snapshot |

> **Security Note:** Keep the ESP32 on a trusted LAN or behind a private VPN/WireGuard tunnel. Never port-forward raw HTTP port 80 directly to the public internet.
