package com.example.overbolt.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.overbolt.domain.AutoTripDaemonPhase
import com.example.overbolt.domain.GeofenceTagRole
import com.example.overbolt.ui.OverBoltViewModel
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * LOW-POWER BACKGROUND GEOFENCE & BLUETOOTH AUTO-TRIP CONTROL CARD (TRIPS SCREEN)
 * =========================================================================================
 */
@Composable
fun BackgroundAutoTripAndGeofenceCard(
    viewModel: OverBoltViewModel,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val autoState by viewModel.autoTripState.collectAsStateWithLifecycle()
    val savedTags by viewModel.savedGeofenceTags.collectAsStateWithLifecycle()

    var expandedConfig by remember { mutableStateOf(false) }
    var manualCoordsMode by remember { mutableStateOf(false) }
    var newTagLabel by remember { mutableStateOf("") }
    var newTagRole by remember { mutableStateOf(GeofenceTagRole.WORK) }
    var newTagRadiusText by remember { mutableStateOf("85") }
    var manualLatText by remember { mutableStateOf("") }
    var manualLngText by remember { mutableStateOf("") }
    var btTriggersDraft by remember(settings.carBluetoothTriggerNamesCsv) {
        mutableStateOf(settings.carBluetoothTriggerNamesCsv)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshAutoTripPermissions()
    }

    val phaseColor = when (autoState.phase) {
        AutoTripDaemonPhase.ACTIVE_RECORDING -> RegenEmerald
        AutoTripDaemonPhase.GRACE_DEBOUNCE -> ThermalAmber
        AutoTripDaemonPhase.LOW_POWER_STANDBY -> BoltElectricCyan
        AutoTripDaemonPhase.DISABLED -> CockpitTextDim
    }
    val phaseBadgeText = when (autoState.phase) {
        AutoTripDaemonPhase.ACTIVE_RECORDING -> "AUTO-RECORDING"
        AutoTripDaemonPhase.GRACE_DEBOUNCE -> "GRACE ${autoState.graceRemainingSeconds}s"
        AutoTripDaemonPhase.LOW_POWER_STANDBY -> "LOW-POWER STANDBY"
        AutoTripDaemonPhase.DISABLED -> "PAUSED"
    }

    CockpitCard(
        borderColor = phaseColor.copy(alpha = 0.65f),
        modifier = modifier.testTag("auto_trip_geofence_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Low-Power Auto-Trip & Geofence Watch", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = autoState.triggerReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )
            }
            Switch(
                checked = settings.autoBackgroundTripEnabled,
                onCheckedChange = { enabled ->
                    viewModel.updateSettings { it.copy(autoBackgroundTripEnabled = enabled) }
                },
                modifier = Modifier.testTag("toggle_auto_background_trip")
            )
        }

        // Status chips row: Daemon phase, Bluetooth Car link, Current Geofence Anchor
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = ElevatedGunmetal,
                border = BorderStroke(1.dp, phaseColor)
            ) {
                Text(
                    text = phaseBadgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = phaseColor,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = ElevatedGunmetal,
                border = BorderStroke(
                    1.dp,
                    if (autoState.connectedCarBluetoothName != null) RegenEmerald else HairlineSlateBorder
                )
            ) {
                Text(
                    text = autoState.connectedCarBluetoothName?.let { "BT: $it" } ?: "BT: Waiting for Car",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (autoState.connectedCarBluetoothName != null) RegenEmerald else CockpitTextSecondary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = ElevatedGunmetal,
                border = BorderStroke(
                    1.dp,
                    if (autoState.currentGeofenceTag != null) ArbitrageGold else HairlineSlateBorder
                )
            ) {
                Text(
                    text = autoState.currentGeofenceTag?.let { "Tag: ${it.label}" }
                        ?: "Geofence: ${savedTags.size} saved",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (autoState.currentGeofenceTag != null) ArbitrageGold else CockpitTextSecondary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        if (!autoState.hasLocationPermission || !autoState.hasBluetoothPermission) {
            FilledTonalButton(
                onClick = {
                    val perms = buildList {
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            add(Manifest.permission.BLUETOOTH_CONNECT)
                            add(Manifest.permission.BLUETOOTH_SCAN)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }.toTypedArray()
                    permissionLauncher.launch(perms)
                },
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("grant_auto_trip_permissions_btn")
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "Grant Permissions", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Grant Location & Bluetooth for Auto-Trips")
            }
        }

        if (autoState.phase == AutoTripDaemonPhase.ACTIVE_RECORDING ||
            autoState.phase == AutoTripDaemonPhase.GRACE_DEBOUNCE
        ) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = ElevatedGunmetal,
                border = BorderStroke(1.dp, RegenEmerald.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "Active Drive: %.2f GPS mi • %d breadcrumbs",
                                autoState.accumulatedGpsMiles,
                                autoState.breadcrumbCount
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = RegenEmerald
                        )
                        Text(
                            text = "Start Tag: ${autoState.departureGeofenceTag?.label ?: "Auto Departure"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CockpitTextSecondary
                        )
                    }
                    Button(
                        onClick = { viewModel.finishBackgroundTripImmediately() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RegenEmerald,
                            contentColor = CarbonObsidian
                        ),
                        modifier = Modifier.height(48.dp).testTag("finish_auto_trip_now_btn")
                    ) {
                        Text("Save Now", maxLines = 1)
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { expandedConfig = !expandedConfig },
                modifier = Modifier.weight(1.2f).height(48.dp).testTag("toggle_geofence_setup_btn")
            ) {
                Icon(
                    if (expandedConfig) Icons.Default.ExpandLess else Icons.Default.PinDrop,
                    contentDescription = "Configure Geofences & Bluetooth",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (expandedConfig) "Hide Geofence Setup" else "Geofences & BT (${savedTags.size})",
                    maxLines = 1
                )
            }
            if (autoState.phase == AutoTripDaemonPhase.LOW_POWER_STANDBY) {
                FilledTonalButton(
                    onClick = { viewModel.startManualBackgroundTripNow() },
                    modifier = Modifier.weight(0.85f).height(48.dp).testTag("start_auto_trip_manual_btn")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Start Auto-Trip", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Start", maxLines = 1)
                }
            }
        }

        AnimatedVisibility(visible = expandedConfig) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HorizontalDivider(color = HairlineSlateBorder)
                Text(
                    text = "Pin Local Geofence Tag (100% On-Device, Zero Cloud)",
                    style = MaterialTheme.typography.labelMedium,
                    color = BoltElectricCyan
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GeofenceTagRole.entries.forEach { role ->
                        FilterChip(
                            selected = newTagRole == role,
                            onClick = { newTagRole = role },
                            label = { Text(role.displayTitle, maxLines = 1, softWrap = false) },
                            modifier = Modifier.testTag("geofence_role_${role.name.lowercase()}")
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newTagLabel,
                        onValueChange = { newTagLabel = it },
                        label = { Text("Tag Name (e.g. Work Lot / Home)") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f).testTag("geofence_label_input")
                    )
                    OutlinedTextField(
                        value = newTagRadiusText,
                        onValueChange = { newTagRadiusText = it },
                        label = { Text("Radius m") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(0.7f).testTag("geofence_radius_input")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = autoState.lastKnownLat?.let { lat ->
                            String.format(Locale.US, "Current Fix: %.4f, %.4f", lat, autoState.lastKnownLng ?: 0.0)
                        } ?: "No live GPS fix cached yet",
                        style = MaterialTheme.typography.labelSmall,
                        color = CockpitTextDim
                    )
                    TextButton(
                        onClick = { manualCoordsMode = !manualCoordsMode },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(if (manualCoordsMode) "Use Current GPS" else "Enter Lat/Lng")
                    }
                }

                if (manualCoordsMode) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = manualLatText,
                            onValueChange = { manualLatText = it },
                            label = { Text("Latitude") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("geofence_manual_lat_input")
                        )
                        OutlinedTextField(
                            value = manualLngText,
                            onValueChange = { manualLngText = it },
                            label = { Text("Longitude") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("geofence_manual_lng_input")
                        )
                    }
                }

                Button(
                    onClick = {
                        viewModel.pinGeofenceTag(
                            label = newTagLabel,
                            role = newTagRole,
                            radiusMeters = newTagRadiusText.toIntOrNull() ?: 85,
                            manualLat = if (manualCoordsMode) manualLatText.toDoubleOrNull() else null,
                            manualLng = if (manualCoordsMode) manualLngText.toDoubleOrNull() else null
                        )
                        newTagLabel = ""
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("pin_geofence_tag_btn")
                ) {
                    Icon(Icons.Default.AddLocationAlt, contentDescription = "Pin Geofence", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pin Local Geofence Anchor")
                }

                if (savedTags.isNotEmpty()) {
                    savedTags.forEach { tag ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = ElevatedGunmetal,
                            border = BorderStroke(1.dp, HairlineSlateBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${tag.label} • ${tag.role.displayTitle} (${tag.radiusMeters}m)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = BoltElectricCyan
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.4f, %.4f", tag.latitude, tag.longitude),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CockpitTextDim
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.removeGeofenceTag(tag.id) },
                                    modifier = Modifier.size(48.dp).testTag("delete_geofence_${tag.id}")
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Geofence", tint = CockpitTextDim)
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = HairlineSlateBorder)
                Text(
                    text = "Bluetooth Auto-Wake & IRS Pub 463 Rules",
                    style = MaterialTheme.typography.labelMedium,
                    color = ArbitrageGold
                )

                OutlinedTextField(
                    value = btTriggersDraft,
                    onValueChange = { btTriggersDraft = it },
                    label = { Text("Car / Adapter Bluetooth Names (CSV)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("car_bt_triggers_input")
                )
                OutlinedButton(
                    onClick = {
                        viewModel.updateSettings { it.copy(carBluetoothTriggerNamesCsv = btTriggersDraft.trim()) }
                        viewModel.postStatus("Saved Car Bluetooth auto-trip trigger names.")
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_car_bt_triggers_btn")
                ) {
                    Text("Save Bluetooth Trigger Names")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Connect Vgate 2S on Car Bluetooth", style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = "Starts Classic SPP/BLE Vgate scan when car audio pairs",
                            style = MaterialTheme.typography.labelSmall,
                            color = CockpitTextDim
                        )
                    }
                    Switch(
                        checked = settings.autoConnectVgateOnCarBt,
                        onCheckedChange = { on ->
                            viewModel.updateSettings { it.copy(autoConnectVgateOnCarBt = on) }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("IRS Pub 463 Qualified Home Office", style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = "Tags Home ↔ Work legs as BUSINESS instead of COMMUTE",
                            style = MaterialTheme.typography.labelSmall,
                            color = CockpitTextDim
                        )
                    }
                    Switch(
                        checked = settings.homeOfficeQualified,
                        onCheckedChange = { on ->
                            viewModel.updateSettings { it.copy(homeOfficeQualified = on) }
                        },
                        modifier = Modifier.testTag("toggle_home_office_qualified")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Stamp Overnight Geofence Custody Day", style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = "Stamps SHA-256 day when parked inside Overnight tag (20:00–06:00)",
                            style = MaterialTheme.typography.labelSmall,
                            color = CockpitTextDim
                        )
                    }
                    Switch(
                        checked = settings.autoStampOvernightGeofence,
                        onCheckedChange = { on ->
                            viewModel.updateSettings { it.copy(autoStampOvernightGeofence = on) }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Errand Grace Debounce: ${settings.gracePeriodMinutes} min",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = {
                                val next = (settings.gracePeriodMinutes - 1).coerceAtLeast(1)
                                viewModel.updateSettings { it.copy(gracePeriodMinutes = next) }
                            },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("-1m")
                        }
                        OutlinedButton(
                            onClick = {
                                val next = (settings.gracePeriodMinutes + 1).coerceAtMost(30)
                                viewModel.updateSettings { it.copy(gracePeriodMinutes = next) }
                            },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("+1m")
                        }
                    }
                }
            }
        }
    }
}

/**
 * =========================================================================================
 * WATCH CONNECTIVITY & DATA RECEIPT CONFIRMATION BLOCK (BOTTOM OF TRIPS SCREEN)
 * =========================================================================================
 *
 * Confirms live loopback bridge availability (`127.0.0.1:<port>`), token protection,
 * packet/command receipt counters, round-trip latency, armed `T0`/`T1` shift status, and a
 * rolling audit log of data packets received from the Amazfit Balance 2 watch or simulator.
 */
@Composable
fun WatchConnectivityAndReceiptCard(
    viewModel: OverBoltViewModel,
    onOpenWatchSimulator: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val watchRunning by viewModel.watchBridgeRunning.collectAsStateWithLifecycle()
    val watchStatus by viewModel.watchConnectivityStatus.collectAsStateWithLifecycle()
    val armedShift by viewModel.armedShiftState.collectAsStateWithLifecycle()

    val timeFmt = remember { SimpleDateFormat("h:mm:ss a", Locale.US) }
    val lastSyncLabel = remember(watchStatus.lastPacketEpochMs) {
        if (watchStatus.lastPacketEpochMs > 0L) {
            timeFmt.format(Date(watchStatus.lastPacketEpochMs))
        } else {
            "Awaiting first packet"
        }
    }

    val borderAccent = when {
        !watchRunning -> ThermalAmber
        watchStatus.totalPacketsReceived > 0 -> RegenEmerald
        else -> BoltElectricCyan
    }

    CockpitCard(
        borderColor = borderAccent.copy(alpha = 0.7f),
        modifier = modifier.testTag("trips_watch_connectivity_receipt_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Amazfit Watch Connectivity & Data Receipt", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (watchRunning) {
                        "Loopback ONLINE • 127.0.0.1:${settings.watchBridgePort} • Last Rx: $lastSyncLabel"
                    } else {
                        "Watch Bridge OFFLINE • Tap Verify Link to start loopback server"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (watchRunning) RegenEmerald else ThermalAmber
                )
            }
            Icon(
                Icons.Default.Watch,
                contentDescription = "Watch Connectivity Status",
                tint = if (watchRunning) RegenEmerald else ThermalAmber
            )
        }

        // Key Receipt Counters Grid
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TelemetryStatTile(
                label = "Packets Rx",
                value = "${watchStatus.totalPacketsReceived}",
                accentColor = if (watchStatus.totalPacketsReceived > 0) RegenEmerald else BoltElectricCyan,
                subtext = "${watchStatus.totalCommandsReceived} cmds • ${watchStatus.authFailuresCount} auth err",
                modifier = Modifier.weight(1f)
            )
            TelemetryStatTile(
                label = "Shift & Latency",
                value = when {
                    armedShift.t1ChargePluggedUtc != null -> "T1 PLUGGED"
                    armedShift.armed -> "T0 ARMED"
                    watchStatus.lastLatencyMs != null -> "${watchStatus.lastLatencyMs} ms"
                    else -> "READY"
                },
                accentColor = if (armedShift.armed) ArbitrageGold else BoltElectricCyan,
                subtext = if (settings.watchBridgeToken.isNotBlank()) "Token Auth ON" else "Local Loopback",
                modifier = Modifier.weight(1f)
            )
        }

        // Last Verified Payload Receipt Box + Watch Version Comparison
        Surface(
            shape = MaterialTheme.shapes.small,
            color = ElevatedGunmetal,
            border = BorderStroke(
                1.dp,
                if (watchStatus.isWatchUpdateAvailable) ThermalAmber else HairlineSlateBorder
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Latest Receipt: [${watchStatus.lastSource}] ${watchStatus.lastEndpoint}",
                    style = MaterialTheme.typography.labelSmall,
                    color = BoltElectricCyan
                )
                Text(
                    text = watchStatus.lastPayloadSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextPrimary
                )
                val bundledText = watchStatus.bundledWatchVersionName?.let { n ->
                    watchStatus.bundledWatchVersionCode?.let { c -> "v$n (#$c)" } ?: "v$n"
                } ?: "--"
                val watchText = watchStatus.connectedWatchVersionName?.let { n ->
                    watchStatus.connectedWatchVersionCode?.let { c -> "v$n (#$c)" } ?: "v$n"
                } ?: "Awaiting watch header"
                Text(
                    text = if (watchStatus.isWatchUpdateAvailable) {
                        "WATCH UPDATE READY: Balance 2 $watchText -> APK Bundled $bundledText"
                    } else {
                        "Watch Build: $watchText • Bundled ZPK: $bundledText"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (watchStatus.isWatchUpdateAvailable) ThermalAmber else CockpitTextDim
                )
            }
        }

        // Recent Watch Packet Audit Trail (last 4 packets)
        if (watchStatus.recentReceipts.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Verified Watch Data Stream (${watchStatus.recentReceipts.size} recent):",
                    style = MaterialTheme.typography.labelSmall,
                    color = CockpitTextSecondary
                )
                watchStatus.recentReceipts.take(4).forEach { entry ->
                    val entryTime = remember(entry.timestampEpochMs) {
                        timeFmt.format(Date(entry.timestampEpochMs))
                    }
                    val codeColor = if (entry.statusCode in 200..299) RegenEmerald else ThermalAmber
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$entryTime • ${entry.summary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CockpitTextPrimary,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "HTTP ${entry.statusCode}",
                            style = MaterialTheme.typography.labelSmall,
                            color = codeColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Action Row: 1-Tap Loopback Ping Verification, Arm T0 Shift, Open Watch Simulator
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.verifyWatchBridgeLoopback() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = RegenEmerald,
                    contentColor = CarbonObsidian
                ),
                modifier = Modifier.weight(1.25f).height(48.dp).testTag("verify_watch_link_ping_btn")
            ) {
                Icon(Icons.Default.NetworkCheck, contentDescription = "Verify Watch Link", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Verify Link", maxLines = 1)
            }
            OutlinedButton(
                onClick = { viewModel.armWorkShift() },
                modifier = Modifier.weight(0.95f).height(48.dp).testTag("trips_arm_t0_shift_btn")
            ) {
                Text("Arm T0", maxLines = 1)
            }
            FilledTonalButton(
                onClick = onOpenWatchSimulator,
                modifier = Modifier.weight(1f).height(48.dp).testTag("trips_open_watch_sim_btn")
            ) {
                Icon(Icons.Default.Watch, contentDescription = "Open Watch Simulator", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Sim", maxLines = 1)
            }
        }
    }
}
