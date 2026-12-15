package com.example.overbolt.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.overbolt.ui.OverBoltViewModel
import com.example.overbolt.ui.components.CockpitCard
import com.example.overbolt.ui.components.TelemetryStatTile
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * TAB 5: IIWEY N5 4-CHANNEL DASH CAM STUDIO & LILYGO ESP32-S3 SENTRY BRIDGE
 * =========================================================================================
 */
@Composable
fun DashCamStudioScreen(
    viewModel: OverBoltViewModel,
    modifier: Modifier = Modifier
) {
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hwProfile by viewModel.activeHardwareProfile.collectAsStateWithLifecycle()
    val clips by viewModel.dashCamClips.collectAsStateWithLifecycle()
    val camStatus by viewModel.dashCamStatus.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Dash Cam & Sentry Studio", style = MaterialTheme.typography.headlineLarge)
            Text(
                text = "${hwProfile.dashCamLabel}${if (hwProfile.dashCamBaseUrl.isNotBlank()) " (${hwProfile.dashCamBaseUrl})" else ""} • ${hwProfile.vehicleDisplayName}",
                style = MaterialTheme.typography.bodySmall,
                color = CockpitTextSecondary
            )
        }

        // 1. ACTIVE PROFILE DASH CAM WI-FI CONTROL CARD (Default = IIWEY N5 4-Channel)
        item {
            CockpitCard(borderColor = BoltElectricCyan.copy(alpha = 0.6f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Videocam, contentDescription = "Active Dash Cam", tint = BoltElectricCyan)
                        Text(hwProfile.dashCamLabel, style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = if (camStatus?.reachable == true) "ONLINE" else "PARK SYNC",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (camStatus?.reachable == true) RegenEmerald else ThermalAmber,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Text(
                    text = camStatus?.message ?: hwProfile.dashCamDriver.helperHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.probeIiweyDashCam() },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).testTag("probe_iiwey_btn")
                    ) {
                        Icon(Icons.Default.WifiFind, contentDescription = "Sync Dash Cam", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sync Cam Clips")
                    }
                    OutlinedButton(
                        onClick = { viewModel.captureIiweySnapshotAndLogClip() },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).testTag("bookmark_dashcam_event_btn")
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = "Bookmark Event", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Snap / Bookmark")
                    }
                }

                // Show discovered remote MP4 files if IIWEY N5 is currently reachable
                camStatus?.discoveredFiles?.take(5)?.forEach { file ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = ElevatedGunmetal,
                        border = BorderStroke(1.dp, HairlineSlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.fileName, style = MaterialTheme.typography.titleSmall)
                                Text(file.channelTag, style = MaterialTheme.typography.labelSmall, color = BoltElectricCyan)
                            }
                            Icon(Icons.Default.DownloadForOffline, contentDescription = "Remote File", tint = RegenEmerald)
                        }
                    }
                }
            }
        }

        // 2. LILYGO T-SIM7080G ESP32-S3 + 1NCE 10-YR SENTRY BRIDGE CARD
        item {
            CockpitCard(borderColor = RegenEmerald.copy(alpha = 0.55f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Router, contentDescription = "ESP32 Sentry Bridge", tint = RegenEmerald)
                        Text("LILYGO ESP32-S3 Sentry Bridge", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "Wi-Fi / LTE-M",
                        style = MaterialTheme.typography.labelSmall,
                        color = RegenEmerald,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryStatTile(
                        label = "12V Guard",
                        value = if (telemetry.aux12vVolts > 0.5) String.format(Locale.US, "%.2fV", telemetry.aux12vVolts) else "12.2V Min",
                        accentColor = if (telemetry.aux12vVolts in 1.0..12.1) FaultCrimson else RegenEmerald,
                        subtext = "Auto-cutoff safe",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = "Bridge Endpoint",
                        value = "ESP32-S3",
                        accentColor = BoltElectricCyan,
                        subtext = settings.esp32BridgeBaseUrl.removePrefix("http://"),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.triggerEsp32Action("/api/iiwey-wake", "Wake IIWEY Wi-Fi") },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).testTag("esp32_wake_iiwey_btn")
                    ) {
                        Text("Wake IIWEY Wi-Fi", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { viewModel.triggerEsp32Action("/api/sentry-snapshot", "Sentry 35KB Photo") },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).testTag("esp32_sentry_snap_btn")
                    ) {
                        Text("Sentry Photo", style = MaterialTheme.typography.labelMedium)
                    }
                }

                OutlinedButton(
                    onClick = { viewModel.triggerEsp32Action("/api/remote-start", "Remote Climate Start") },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().testTag("studio_esp32_remote_start_btn")
                ) {
                    Icon(Icons.Default.AcUnit, contentDescription = "Remote Start", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Trigger Bolt Remote Start (Key-Fob Relay / SW-CAN)")
                }

                Text(
                    text = "Repo includes ready-to-flash firmware/OverBolt_ESP32S3_SentryBridge.ino & watch/amazfit-balance-2/ Zepp OS 4.x wrist app!",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextDim
                )
            }
        }

        // 3. LINKED OBD2 TELEMETRY BLACK-BOX CLIPS
        item {
            Text("OBD2-Linked Dash Cam Events (${clips.size})", style = MaterialTheme.typography.titleLarge)
        }

        if (clips.isEmpty()) {
            item {
                CockpitCard {
                    Text(
                        text = "No hard-braking (>0.6G) or bookmarked IIWEY N5 clips yet. Tap 'Snap / Bookmark' above to stamp current Bolt speed, brake kPa, and G-force onto a clip record.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary
                    )
                }
            }
        } else {
            items(clips, key = { it.id }) { clip ->
                val dateStr = SimpleDateFormat("MMM d, yyyy • h:mm:ss a", Locale.US).format(Date(clip.timestampEpochMs))
                CockpitCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(clip.triggerReason.replace("_", " "), style = MaterialTheme.typography.titleSmall, color = ThermalAmber)
                            Text(dateStr, style = MaterialTheme.typography.bodySmall, color = CockpitTextDim)
                        }
                        IconButton(onClick = { viewModel.deleteDashCamClip(clip) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Clip", tint = CockpitTextDim)
                        }
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = ElevatedGunmetal,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "HUD OVERLAY DATA: %.1f mph • Brake: %.0f kPa • Peak G: %.2f G",
                                clip.speedMphAtEvent,
                                clip.hydraulicBrakeKpaAtEvent,
                                clip.peakDecelerationG
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = BoltElectricCyan,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}
