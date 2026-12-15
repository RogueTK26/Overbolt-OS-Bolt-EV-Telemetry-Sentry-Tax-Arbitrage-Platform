package com.example.overbolt.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.overbolt.data.local.TripClassification
import com.example.overbolt.diagnostics.OverBoltDebugLogger
import com.example.overbolt.obd.ObdConnectionState
import com.example.overbolt.ui.OverBoltViewModel
import com.example.overbolt.ui.components.*
import com.example.ui.theme.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * =========================================================================================
 * TAB 1: COCKPIT & LIVE TELEMETRY (Phone + 10.2" Android Auto Dash Screen)
 * =========================================================================================
 */
@Composable
fun CockpitScreen(
    viewModel: OverBoltViewModel,
    onOpenDashTheater: () -> Unit = {},
    onOpenSentryMode: () -> Unit = {},
    onOpenPassengerCare: () -> Unit = {},
    onOpenWatchSimulator: () -> Unit = {},
    onOpenTrafficStop: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val jobs by viewModel.jobs.collectAsStateWithLifecycle()
    val selectedJobId by viewModel.selectedJobId.collectAsStateWithLifecycle()
    val trips by viewModel.trips.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val bleDevices by viewModel.discoveredBleDevices.collectAsStateWithLifecycle()
    val debugLogLines by OverBoltDebugLogger.recentLines.collectAsStateWithLifecycle()

    var showBenchDrawer by remember { mutableStateOf(false) }
    var showDebugLogDrawer by remember { mutableStateOf(false) }

    // Runtime BLE + Location + Notification permissions launcher (Play-compliant)
    val blePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val canScan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            grants[Manifest.permission.BLUETOOTH_SCAN] == true &&
                grants[Manifest.permission.BLUETOOTH_CONNECT] == true
        } else {
            grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
        }
        if (canScan) {
            viewModel.startVgateScan()
        } else {
            viewModel.postStatus("Bluetooth permissions are required to scan for Vgate iCar Pro 2S.")
        }
    }

    val ytdTaxDeduction = remember(trips) { trips.sumOf { it.irsDeductionValueUsd } }
    val ytdNetArbitrage = remember(trips) { trips.sumOf { it.netEvTaxArbitrageProfitUsd } }
    val poolState = viewModel.currentBatteryPoolState()
    val liveBurnRatePerHour = max(0.0, telemetry.instantPowerKw) * poolState.blendedPaidRatePerKwh

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Prominent Safety Banner ONLY when the user explicitly opts into Park/Bench Simulation
        if (telemetry.isSafetySimulationActive) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = ThermalAmber.copy(alpha = 0.18f),
                    border = BorderStroke(1.5.dp, ThermalAmber),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = "Simulation Active", tint = ThermalAmber)
                            Text(
                                text = "PARK/BENCH SAFETY SIMULATION ACTIVE — Not reading live vehicle CAN bus",
                                style = MaterialTheme.typography.labelMedium,
                                color = ThermalAmber
                            )
                        }
                        TextButton(
                            onClick = { viewModel.stopSafetyBenchSimulation() },
                            modifier = Modifier.testTag("stop_safety_sim_btn")
                        ) {
                            Text("STOP", color = ThermalAmber)
                        }
                    }
                }
            }
        }

        // 1. HERO 2021 BOLT EV TELEMETRY BANNER
        item {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = SlateCockpit,
                border = BorderStroke(1.dp, HairlineSlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        painter = painterResource(id = R.drawable.img_bolt_cockpit_hero_1797078201954),
                        contentDescription = "2021 Chevrolet Bolt EV Telemetry Blueprint",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                    )
                    // Deep gradient scrim so live telemetry numbers pop with crisp contrast
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        CarbonObsidian.copy(alpha = 0.35f),
                                        CarbonObsidian.copy(alpha = 0.88f)
                                    )
                                )
                            )
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("OVERBOLT OS", style = MaterialTheme.typography.headlineMedium, color = BoltElectricCyan)
                                Text("2021 Chevrolet Bolt EV • Vgate 2S", style = MaterialTheme.typography.bodySmall, color = CockpitTextSecondary)
                            }
                            val connected = telemetry.connectionState == ObdConnectionState.CONNECTED_LIVE_CAN
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (connected) RegenEmeraldDark else SurfaceHighlight,
                                border = BorderStroke(1.dp, if (connected) RegenEmerald else HairlineSlateBorder)
                            ) {
                                Text(
                                    text = when (telemetry.connectionState) {
                                        ObdConnectionState.CONNECTED_LIVE_CAN -> "CAN LIVE"
                                        ObdConnectionState.SCANNING_VGATE -> "SCANNING"
                                        ObdConnectionState.BENCH_SAFETY_SIMULATION -> "BENCH SIM"
                                        else -> "OFFLINE"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (connected) RegenEmerald else CockpitTextPrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(24.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column(modifier = Modifier.weight(1.15f)) {
                                Text("TRUE USABLE BATTERY", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary, maxLines = 1)
                                Text(
                                    text = if (telemetry.rawHdSocPercent > 0.0)
                                        String.format(Locale.US, "%.1f%%", telemetry.rawHdSocPercent)
                                    else "-- %",
                                    style = MaterialTheme.typography.displayLarge,
                                    color = if (telemetry.rawHdSocPercent in 1.0..settings.lowBatteryThresholdPercent) FaultCrimson else BoltElectricCyan,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    text = if (telemetry.remainingKwh > 0.0)
                                        String.format(Locale.US, "%.1f kWh left • ~%.0f mi true range", telemetry.remainingKwh, telemetry.estimatedTrueRangeMiles)
                                    else "Connect Vgate iCar Pro 2S for hidden kWh buffer",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CockpitTextPrimary
                                )
                            }
                            Column(
                                modifier = Modifier.weight(0.85f),
                                horizontalAlignment = Alignment.End
                            ) {
                                Text("YTD IRS DEDUCTION", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary, maxLines = 1)
                                Text(
                                    text = String.format(Locale.US, "$%.2f", ytdTaxDeduction),
                                    style = MaterialTheme.typography.headlineMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = ArbitrageGold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    text = String.format(Locale.US, "Net: $%.2f", ytdNetArbitrage),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RegenEmerald,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }

        // 1B. DEDICATED VEHICLE MODES QUICK-LAUNCH BAR (Sentry, Care, Watch Sim, Traffic Stop)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenSentryMode,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (settings.sentryArmed) FaultCrimsonDark else SlateCockpit,
                        contentColor = if (settings.sentryArmed) FaultCrimson else BoltElectricCyan
                    ),
                    border = BorderStroke(1.dp, if (settings.sentryArmed) FaultCrimson else HairlineSlateBorder),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("cockpit_open_sentry_btn")
                ) {
                    Icon(Icons.Default.Security, contentDescription = "Sentry Mode", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (settings.sentryArmed) "Armed" else "Sentry", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }

                FilledTonalButton(
                    onClick = onOpenPassengerCare,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (settings.careGuestModeActive) RegenEmeraldDark else SlateCockpit,
                        contentColor = if (settings.careGuestModeActive) RegenEmerald else BoltElectricCyan
                    ),
                    border = BorderStroke(1.dp, if (settings.careGuestModeActive) RegenEmerald else HairlineSlateBorder),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .height(50.dp)
                        .testTag("cockpit_open_care_btn")
                ) {
                    Icon(Icons.Default.MusicNote, contentDescription = "Passenger Care", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Care", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }

                FilledTonalButton(
                    onClick = onOpenWatchSimulator,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = SlateCockpit,
                        contentColor = BoltElectricCyan
                    ),
                    border = BorderStroke(1.dp, BoltElectricCyan.copy(alpha = 0.55f)),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(0.95f)
                        .height(50.dp)
                        .testTag("cockpit_open_watch_sim_btn")
                ) {
                    Icon(Icons.Default.Watch, contentDescription = "Amazfit Watch Simulator", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Watch", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }

                Button(
                    onClick = onOpenTrafficStop,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FaultCrimson,
                        contentColor = CockpitTextPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("cockpit_open_traffic_stop_btn")
                ) {
                    Icon(Icons.Default.RadioButtonChecked, contentDescription = "Traffic Stop Mode", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (settings.trafficStopActive) "LIVE" else "Stop", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }

        // 2. ACTIVE JOB PROFILE PILLS (W-2 Commute, Instacart, DoorDash, Amazon Flex, Personal)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ACTIVE DRIVE PROFILE (IRS SCHEDULE C)", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    jobs.forEach { job ->
                        val selected = job.id == selectedJobId
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.selectActiveJob(job.id) },
                            label = { Text(job.name, style = MaterialTheme.typography.labelLarge) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (job.isTaxDeductible) Icons.Default.AttachMoney else Icons.Default.DirectionsCar,
                                    contentDescription = job.name,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = if (job.isTaxDeductible) ArbitrageGoldDark else BoltCyanContainer,
                                selectedLabelColor = if (job.isTaxDeductible) ArbitrageGold else BoltElectricCyan,
                                selectedLeadingIconColor = if (job.isTaxDeductible) ArbitrageGold else BoltElectricCyan
                            ),
                            modifier = Modifier.testTag("job_chip_${job.id}")
                        )
                    }
                }
            }
        }

        // 3. VGATE ICAR PRO 2S BLE CONNECTION & OPTIONAL BENCH SAFETY SIMULATOR
        item {
            CockpitCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = Icons.Default.Bluetooth,
                            contentDescription = "OBD2 BLE",
                            tint = BoltElectricCyan
                        )
                        Text("Vgate iCar Pro 2S (BLE 5.2)", style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(
                        onClick = { showBenchDrawer = !showBenchDrawer },
                        modifier = Modifier.testTag("toggle_bench_sim_drawer")
                    ) {
                        Text(if (showBenchDrawer) "Hide Bench Test" else "Bench Test")
                    }
                }

                Text(
                    text = telemetry.statusDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            val perms = buildList {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    add(Manifest.permission.BLUETOOTH_SCAN)
                                    add(Manifest.permission.BLUETOOTH_CONNECT)
                                } else {
                                    add(Manifest.permission.ACCESS_FINE_LOCATION)
                                }
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    add(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }.toTypedArray()
                            blePermissionLauncher.launch(perms)
                        },
                        modifier = Modifier.weight(1f).testTag("scan_vgate_button")
                    ) {
                        Icon(Icons.Default.Sensors, contentDescription = "Scan Vgate", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan Vgate 2S")
                    }

                    OutlinedButton(
                        onClick = { viewModel.disconnectVgate() },
                        modifier = Modifier.testTag("disconnect_vgate_button")
                    ) {
                        Text("Disconnect")
                    }
                }

                if (bleDevices.isNotEmpty()) {
                    Text("Discovered BLE Adapters:", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                    bleDevices.take(4).forEach { dev ->
                        Surface(
                            onClick = { viewModel.connectVgateDevice(dev.address) },
                            shape = MaterialTheme.shapes.small,
                            color = ElevatedGunmetal,
                            border = BorderStroke(1.dp, HairlineSlateBorder),
                            modifier = Modifier.fillMaxWidth().testTag("ble_device_${dev.address}")
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(dev.name, style = MaterialTheme.typography.titleSmall)
                                    Text(dev.address, style = MaterialTheme.typography.labelSmall, color = CockpitTextDim)
                                }
                                Text("${dev.rssi} dBm", style = MaterialTheme.typography.labelMedium, color = BoltElectricCyan)
                            }
                        }
                    }
                }

                // Live OBD-II Raw Trace & Always-On Debug Log Export Row
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            val ok = OverBoltDebugLogger.shareLogFile(context)
                            if (!ok) viewModel.postStatus("Could not open share sheet for debug log.")
                        },
                        modifier = Modifier.weight(1f).height(44.dp).testTag("cockpit_share_debug_log_btn"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Share Debug Log", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share Log (.txt)", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            val lines = OverBoltDebugLogger.copyFullLogToClipboard(context)
                            viewModel.postStatus("Copied $lines diagnostic log lines to clipboard.")
                        },
                        modifier = Modifier.weight(0.75f).height(44.dp).testTag("cockpit_copy_debug_log_btn"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy Log", modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showDebugLogDrawer = !showDebugLogDrawer },
                        modifier = Modifier.weight(0.75f).height(44.dp).testTag("cockpit_toggle_log_drawer_btn"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(if (showDebugLogDrawer) "Hide" else "Log (${debugLogLines.size})", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }

                if (showDebugLogDrawer) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = CarbonObsidian,
                        border = BorderStroke(1.dp, HairlineSlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Live Flight Recorder (Newest First)", style = MaterialTheme.typography.labelSmall, color = BoltElectricCyan)
                                TextButton(
                                    onClick = { OverBoltDebugLogger.clearLogs() },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Text("Clear", style = MaterialTheme.typography.labelSmall, color = ThermalAmber)
                                }
                            }
                            debugLogLines.takeLast(14).reversed().forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = CockpitTextSecondary
                                )
                            }
                        }
                    }
                }

                if (showBenchDrawer) {
                    HorizontalDivider(color = HairlineSlateBorder)
                    Text(
                        text = "Stationary Park/Bench Safety Simulation (Safely test alarms from home without driving):",
                        style = MaterialTheme.typography.bodySmall,
                        color = ThermalAmber
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { viewModel.startSafetyBenchSimulation("COMMUTE_DRIVE") },
                            modifier = Modifier.weight(1f).testTag("sim_commute_btn"),
                            contentPadding = PaddingValues(6.dp)
                        ) { Text("Drive", style = MaterialTheme.typography.labelMedium) }
                        OutlinedButton(
                            onClick = { viewModel.startSafetyBenchSimulation("LOW_BATTERY_COACH") },
                            modifier = Modifier.weight(1f).testTag("sim_low_batt_btn"),
                            contentPadding = PaddingValues(6.dp)
                        ) { Text("Low Batt", style = MaterialTheme.typography.labelMedium) }
                        OutlinedButton(
                            onClick = { viewModel.startSafetyBenchSimulation("DCFC_STEP_DOWN") },
                            modifier = Modifier.weight(1f).testTag("sim_dcfc_btn"),
                            contentPadding = PaddingValues(6.dp)
                        ) { Text("DCFC 55%", style = MaterialTheme.typography.labelMedium) }
                        OutlinedButton(
                            onClick = { viewModel.startSafetyBenchSimulation("CELL_FAULT_TEST") },
                            modifier = Modifier.weight(1f).testTag("sim_cell_fault_btn"),
                            contentPadding = PaddingValues(6.dp)
                        ) { Text("96-Cell", style = MaterialTheme.typography.labelMedium) }
                    }
                }
            }
        }

        // 4. LIVE POWER, COASTING 0.0 kW SWEET-SPOT BAR & TELEMETRY GRID
        item {
            CockpitCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Live Sport & Efficiency",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Gear: ${telemetry.gearPosition} • ${telemetry.speedMph.toInt()} mph",
                        style = MaterialTheme.typography.labelMedium,
                        color = BoltElectricCyan,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                CoastingSweetSpotBar(
                    instantPowerKw = telemetry.instantPowerKw,
                    isCoastingSweetSpot = telemetry.isCoastingSweetSpot
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryStatTile(
                        label = "Burn Rate",
                        value = String.format(Locale.US, "$%.2f/hr", liveBurnRatePerHour),
                        accentColor = ArbitrageGold,
                        subtext = String.format(Locale.US, "Pool $%.3f/kWh", poolState.blendedPaidRatePerKwh),
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = "Regen Score",
                        value = String.format(Locale.US, "%.0f%%", telemetry.regenCaptureScorePercent),
                        accentColor = RegenEmerald,
                        subtext = String.format(Locale.US, "Brake %.0f kPa", telemetry.hydraulicBrakeKpa),
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = "Pack / 12V",
                        value = if (telemetry.packTempFahrenheit != 0.0)
                            String.format(Locale.US, "%.0f°F", telemetry.packTempFahrenheit)
                        else "-- °F",
                        accentColor = if (telemetry.aux12vVolts in 1.0..12.1) FaultCrimson else BoltElectricCyan,
                        subtext = if (telemetry.aux12vVolts > 0.5)
                            String.format(Locale.US, "12V: %.2fV", telemetry.aux12vVolts)
                        else "12V: -- V",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 5. PARASITIC DRAIN PIE CHART (Feature #2) & LOW-BATTERY SURVIVAL COACH (Feature #8)
        item {
            CockpitCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Real-Time Parasitic Drain", style = MaterialTheme.typography.titleMedium)
                    Text("HVAC 7E2", style = MaterialTheme.typography.labelSmall, color = CockpitTextDim)
                }
                ParasiticDrainPieChart(
                    tractionKw = telemetry.tractionMotorKw,
                    cabinHeaterKw = telemetry.cabinHeaterKw,
                    acKw = telemetry.acCompressorKw,
                    batteryHeaterKw = telemetry.batteryHeaterKw
                )

                HorizontalDivider(color = HairlineSlateBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("LOW Battery Audio-Ducking Coach", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Ducks Spotify/YouTube below ${settings.lowBatteryThresholdPercent.toInt()}% & reads exact kWh + HVAC/speed gains",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextSecondary
                        )
                    }
                    Switch(
                        checked = settings.lowBatteryVoiceCoachEnabled,
                        onCheckedChange = { enabled ->
                            viewModel.updateSettings { it.copy(lowBatteryVoiceCoachEnabled = enabled) }
                        },
                        modifier = Modifier.testTag("low_batt_coach_switch")
                    )
                }

                OutlinedButton(
                    onClick = { viewModel.triggerManualLowBatteryCoach() },
                    modifier = Modifier.fillMaxWidth().testTag("test_low_batt_coach_btn")
                ) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = "Speak Low Battery Coach", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Speak Survival Range & HVAC Trade-Off Now")
                }
            }
        }

        // 6. QUICK COCKPIT ACTIONS: PRIUS TRIP FINISH, CAMP/DOG MODE & ABRP PUSH
        item {
            CockpitCard {
                Text("Dash Actions & ABRP Cloud Bridge", style = MaterialTheme.typography.titleMedium)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val activeJob = jobs.firstOrNull { it.id == selectedJobId }
                            val miles = max(0.4, telemetry.activeTripMiles)
                            val kwh = max(0.1, telemetry.activeTripNetKwh)
                            viewModel.finishActiveOrLogTrip(
                                milesDriven = miles,
                                netKwhConsumed = kwh,
                                regenKwh = abs(telemetry.activeTripRegenKwh),
                                startLabel = "Drive Start",
                                endLabel = "Parked Destination",
                                classification = activeJob?.defaultClassification ?: TripClassification.BUSINESS,
                                businessPurpose = activeJob?.defaultPurposeTemplate ?: "Bolt EV Trip",
                                startOdo = telemetry.activeTripStartOdometer.takeIf { it > 0 },
                                endOdo = telemetry.odometerMiles.takeIf { it > 0 }
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = RegenEmerald, contentColor = CarbonObsidian),
                        modifier = Modifier.weight(1f).testTag("finish_trip_prius_btn")
                    ) {
                        Icon(Icons.Default.Flag, contentDescription = "End Trip", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("End Trip & Score")
                    }

                    OutlinedButton(
                        onClick = { viewModel.setCampModeVisible(true) },
                        modifier = Modifier.weight(1f).testTag("launch_camp_mode_btn")
                    ) {
                        Icon(Icons.Default.Pets, contentDescription = "Camp Dog Mode", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Camp / Dog")
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onOpenDashTheater,
                        colors = ButtonDefaults.buttonColors(containerColor = BoltElectricCyan, contentColor = CarbonObsidian),
                        modifier = Modifier.weight(1f).testTag("cockpit_open_theater_btn")
                    ) {
                        Icon(Icons.Default.LiveTv, contentDescription = "Open Dash Theater", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("YouTube / Theater")
                    }

                    OutlinedButton(
                        onClick = { viewModel.pushLiveAbrpTelemetry() },
                        modifier = Modifier.weight(1f).testTag("push_abrp_btn")
                    ) {
                        Icon(Icons.Default.CloudUpload, contentDescription = "Push ABRP Telemetry", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Push ABRP")
                    }
                }
            }
        }

        // 7. VIRTUAL TPMS 4-WHEEL ROTATION MATRIX (Feature #14)
        item {
            VirtualTpmsMatrixWidget(
                rawPsi = telemetry.rawTpmsPsi,
                slotFL = settings.tpmsSlotForFL,
                slotFR = settings.tpmsSlotForFR,
                slotRL = settings.tpmsSlotForRL,
                slotRR = settings.tpmsSlotForRR,
                onSwapFrontRear = { viewModel.swapTpmsFrontToBack() },
                onCrossRotate = { viewModel.swapTpmsCrossRotate() },
                onReset = { viewModel.resetTpmsMatrix() }
            )
        }

        // 8. OVERBOLT OS v2.0 — 12V SLEEP GUARD, TOU PEAK WATCH, DAWN GLARE, 200Hz POTHOLE IMU & GIG SCREENER
        item {
            DriverSafetyAndGigCockpitSection(viewModel = viewModel)
        }
    }
}
