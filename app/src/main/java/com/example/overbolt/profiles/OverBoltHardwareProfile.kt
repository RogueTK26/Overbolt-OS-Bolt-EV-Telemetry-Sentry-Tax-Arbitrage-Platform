package com.example.overbolt.profiles

import com.example.overbolt.data.prefs.OverBoltSettings

/**
 * =========================================================================================
 * OVERBOLT OS — PLUGGABLE HARDWARE & VEHICLE PROFILE SYSTEM (OPEN-SOURCE FORK READY)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * OverBolt OS was originally built around one specific owner's hardware stack:
 *   - Vehicle:   2021 Chevrolet Bolt EV (66 kWh pack, 11-bit High-Speed CAN ATSP6 @ 500 kbps)
 *   - OBD2:      Vgate iCar Pro 2S / vLinker MC+ Bluetooth LE adapter
 *   - Dash Cam:  IIWEY N5 4-Channel 5GHz Wi-Fi (Novatek HTTP protocol at 192.168.1.254)
 *   - Relay:     LILYGO T-SIM7670G-S3-Standard + Molicel P30B + 4-Ch PC817 Optocoupler
 *   - Watch:     Amazfit Balance 2 (Zepp OS local loopback bridge)
 *
 * Because anyone who forks this open-source project may own a different Android phone,
 * a different car (EV, hybrid, or gas), or a completely different dash cam (VIOFO, BlackVue,
 * Thinkware, DIY ESP32-CAM, or phone-camera-only), this file cleanly separates HARDWARE
 * CONFIGURATION from the rest of the app!
 *
 * HOW IT WORKS:
 *   1. `BOLT_2021_REFERENCE` is the DEFAULT profile out of the box (preserving the original
 *      hardware setup 100% unchanged).
 *   2. `GENERIC_ANDROID_UNIVERSAL` works on virtually ANY Android 7.0+ phone and ANY car
 *      using standard phone sensors (GPS, accelerometer, CameraX, Bluetooth audio) plus
 *      optional standard OBD-II or custom HTTP dash cams.
 *   3. `CUSTOM_USER_RIG` lets any driver or tinkerer mix-and-match their own vehicle name,
 *      battery size, dash cam protocol, HTTP endpoints, and optional watch/relay accessories
 *      right from the Vault settings screen—no recompiling required!
 */
enum class HardwareProfilePreset(
    val id: String,
    val title: String,
    val shortLabel: String,
    val description: String
) {
    BOLT_2021_REFERENCE(
        id = "BOLT_2021_REFERENCE",
        title = "2021 Bolt EV Reference Rig (Default)",
        shortLabel = "2021 Bolt EV",
        description = "Original full stack: 2021 Chevy Bolt EV (66 kWh), Vgate BLE 11-bit CAN (ATSP6, 500 kbps), IIWEY N5 4-Ch Wi-Fi cam, LILYGO T-SIM7670G-S3 relay, and Amazfit Balance 2 watch."
    ),
    GENERIC_ANDROID_UNIVERSAL(
        id = "GENERIC_ANDROID_UNIVERSAL",
        title = "Universal Android & Any Car",
        shortLabel = "Generic Car",
        description = "Works on any Android phone & any vehicle using phone GPS + CameraX Sentry/Traffic Stop + optional standard OBD-II or custom Wi-Fi dash cam."
    ),
    CUSTOM_USER_RIG(
        id = "CUSTOM_USER_RIG",
        title = "Custom Hardware Profile (Tinkerer)",
        shortLabel = "Custom Rig",
        description = "Mix and match your own vehicle label, battery capacity, dash cam driver (Novatek/IIWEY, BlackVue, Generic HTTP, or Phone-Only), and OBD mode."
    );

    companion object {
        fun fromId(id: String): HardwareProfilePreset {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: BOLT_2021_REFERENCE
        }
    }
}

/**
 * Supported external dash cam protocol drivers.
 *
 * BEGINNER EXPLANATION:
 * Want to add support for a brand not listed here (e.g., Thinkware, Garmin, Nextbase, or RTSP)?
 * Simply add an enum entry here and register a matching `DashCamProvider` class inside
 * `PluggableDashCamAdapter.kt` — the rest of OverBolt OS automatically discovers it!
 */
