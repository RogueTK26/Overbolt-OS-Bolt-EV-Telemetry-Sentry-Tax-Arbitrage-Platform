package com.example.overbolt.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * =========================================================================================
 * OVERBOLT OS — DATASTORE USER, HARDWARE, SENTRY, CARE & TRAFFIC STOP PREFERENCES
 * =========================================================================================
 */
private val Context.overBoltDataStore by preferencesDataStore(name = "overbolt_os_settings")

data class OverBoltSettings(
    // Hardware & Vehicle Profile (Default = Owner's 2021 Bolt EV Reference Rig; switchable for forks!)
    val hardwareProfilePreset: String = "BOLT_2021_REFERENCE",
    val profileVehicleName: String = "2021 Chevy Bolt EV",
    val profileSpeakerName: String = "Bolt EV Speakers",
    val profileBatteryCapacityKwh: Double = 66.0,
    val obdProtocolProfile: String = "GM_BOLT_EV_29BIT",
    val dashCamDriverType: String = "NOVATEK_IIWEY_HTTP",
    val profileDashCamName: String = "IIWEY N5 4-Channel",
    val customDashCamListPath: String = "/DCIM/Movie/",
    val customDashCamSnapshotPath: String = "/snapshot.jpg",
    val customDashCamDownloadPrefix: String = "/DCIM/Movie/",
    val profileEsp32Enabled: Boolean = true,

    // Hardware Endpoints
    val vgateMacAddress: String = "",
    val vgatePreferClassicSpp: Boolean = true,
    val abrpUserToken: String = "",
    val abrpLiveBridgeEnabled: Boolean = false,
    val esp32BridgeBaseUrl: String = "http://192.168.1.180",
    val esp32AuthToken: String = "",
    val iiweyDashCamBaseUrl: String = "http://192.168.1.254",

    // Audio & Voice Coaches (Features #6 & #8)
    val lowBatteryVoiceCoachEnabled: Boolean = true,
    val lowBatteryThresholdPercent: Double = 12.0,
    val priusVoiceReadoutEnabled: Boolean = true,
    val dcfcStep1AudioUri: String = "",
    val dcfcStep2AudioUri: String = "",

    // Virtual TPMS 4-Wheel Rotation Matrix (Feature #14)
    val tpmsSlotForFL: Int = 0,
    val tpmsSlotForFR: Int = 1,
    val tpmsSlotForRL: Int = 2,
    val tpmsSlotForRR: Int = 3,

    // Camp / Dog Mode (Feature #15)
    val campModeCustomMessage: String = "My owner will be right back! The A/C is ON and the Bolt HV battery has plenty of charge.",

    // Frost / Thaw Predictor (Feature #19)
    val plannedDepartureHour: Int = 7,
    val plannedDepartureMinute: Int = 30,

    // Diagnostic Alert Email, Independent Mechanic Finder & Energy Baseline (Features #10 & #17)
    val diagnosticAlertEmail: String = "",
    val mechanicDefaultSpecialty: String = "INDEPENDENT_EV", // INDEPENDENT_EV (default), GENERAL_INDEPENDENT, HYBRID_EV_BATTERY, TIRES_BRAKES
    val mechanicLookupProvider: String = "LOCAL_MAPS", // LOCAL_MAPS, EV_REPAIR_DIRECTORY, EV_SERVICE_GUIDE, GET_EV_CAR
    val backupProviderType: String = "SYSTEM_PICKER", // SYSTEM_PICKER, WEBDAV_NEXTCLOUD, CUSTOM_HTTP_PUT, GOOGLE_DRIVE_PICKER
    val backupCustomEndpointUrl: String = "",
    val backupCustomUsername: String = "",
    val backupCustomPasswordOrToken: String = "",
    val irsRatesFeedUrl: String = "",
    val githubUpdateRepoSlug: String = "",
    val homeBaselineRatePerKwh: Double = 0.16,
    val manualGasFallbackPrice: Double = 3.49,
    val manualGasStationName: String = "Local Regular 87 Reference",

    // FIFO Battery Pool Persisted Snapshot (starts empty at 0.0 until first charge or seed import)
    val poolCurrentKwh: Double = 0.0,
    val poolPaidDollars: Double = 0.0,
    val poolFreeSubsidyDollars: Double = 0.0,
    val poolFreePercent: Double = 0.0,

    // Car Display Video Theater & Lag/Sync Calibration
    val theaterLastUrl: String = "https://m.youtube.com",
    val theaterAudioDelayMs: Int = 0,
    val theaterQualityMode: String = "LOW_LAG_480P",
    val theaterAudioGainPercent: Int = 100,
    val theaterSoftwareProjectionFix: Boolean = false,
    val theaterAutoAudioOnlyWhenDriving: Boolean = true,
    val theaterPassengerRightSplitEnabled: Boolean = false,
    val theaterPassengerSplitRatioPercent: Int = 50,

    // Amazfit Balance 2 (Zepp OS) Local Loopback Watch Bridge (127.0.0.1 only)
    val watchBridgeEnabled: Boolean = true,
    val watchBridgePort: Int = 8765,
    val watchBridgeToken: String = "",

    // FLSA Pre-Shift Timewarp & ChargePoint Audit Configuration (Zero hardcoded employer PII)
    val workGeofenceSiteLabel: String = "WORK_SITE_PRIMARY",
    val flsaBaseHourlyRateUsd: Double = 25.00,
    val flsaShiftDiffRateUsd: Double = 2.50,

    // v2.0 Driver Safety, Dawn Glare Guard, Sensory AAC & Generic Timing Firewall (Zero PII)
    val amberGlareGuardEnabled: Boolean = false,
    val sensorySafeComfortMode: Boolean = false,
    val guardianTagFilterName: String = "",
    val aacFirstItem: String = "Drive",
    val aacThenItem: String = "Home",
    val timingFirewallChecklistJson: String = "[]",

    // v2.1 Absorbed MileTrack Offline / MileAudit Pro Settings & Low-Power Background Auto-Trip
    val gracePeriodMinutes: Int = 5,
    val ocrMatchBufferMinutes: Int = 45,
    val homeOfficeQualified: Boolean = false,
    val googleRoadsApiKey: String = "",
    val autoBackgroundTripEnabled: Boolean = true,
    val autoConnectVgateOnCarBt: Boolean = true,
    val autoStampOvernightGeofence: Boolean = true,
    val carBluetoothTriggerNamesCsv: String = "Bolt,Chevrolet,MyLink,Android-Vlink,IOS-Vlink,AAWireless",
    val savedGeofenceTagsJson: String = "[]",

    // =====================================================================================
    // GLOBAL HIGH-BANDWIDTH DATA MODE (Unlimited SIM e.g. Mint Mobile Priority Cap)
    // =====================================================================================
    val highBandwidthModeEnabled: Boolean = false,
    val monthlyPriorityCapGb: Double = 40.0,
    val softThrottlePercent: Int = 85,
    val billingResetDay: Int = 1,
    val monthlyCellularBytesUsed: Long = 0L,
    val liveViewListenEnabled: Boolean = true,
    val continuousBackupEnabled: Boolean = true,

    // =====================================================================================
    // ADAPTIVE SENTRY MODE & ZERO-POWER KEY FOB SECURITY
    // =====================================================================================
    val deviceRole: String = "AUTO_ADAPTIVE", // PRIMARY_PHONE, IN_CAR_SPARE_NODE, AUTO_ADAPTIVE
    val sentryArmed: Boolean = false,
    val carOnDeliveryMode: Boolean = false,
    val periodicIntervalMinutes: Int = 30,
    val motionSensitivity: Int = 65, // 10..100
    val motionCooldownSeconds: Int = 30,
    val geofenceRadiusMeters: Int = 35,
    val shockThresholdG: Double = 0.35,
    val trustedBleAddressesCsv: String = "",
    val familyPassUntilMs: Long = 0L,
    val telegramBotToken: String = "",
    val telegramChatId: String = "",
    val discordWebhookUrl: String = "",
    val sparePhoneSyncBaseUrl: String = "http://192.168.43.1:8788",
    val sentryDisarmPin: String = "0000",
    val fobHardLockoutActive: Boolean = false,
    // Lowers Sentry thermal auto-pause from 45°C to 42°C for in-car spare phones (e.g. OnePlus 9 Pro on 10W-15W Qi/MagSafe wireless charging)
    val wirelessChargingThermalGuard: Boolean = false,

    // =====================================================================================
    // PASSENGER CARE & GUEST AUDIO MODE
    // =====================================================================================
    val careModeCustomMessage: String = "I'll be right back! The climate control is ON and the Bolt battery is plenty full. Tap below if you'd like to play music on the car speakers!",
    val careGuestPromptEnabled: Boolean = true,
    val careGuestModeActive: Boolean = false,
    val careAudioMode: String = "SPARE_PHONE_GUEST", // SPARE_PHONE_GUEST or CAR_BLUETOOTH_GUIDED

    // =====================================================================================
    // POLICE TRAFFIC STOP MODE, AUTOMATED SOCIAL POSTING & PRACTICE TEST DRILL
    // =====================================================================================
    val trafficStopActive: Boolean = false,
    val trafficStopIsTestMode: Boolean = false,
    val trafficStopPublicViewerUrl: String = "",
    val trafficStopRtmpsPrimaryUrl: String = "",
    val trafficStopRtmpsBackupUrl: String = "",
    val trafficStopLegalWarningText: String = DEFAULT_TRAFFIC_STOP_LEGAL_NOTICE,
    val trafficStopRequireBiometricStop: Boolean = true,
    val trafficStopRollingBufferEnabled: Boolean = true,
    val trafficStopTestSendLiveSocial: Boolean = false,
    val trafficStopTestSendLiveAlerts: Boolean = false,

    // Multi-Platform Social Auto-Poster Credentials (stored strictly locally in DataStore)
    val socialBlueskyEnabled: Boolean = false,
    val socialBlueskyHandle: String = "",
    val socialBlueskyAppPassword: String = "",
    val socialThreadsEnabled: Boolean = false,
    val socialThreadsUserId: String = "",
    val socialThreadsAccessToken: String = "",
    val socialFacebookEnabled: Boolean = false,
    val socialFacebookPageId: String = "",
    val socialFacebookPageToken: String = "",
    val socialTwitterEnabled: Boolean = false,
    val socialTwitterBearerUserToken: String = "",
    val socialRedditEnabled: Boolean = false,
    val socialRedditOauthToken: String = "",
    val socialRedditSubreddit: String = "",
    val socialInstagramEnabled: Boolean = false,
    val socialInstagramUserId: String = "",
    val socialInstagramAccessToken: String = "",
    val socialInstagramCardImageUrl: String = "",
    val socialWebhookEnabled: Boolean = false,
    val socialWebhookUrl: String = ""
) {
    companion object {
        const val DEFAULT_TRAFFIC_STOP_LEGAL_NOTICE =
            "NOTICE: THIS ENTIRE INTERACTION IS BEING LIVE-STREAMED TO MULTIPLE PLATFORMS " +
                "FROM AT LEAST 5 CAMERAS ACROSS MULTIPLE ANGLES WITH FULL AUDIO. " +
                "THE FULL 5 MINUTES PRIOR TO THIS PULLOVER HAVE ALSO BEEN SUCCESSFULLY UPLOADED " +
                "AND MADE AVAILABLE VIA LINK TO LIVESTREAM VIEWERS."
    }
}

