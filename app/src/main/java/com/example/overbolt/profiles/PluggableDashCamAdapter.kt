package com.example.overbolt.profiles

import com.example.overbolt.dashcam.IiweyDashCamClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * =========================================================================================
 * OVERBOLT OS — PLUGGABLE DASH CAM PROVIDER INTERFACE & COMMUNITY ADAPTERS
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Different dash cam brands speak completely different Wi-Fi HTTP languages:
 *   - IIWEY N5 / VIOFO / Rexing (Novatek chipset) respond to `/?custom=1&cmd=3015` with XML.
 *   - BlackVue cameras respond to `/blackvue_vod.cgi` with plain-text lines (`n:/Record/...`).
 *   - DIY Raspberry Pi / ESP32-CAM / MotionEye servers expose custom HTTP paths or HTML indexes.
 *   - Many users won't have an external dash cam at all and just want to use their phone's lenses!
 *
 * Instead of hardcoding IIWEY N5 everywhere, OverBolt OS uses this single `DashCamProvider`
 * interface. If you fork this repository to add Thinkware, Garmin, Nextbase, or an RTSP cam:
 *   1. Create one small class implementing `DashCamProvider`.
 *   2. Add it to `DashCamProviderRegistry.resolve(...)` below.
 *   3. Everything in Dash Cam Studio, Sentry Mode, and Traffic Stop Mode will work automatically!
 */
interface DashCamProvider {
    val driverType: DashCamDriverType

    /** Probes the dash cam Wi-Fi endpoint and returns any discovered MP4/video clips. */
    suspend fun probeAndListClips(
        profile: OverBoltHardwareProfile
    ): IiweyDashCamClient.DashCamConnectionStatus

    /** Triggers a live still-frame snapshot on the external dash cam (if supported). */
    suspend fun requestLiveSnapshot(
        profile: OverBoltHardwareProfile
    ): Result<String>
}

/**
 * Default adapter for the owner's IIWEY N5 4-Channel dash cam and other Novatek Wi-Fi cameras
 * (including many VIOFO and Rexing models).
 */
class NovatekIiweyDashCamProvider(
    private val legacyIiweyClient: IiweyDashCamClient = IiweyDashCamClient()
) : DashCamProvider {
    override val driverType = DashCamDriverType.NOVATEK_IIWEY_HTTP

    override suspend fun probeAndListClips(
        profile: OverBoltHardwareProfile
    ): IiweyDashCamClient.DashCamConnectionStatus {
        val url = profile.dashCamBaseUrl.ifBlank { driverType.defaultBaseUrl }
        return legacyIiweyClient.probeAndListClips(url)
    }

    override suspend fun requestLiveSnapshot(
        profile: OverBoltHardwareProfile
    ): Result<String> {
        val url = profile.dashCamBaseUrl.ifBlank { driverType.defaultBaseUrl }
        return legacyIiweyClient.requestLiveSnapshot(url)
    }
}

/**
 * Community adapter for BlackVue Wi-Fi dash cams (DR750 / DR900 / DR970 series).
 *
 * BEGINNER EXPLANATION:
 * BlackVue cameras expose an unauthenticated local Wi-Fi clip list at `http://10.99.77.1/blackvue_vod.cgi`
 * where each line looks like `n:/Record/20261212_140500_NF.mp4,s:1000000`.
 * The suffix (`_NF` = Normal Front, `_NR` = Normal Rear, `_EF` = Event Front, `_PF` = Parking Front)
 * tells us which camera channel recorded the clip!
 */
class BlackVueDashCamProvider : DashCamProvider {
    override val driverType = DashCamDriverType.BLACKVUE_HTTP

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    override suspend fun probeAndListClips(
        profile: OverBoltHardwareProfile
    ): IiweyDashCamClient.DashCamConnectionStatus = withContext(Dispatchers.IO) {
        val cleanBase = profile.dashCamBaseUrl.ifBlank { driverType.defaultBaseUrl }.trimEnd('/')
        runCatching {
            val req = Request.Builder().url("$cleanBase/blackvue_vod.cgi").get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@use IiweyDashCamClient.DashCamConnectionStatus(
                        reachable = false,
                        message = "BlackVue responded HTTP ${resp.code} at $cleanBase. Connect phone to the BlackVue Wi-Fi hotspot first."
                    )
                }
                val body = resp.body?.string().orEmpty()
                val files = body.lineSequence()
                    .map { it.trim() }
                    .filter { it.startsWith("n:") }
                    .mapNotNull { line ->
                        val path = line.removePrefix("n:").substringBefore(",").trim()
                        if (!path.endsWith(".mp4", ignoreCase = true)) return@mapNotNull null
                        val fileName = path.substringAfterLast("/")
                        val channel = when {
                            fileName.contains("R.mp4", true) -> "REAR_1080P"
                            fileName.contains("I.mp4", true) -> "INTERIOR_CABIN"
                            else -> "FRONT_MAIN"
                        }
                        IiweyDashCamClient.DashCamRemoteFile(
                            fileName = fileName,
                            channelTag = channel,
                            downloadUrl = "$cleanBase$path"
                        )
                    }
                    .toList()

                IiweyDashCamClient.DashCamConnectionStatus(
                    reachable = true,
                    message = "Connected to ${profile.dashCamLabel} (BlackVue HTTP) — found ${files.size} clips.",
                    discoveredFiles = files
                )
            }
        }.getOrElse {
            IiweyDashCamClient.DashCamConnectionStatus(
                reachable = false,
                message = "${profile.dashCamLabel} offline at $cleanBase. Connect to the camera's Wi-Fi hotspot to sync clips."
            )
        }
    }

    override suspend fun requestLiveSnapshot(profile: OverBoltHardwareProfile): Result<String> {
        // BlackVue uses RTSP live view (/blackvue_live.cgi) rather than an HTTP trigger-snap command;
        // bookmarking still succeeds locally and pairs with phone CameraX snapshots.
        return Result.success("BlackVue bookmark logged locally (${profile.dashCamBaseUrl})")
    }
}

