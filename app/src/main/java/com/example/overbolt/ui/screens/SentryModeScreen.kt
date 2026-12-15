package com.example.overbolt.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.overbolt.data.local.SentryDeliveryStatus
import com.example.overbolt.data.local.SentrySeverity
import com.example.overbolt.data.local.SentryTriggerType
import com.example.overbolt.sentry.SentryBandwidthController
import com.example.overbolt.sentry.SentrySensorAndGuardMonitor
import com.example.overbolt.ui.OverBoltViewModel
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * DEDICATED SCREEN: ADAPTIVE SENTRY MODE & GLOBAL HIGH-BANDWIDTH DATA MODE
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * This Jetpack Compose screen gives you one control center for:
 *   1. Global Data Mode (Wi-Fi-First Conservative vs. Unlimited SIM Priority Cap e.g. Mint Mobile).
 *   2. Adaptive Device Role (Primary Phone vs. In-Car Spare Node vs. Auto-Adaptive).
 *   3. Live CameraX Preview embedded inside Compose using `AndroidView { PreviewView(ctx) }`
 *      strictly after requesting the runtime `CAMERA` permission via `ActivityResultContracts`.
 *   4. False-Positive Shield (Trusted BLE devices + one-tap 10m/30m Family Pass for your daughter).
 *   5. Zero-Power Key Fob Hardware Lockout (controls the ESP32-S3 MOSFET power rail so a spare
 *      key hidden in the car cannot start the car unless explicitly energized).
 *   6. Local Room Outbox & Event Log (shows queued Wi-Fi snapshots vs. instant emergency alerts).
 */