class OverBoltPreferences(private val context: Context) {

    private object Keys {
        val HW_PROFILE_PRESET = stringPreferencesKey("hw_profile_preset")
        val HW_VEHICLE_NAME = stringPreferencesKey("hw_vehicle_name")
        val HW_SPEAKER_NAME = stringPreferencesKey("hw_speaker_name")
        val HW_BATTERY_KWH = doublePreferencesKey("hw_battery_kwh")
        val HW_OBD_PROTOCOL = stringPreferencesKey("hw_obd_protocol")
        val HW_DASHCAM_DRIVER = stringPreferencesKey("hw_dashcam_driver")
        val HW_DASHCAM_NAME = stringPreferencesKey("hw_dashcam_name")
        val HW_DASHCAM_LIST_PATH = stringPreferencesKey("hw_dashcam_list_path")
        val HW_DASHCAM_SNAP_PATH = stringPreferencesKey("hw_dashcam_snap_path")
        val HW_DASHCAM_DL_PREFIX = stringPreferencesKey("hw_dashcam_dl_prefix")
        val HW_ESP32_ENABLED = booleanPreferencesKey("hw_esp32_enabled")

        val VGATE_MAC = stringPreferencesKey("vgate_mac")
        val VGATE_PREFER_CLASSIC = booleanPreferencesKey("vgate_prefer_classic")
        val ABRP_TOKEN = stringPreferencesKey("abrp_token")
        val ABRP_ENABLED = booleanPreferencesKey("abrp_enabled")
        val ESP32_URL = stringPreferencesKey("esp32_url")
        val ESP32_AUTH_TOKEN = stringPreferencesKey("esp32_auth_token")
        val IIWEY_URL = stringPreferencesKey("iiwey_url")