/**
 * Tinkerer / Generic HTTP Dash Cam adapter.
 *
 * BEGINNER EXPLANATION:
 * If you have a Raspberry Pi dash cam, MotionEyeOS box, ESP32-CAM, or any other HTTP-based
 * Wi-Fi dash cam, you can type your own Base URL, List Path, Snapshot Path, and Download Prefix
 * in Vault → Hardware Profile! This adapter scans the response body for `.mp4`, `.mov`, or `.mkv`
 * filenames (whether returned as HTML `<a href>`, XML, or JSON) so you can experiment without
 * editing a single line of Kotlin.
 */
class GenericHttpDashCamProvider : DashCamProvider {
    override val driverType = DashCamDriverType.GENERIC_HTTP_CUSTOM

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    override suspend fun probeAndListClips(
        profile: OverBoltHardwareProfile
    ): IiweyDashCamClient.DashCamConnectionStatus = withContext(Dispatchers.IO) {
        val cleanBase = profile.dashCamBaseUrl.ifBlank { driverType.defaultBaseUrl }.trimEnd('/')
        val listPath = profile.customDashCamListPath.let { if (it.startsWith("/")) it else "/$it" }
        val dlPrefix = profile.customDashCamDownloadPrefix.let { if (it.startsWith("/")) it else "/$it" }.trimEnd('/')

        runCatching {
            val req = Request.Builder().url("$cleanBase$listPath").get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@use IiweyDashCamClient.DashCamConnectionStatus(
                        reachable = false,
                        message = "${profile.dashCamLabel} returned HTTP ${resp.code} at $cleanBase$listPath."
                    )
                }
                val raw = resp.body?.string().orEmpty()
                val matches = Regex("""([A-Za-z0-9_\-.]+\.(?:mp4|mov|mkv))""", RegexOption.IGNORE_CASE)
                    .findAll(raw)
                    .map { it.groupValues[1] }
                    .distinct()
                    .toList()

                val files = matches.map { fileName ->
                    val tag = when {
                        fileName.contains("rear", true) || fileName.contains("_R", true) -> "REAR"
                        fileName.contains("cabin", true) || fileName.contains("in", true) -> "CABIN"
                        else -> "PRIMARY"
                    }
                    IiweyDashCamClient.DashCamRemoteFile(
                        fileName = fileName,
                        channelTag = tag,
                        downloadUrl = "$cleanBase$dlPrefix/$fileName"
                    )
                }

                IiweyDashCamClient.DashCamConnectionStatus(
                    reachable = true,
                    message = "Connected to ${profile.dashCamLabel} ($cleanBase$listPath) — discovered ${files.size} video files.",
                    discoveredFiles = files
                )
            }
        }.getOrElse { err ->
            IiweyDashCamClient.DashCamConnectionStatus(
                reachable = false,
                message = "${profile.dashCamLabel} unreachable at $cleanBase$listPath (${err.message ?: "offline"})."
            )
        }
    }

    override suspend fun requestLiveSnapshot(
        profile: OverBoltHardwareProfile
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanBase = profile.dashCamBaseUrl.ifBlank { driverType.defaultBaseUrl }.trimEnd('/')
        val snapPath = profile.customDashCamSnapshotPath.let { if (it.startsWith("/")) it else "/$it" }
        runCatching {
            val req = Request.Builder().url("$cleanBase$snapPath").get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Snapshot HTTP ${resp.code}")
                "${profile.dashCamLabel} snapshot triggered at $cleanBase$snapPath"
            }
        }
    }
}

/**
 * Phone-Only CameraX adapter for users who don't own an external Wi-Fi dash cam yet.
 */
class PhoneCameraOnlyDashCamProvider : DashCamProvider {
    override val driverType = DashCamDriverType.PHONE_CAMERAS_ONLY

    override suspend fun probeAndListClips(
        profile: OverBoltHardwareProfile
    ): IiweyDashCamClient.DashCamConnectionStatus {
        return IiweyDashCamClient.DashCamConnectionStatus(
            reachable = true,
            message = "Phone-Camera-Only profile active — Sentry Mode & Traffic Stop use this Android device's CameraX lenses directly (no external dash cam required).",
            discoveredFiles = emptyList()
        )
    }

    override suspend fun requestLiveSnapshot(profile: OverBoltHardwareProfile): Result<String> {
        return Result.success("Phone-Camera-Only mode: use Sentry Mode or Traffic Stop camera capture.")
    }
}

/**
 * Central registry mapping each `DashCamDriverType` to its live adapter implementation.
 * Contributors adding a new camera brand only need to add one line in `resolve()`.
 */
class DashCamProviderRegistry(
    private val iiweyClient: IiweyDashCamClient = IiweyDashCamClient()
) {
    private val novatekProvider = NovatekIiweyDashCamProvider(iiweyClient)
    private val blackVueProvider = BlackVueDashCamProvider()
    private val genericHttpProvider = GenericHttpDashCamProvider()
    private val phoneOnlyProvider = PhoneCameraOnlyDashCamProvider()

    fun resolve(driverType: DashCamDriverType): DashCamProvider = when (driverType) {
        DashCamDriverType.NOVATEK_IIWEY_HTTP -> novatekProvider
        DashCamDriverType.BLACKVUE_HTTP -> blackVueProvider
        DashCamDriverType.GENERIC_HTTP_CUSTOM -> genericHttpProvider
        DashCamDriverType.PHONE_CAMERAS_ONLY -> phoneOnlyProvider
    }
}
