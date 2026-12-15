# Contributing & Forking Guide — OverBolt OS

Thank you for checking out **OverBolt OS**! This project is currently in **Early Alpha** and open-sourced under the **Apache License 2.0** so anyone can study the code, test features, submit fixes, or **fork and adapt it to their own Android phone, car, dash cam, and watch**.

---

## 1. Default Reference Profile vs. Community & Custom Profiles

The app is built around a **Pluggable Hardware Profile** system (`com.example.overbolt.profiles`):
- **Default (`BOLT_2021_REFERENCE`)**: The original maintainer's exact 2021 Chevrolet Bolt EV + OnePlus 13 (+ optional in-car spare phone) + Vgate BLE + AAWireless TWO+ + IIWEY N5 4-Ch Dash Cam + LILYGO ESP32-S3 + Amazfit Balance 2 setup.
- **Universal (`GENERIC_ANDROID_UNIVERSAL`)**: Works out-of-the-box on virtually **any Android 7.0+ phone and any vehicle** using phone GPS, accelerometer, CameraX, and Bluetooth audio—no OBD2 dongle, external dash cam, or ESP32 required.
- **Custom (`CUSTOM_USER_RIG`)**: Configurable right inside **Vault → Hardware & Vehicle Profile** so tinkerers can mix-and-match their own vehicle name, battery pack size, OBD mode, and Wi-Fi dash cam protocol without even editing code!

### Creating a Dedicated Community / Generalized GitHub Branch
If you want to maintain a generic branch (e.g., `community-generic`) in your own fork:
1. Fork this repository on GitHub and create a new branch: `git checkout -b community-generic`.
2. In `OverBoltPreferences.kt`, change the default `hardwareProfilePreset` from `"BOLT_2021_REFERENCE"` to `"GENERIC_ANDROID_UNIVERSAL"` (and default `dashCamDriverType` to `"PHONE_CAMERAS_ONLY"` or `"GENERIC_HTTP_CUSTOM"`).
3. Add your own dash cam or vehicle adapters using the 1-file recipes below!

---

## 2. How to Plug In a New Dash Cam Brand (1-File Recipe)

All external Wi-Fi dash cam integrations implement `DashCamProvider` in:
`app/src/main/java/com/example/overbolt/profiles/PluggableDashCamAdapter.kt`

OverBolt OS already ships with 4 built-in drivers:
- `NovatekIiweyDashCamProvider` (IIWEY N5, VIOFO, Rexing & Novatek HTTP cameras)
- `BlackVueDashCamProvider` (BlackVue DR750 / DR900 / DR970 `/blackvue_vod.cgi`)
- `GenericHttpDashCamProvider` (Custom URL paths for Raspberry Pi, MotionEye, ESP32-CAM, IP Webcam)
- `PhoneCameraOnlyDashCamProvider` (Uses Android CameraX directly)

**To add a new brand (e.g. Thinkware, Nextbase, Garmin):**
1. Add a new entry to `DashCamDriverType` in `OverBoltHardwareProfile.kt`.
2. Create a class implementing `DashCamProvider` (`probeAndListClips` + `requestLiveSnapshot`) in `PluggableDashCamAdapter.kt`.
3. Map your enum entry inside `DashCamProviderRegistry.resolve(...)`.
4. Your new camera automatically appears in **Vault → Hardware & Vehicle Profile** and works in **Dash Cam Studio**!

---

## 3. How to Adapt Vehicle OBD-II PIDs or Swap OCR for Pure FOSS

- **Vehicle CAN-Bus / OBD-II PIDs:** Edit `app/src/main/java/com/example/overbolt/obd/BoltObdPidDictionary.kt` and `BoltObdBleClient.kt` to add standard SAE J1979 PIDs or another EV's extended CAN PIDs (Hyundai/Kia E-GMP, Nissan Leaf, Tesla CAN bridge, etc.).
- **Pure-FOSS / F-Droid Receipt OCR:** In `OverBoltViewModel.kt`, swap `MlKitReceiptAndChargeOcrEngine(application)` for `ManualFallbackReceiptOcrProvider()` (or a Tesseract OCR implementation of `ReceiptOcrProvider`) to eliminate Google ML Kit completely.
- **Smartwatch Companion Bridge:** The Android app runs a local loopback REST server on `127.0.0.1:8765` (`OverBoltWatchBridgeServer.kt`). Any Wear OS, Garmin Connect IQ, Gadgetbridge, or custom Zepp OS watch app can talk to the exact same JSON endpoints!

---

## 4. Local Development Setup

```bash
# 1. Decode the included development debug keystore (never commit modified keystores!)
base64 --decode debug.keystore.base64 > debug.keystore

# 2. Build the Debug APK
./gradlew :app:assembleDebug
```

If working on ESP32-S3 firmware, copy `firmware/secrets.h.example` to `firmware/secrets.h` (gitignored) before adding your local Wi-Fi credentials or API token.

---

## 5. Coding, Commenting & Security Standards

- **Beginner-Friendly Comments:** Every major module starts with a plain-English `BEGINNER EXPLANATION:` block explaining *why* the code is structured that way so newcomers to Kotlin, Compose, CameraX, or OBD2 can learn and remix safely. Please keep that spirit alive in PRs!
- **Zero Secrets in Git:** Never commit `.env`, `firmware/secrets.h`, `*.jks`, `*.keystore`, Telegram/Discord tokens, social OAuth tokens, or personal emails/SSIDs.
- **Least-Privilege Android Permissions:** Never introduce broad storage permissions (`READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`), `SYSTEM_ALERT_WINDOW`, or `BIND_ACCESSIBILITY_SERVICE`. Use Android Photo Picker, Storage Access Framework, and explicit runtime permission launchers (`CAMERA`, `RECORD_AUDIO`, `ACCESS_FINE_LOCATION`, `BLUETOOTH_CONNECT`).
- **Material 3 & Accessibility:** Keep `48.dp` minimum touch targets, semantic `contentDescription` labels, and `Modifier.testTag(...)` on primary interactive buttons.

---

## 6. Licensing of Contributions

By submitting a pull request to OverBolt OS, you agree that your contributions will be licensed under the **Apache License, Version 2.0** (see [`LICENSE`](LICENSE)).
