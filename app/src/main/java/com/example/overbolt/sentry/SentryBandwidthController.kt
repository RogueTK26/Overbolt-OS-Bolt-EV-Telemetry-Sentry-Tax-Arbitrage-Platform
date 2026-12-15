package com.example.overbolt.sentry

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.overbolt.data.prefs.OverBoltSettings
import java.util.Locale

/**
 * =========================================================================================
 * OVERBOLT OS — GLOBAL BANDWIDTH POLICY & UNLIMITED SIM PRIORITY DATA GUARD
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Car cameras and live streams can burn through a limited cellular data plan in hours if
 * left unchecked. This controller acts as the single "traffic cop" for EVERY upload in the
 * app by querying Android's `ConnectivityManager` (`NET_CAPABILITY_NOT_METERED`) before
 * transmitting any bytes:
 *
 *   1. Conservative / Wi-Fi-First Mode (Default):
 *      Routine Sentry snapshots, motion photos, and backups stay safely queued in the local
 *      Room SQLite outbox until the phone reaches Home/Work Wi-Fi or syncs to your Primary
 *      Phone. Cellular data is STRICTLY reserved for real Theft Emergencies & Traffic Stops.
 *
 *   2. High-Bandwidth / Unlimited SIM Mode (e.g., Mint Mobile with X GB high-speed priority):
 *      Unlocks instant cellular snapshots, continuous rolling cloud backup, and on-demand
 *      Live View / Live Listen. As your monthly meter approaches your priority limit (default
 *      85% of e.g. 40 GB), it automatically steps down video bitrate (720p -> 480p) and
 *      pauses bulk backups so your carrier never throttles emergency alerts!
 */
enum class OverBoltTransferClass {
    ROUTINE_SNAPSHOT,
    MOTION_PHOTO,
    CONTINUOUS_BACKUP,
    LIVE_VIEW_STREAM,
    THEFT_EMERGENCY_CLIP,
    TRAFFIC_STOP_EMERGENCY
}

enum class BandwidthAction {
    SEND_NOW_WIFI,
    SEND_NOW_CELLULAR_HIGH_BW,
    SEND_NOW_CELLULAR_EMERGENCY,
    QUEUE_FOR_WIFI
}

data class NetworkTransportSnapshot(
    val isConnected: Boolean,
    val isUnmeteredWifi: Boolean,
    val isCellular: Boolean,
    val transportLabel: String
)

data class BandwidthDecision(
    val action: BandwidthAction,
    val recommendedBitrateLabel: String,
    val reason: String,
    val countsAgainstCellularCap: Boolean
)

class SentryBandwidthController(private val context: Context) {

    fun inspectNetwork(): NetworkTransportSnapshot = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return@runCatching NetworkTransportSnapshot(false, false, false, "Offline")
        val activeNetwork = cm.activeNetwork
            ?: return@runCatching NetworkTransportSnapshot(false, false, false, "Offline")
        val caps = cm.getNetworkCapabilities(activeNetwork)
            ?: return@runCatching NetworkTransportSnapshot(false, false, false, "Offline")

        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isUnmetered = isWifi || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