@Composable
fun SentryModeScreen(
    viewModel: OverBoltViewModel,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val sentryEvents by viewModel.sentryEvents.collectAsStateWithLifecycle()
    val coord = viewModel.securityCoordinator
    val guardState by coord.hardwareGuardState.collectAsStateWithLifecycle()
    val cameraState by coord.cameraPipelineState.collectAsStateWithLifecycle()
    val netState by coord.networkSnapshot.collectAsStateWithLifecycle()
    val armCountdown by coord.armCountdownSeconds.collectAsStateWithLifecycle()
    val liveViewActive by coord.liveViewActive.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    var showConfigDrawer by remember { mutableStateOf(false) }
    var trustedBleInput by remember { mutableStateOf("") }
    var telegramTokenInput by remember(settings.telegramBotToken) { mutableStateOf(settings.telegramBotToken) }
    var telegramChatInput by remember(settings.telegramChatId) { mutableStateOf(settings.telegramChatId) }
    var discordUrlInput by remember(settings.discordWebhookUrl) { mutableStateOf(settings.discordWebhookUrl) }
    var priorityCapInput by remember(settings.monthlyPriorityCapGb) { mutableStateOf(settings.monthlyPriorityCapGb.toInt().toString()) }
    var spareUrlInput by remember(settings.sparePhoneSyncBaseUrl) { mutableStateOf(settings.sparePhoneSyncBaseUrl) }
    var disarmPinInput by remember(settings.sentryDisarmPin) { mutableStateOf(settings.sentryDisarmPin) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.CAMERA] == true) {
            coord.bindCamera(lifecycleOwner, null, useFront = false)
            viewModel.postStatus("CameraX bound for Adaptive Sentry Mode.")
        } else {
            viewModel.postStatus("Camera permission denied — Sentry continues in ESP32-S3 + Sensor mode.")
        }
    }

    val familyPassMin = SentrySensorAndGuardMonitor.familyPassRemainingMinutes(settings)
    val usedGb = coord.bandwidthController.usedPriorityGb(settings)
    val usedPct = coord.bandwidthController.usedPriorityPercent(settings)
    val softThrottled = coord.bandwidthController.isSoftThrottled(settings)
    val pendingOutboxCount = remember(sentryEvents) {
        sentryEvents.count { it.deliveryStatus == SentryDeliveryStatus.QUEUED_WIFI || it.deliveryStatus == SentryDeliveryStatus.FAILED_RETRY }
    }
    val timeFmt = remember { SimpleDateFormat("MMM d • h:mm a", Locale.US) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("sentry_back_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CockpitTextPrimary)
                        }
                    }
                    Column {
                        Text("ADAPTIVE SENTRY MODE", style = MaterialTheme.typography.headlineSmall, color = BoltElectricCyan)
                        Text(
                            text = "${settings.deviceRole.replace('_', ' ')} • ${netState.transportLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextSecondary
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (settings.sentryArmed) FaultCrimsonDark else SurfaceHighlight,
                    border = BorderStroke(1.dp, if (settings.sentryArmed) FaultCrimson else HairlineSlateBorder)
                ) {
                    Text(
                        text = when {
                            armCountdown > 0 -> "ARMING ${armCountdown}s"
                            settings.sentryArmed -> "ARMED"
                            else -> "STANDBY"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (settings.sentryArmed || armCountdown > 0) FaultCrimson else CockpitTextSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Custom CC0 Adaptive Sentry Mode Hero Art
        item {
            Image(
                painter = painterResource(id = R.drawable.hero_adaptive_sentry),
                contentDescription = "Adaptive Sentry Mode multi-sensor vehicle perimeter artwork",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(145.dp)
                    .clip(MaterialTheme.shapes.large)
            )
        }

        // 1. GLOBAL HIGH-BANDWIDTH DATA MODE CARD (Affects ALL Modes)
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = SlateCockpit,
                border = BorderStroke(
                    1.5.dp,
                    if (settings.highBandwidthModeEnabled) BoltElectricCyan else HairlineSlateBorder
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "GLOBAL HIGH-BANDWIDTH DATA MODE",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (settings.highBandwidthModeEnabled) BoltElectricCyan else CockpitTextPrimary
                            )
                            Text(
                                text = if (settings.highBandwidthModeEnabled)
                                    "Unlimited SIM Active (e.g., Mint Mobile) — Live View/Listen & continuous cellular sync unlocked"
                                else
                                    "Wi-Fi-First Mode — routine media waits for Wi-Fi; Theft & Traffic Stop still override cellular",
                                style = MaterialTheme.typography.bodySmall,
                                color = CockpitTextSecondary
                            )
                        }
                        Switch(
                            checked = settings.highBandwidthModeEnabled,
                            onCheckedChange = { coord.setHighBandwidthMode(it) },
                            modifier = Modifier.testTag("high_bandwidth_mode_switch")
                        )
                    }

                    if (settings.highBandwidthModeEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Priority Data: ${SentryBandwidthController.formatGb(usedGb)} / ${settings.monthlyPriorityCapGb.toInt()} GB",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = if (softThrottled) ThermalAmber else RegenEmerald
                                )
                                Text(
                                    text = if (softThrottled) "SOFT-THROTTLE (${settings.softThrottlePercent}%)" else "${usedPct.toInt()}% used",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (softThrottled) ThermalAmber else CockpitTextSecondary
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (usedPct / 100.0).toFloat().coerceIn(0f, 1f) },
                                color = if (softThrottled) ThermalAmber else BoltElectricCyan,
                                trackColor = SurfaceHighlight,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = priorityCapInput,
                                    onValueChange = { priorityCapInput = it.filter { c -> c.isDigit() } },
                                    label = { Text("Priority Cap (GB)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                FilledTonalButton(
                                    onClick = {
                                        val gb = priorityCapInput.toDoubleOrNull() ?: 40.0
                                        viewModel.updateSettings { it.copy(monthlyPriorityCapGb = gb) }
                                        viewModel.postStatus("Updated High-Speed Priority Cap to ${gb.toInt()} GB.")
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("save_priority_cap_btn")
                                ) {
                                    Text("Save Cap")
                                }
                                TextButton(
                                    onClick = { coord.resetMonthlyCellularCounter() },
                                    modifier = Modifier.testTag("reset_cellular_meter_btn")
                                ) {
                                    Text("Reset", color = CockpitTextSecondary)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = settings.liveViewListenEnabled,
                                    onClick = { viewModel.updateSettings { it.copy(liveViewListenEnabled = !it.liveViewListenEnabled) } },
                                    label = { Text("Live View / Listen") },
                                    modifier = Modifier.testTag("toggle_live_view_setting")
                                )
                                FilterChip(
                                    selected = settings.continuousBackupEnabled,
                                    onClick = { viewModel.updateSettings { it.copy(continuousBackupEnabled = !it.continuousBackupEnabled) } },
                                    label = { Text("Continuous Backup") },
                                    modifier = Modifier.testTag("toggle_cont_backup_setting")
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. PRIMARY ARM / DISARM + CAR-ON DELIVERY PLACARD + LIVE VIEW
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = SlateCockpit,
                border = BorderStroke(1.dp, HairlineSlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (guardState.safetyPauseReason != null) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = FaultCrimsonDark,
                            border = BorderStroke(1.dp, FaultCrimson),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = guardState.safetyPauseReason.orEmpty(),
                                style = MaterialTheme.typography.labelMedium,
                                color = FaultCrimson,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (settings.sentryArmed) {
                                    coord.disarmSentry()
                                } else if (armCountdown > 0) {
                                    coord.cancelArmCountdown()
                                } else {
                                    coord.armSentry(carOnDeliveryPlacard = false)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (settings.sentryArmed) RegenEmerald else FaultCrimson,
                                contentColor = CarbonObsidian
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .testTag("sentry_arm_disarm_btn")
                        ) {
                            Icon(
                                if (settings.sentryArmed) Icons.Default.LockOpen else Icons.Default.Security,
                                contentDescription = "Arm or Disarm Sentry"
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    armCountdown > 0 -> "CANCEL (${armCountdown}s)"
                                    settings.sentryArmed -> "DISARM SENTRY"
                                    else -> "ARM SENTRY (20s)"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { coord.armSentry(carOnDeliveryPlacard = true, skipCountdown = true) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sentry_delivery_placard_btn")
                        ) {
                            Icon(Icons.Default.DirectionsCar, contentDescription = "Delivery Dash Placard", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Car-On Dash Placard")
                        }
                        FilledTonalButton(
                            onClick = { coord.toggleLiveViewListen() },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sentry_live_view_btn")
                        ) {
                            Icon(
                                if (liveViewActive) Icons.Default.VideocamOff else Icons.Default.LiveTv,
                                contentDescription = "Live View and Listen",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (liveViewActive) "Stop Live View" else "Live View / Listen")
                        }
                    }

                    // Live CameraX preview when Live View is opened
                    if (liveViewActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(190.dp)
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    PreviewView(ctx).also { pv ->
                                        coord.bindCamera(lifecycleOwner, pv, useFront = false)
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                cameraPermissionLauncher.launch(
                                    arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sentry_bind_camera_btn")
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = "Bind Camera", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (cameraState.cameraBound) "Cam Active" else "Enable Camera")
                        }
                        OutlinedButton(
                            onClick = { coord.captureSentrySnapshotNow(SentryTriggerType.MANUAL_CAPTURE) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sentry_manual_snap_btn")
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = "Capture Snapshot", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Snap Now")
                        }
                    }

                    // Sensor & Hardware Health Telemetry Strip
                    Text(
                        text = "Phone: ${guardState.phoneBatteryPercent}% • ${String.format(Locale.US, "%.1f", guardState.phoneTempCelsius)}°C (Guard: ${if (settings.wirelessChargingThermalGuard) "42°C Qi" else "45°C"}) • " +
                            "12V: ${if (telemetry.aux12vVolts > 0.1) String.format(Locale.US, "%.2fV", telemetry.aux12vVolts) else "Standby"} • " +
                            "Motion: ${cameraState.motionScorePercent}% • Drift: ${String.format(Locale.US, "%.0f", guardState.geofenceDriftMeters)}m",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = CockpitTextSecondary
                    )

                    // Wireless Charging Thermal Guard (42°C) — built for spare in-car phones like OnePlus 9 Pro on 10W-15W MagSafe/Qi pads
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Wireless Charging Thermal Guard (42°C)", style = MaterialTheme.typography.labelMedium, color = BoltElectricCyan)
                            Text(
                                text = "Recommended for spare in-car phones (e.g. OnePlus 9 Pro on 10W–15W MagSafe/Qi pad) to pause Sentry earlier before wireless heat builds up.",
                                style = MaterialTheme.typography.bodySmall,
                                color = CockpitTextDim
                            )
                        }
                        Switch(
                            checked = settings.wirelessChargingThermalGuard,
                            onCheckedChange = { enabled ->
                                viewModel.updateSettings { it.copy(wirelessChargingThermalGuard = enabled) }
                                coord.refreshDiagnostics()
                                viewModel.postStatus(
                                    if (enabled) "Wireless Charging Thermal Guard ON (42°C cutoff)."
                                    else "Standard Thermal Guard active (45°C cutoff)."
                                )
                            },
                            modifier = Modifier.testTag("wireless_thermal_guard_switch")
                        )
                    }
                }
            }
        }

        // 3. FALSE-POSITIVE SHIELD: 1-TAP TIMED FAMILY PASS & TRUSTED BLE DEVICES
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = SlateCockpit,
                border = BorderStroke(1.dp, if (familyPassMin > 0) BoltElectricCyan else HairlineSlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("FAMILY PASS & FALSE-POSITIVE SHIELD", style = MaterialTheme.typography.labelLarge, color = BoltElectricCyan)
                            Text(
                                text = if (familyPassMin > 0)
                                    "Family Pass ACTIVE (${familyPassMin}m left) — motion paused; car-moving theft alarm stays armed"
                                else
                                    "Tap before sending your daughter or returning to the car so motion alerts pause cleanly",
                                style = MaterialTheme.typography.bodySmall,
                                color = CockpitTextSecondary
                            )
                        }
                        if (familyPassMin > 0) {
                            TextButton(
                                onClick = { coord.clearFamilyPass() },
                                modifier = Modifier.testTag("clear_family_pass_btn")
                            ) {
                                Text("END", color = ThermalAmber)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(5, 10, 15, 30).forEach { mins ->
                            FilledTonalButton(
                                onClick = { coord.grantFamilyPass(mins) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("family_pass_${mins}m_btn")
                            ) {
                                Text("${mins}m")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = trustedBleInput,
                            onValueChange = { trustedBleInput = it },
                            label = { Text("Trusted BLE Device (Name or MAC)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            onClick = {
                                coord.addTrustedBleDevice(trustedBleInput)
                                trustedBleInput = ""
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("add_trusted_ble_btn")
                        ) {
                            Text("Trust")
                        }
                    }

                    val trustedList = remember(settings.trustedBleAddressesCsv) {
                        settings.trustedBleAddressesCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    }
                    if (trustedList.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            trustedList.take(4).forEach { item ->
                                InputChip(
                                    selected = true,
                                    onClick = { coord.removeTrustedBleDevice(item) },
                                    label = { Text(item, maxLines = 1) },
                                    trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Remove", modifier = Modifier.size(14.dp)) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. ZERO-POWER SPARE KEY FOB SECURITY (ESP32-S3 PIN_FOB_POWER)
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = SlateCockpit,
                border = BorderStroke(1.dp, if (settings.fobHardLockoutActive) FaultCrimson else RegenEmerald),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ZERO-POWER SPARE KEY FOB GUARD",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (settings.fobHardLockoutActive) FaultCrimson else RegenEmerald
                            )
                            Text(
                                text = if (settings.fobHardLockoutActive)
                                    "HARD-LOCKOUT ACTIVE — ESP32-S3 refuses to energize fob power rail until you clear it."
                                else
                                    "Spare fob CR2032 removed -> 0V dead 99.99% of time (energizes 5s ONLY on authenticated Remote Start).",
                                style = MaterialTheme.typography.bodySmall,
                                color = CockpitTextSecondary
                            )
                        }
                        if (settings.fobHardLockoutActive) {
                            Button(
                                onClick = { coord.clearFobHardLockout() },
                                colors = ButtonDefaults.buttonColors(containerColor = FaultCrimson),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("clear_fob_lockout_btn")
                            ) {
                                Text("Clear Lockout")
                            }
                        }
                    }
                }
            }
        }

        // 5. TELEGRAM, DISCORD & ADAPTIVE SPARE-PHONE SETTINGS DRAWER
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = SlateCockpit,
                border = BorderStroke(1.dp, HairlineSlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("TELEGRAM, DISCORD & SPARE PHONE CONFIG", style = MaterialTheme.typography.labelLarge, color = CockpitTextPrimary)
                        TextButton(
                            onClick = { showConfigDrawer = !showConfigDrawer },
                            modifier = Modifier.testTag("toggle_sentry_config_btn")
                        ) {
                            Text(if (showConfigDrawer) "Hide" else "Configure", color = BoltElectricCyan)
                        }
                    }

                    if (showConfigDrawer) {
                        // Device Role selector
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("AUTO_ADAPTIVE" to "Auto", "PRIMARY_PHONE" to "Primary", "IN_CAR_SPARE_NODE" to "In-Car Spare").forEach { (role, label) ->
                                FilterChip(
                                    selected = settings.deviceRole == role,
                                    onClick = { viewModel.updateSettings { it.copy(deviceRole = role) } },
                                    label = { Text(label) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = telegramTokenInput,
                            onValueChange = { telegramTokenInput = it },
                            label = { Text("Telegram Bot Token (from @BotFather)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = telegramChatInput,
                            onValueChange = { telegramChatInput = it },
                            label = { Text("Telegram Chat ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = discordUrlInput,
                            onValueChange = { discordUrlInput = it },
                            label = { Text("Discord Webhook URL (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = spareUrlInput,
                            onValueChange = { spareUrlInput = it },
                            label = { Text("In-Car Spare Phone Sync URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = disarmPinInput,
                            onValueChange = { disarmPinInput = it.filter { c -> c.isDigit() }.take(6) },
                            label = { Text("Dash Placard Disarm PIN") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    viewModel.updateSettings {
                                        it.copy(
                                            telegramBotToken = telegramTokenInput.trim(),
                                            telegramChatId = telegramChatInput.trim(),
                                            discordWebhookUrl = discordUrlInput.trim(),
                                            sparePhoneSyncBaseUrl = spareUrlInput.trim(),
                                            sentryDisarmPin = disarmPinInput.trim()
                                        )
                                    }
                                    viewModel.postStatus("Saved Sentry Telegram / Discord / Spare-Phone configuration.")
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("save_sentry_config_btn")
                            ) {
                                Text("Save Settings")
                            }
                            FilledTonalButton(
                                onClick = { coord.sendTestSentryAlert() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("test_sentry_alert_btn")
                            ) {
                                Text("Send Test Ping")
                            }
                        }
                    }
                }
            }
        }

        // 6. EVENT TIMELINE & WI-FI SYNC OUTBOX
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SENTRY EVENT TIMELINE (${sentryEvents.size}) • $pendingOutboxCount QUEUED",
                    style = MaterialTheme.typography.labelLarge,
                    color = CockpitTextSecondary
                )
                FilledTonalButton(
                    onClick = { coord.flushWifiOutboxNow() },
                    modifier = Modifier
                        .height(44.dp)
                        .testTag("flush_sentry_outbox_btn")
                ) {
                    Icon(Icons.Default.CloudUpload, contentDescription = "Sync Outbox", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync Outbox")
                }
            }
        }

        if (sentryEvents.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = SlateCockpit,
                    border = BorderStroke(1.dp, HairlineSlateBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No Sentry events logged yet. Arm Sentry Mode or tap Snap Now to capture your first check-in.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(sentryEvents.take(25), key = { it.id }) { ev ->
                val accent = when (ev.severity) {
                    SentrySeverity.THEFT_EMERGENCY -> FaultCrimson
                    SentrySeverity.MOTION -> ThermalAmber
                    SentrySeverity.INFO -> BoltElectricCyan
                }
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = SlateCockpit,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${ev.triggerType.name.replace('_', ' ')} • ${ev.deliveryStatus.name}",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent
                            )
                            Text(
                                text = timeFmt.format(Date(ev.timestampEpochMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = CockpitTextDim
                            )
                        }
                        Text(ev.summaryText, style = MaterialTheme.typography.bodySmall, color = CockpitTextPrimary)
                    }
                }
            }
        }
    }
}
