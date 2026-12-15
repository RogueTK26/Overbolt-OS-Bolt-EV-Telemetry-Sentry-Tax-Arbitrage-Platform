# Privacy Policy — OverBolt OS

**Effective Date:** December 12, 2026

**OverBolt OS** is an open-source, local-first Android application for Chevrolet Bolt EV telemetry, trip efficiency tracking, battery health logging, dashcam management, and in-car entertainment.

## 1. Data Stored Locally on Your Device

All personal driving, charging, battery health, odometer, and configuration records are stored **exclusively on your Android device** inside a private Room SQLite database and Jetpack DataStore preferences:

- Trip efficiency logs, mileage, and optional business/personal classifications.
- Charging session history, utility Time-of-Use (TOU) rates, and FIFO energy pool calculations.
- 96-cell battery health snapshots and diagnostic trouble code (DTC) logs.
- Optional user-entered settings (ABRP user token, local ESP32-S3 IP/token, local IIWEY N5 dashcam IP, diagnostic recipient email).

**OverBolt OS operates zero developer-run servers, collects zero analytics, includes zero advertising SDKs, and never sells or shares your personal data.**

## 2. Optional External Network Connections

OverBolt OS only transmits data off your device when you explicitly trigger or enable an integration:

- **Open-Meteo Weather API (`api.open-meteo.com`):** When you refresh the Windshield Frost Predictor, your chosen latitude/longitude is sent to Open-Meteo to retrieve local temperature, humidity, dew point, cloud cover, and wind speed.
- **A Better Routeplanner (`api.iternio.com`):** Only if you manually enter your personal ABRP Generic OBD Token and trigger/enable telemetry push, live EV telemetry (SoC, power, speed, pack temperature, charging state) is sent to your ABRP account.
- **Local Hardware Bridges:** Requests to your local IIWEY N5 dashcam (`192.168.1.254` by default) or your personal ESP32-S3 Sentry Bridge (`192.168.1.180` by default) stay on your local network unless you configure your own tunnel.
- **Car Display Theater (`WebView`):** Loading third-party websites such as YouTube or Google Maps connects directly from your device to those third-party services under their respective privacy policies.

## 3. Android Permissions Explained

- **Bluetooth (`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`):** Used solely to scan for and communicate with your Vgate iCar Pro 2S BLE OBD2 adapter.
- **Location (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`):** Used for BLE discovery on older Android versions, local weather frost forecasts, optional trip location context, and Google Maps split-screen centering. OverBolt OS never sells or uploads your location history to developer servers.
- **Notifications & Foreground Service (`POST_NOTIFICATIONS`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`):** Keeps the active OBD2 Bluetooth telemetry session alive reliably while driving and displays an ongoing notification.
- **Zero Broad Storage Permissions:** OverBolt OS does **not** request `READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, or `READ_MEDIA_VIDEO`. Receipt OCR screenshots and local MP4 videos are selected using Android's zero-permission **Photo Picker** and **Storage Access Framework (SAF)**, giving the app access only to the exact files you choose.

## 4. Data Export & Deletion

- You can export your full database at any time from the **Vault** tab as a 4-tab `.xlsx` workbook or `.json` backup (including directly to your own Google Drive via Android's system save picker).
- You can permanently delete all locally stored data at any time by clearing the app's storage in Android Settings or uninstalling OverBolt OS.

## 5. Contact

Questions or privacy inquiries can be submitted via the OverBolt OS GitHub repository.
