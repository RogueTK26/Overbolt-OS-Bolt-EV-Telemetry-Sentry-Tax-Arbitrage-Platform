package com.example.overbolt.dashcam

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * =========================================================================================
 * OVERBOLT OS — IIWEY N5 4-CHANNEL DASH CAM 5GHz WI-FI HTTP CLIENT
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Your IIWEY N5 4-Channel Dash Cam (Front 2K + Left + Right + Rear 1080p) uses a Novatek/Allwinner
 * Wi-Fi media chipset that opens an embedded HTTP server at `http://192.168.1.254` whenever its
 * 5GHz hotspot is active (or woken up by our ESP32-S3 Sentry Bridge).
 *
 * This client uses standard Novatek HTTP commands:
 *   - `/?custom=1&cmd=3015` -> Lists recorded MP4 clips on the 128GB MicroSD card
 *   - `/?custom=1&cmd=1001` -> Captures a live JPEG Sentry snapshot
 *   - `/DCIM/Movie/<file>`  -> Downloads the 4-channel clip to pair with your OBD2 Black-Box HUD!
 */
class IiweyDashCamClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    data class DashCamRemoteFile(
        val fileName: String,
        val channelTag: String, // FRONT_2K, REAR_1080P, LEFT_CABIN, RIGHT_CABIN
        val downloadUrl: String
    )

    data class DashCamConnectionStatus(
        val reachable: Boolean,
        val message: String,
        val discoveredFiles: List<DashCamRemoteFile> = emptyList()
    )

    suspend fun probeAndListClips(baseUrl: String = "http://192.168.1.254"): DashCamConnectionStatus =
        withContext(Dispatchers.IO) {
            val cleanBase = baseUrl.trimEnd('/')
            runCatching {
                val req = Request.Builder()
                    .url("$cleanBase/?custom=1&cmd=3015")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@use DashCamConnectionStatus(
                            false,
                            "IIWEY N5 responded HTTP ${resp.code}. Ensure phone is on IIWEY 5GHz Wi-Fi (after parking)."
                        )
                    }
                    val xml = resp.body?.string().orEmpty()
                    val fileNames = Regex("<Name>([^<]+\\.MP4)</Name>", RegexOption.IGNORE_CASE)
                        .findAll(xml)
                        .map { it.groupValues[1] }
                        .toList()

                    val mapped = fileNames.map { name ->
                        val channel = when {
                            name.contains("_R", true) || name.contains("REAR", true) -> "REAR_1080P"
                            name.contains("_L", true) || name.contains("LEFT", true) -> "LEFT_CABIN"
                            name.contains("_I", true) || name.contains("RIGHT", true) -> "RIGHT_CABIN"
                            else -> "FRONT_2K"
                        }
                        DashCamRemoteFile(
                            fileName = name,
                            channelTag = channel,
                            downloadUrl = "$cleanBase/DCIM/Movie/$name"
                        )
                    }

                    DashCamConnectionStatus(
                        reachable = true,
                        message = "Connected to IIWEY N5 5GHz Wi-Fi — found ${mapped.size} MP4 clips.",
                        discoveredFiles = mapped
                    )
                }
            }.getOrElse {
                DashCamConnectionStatus(
                    reachable = false,
                    message = "IIWEY N5 offline at $cleanBase. Remember: AAWireless TWO+ occupies Wi-Fi while driving; sync clips after parking or via ESP32 Wi-Fi wake."
                )
            }
        }

    suspend fun requestLiveSnapshot(baseUrl: String = "http://192.168.1.254"): Result<String> =
        withContext(Dispatchers.IO) {
            val cleanBase = baseUrl.trimEnd('/')
            runCatching {
                val req = Request.Builder()
                    .url("$cleanBase/?custom=1&cmd=1001")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Snapshot HTTP ${resp.code}")
                    "IIWEY N5 Snapshot triggered at $cleanBase"
                }
            }
        }
}