        val LOW_BATT_VOICE = booleanPreferencesKey("low_batt_voice")
        val LOW_BATT_THRESHOLD = doublePreferencesKey("low_batt_threshold")
        val PRIUS_VOICE = booleanPreferencesKey("prius_voice")
        val DCFC_STEP1_URI = stringPreferencesKey("dcfc_step1_uri")
        val DCFC_STEP2_URI = stringPreferencesKey("dcfc_step2_uri")

        val TPMS_FL = intPreferencesKey("tpms_fl")
        val TPMS_FR = intPreferencesKey("tpms_fr")
        val TPMS_RL = intPreferencesKey("tpms_rl")
        val TPMS_RR = intPreferencesKey("tpms_rr")

        val CAMP_MSG = stringPreferencesKey("camp_msg")
        val DEPART_HR = intPreferencesKey("depart_hr")
        val DEPART_MIN = intPreferencesKey("depart_min")
        val ALERT_EMAIL = stringPreferencesKey("alert_email")
        val MECHANIC_SPECIALTY = stringPreferencesKey("mechanic_specialty")
        val MECHANIC_PROVIDER = stringPreferencesKey("mechanic_provider")
        val BACKUP_PROVIDER_TYPE = stringPreferencesKey("backup_provider_type")
        val BACKUP_ENDPOINT_URL = stringPreferencesKey("backup_endpoint_url")
        val BACKUP_USERNAME = stringPreferencesKey("backup_username")
        val BACKUP_SECRET = stringPreferencesKey("backup_secret")
        val IRS_FEED_URL = stringPreferencesKey("irs_feed_url")
        val GITHUB_UPDATE_REPO = stringPreferencesKey("github_update_repo")
        val HOME_RATE = doublePreferencesKey("home_rate")
        val GAS_PRICE = doublePreferencesKey("gas_price")
        val GAS_STATION = stringPreferencesKey("gas_station")

        val POOL_KWH = doublePreferencesKey("pool_kwh")
        val POOL_PAID_USD = doublePreferencesKey("pool_paid_usd")
        val POOL_FREE_USD = doublePreferencesKey("pool_free_usd")
        val POOL_FREE_PCT = doublePreferencesKey("pool_free_pct")

        val THEATER_URL = stringPreferencesKey("theater_url")
        val THEATER_AUDIO_DELAY = intPreferencesKey("theater_audio_delay")
        val THEATER_QUALITY = stringPreferencesKey("theater_quality")
        val THEATER_GAIN = intPreferencesKey("theater_gain")
        val THEATER_SW_LAYER = booleanPreferencesKey("theater_sw_layer")
        val THEATER_AUTO_AUDIO_DRIVE = booleanPreferencesKey("theater_auto_audio_drive")
        val THEATER_RIGHT_SPLIT = booleanPreferencesKey("theater_right_split")
        val THEATER_SPLIT_RATIO = intPreferencesKey("theater_split_ratio")

        val WATCH_BRIDGE_ENABLED = booleanPreferencesKey("watch_bridge_enabled")
        val WATCH_BRIDGE_PORT = intPreferencesKey("watch_bridge_port")
        val WATCH_BRIDGE_TOKEN = stringPreferencesKey("watch_bridge_token")
        val WORK_GEOFENCE_SITE = stringPreferencesKey("work_geofence_site")
        val FLSA_BASE_RATE = doublePreferencesKey("flsa_base_rate")
        val FLSA_DIFF_RATE = doublePreferencesKey("flsa_diff_rate")

        val AMBER_GLARE_GUARD = booleanPreferencesKey("amber_glare_guard")
        val SENSORY_SAFE_COMFORT = booleanPreferencesKey("sensory_safe_comfort")
        val GUARDIAN_TAG_FILTER = stringPreferencesKey("guardian_tag_filter")
        val AAC_FIRST_ITEM = stringPreferencesKey("aac_first_item")
        val AAC_THEN_ITEM = stringPreferencesKey("aac_then_item")
        val TIMING_FIREWALL_JSON = stringPreferencesKey("timing_firewall_json")

        // Absorbed MileTrack Offline / MileAudit Pro & Low-Power Auto-Trip Keys
        val GRACE_PERIOD_MINUTES = intPreferencesKey("grace_period_minutes")
        val OCR_MATCH_BUFFER_MINUTES = intPreferencesKey("ocr_match_buffer_minutes")
        val HOME_OFFICE_QUALIFIED = booleanPreferencesKey("home_office_qualified")
        val GOOGLE_ROADS_API_KEY = stringPreferencesKey("google_roads_api_key")
        val AUTO_BG_TRIP_ENABLED = booleanPreferencesKey("auto_bg_trip_enabled")
        val AUTO_CONNECT_VGATE_BT = booleanPreferencesKey("auto_connect_vgate_bt")
        val AUTO_STAMP_OVERNIGHT_GEO = booleanPreferencesKey("auto_stamp_overnight_geo")
        val CAR_BT_TRIGGERS_CSV = stringPreferencesKey("car_bt_triggers_csv")
        val SAVED_GEOFENCE_TAGS_JSON = stringPreferencesKey("saved_geofence_tags_json")

        // Global High-Bandwidth Data Mode
        val HIGH_BW_ENABLED = booleanPreferencesKey("high_bw_enabled")
        val HIGH_BW_CAP_GB = doublePreferencesKey("high_bw_cap_gb")
        val HIGH_BW_SOFT_THROTTLE = intPreferencesKey("high_bw_soft_throttle")
        val HIGH_BW_RESET_DAY = intPreferencesKey("high_bw_reset_day")
        val HIGH_BW_BYTES_USED = longPreferencesKey("high_bw_bytes_used")
        val HIGH_BW_LIVE_VIEW = booleanPreferencesKey("high_bw_live_view")
        val HIGH_BW_CONT_BACKUP = booleanPreferencesKey("high_bw_cont_backup")

