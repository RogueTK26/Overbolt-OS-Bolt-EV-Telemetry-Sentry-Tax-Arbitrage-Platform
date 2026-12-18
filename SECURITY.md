# Security Policy

## Reporting a Vulnerability

If you discover a security issue in **OverBolt OS** (including the Android app, ESP32-S3 Sentry Bridge firmware, or Amazfit watch companion), please **do not** open a public GitHub Issue.

Instead, report it privately using **GitHub Security Advisories** ("Report a vulnerability" under the repository's **Security** tab). Please include:

- A clear description of the issue and affected component (Android app, ESP32-S3 firmware, or Watch app).
- Steps to reproduce or proof-of-concept details.
- Potential impact (for example, unauthorized LAN triggering of ESP32 GPIO outputs or local credential exposure).

We aim to acknowledge reports within 5 business days and coordinate a fix before public disclosure.

---

## Security & Secret Hygiene Rules

1. **No Secrets or Keystores in Git History:**
   - Never commit `.env`, `firmware/secrets.h`, `*.jks`, `*.keystore`, `*.b64`, `overbolt_master_seed*.json`, `*.overbolt.json`, ABRP API tokens, Wi-Fi passwords, or personal email addresses.
   - Signing keystores must live exclusively in encrypted **GitHub Actions Secrets** (`OVERBOLT_KEYSTORE_B64`, `OVERBOLT_KEYSTORE_PASSWORD`, `OVERBOLT_KEY_ALIAS`, `OVERBOLT_KEY_PASSWORD`).
2. **ESP32-S3 Bridge Authentication:**
   - All state-changing ESP32-S3 endpoints (`/api/remote-start`, `/api/iiwey-wake`, `/api/sentry-snapshot`) require a matching `X-OverBolt-Token` HTTP header configured in `firmware/secrets.h` and entered in OverBolt OS's Vault settings.
   - Always set a strong, random token (at least 24 characters) before connecting your ESP32-S3 to any Wi-Fi network, and never expose the ESP32's HTTP port directly to the public internet without a VPN or TLS reverse proxy.
3. **Automotive & Electrical Safety:**
   - The ESP32-S3 firmware enforces a `12.20V` auxiliary battery cutoff before triggering remote climate start.
   - OBD2 CAN-bus reads are designed to be read-only except for the explicit, user-confirmed Mode `04` DTC clear button.
   - Never modify key-fob or 12V wiring without proper fusing and galvanic isolation (optocouplers).