enum class DashCamDriverType(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val helperHint: String
) {
    NOVATEK_IIWEY_HTTP(
        id = "NOVATEK_IIWEY_HTTP",
        displayName = "IIWEY N5 / Novatek / VIOFO (HTTP)",
        defaultBaseUrl = "http://192.168.1.254",
        helperHint = "Uses standard Novatek XML commands (/?custom=1&cmd=3015 & cmd=1001). Works with IIWEY N5, VIOFO, Rexing & many Novatek Wi-Fi cams."
    ),
    BLACKVUE_HTTP(
        id = "BLACKVUE_HTTP",
        displayName = "BlackVue Cloud / Wi-Fi (HTTP)",
        defaultBaseUrl = "http://10.99.77.1",
        helperHint = "Reads clip indexes from /blackvue_vod.cgi (standard on BlackVue DR750 / DR900 / DR970 Wi-Fi hotspots)."
    ),
    GENERIC_HTTP_CUSTOM(
        id = "GENERIC_HTTP_CUSTOM",
        displayName = "Generic HTTP / DIY Dash Cam",
        defaultBaseUrl = "http://192.168.1.254",
        helperHint = "Tinkerer mode: enter any custom list URL path & snapshot URL path (works with ESP32-CAM, MotionEye, Raspberry Pi, or IP Webcam)."
    ),
    PHONE_CAMERAS_ONLY(
        id = "PHONE_CAMERAS_ONLY",
        displayName = "Android Phone Cameras Only (No External Cam)",
        defaultBaseUrl = "",
        helperHint = "Skips external dash cam Wi-Fi sync and runs Sentry + Traffic Stop purely on this Android phone's CameraX lenses."
    );

    companion object {
        fun fromId(id: String): DashCamDriverType {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: NOVATEK_IIWEY_HTTP
        }
    }
}

/**
 * Supported vehicle telemetry & OBD2 protocol modes.
 */
enum class ObdProtocolProfile(
    val id: String,
    val displayName: String,
    val description: String
) {
    GM_BOLT_EV_29BIT(
        id = "GM_BOLT_EV_29BIT", // Preserved key ID for backward-compatible saved user preferences
        displayName = "2021 Chevy Bolt EV (11-bit CAN ATSP6, 500 kbps)",
        description = "Full HD State-of-Charge, 96-cell pack health, kW/Regen, HVAC load, and 12V aux monitoring via Vgate BLE (7E4/7E1/741/7E2)."
    ),
    STANDARD_OBD2_SAE_J1979(
        id = "STANDARD_OBD2_SAE_J1979",
        displayName = "Generic OBD-II (SAE J1979 Universal)",
        description = "Standard vehicle speed, RPM, and 12V battery telemetry compatible with most ELM327 / Vgate BLE adapters on any car."
    ),
    PHONE_GPS_ONLY_NO_OBD(
        id = "PHONE_GPS_ONLY_NO_OBD",
        displayName = "Phone GPS & Sensors Only (No OBD2)",
        description = "Runs trips, mileage tax ledger, Sentry geofence/shock guard, Passenger Care, and Traffic Stop without any OBD2 dongle."
    );

    companion object {
        fun fromId(id: String): ObdProtocolProfile {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: GM_BOLT_EV_29BIT
        }
    }
}

/**
 * Concrete resolved hardware profile passed to adapters and displayed across UI screens.
 */