        // Sentry & Key-Fob Security
        val DEVICE_ROLE = stringPreferencesKey("device_role")
        val SENTRY_ARMED = booleanPreferencesKey("sentry_armed")
        val SENTRY_CAR_ON = booleanPreferencesKey("sentry_car_on")
        val SENTRY_PERIODIC_MIN = intPreferencesKey("sentry_periodic_min")
        val SENTRY_MOTION_SENS = intPreferencesKey("sentry_motion_sens")
        val SENTRY_MOTION_COOLDOWN = intPreferencesKey("sentry_motion_cooldown")
        val SENTRY_GEOFENCE_M = intPreferencesKey("sentry_geofence_m")
        val SENTRY_SHOCK_G = doublePreferencesKey("sentry_shock_g")
        val SENTRY_TRUSTED_BLE = stringPreferencesKey("sentry_trusted_ble")
        val SENTRY_FAMILY_PASS_UNTIL = longPreferencesKey("sentry_family_pass_until")
        val TELEGRAM_BOT_TOKEN = stringPreferencesKey("telegram_bot_token")
        val TELEGRAM_CHAT_ID = stringPreferencesKey("telegram_chat_id")
        val DISCORD_WEBHOOK_URL = stringPreferencesKey("discord_webhook_url")
        val SPARE_SYNC_URL = stringPreferencesKey("spare_sync_url")
        val SENTRY_PIN = stringPreferencesKey("sentry_pin")
        val FOB_HARD_LOCKOUT = booleanPreferencesKey("fob_hard_lockout")
        val WIRELESS_THERMAL_GUARD = booleanPreferencesKey("wireless_thermal_guard")

        // Passenger Care & Guest Audio
        val CARE_MSG = stringPreferencesKey("care_msg")
        val CARE_GUEST_PROMPT = booleanPreferencesKey("care_guest_prompt")
        val CARE_GUEST_ACTIVE = booleanPreferencesKey("care_guest_active")
        val CARE_AUDIO_MODE = stringPreferencesKey("care_audio_mode")

        // Police Traffic Stop Mode & Social Auto-Posting
        val TS_ACTIVE = booleanPreferencesKey("ts_active")
        val TS_IS_TEST = booleanPreferencesKey("ts_is_test")
        val TS_PUBLIC_URL = stringPreferencesKey("ts_public_url")
        val TS_RTMPS_PRIMARY = stringPreferencesKey("ts_rtmps_primary")
        val TS_RTMPS_BACKUP = stringPreferencesKey("ts_rtmps_backup")
        val TS_LEGAL_NOTICE = stringPreferencesKey("ts_legal_notice")
        val TS_BIOMETRIC_STOP = booleanPreferencesKey("ts_biometric_stop")
        val TS_ROLLING_BUFFER = booleanPreferencesKey("ts_rolling_buffer")
        val TS_TEST_SEND_SOCIAL = booleanPreferencesKey("ts_test_send_social")
        val TS_TEST_SEND_ALERTS = booleanPreferencesKey("ts_test_send_alerts")

        val SOC_BSKY_EN = booleanPreferencesKey("soc_bsky_en")
        val SOC_BSKY_HANDLE = stringPreferencesKey("soc_bsky_handle")
        val SOC_BSKY_PASS = stringPreferencesKey("soc_bsky_pass")
        val SOC_THREADS_EN = booleanPreferencesKey("soc_threads_en")
        val SOC_THREADS_UID = stringPreferencesKey("soc_threads_uid")
        val SOC_THREADS_TOK = stringPreferencesKey("soc_threads_tok")
        val SOC_FB_EN = booleanPreferencesKey("soc_fb_en")
        val SOC_FB_PAGE_ID = stringPreferencesKey("soc_fb_page_id")
        val SOC_FB_PAGE_TOK = stringPreferencesKey("soc_fb_page_tok")
        val SOC_X_EN = booleanPreferencesKey("soc_x_en")
        val SOC_X_TOK = stringPreferencesKey("soc_x_tok")
        val SOC_REDDIT_EN = booleanPreferencesKey("soc_reddit_en")
        val SOC_REDDIT_TOK = stringPreferencesKey("soc_reddit_tok")
        val SOC_REDDIT_SR = stringPreferencesKey("soc_reddit_sr")
        val SOC_IG_EN = booleanPreferencesKey("soc_ig_en")
        val SOC_IG_UID = stringPreferencesKey("soc_ig_uid")
        val SOC_IG_TOK = stringPreferencesKey("soc_ig_tok")
        val SOC_IG_IMG = stringPreferencesKey("soc_ig_img")
        val SOC_HOOK_EN = booleanPreferencesKey("soc_hook_en")
        val SOC_HOOK_URL = stringPreferencesKey("soc_hook_url")
    }