        val label = when {
            !hasInternet -> "Offline"
            isWifi -> "Wi-Fi (Unmetered)"
            isCellular -> "Cellular Data"
            else -> "Connected"
        }
        NetworkTransportSnapshot(
            isConnected = hasInternet,
            isUnmeteredWifi = hasInternet && isUnmetered,
            isCellular = hasInternet && isCellular && !isUnmetered,
            transportLabel = label
        )
    }.getOrElse {
        NetworkTransportSnapshot(false, false, false, "Offline")
    }

    fun usedPriorityGb(settings: OverBoltSettings): Double {
        return settings.monthlyCellularBytesUsed / (1024.0 * 1024.0 * 1024.0)
    }

    fun usedPriorityPercent(settings: OverBoltSettings): Double {
        val cap = settings.monthlyPriorityCapGb.coerceAtLeast(1.0)
        return ((usedPriorityGb(settings) / cap) * 100.0).coerceAtLeast(0.0)
    }

    fun isSoftThrottled(settings: OverBoltSettings): Boolean {
        return settings.highBandwidthModeEnabled &&
            usedPriorityPercent(settings) >= settings.softThrottlePercent.toDouble()
    }

    fun isLiveViewAllowedNow(settings: OverBoltSettings): Pair<Boolean, String> {
        val net = inspectNetwork()
        if (!net.isConnected) return false to "Offline — waiting for Wi-Fi or cellular"
        if (net.isUnmeteredWifi) return true to "Allowed via unmetered Wi-Fi (720p)"
        if (!settings.highBandwidthModeEnabled) {
            return false to "Enable High-Bandwidth Data Mode (Unlimited SIM) for cellular Live View/Listen"
        }
        if (!settings.liveViewListenEnabled) {
            return false to "Live View/Listen toggle is turned off in Data Mode settings"
        }
        return if (isSoftThrottled(settings)) {
            true to "Allowed at 480p eco-bitrate (reached ${settings.softThrottlePercent}% priority cap)"
        } else {
            true to "Allowed at 720p HD on High-Bandwidth Unlimited SIM"
        }
    }

    fun evaluate(
        transferClass: OverBoltTransferClass,
        settings: OverBoltSettings
    ): BandwidthDecision {
        val net = inspectNetwork()
        if (!net.isConnected) {
            return BandwidthDecision(
                action = BandwidthAction.QUEUE_FOR_WIFI,
                recommendedBitrateLabel = "Local Queue",
                reason = "No active internet — safely queued in local Room outbox.",
                countsAgainstCellularCap = false
            )
        }

        if (net.isUnmeteredWifi) {
            return BandwidthDecision(
                action = BandwidthAction.SEND_NOW_WIFI,
                recommendedBitrateLabel = "1080p/720p Full",
                reason = "Unmetered Wi-Fi detected — dispatching immediately.",
                countsAgainstCellularCap = false
            )
        }

        // Cellular path: Emergencies ALWAYS go through immediately regardless of mode or soft cap!
        if (transferClass == OverBoltTransferClass.TRAFFIC_STOP_EMERGENCY ||
            transferClass == OverBoltTransferClass.THEFT_EMERGENCY_CLIP
        ) {
            return BandwidthDecision(
                action = BandwidthAction.SEND_NOW_CELLULAR_EMERGENCY,
                recommendedBitrateLabel = "720p Priority Emergency",
                reason = "Emergency override — dispatching over cellular immediately.",
                countsAgainstCellularCap = true
            )
        }

        // Conservative / Wi-Fi-First Mode blocks non-emergency cellular traffic
        if (!settings.highBandwidthModeEnabled) {
            return BandwidthDecision(
                action = BandwidthAction.QUEUE_FOR_WIFI,
                recommendedBitrateLabel = "Wi-Fi Outbox",
                reason = "Wi-Fi-First Mode active — queued until Home/Work Wi-Fi or Primary Phone sync.",
                countsAgainstCellularCap = false
            )
        }

        val softThrottled = isSoftThrottled(settings)
        return when (transferClass) {
            OverBoltTransferClass.CONTINUOUS_BACKUP -> {
                if (!settings.continuousBackupEnabled || softThrottled) {
                    BandwidthDecision(
                        action = BandwidthAction.QUEUE_FOR_WIFI,
                        recommendedBitrateLabel = "Deferred (${settings.softThrottlePercent}% Cap)",
                        reason = if (softThrottled) {
                            "Reached ${settings.softThrottlePercent}% of ${formatGb(settings.monthlyPriorityCapGb)} priority cap — pausing bulk backup until Wi-Fi."
                        } else {
                            "Continuous cellular backup toggle is OFF."
                        },
                        countsAgainstCellularCap = false
                    )
                } else {
                    BandwidthDecision(
                        action = BandwidthAction.SEND_NOW_CELLULAR_HIGH_BW,
                        recommendedBitrateLabel = "720p High-BW",
                        reason = "High-Bandwidth Unlimited SIM active — syncing continuous backup.",
                        countsAgainstCellularCap = true
                    )
                }
            }
            OverBoltTransferClass.LIVE_VIEW_STREAM -> {
                if (!settings.liveViewListenEnabled) {
                    BandwidthDecision(
                        action = BandwidthAction.QUEUE_FOR_WIFI,
                        recommendedBitrateLabel = "Disabled",
                        reason = "Live View/Listen toggle is OFF.",
                        countsAgainstCellularCap = false
                    )
                } else {
                    BandwidthDecision(
                        action = BandwidthAction.SEND_NOW_CELLULAR_HIGH_BW,
                        recommendedBitrateLabel = if (softThrottled) "480p Eco-Stream" else "720p HD Live",
                        reason = if (softThrottled) {
                            "Soft-throttle active (>=${settings.softThrottlePercent}% priority cap) — stepped down to 480p."
                        } else {
                            "High-Bandwidth Unlimited SIM — streaming 720p HD live."
                        },
                        countsAgainstCellularCap = true
                    )
                }
            }
            OverBoltTransferClass.ROUTINE_SNAPSHOT,
            OverBoltTransferClass.MOTION_PHOTO -> {
                BandwidthDecision(
                    action = BandwidthAction.SEND_NOW_CELLULAR_HIGH_BW,
                    recommendedBitrateLabel = if (softThrottled) "Compressed JPEG (60%)" else "HD JPEG (85%)",
                    reason = "High-Bandwidth Unlimited SIM — pushing Sentry photo immediately.",
                    countsAgainstCellularCap = true
                )
            }
            OverBoltTransferClass.THEFT_EMERGENCY_CLIP,
            OverBoltTransferClass.TRAFFIC_STOP_EMERGENCY -> BandwidthDecision(
                action = BandwidthAction.SEND_NOW_CELLULAR_EMERGENCY,
                recommendedBitrateLabel = "Priority",
                reason = "Emergency dispatch.",
                countsAgainstCellularCap = true
            )
        }
    }

    companion object {
        fun formatGb(gb: Double): String = String.format(Locale.US, "%.2f GB", gb)

        fun formatBytes(bytes: Long): String {
            return when {
                bytes >= 1024L * 1024L * 1024L ->
                    String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
                bytes >= 1024L * 1024L ->
                    String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
                bytes >= 1024L ->
                    String.format(Locale.US, "%.0f KB", bytes / 1024.0)
                else -> "$bytes B"
            }
        }
    }
}
