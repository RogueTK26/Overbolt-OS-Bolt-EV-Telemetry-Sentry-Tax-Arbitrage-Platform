# Distribution Guide — GitHub Releases, Google Play & F-Droid

OverBolt OS is structured so you can publish cleanly across **GitHub Releases**, **Google Play Store**, and **F-Droid**.

---

## 1. GitHub Releases (Automatic via GitHub Actions)

- **Continuous Debug Builds:** Every push or pull request to `main`/`master` runs `.github/workflows/android-build.yml`, executes unit/Robolectric tests, checks secret hygiene, and uploads an installable Debug APK artifact.
- **Tagged Releases:** Push a semantic version tag to automatically create a GitHub Release with attached APK (and signed Release APK + AAB when signing secrets are set):
  ```bash
  git tag v1.0.0
  git push origin v1.0.0
  ```

---

## 2. Google Play Store Release Track

### A. Configuring Release Signing in GitHub Secrets
1. Generate an upload keystore locally (keep this file **offline** and **never** commit it):
   ```bash
   keytool -genkey -v -keystore my-upload-key.jks \
     -keyalg RSA -keysize 2048 -validity 10000 -alias upload
   ```
2. Base64-encode the keystore:
   ```bash
   base64 -w 0 my-upload-key.jks
   ```
3. In GitHub → **Settings → Secrets and variables → Actions**, add:
   - `OVERBOLT_KEYSTORE_B64`: The Base64 string from step 2.
   - `OVERBOLT_KEYSTORE_PASSWORD`: Your keystore password.
   - `OVERBOLT_KEY_ALIAS`: Your key alias (e.g., `upload`).
   - `OVERBOLT_KEY_PASSWORD`: Your key password.
4. Push a tag (`v1.0.0`) or manually run **Android Release Build & GitHub Release** to produce a signed `app-release.aab` ready for Google Play Console.

### B. Google Play Data Safety & Policy Checklist
- **Privacy Policy URL:** Point Play Console to the raw/rendered `PRIVACY_POLICY.md` URL in your public GitHub repo.
- **Data Collection:** Declare **No data collected by developer** (all Room SQLite and DataStore records remain strictly on-device; optional user-initiated requests to Open-Meteo or ABRP go directly from the user's device).
- **Permissions Compliance:**
  - Zero broad storage permissions (`READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`) — uses Android Photo Picker & SAF.
  - Zero prohibited system permissions (`SYSTEM_ALERT_WINDOW`, `BIND_ACCESSIBILITY_SERVICE`, `REQUEST_INSTALL_PACKAGES`).
  - `FOREGROUND_SERVICE_CONNECTED_DEVICE` is strictly used for active BLE OBD2 telemetry polling with an ongoing notification.
- **Store Metadata:** Ready-to-use Play-compliant title (11 chars ≤ 30), short description (79 chars ≤ 80), full description, and changelog live under `fastlane/metadata/android/en-US/`.

---

## 3. F-Droid Readiness & Pure-FOSS Build Path

F-Droid requires 100% Free and Open-Source Software (FOSS) with zero closed-source Google binary blobs.

### Already F-Droid Ready in OverBolt OS
- **Open-Source License:** Apache License 2.0 (`LICENSE`).
- **Fastlane Metadata:** Standard `fastlane/metadata/android/en-US/` directory included.
- **Reproducible APK Signing Block:** `dependenciesInfo { includeInApk = false }` is already configured in `app/build.gradle.kts`.
- **Unused Proprietary Location SDK Removed:** `play-services-location` has been removed from active dependencies.

### Single Remaining Proprietary Dependency (Receipt OCR Seam)
The default GitHub/Play build uses Google ML Kit (`com.google.mlkit:text-recognition`) inside `MlKitReceiptAndChargeOcrEngine.kt` for offline receipt screenshot scanning.

To build a **100% pure-FOSS F-Droid APK**:
1. Swap the single binding in `OverBoltViewModel.kt` from `MlKitReceiptAndChargeOcrEngine(application)` to `ManualFallbackReceiptOcrProvider()` (or a FOSS Tesseract4Android implementation of `ReceiptOcrProvider`).
2. Comment out `implementation(libs.mlkit.text.recognition)` and `alias(libs.plugins.google.services)` in `app/build.gradle.kts` (and `MlKitReceiptAndChargeOcrEngine`'s ML Kit imports).
3. Build with `./gradlew :app:assembleRelease` — the resulting APK has zero proprietary Google binaries and passes `fdroid scanner`.