    private fun readSettings(prefs: Preferences): OverBoltSettings = OverBoltSettings(
        hardwareProfilePreset = prefs[Keys.HW_PROFILE_PRESET] ?: "BOLT_2021_REFERENCE",
        profileVehicleName = prefs[Keys.HW_VEHICLE_NAME] ?: "2021 Chevy Bolt EV",
        profileSpeakerName = prefs[Keys.HW_SPEAKER_NAME] ?: "Bolt EV Speakers",
        profileBatteryCapacityKwh = prefs[Keys.HW_BATTERY_KWH] ?: 66.0,
        obdProtocolProfile = prefs[Keys.HW_OBD_PROTOCOL] ?: "GM_BOLT_EV_29BIT",
        dashCamDriverType = prefs[Keys.HW_DASHCAM_DRIVER] ?: "NOVATEK_IIWEY_HTTP",
        profileDashCamName = prefs[Keys.HW_DASHCAM_NAME] ?: "IIWEY N5 4-Channel",
        customDashCamListPath = prefs[Keys.HW_DASHCAM_LIST_PATH] ?: "/DCIM/Movie/",
        customDashCamSnapshotPath = prefs[Keys.HW_DASHCAM_SNAP_PATH] ?: "/snapshot.jpg",
        customDashCamDownloadPrefix = prefs[Keys.HW_DASHCAM_DL_PREFIX] ?: "/DCIM/Movie/",
        profileEsp32Enabled = prefs[Keys.HW_ESP32_ENABLED] ?: true,
        vgateMacAddress = prefs[Keys.VGATE_MAC] ?: "",
        vgatePreferClassicSpp = prefs[Keys.VGATE_PREFER_CLASSIC] ?: true,
        abrpUserToken = prefs[Keys.ABRP_TOKEN] ?: "",
        abrpLiveBridgeEnabled = prefs[Keys.ABRP_ENABLED] ?: false,
        esp32BridgeBaseUrl = prefs[Keys.ESP32_URL] ?: "http://192.168.1.180",
        esp32AuthToken = prefs[Keys.ESP32_AUTH_TOKEN] ?: "",
        iiweyDashCamBaseUrl = prefs[Keys.IIWEY_URL] ?: "http://192.168.1.254",
        lowBatteryVoiceCoachEnabled = prefs[Keys.LOW_BATT_VOICE] ?: true,
        lowBatteryThresholdPercent = prefs[Keys.LOW_BATT_THRESHOLD] ?: 12.0,
        priusVoiceReadoutEnabled = prefs[Keys.PRIUS_VOICE] ?: true,
        dcfcStep1AudioUri = prefs[Keys.DCFC_STEP1_URI] ?: "",
        dcfcStep2AudioUri = prefs[Keys.DCFC_STEP2_URI] ?: "",
        tpmsSlotForFL = prefs[Keys.TPMS_FL] ?: 0,
        tpmsSlotForFR = prefs[Keys.TPMS_FR] ?: 1,
        tpmsSlotForRL = prefs[Keys.TPMS_RL] ?: 2,
        tpmsSlotForRR = prefs[Keys.TPMS_RR] ?: 3,
        campModeCustomMessage = prefs[Keys.CAMP_MSG]
            ?: "My owner will be right back! The A/C is ON and the Bolt HV battery has plenty of charge.",
        plannedDepartureHour = prefs[Keys.DEPART_HR] ?: 7,
        plannedDepartureMinute = prefs[Keys.DEPART_MIN] ?: 30,
        diagnosticAlertEmail = prefs[Keys.ALERT_EMAIL] ?: "",
        mechanicDefaultSpecialty = prefs[Keys.MECHANIC_SPECIALTY] ?: "INDEPENDENT_EV",
        mechanicLookupProvider = prefs[Keys.MECHANIC_PROVIDER] ?: "LOCAL_MAPS",
        backupProviderType = prefs[Keys.BACKUP_PROVIDER_TYPE] ?: "SYSTEM_PICKER",
        backupCustomEndpointUrl = prefs[Keys.BACKUP_ENDPOINT_URL] ?: "",
        backupCustomUsername = prefs[Keys.BACKUP_USERNAME] ?: "",
        backupCustomPasswordOrToken = prefs[Keys.BACKUP_SECRET] ?: "",
        irsRatesFeedUrl = prefs[Keys.IRS_FEED_URL] ?: "",
        githubUpdateRepoSlug = prefs[Keys.GITHUB_UPDATE_REPO] ?: "",
        homeBaselineRatePerKwh = prefs[Keys.HOME_RATE] ?: 0.16,
        manualGasFallbackPrice = prefs[Keys.GAS_PRICE] ?: 3.49,
        manualGasStationName = prefs[Keys.GAS_STATION] ?: "Local Regular 87 Reference",
        poolCurrentKwh = prefs[Keys.POOL_KWH] ?: 0.0,
        poolPaidDollars = prefs[Keys.POOL_PAID_USD] ?: 0.0,
        poolFreeSubsidyDollars = prefs[Keys.POOL_FREE_USD] ?: 0.0,
        poolFreePercent = prefs[Keys.POOL_FREE_PCT] ?: 0.0,
        theaterLastUrl = prefs[Keys.THEATER_URL] ?: "https://m.youtube.com",
        theaterAudioDelayMs = prefs[Keys.THEATER_AUDIO_DELAY] ?: 0,
        theaterQualityMode = prefs[Keys.THEATER_QUALITY] ?: "LOW_LAG_480P",
        theaterAudioGainPercent = (prefs[Keys.THEATER_GAIN] ?: 100).coerceIn(100, 150),
        theaterSoftwareProjectionFix = prefs[Keys.THEATER_SW_LAYER] ?: false,
        theaterAutoAudioOnlyWhenDriving = prefs[Keys.THEATER_AUTO_AUDIO_DRIVE] ?: true,
        theaterPassengerRightSplitEnabled = prefs[Keys.THEATER_RIGHT_SPLIT] ?: false,
        theaterPassengerSplitRatioPercent = prefs[Keys.THEATER_SPLIT_RATIO] ?: 50,
        watchBridgeEnabled = prefs[Keys.WATCH_BRIDGE_ENABLED] ?: true,
        watchBridgePort = prefs[Keys.WATCH_BRIDGE_PORT] ?: 8765,
        watchBridgeToken = prefs[Keys.WATCH_BRIDGE_TOKEN] ?: "",
        workGeofenceSiteLabel = prefs[Keys.WORK_GEOFENCE_SITE] ?: "WORK_SITE_PRIMARY",
        flsaBaseHourlyRateUsd = prefs[Keys.FLSA_BASE_RATE] ?: 25.00,
        flsaShiftDiffRateUsd = prefs[Keys.FLSA_DIFF_RATE] ?: 2.50,
        amberGlareGuardEnabled = prefs[Keys.AMBER_GLARE_GUARD] ?: false,
        sensorySafeComfortMode = prefs[Keys.SENSORY_SAFE_COMFORT] ?: false,
        guardianTagFilterName = prefs[Keys.GUARDIAN_TAG_FILTER] ?: "",
        aacFirstItem = prefs[Keys.AAC_FIRST_ITEM] ?: "Drive",
        aacThenItem = prefs[Keys.AAC_THEN_ITEM] ?: "Home",
        timingFirewallChecklistJson = prefs[Keys.TIMING_FIREWALL_JSON] ?: "[]",
        gracePeriodMinutes = prefs[Keys.GRACE_PERIOD_MINUTES] ?: 5,
        ocrMatchBufferMinutes = prefs[Keys.OCR_MATCH_BUFFER_MINUTES] ?: 45,
        homeOfficeQualified = prefs[Keys.HOME_OFFICE_QUALIFIED] ?: false,
        googleRoadsApiKey = prefs[Keys.GOOGLE_ROADS_API_KEY] ?: "",
        autoBackgroundTripEnabled = prefs[Keys.AUTO_BG_TRIP_ENABLED] ?: true,
        autoConnectVgateOnCarBt = prefs[Keys.AUTO_CONNECT_VGATE_BT] ?: true,
        autoStampOvernightGeofence = prefs[Keys.AUTO_STAMP_OVERNIGHT_GEO] ?: true,
        carBluetoothTriggerNamesCsv = prefs[Keys.CAR_BT_TRIGGERS_CSV]
            ?: "Bolt,Chevrolet,MyLink,Android-Vlink,IOS-Vlink,AAWireless",
        savedGeofenceTagsJson = prefs[Keys.SAVED_GEOFENCE_TAGS_JSON] ?: "[]",
        highBandwidthModeEnabled = prefs[Keys.HIGH_BW_ENABLED] ?: false,
        monthlyPriorityCapGb = prefs[Keys.HIGH_BW_CAP_GB] ?: 40.0,
        softThrottlePercent = prefs[Keys.HIGH_BW_SOFT_THROTTLE] ?: 85,
        billingResetDay = prefs[Keys.HIGH_BW_RESET_DAY] ?: 1,
        monthlyCellularBytesUsed = prefs[Keys.HIGH_BW_BYTES_USED] ?: 0L,
        liveViewListenEnabled = prefs[Keys.HIGH_BW_LIVE_VIEW] ?: true,
        continuousBackupEnabled = prefs[Keys.HIGH_BW_CONT_BACKUP] ?: true,
        deviceRole = prefs[Keys.DEVICE_ROLE] ?: "AUTO_ADAPTIVE",
        sentryArmed = prefs[Keys.SENTRY_ARMED] ?: false,
        carOnDeliveryMode = prefs[Keys.SENTRY_CAR_ON] ?: false,
        periodicIntervalMinutes = prefs[Keys.SENTRY_PERIODIC_MIN] ?: 30,
        motionSensitivity = prefs[Keys.SENTRY_MOTION_SENS] ?: 65,
        motionCooldownSeconds = prefs[Keys.SENTRY_MOTION_COOLDOWN] ?: 30,
        geofenceRadiusMeters = prefs[Keys.SENTRY_GEOFENCE_M] ?: 35,
        shockThresholdG = prefs[Keys.SENTRY_SHOCK_G] ?: 0.35,
        trustedBleAddressesCsv = prefs[Keys.SENTRY_TRUSTED_BLE] ?: "",
        familyPassUntilMs = prefs[Keys.SENTRY_FAMILY_PASS_UNTIL] ?: 0L,
        telegramBotToken = prefs[Keys.TELEGRAM_BOT_TOKEN] ?: "",
        telegramChatId = prefs[Keys.TELEGRAM_CHAT_ID] ?: "",
        discordWebhookUrl = prefs[Keys.DISCORD_WEBHOOK_URL] ?: "",
        sparePhoneSyncBaseUrl = prefs[Keys.SPARE_SYNC_URL] ?: "http://192.168.43.1:8788",
        sentryDisarmPin = prefs[Keys.SENTRY_PIN] ?: "0000",
        fobHardLockoutActive = prefs[Keys.FOB_HARD_LOCKOUT] ?: false,
        wirelessChargingThermalGuard = prefs[Keys.WIRELESS_THERMAL_GUARD] ?: false,
        careModeCustomMessage = prefs[Keys.CARE_MSG]
            ?: "I'll be right back! The climate control is ON and the Bolt battery is plenty full. Tap below if you'd like to play music on the car speakers!",
        careGuestPromptEnabled = prefs[Keys.CARE_GUEST_PROMPT] ?: true,
        careGuestModeActive = prefs[Keys.CARE_GUEST_ACTIVE] ?: false,
        careAudioMode = prefs[Keys.CARE_AUDIO_MODE] ?: "SPARE_PHONE_GUEST",
        trafficStopActive = prefs[Keys.TS_ACTIVE] ?: false,
        trafficStopIsTestMode = prefs[Keys.TS_IS_TEST] ?: false,
        trafficStopPublicViewerUrl = prefs[Keys.TS_PUBLIC_URL] ?: "",
        trafficStopRtmpsPrimaryUrl = prefs[Keys.TS_RTMPS_PRIMARY] ?: "",
        trafficStopRtmpsBackupUrl = prefs[Keys.TS_RTMPS_BACKUP] ?: "",
        trafficStopLegalWarningText = prefs[Keys.TS_LEGAL_NOTICE]
            ?: OverBoltSettings.DEFAULT_TRAFFIC_STOP_LEGAL_NOTICE,
        trafficStopRequireBiometricStop = prefs[Keys.TS_BIOMETRIC_STOP] ?: true,
        trafficStopRollingBufferEnabled = prefs[Keys.TS_ROLLING_BUFFER] ?: true,
        trafficStopTestSendLiveSocial = false,
        trafficStopTestSendLiveAlerts = prefs[Keys.TS_TEST_SEND_ALERTS] ?: false,
        socialBlueskyEnabled = prefs[Keys.SOC_BSKY_EN] ?: false,
        socialBlueskyHandle = prefs[Keys.SOC_BSKY_HANDLE] ?: "",
        socialBlueskyAppPassword = prefs[Keys.SOC_BSKY_PASS] ?: "",
        socialThreadsEnabled = prefs[Keys.SOC_THREADS_EN] ?: false,
        socialThreadsUserId = prefs[Keys.SOC_THREADS_UID] ?: "",
        socialThreadsAccessToken = prefs[Keys.SOC_THREADS_TOK] ?: "",
        socialFacebookEnabled = prefs[Keys.SOC_FB_EN] ?: false,
        socialFacebookPageId = prefs[Keys.SOC_FB_PAGE_ID] ?: "",
        socialFacebookPageToken = prefs[Keys.SOC_FB_PAGE_TOK] ?: "",
        socialTwitterEnabled = prefs[Keys.SOC_X_EN] ?: false,
        socialTwitterBearerUserToken = prefs[Keys.SOC_X_TOK] ?: "",
        socialRedditEnabled = prefs[Keys.SOC_REDDIT_EN] ?: false,
        socialRedditOauthToken = prefs[Keys.SOC_REDDIT_TOK] ?: "",
        socialRedditSubreddit = prefs[Keys.SOC_REDDIT_SR] ?: "",
        socialInstagramEnabled = prefs[Keys.SOC_IG_EN] ?: false,
        socialInstagramUserId = prefs[Keys.SOC_IG_UID] ?: "",
        socialInstagramAccessToken = prefs[Keys.SOC_IG_TOK] ?: "",
        socialInstagramCardImageUrl = prefs[Keys.SOC_IG_IMG] ?: "",
        socialWebhookEnabled = prefs[Keys.SOC_HOOK_EN] ?: false,
        socialWebhookUrl = prefs[Keys.SOC_HOOK_URL] ?: ""
    )