data class OverBoltHardwareProfile(
    val preset: HardwareProfilePreset,
    val vehicleDisplayName: String,
    val speakerDisplayName: String,
    val batteryCapacityKwh: Double,
    val obdProtocol: ObdProtocolProfile,
    val dashCamDriver: DashCamDriverType,
    val dashCamLabel: String,
    val dashCamBaseUrl: String,
    val customDashCamListPath: String,
    val customDashCamSnapshotPath: String,
    val customDashCamDownloadPrefix: String,
    val esp32RelayEnabled: Boolean,
    val watchCompanionLabel: String
) {
    companion object {
        /**
         * Resolves the active runtime hardware profile from saved DataStore preferences.
         * Defaults to `BOLT_2021_REFERENCE` so the original owner's setup works immediately.
         */
        fun fromSettings(settings: OverBoltSettings): OverBoltHardwareProfile {
            val preset = HardwareProfilePreset.fromId(settings.hardwareProfilePreset)
            val driver = DashCamDriverType.fromId(settings.dashCamDriverType)
            val obd = ObdProtocolProfile.fromId(settings.obdProtocolProfile)

            return OverBoltHardwareProfile(
                preset = preset,
                vehicleDisplayName = settings.profileVehicleName.ifBlank {
                    if (preset == HardwareProfilePreset.BOLT_2021_REFERENCE) "2021 Chevy Bolt EV" else "My Vehicle"
                },
                speakerDisplayName = settings.profileSpeakerName.ifBlank {
                    if (preset == HardwareProfilePreset.BOLT_2021_REFERENCE) "Bolt EV Speakers" else "Car Speakers"
                },
                batteryCapacityKwh = settings.profileBatteryCapacityKwh.coerceIn(5.0, 250.0),
                obdProtocol = obd,
                dashCamDriver = driver,
                dashCamLabel = settings.profileDashCamName.ifBlank { driver.displayName },
                dashCamBaseUrl = settings.iiweyDashCamBaseUrl.ifBlank { driver.defaultBaseUrl },
                customDashCamListPath = settings.customDashCamListPath.ifBlank { "/DCIM/Movie/" },
                customDashCamSnapshotPath = settings.customDashCamSnapshotPath.ifBlank { "/snapshot.jpg" },
                customDashCamDownloadPrefix = settings.customDashCamDownloadPrefix.ifBlank { "/DCIM/Movie/" },
                esp32RelayEnabled = settings.profileEsp32Enabled,
                watchCompanionLabel = if (preset == HardwareProfilePreset.BOLT_2021_REFERENCE) {
                    "Amazfit Balance 2 (Zepp OS)"
                } else {
                    "Local Loopback Watch Bridge (REST API)"
                }
            )
        }

        /**
         * Applies a clean preset template to `OverBoltSettings` without erasing the user's
         * Telegram/Discord tokens, social credentials, or saved trip/charging database records!
         */
        fun applyPresetToSettings(
            current: OverBoltSettings,
            preset: HardwareProfilePreset
        ): OverBoltSettings {
            return when (preset) {
                HardwareProfilePreset.BOLT_2021_REFERENCE -> current.copy(
                    hardwareProfilePreset = preset.id,
                    profileVehicleName = "2021 Chevy Bolt EV",
                    profileSpeakerName = "Bolt EV Speakers",
                    profileBatteryCapacityKwh = 66.0,
                    obdProtocolProfile = ObdProtocolProfile.GM_BOLT_EV_29BIT.id,
                    dashCamDriverType = DashCamDriverType.NOVATEK_IIWEY_HTTP.id,
                    profileDashCamName = "IIWEY N5 4-Channel",
                    iiweyDashCamBaseUrl = current.iiweyDashCamBaseUrl.ifBlank { "http://192.168.1.254" },
                    profileEsp32Enabled = true
                )
                HardwareProfilePreset.GENERIC_ANDROID_UNIVERSAL -> current.copy(
                    hardwareProfilePreset = preset.id,
                    profileVehicleName = "My Vehicle",
                    profileSpeakerName = "Car Speakers",
                    profileBatteryCapacityKwh = 60.0,
                    obdProtocolProfile = ObdProtocolProfile.PHONE_GPS_ONLY_NO_OBD.id,
                    dashCamDriverType = DashCamDriverType.PHONE_CAMERAS_ONLY.id,
                    profileDashCamName = "Android Phone Cameras (CameraX)",
                    profileEsp32Enabled = false
                )
                HardwareProfilePreset.CUSTOM_USER_RIG -> current.copy(
                    hardwareProfilePreset = preset.id
                )
            }
        }
    }
}