    val settingsFlow: Flow<OverBoltSettings> = context.overBoltDataStore.data.map(::readSettings)

    suspend fun updateSettings(transform: (OverBoltSettings) -> OverBoltSettings) {
        context.overBoltDataStore.edit { prefs ->
            val updated = transform(readSettings(prefs))
            prefs[Keys.HW_PROFILE_PRESET] = updated.hardwareProfilePreset
            prefs[Keys.HW_VEHICLE_NAME] = updated.profileVehicleName
            prefs[Keys.HW_SPEAKER_NAME] = updated.profileSpeakerName
            prefs[Keys.HW_BATTERY_KWH] = updated.profileBatteryCapacityKwh.coerceIn(5.0, 250.0)
            prefs[Keys.HW_OBD_PROTOCOL] = updated.obdProtocolProfile
            prefs[Keys.HW_DASHCAM_DRIVER] = updated.dashCamDriverType
            prefs[Keys.HW_DASHCAM_NAME] = updated.profileDashCamName
            prefs[Keys.HW_DASHCAM_LIST_PATH] = updated.customDashCamListPath
            prefs[Keys.HW_DASHCAM_SNAP_PATH] = updated.customDashCamSnapshotPath
            prefs[Keys.HW_DASHCAM_DL_PREFIX] = updated.customDashCamDownloadPrefix
            prefs[Keys.HW_ESP32_ENABLED] = updated.profileEsp32Enabled
            prefs[Keys.VGATE_MAC] = updated.vgateMacAddress
            prefs[Keys.VGATE_PREFER_CLASSIC] = updated.vgatePreferClassicSpp
            prefs[Keys.ABRP_TOKEN] = updated.abrpUserToken
            prefs[Keys.ABRP_ENABLED] = updated.abrpLiveBridgeEnabled
            prefs[Keys.ESP32_URL] = updated.esp32BridgeBaseUrl
            prefs[Keys.ESP32_AUTH_TOKEN] = updated.esp32AuthToken
            prefs[Keys.IIWEY_URL] = updated.iiweyDashCamBaseUrl
            prefs[Keys.LOW_BATT_VOICE] = updated.lowBatteryVoiceCoachEnabled
            prefs[Keys.LOW_BATT_THRESHOLD] = updated.lowBatteryThresholdPercent
            prefs[Keys.PRIUS_VOICE] = updated.priusVoiceReadoutEnabled
            prefs[Keys.DCFC_STEP1_URI] = updated.dcfcStep1AudioUri
            prefs[Keys.DCFC_STEP2_URI] = updated.dcfcStep2AudioUri
            prefs[Keys.TPMS_FL] = updated.tpmsSlotForFL
            prefs[Keys.TPMS_FR] = updated.tpmsSlotForFR
            prefs[Keys.TPMS_RL] = updated.tpmsSlotForRL
            prefs[Keys.TPMS_RR] = updated.tpmsSlotForRR
            prefs[Keys.CAMP_MSG] = updated.campModeCustomMessage
            prefs[Keys.DEPART_HR] = updated.plannedDepartureHour
            prefs[Keys.DEPART_MIN] = updated.plannedDepartureMinute
            prefs[Keys.ALERT_EMAIL] = updated.diagnosticAlertEmail
            prefs[Keys.MECHANIC_SPECIALTY] = updated.mechanicDefaultSpecialty
            prefs[Keys.MECHANIC_PROVIDER] = updated.mechanicLookupProvider
            prefs[Keys.BACKUP_PROVIDER_TYPE] = updated.backupProviderType
            prefs[Keys.BACKUP_ENDPOINT_URL] = updated.backupCustomEndpointUrl
            prefs[Keys.BACKUP_USERNAME] = updated.backupCustomUsername
            prefs[Keys.BACKUP_SECRET] = updated.backupCustomPasswordOrToken
            prefs[Keys.IRS_FEED_URL] = updated.irsRatesFeedUrl
            prefs[Keys.GITHUB_UPDATE_REPO] = updated.githubUpdateRepoSlug
            prefs[Keys.HOME_RATE] = updated.homeBaselineRatePerKwh
            prefs[Keys.GAS_PRICE] = updated.manualGasFallbackPrice
            prefs[Keys.GAS_STATION] = updated.manualGasStationName
            prefs[Keys.POOL_KWH] = updated.poolCurrentKwh
            prefs[Keys.POOL_PAID_USD] = updated.poolPaidDollars
            prefs[Keys.POOL_FREE_USD] = updated.poolFreeSubsidyDollars
            prefs[Keys.POOL_FREE_PCT] = updated.poolFreePercent
            prefs[Keys.THEATER_URL] = updated.theaterLastUrl
            prefs[Keys.THEATER_AUDIO_DELAY] = updated.theaterAudioDelayMs
            prefs[Keys.THEATER_QUALITY] = updated.theaterQualityMode
            prefs[Keys.THEATER_GAIN] = updated.theaterAudioGainPercent
            prefs[Keys.THEATER_SW_LAYER] = updated.theaterSoftwareProjectionFix
            prefs[Keys.THEATER_AUTO_AUDIO_DRIVE] = updated.theaterAutoAudioOnlyWhenDriving
            prefs[Keys.THEATER_RIGHT_SPLIT] = updated.theaterPassengerRightSplitEnabled
            prefs[Keys.THEATER_SPLIT_RATIO] = updated.theaterPassengerSplitRatioPercent
            prefs[Keys.WATCH_BRIDGE_ENABLED] = updated.watchBridgeEnabled
            prefs[Keys.WATCH_BRIDGE_PORT] = updated.watchBridgePort.coerceIn(1024, 65535)
            prefs[Keys.WATCH_BRIDGE_TOKEN] = updated.watchBridgeToken
            prefs[Keys.WORK_GEOFENCE_SITE] = updated.workGeofenceSiteLabel.ifBlank { "WORK_SITE_PRIMARY" }
            prefs[Keys.FLSA_BASE_RATE] = updated.flsaBaseHourlyRateUsd.coerceIn(0.0, 500.0)
            prefs[Keys.FLSA_DIFF_RATE] = updated.flsaShiftDiffRateUsd.coerceIn(0.0, 100.0)
            prefs[Keys.AMBER_GLARE_GUARD] = updated.amberGlareGuardEnabled
            prefs[Keys.SENSORY_SAFE_COMFORT] = updated.sensorySafeComfortMode
            prefs[Keys.GUARDIAN_TAG_FILTER] = updated.guardianTagFilterName
            prefs[Keys.AAC_FIRST_ITEM] = updated.aacFirstItem.ifBlank { "Drive" }
            prefs[Keys.AAC_THEN_ITEM] = updated.aacThenItem.ifBlank { "Home" }
            prefs[Keys.TIMING_FIREWALL_JSON] = updated.timingFirewallChecklistJson
            prefs[Keys.GRACE_PERIOD_MINUTES] = updated.gracePeriodMinutes.coerceIn(0, 60)
            prefs[Keys.OCR_MATCH_BUFFER_MINUTES] = updated.ocrMatchBufferMinutes.coerceIn(5, 240)
            prefs[Keys.HOME_OFFICE_QUALIFIED] = updated.homeOfficeQualified
            prefs[Keys.GOOGLE_ROADS_API_KEY] = updated.googleRoadsApiKey.trim()
            prefs[Keys.AUTO_BG_TRIP_ENABLED] = updated.autoBackgroundTripEnabled
            prefs[Keys.AUTO_CONNECT_VGATE_BT] = updated.autoConnectVgateOnCarBt
            prefs[Keys.AUTO_STAMP_OVERNIGHT_GEO] = updated.autoStampOvernightGeofence
            prefs[Keys.CAR_BT_TRIGGERS_CSV] = updated.carBluetoothTriggerNamesCsv.trim()
                .ifBlank { "Bolt,Chevrolet,MyLink,Android-Vlink,IOS-Vlink,AAWireless" }
            prefs[Keys.SAVED_GEOFENCE_TAGS_JSON] = updated.savedGeofenceTagsJson.ifBlank { "[]" }

            prefs[Keys.HIGH_BW_ENABLED] = updated.highBandwidthModeEnabled
            prefs[Keys.HIGH_BW_CAP_GB] = updated.monthlyPriorityCapGb.coerceIn(1.0, 500.0)
            prefs[Keys.HIGH_BW_SOFT_THROTTLE] = updated.softThrottlePercent.coerceIn(50, 100)
            prefs[Keys.HIGH_BW_RESET_DAY] = updated.billingResetDay.coerceIn(1, 28)
            prefs[Keys.HIGH_BW_BYTES_USED] = updated.monthlyCellularBytesUsed.coerceAtLeast(0L)
            prefs[Keys.HIGH_BW_LIVE_VIEW] = updated.liveViewListenEnabled
            prefs[Keys.HIGH_BW_CONT_BACKUP] = updated.continuousBackupEnabled

            prefs[Keys.DEVICE_ROLE] = updated.deviceRole
            prefs[Keys.SENTRY_ARMED] = updated.sentryArmed
            prefs[Keys.SENTRY_CAR_ON] = updated.carOnDeliveryMode
            prefs[Keys.SENTRY_PERIODIC_MIN] = updated.periodicIntervalMinutes.coerceIn(5, 180)
            prefs[Keys.SENTRY_MOTION_SENS] = updated.motionSensitivity.coerceIn(10, 100)
            prefs[Keys.SENTRY_MOTION_COOLDOWN] = updated.motionCooldownSeconds.coerceIn(5, 300)
            prefs[Keys.SENTRY_GEOFENCE_M] = updated.geofenceRadiusMeters.coerceIn(10, 500)
            prefs[Keys.SENTRY_SHOCK_G] = updated.shockThresholdG.coerceIn(0.10, 2.50)
            prefs[Keys.SENTRY_TRUSTED_BLE] = updated.trustedBleAddressesCsv
            prefs[Keys.SENTRY_FAMILY_PASS_UNTIL] = updated.familyPassUntilMs
            prefs[Keys.TELEGRAM_BOT_TOKEN] = updated.telegramBotToken
            prefs[Keys.TELEGRAM_CHAT_ID] = updated.telegramChatId
            prefs[Keys.DISCORD_WEBHOOK_URL] = updated.discordWebhookUrl
            prefs[Keys.SPARE_SYNC_URL] = updated.sparePhoneSyncBaseUrl
            prefs[Keys.SENTRY_PIN] = updated.sentryDisarmPin
            prefs[Keys.FOB_HARD_LOCKOUT] = updated.fobHardLockoutActive
            prefs[Keys.WIRELESS_THERMAL_GUARD] = updated.wirelessChargingThermalGuard

            prefs[Keys.CARE_MSG] = updated.careModeCustomMessage
            prefs[Keys.CARE_GUEST_PROMPT] = updated.careGuestPromptEnabled
            prefs[Keys.CARE_GUEST_ACTIVE] = updated.careGuestModeActive
            prefs[Keys.CARE_AUDIO_MODE] = updated.careAudioMode

            prefs[Keys.TS_ACTIVE] = updated.trafficStopActive
            prefs[Keys.TS_IS_TEST] = updated.trafficStopIsTestMode
            prefs[Keys.TS_PUBLIC_URL] = updated.trafficStopPublicViewerUrl
            prefs[Keys.TS_RTMPS_PRIMARY] = updated.trafficStopRtmpsPrimaryUrl
            prefs[Keys.TS_RTMPS_BACKUP] = updated.trafficStopRtmpsBackupUrl
            prefs[Keys.TS_LEGAL_NOTICE] = updated.trafficStopLegalWarningText
            prefs[Keys.TS_BIOMETRIC_STOP] = updated.trafficStopRequireBiometricStop
            prefs[Keys.TS_ROLLING_BUFFER] = updated.trafficStopRollingBufferEnabled
            prefs[Keys.TS_TEST_SEND_SOCIAL] = updated.trafficStopTestSendLiveSocial
            prefs[Keys.TS_TEST_SEND_ALERTS] = updated.trafficStopTestSendLiveAlerts

            prefs[Keys.SOC_BSKY_EN] = updated.socialBlueskyEnabled
            prefs[Keys.SOC_BSKY_HANDLE] = updated.socialBlueskyHandle
            prefs[Keys.SOC_BSKY_PASS] = updated.socialBlueskyAppPassword
            prefs[Keys.SOC_THREADS_EN] = updated.socialThreadsEnabled
            prefs[Keys.SOC_THREADS_UID] = updated.socialThreadsUserId
            prefs[Keys.SOC_THREADS_TOK] = updated.socialThreadsAccessToken
            prefs[Keys.SOC_FB_EN] = updated.socialFacebookEnabled
            prefs[Keys.SOC_FB_PAGE_ID] = updated.socialFacebookPageId
            prefs[Keys.SOC_FB_PAGE_TOK] = updated.socialFacebookPageToken
            prefs[Keys.SOC_X_EN] = updated.socialTwitterEnabled
            prefs[Keys.SOC_X_TOK] = updated.socialTwitterBearerUserToken
            prefs[Keys.SOC_REDDIT_EN] = updated.socialRedditEnabled
            prefs[Keys.SOC_REDDIT_TOK] = updated.socialRedditOauthToken
            prefs[Keys.SOC_REDDIT_SR] = updated.socialRedditSubreddit
            prefs[Keys.SOC_IG_EN] = updated.socialInstagramEnabled
            prefs[Keys.SOC_IG_UID] = updated.socialInstagramUserId
            prefs[Keys.SOC_IG_TOK] = updated.socialInstagramAccessToken
            prefs[Keys.SOC_IG_IMG] = updated.socialInstagramCardImageUrl
            prefs[Keys.SOC_HOOK_EN] = updated.socialWebhookEnabled
            prefs[Keys.SOC_HOOK_URL] = updated.socialWebhookUrl
        }
    }
}
