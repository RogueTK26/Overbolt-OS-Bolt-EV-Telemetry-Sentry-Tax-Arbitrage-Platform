package com.example.overbolt.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.overbolt.export.MechanicLookupProvider
import com.example.overbolt.export.MechanicSpecialty
import com.example.overbolt.obd.BoltObdPidDictionary
import com.example.overbolt.ui.OverBoltViewModel
import com.example.overbolt.ui.components.Cell96BalanceBarChart
import com.example.overbolt.ui.components.CockpitCard
import com.example.overbolt.ui.components.TelemetryStatTile
import com.example.ui.theme.*
import java.util.Locale

/**
 * =========================================================================================
 * TAB 4: BATTERY HEALTH, OBD-II BASELINE VAULT, 96-CELL INSPECTOR & INDEPENDENT MECHANIC FINDER
 * =========================================================================================
 */
@Composable
fun BatteryHealthScreen(
    viewModel: OverBoltViewModel,
    modifier: Modifier = Modifier
) {
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val baseline by viewModel.vehicleBaseline.collectAsStateWithLifecycle()
    val liveUntouchedTrip by viewModel.liveUntouchedTripMiles.collectAsStateWithLifecycle()
    val healthLogs by viewModel.batteryHealthLogs.collectAsStateWithLifecycle()

    var showBaselineDialog by remember { mutableStateOf(false) }
    var showMechanicOptions by remember { mutableStateOf(false) }
    var dtcLookupInput by remember { mutableStateOf("U2603") }
    val selectedSpecialty = remember(settings.mechanicDefaultSpecialty) {
        MechanicSpecialty.fromId(settings.mechanicDefaultSpecialty)
    }
    val selectedProvider = remember(settings.mechanicLookupProvider) {
        MechanicLookupProvider.fromId(settings.mechanicLookupProvider)
    }

    val sohPercent = ((telemetry.totalUsablePackKwh / 65.0) * 100.0).coerceIn(0.0, 105.0)
    val under100kWarranty = (telemetry.odometerMiles.takeIf { it > 0 } ?: baseline?.ecuTotalOdometerMiles ?: 48_000.0) < 100_000.0

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Battery Health & Diagnostics", style = MaterialTheme.typography.headlineLarge)
            Text(
                text = "96-Cell BECM Inspector • SOH Capacity • 12V Parking Guard • Independent EV Mechanic Finder",
                style = MaterialTheme.typography.bodySmall,
                color = CockpitTextSecondary
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(18.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_battery_health_cells),
                    contentDescription = "2021 Chevrolet Bolt EV 96-cell high-voltage battery pack illustration",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, CarbonObsidian.copy(alpha = 0.82f))
                            )
                        )
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "66 kWh LG Chem • 96 Cell Groups",
                        style = MaterialTheme.typography.labelLarge,
                        color = RegenEmerald
                    )
                    Text(
                        text = String.format(Locale.US, "Delta: %.1f mV", telemetry.cellDeltaMillivolts),
                        style = MaterialTheme.typography.labelMedium,
                        color = BoltElectricCyan
                    )
                }
            }
        }

        // 1. OBD-II MILEAGE & LIFETIME BASELINE VAULT
        item {
            CockpitCard(borderColor = ArbitrageGold.copy(alpha = 0.65f)) {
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
                        Icon(Icons.Default.Verified, contentDescription = "OBD-II Baseline Vault", tint = ArbitrageGold)
                        Text("OBD-II Mileage & Baseline Vault", style = MaterialTheme.typography.titleMedium)
                    }
                    FilledTonalButton(
                        onClick = { showBaselineDialog = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("edit_23k_baseline_btn")
                    ) {
                        Text(if (baseline == null) "Snapshot" else "Update", maxLines = 1, softWrap = false)
                    }
                }

                if (baseline != null) {
                    val b = baseline!!
                    val displayedTrip = if (liveUntouchedTrip > 0.0) liveUntouchedTrip else b.untouchedDashTripMiles
                    val autoDelta = (displayedTrip - b.untouchedDashTripMiles).coerceAtLeast(0.0)
                    val liveOdoDisplay = telemetry.odometerMiles.takeIf { it > b.ecuTotalOdometerMiles }
                        ?: b.ecuTotalOdometerMiles
                    val liveAcDisplay = telemetry.becmLifetimeAcKwh.takeIf { it > 0.0 } ?: b.becmLifetimeKwhChargedAc
                    val liveDcfcDisplay = telemetry.becmLifetimeDcfcKwh.takeIf { it > 0.0 } ?: b.becmLifetimeKwhChargedDcfc
                    val liveDischDisplay = telemetry.becmLifetimeDischargedKwh.takeIf { it > 0.0 } ?: b.becmLifetimeKwhDischarged
                    val liveRegenDisplay = telemetry.becmLifetimeRegenKwh.takeIf { it > 0.0 } ?: b.becmLifetimeKwhRegen
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TelemetryStatTile(
                            label = "Untouched Trip",
                            value = String.format(Locale.US, "%.1f mi", displayedTrip),
                            accentColor = ArbitrageGold,
                            subtext = if (autoDelta > 0.05) {
                                String.format(Locale.US, "+%.1f auto • %.2f mi/kWh", autoDelta, b.untouchedDashEfficiencyMiPerKwh)
                            } else {
                                String.format(Locale.US, "%.2f mi/kWh • auto-syncs", b.untouchedDashEfficiencyMiPerKwh)
                            },
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryStatTile(
                            label = "BECM Lifetime AC",
                            value = String.format(Locale.US, "%.0f kWh", liveAcDisplay),
                            accentColor = BoltElectricCyan,
                            subtext = String.format(Locale.US, "DCFC: %.0f kWh", liveDcfcDisplay),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = String.format(
                            Locale.US,
                            "Live ECU Odo: %.1f mi (auto-advances Untouched Trip) • Discharged: %.0f kWh • Regen: %.0f kWh",
                            liveOdoDisplay,
                            liveDischDisplay,
                            liveRegenDisplay
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary
                    )
                } else {
                    Text(
                        text = "Connect to your OBD-II port to retrieve and permanently snapshot your current mileage, untouched dash trip meter, and lifetime kWh baseline before a 12V disconnect ever resets the dash.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary
                    )
                }
            }
        }

        // 2. SOH CAPACITY & 12V AUXILIARY BATTERY GUARD (Features #9 & #11)
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TelemetryStatTile(
                    label = "Pack SOH",
                    value = if (telemetry.measuredCapacityAh > 50.0) String.format(Locale.US, "%.1f%%", sohPercent) else "-- %",
                    accentColor = RegenEmerald,
                    subtext = if (telemetry.measuredCapacityAh > 50.0)
                        String.format(Locale.US, "%.1f Ah / %.1f kWh", telemetry.measuredCapacityAh, telemetry.totalUsablePackKwh)
                    else "Waiting for BECM 2245F9",
                    modifier = Modifier.weight(1f)
                )
                TelemetryStatTile(
                    label = "12V Aux Guard",
                    value = if (telemetry.aux12vVolts > 0.5) String.format(Locale.US, "%.2f V", telemetry.aux12vVolts) else "-- V",
                    accentColor = if (telemetry.aux12vVolts in 1.0..12.1) FaultCrimson else BoltElectricCyan,
                    subtext = "IIWEY 24h drain guard",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 3. 96-CELL VOLTAGE BALANCE INSPECTOR + EMAIL & INDEPENDENT MECHANIC FINDER (Feature #10)
        item {
            CockpitCard(borderColor = if (telemetry.cellDeltaMillivolts > 40.0) FaultCrimson else HairlineSlateBorder) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "96-Cell Balance Inspector (BECM 7E4)",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = { viewModel.snapshotCurrent96CellHealth() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("snapshot_96cell_btn")
                    ) {
                        Text("Log SOH (${healthLogs.size})", maxLines = 1, softWrap = false)
                    }
                }

                // On-demand 96-cell BECM bank scan trigger with live progress readout (0..96)
                Button(
                    onClick = { viewModel.trigger96CellScan() },
                    enabled = !telemetry.isScanning96Cells,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BoltElectricCyan,
                        contentColor = CarbonObsidian
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("scan_96_cells_live_btn")
                ) {
                    if (telemetry.isScanning96Cells) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = CarbonObsidian
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Scanning BECM Cells (${telemetry.cellScanProgress}/96)...",
                            maxLines = 1,
                            softWrap = false
                        )
                    } else {
                        Icon(Icons.Default.BatteryChargingFull, contentDescription = "Scan 96 Cells", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan All 96 Bolt Cells (BECM 7E4)", maxLines = 1, softWrap = false)
                    }
                }

                Cell96BalanceBarChart(
                    cellVoltages = telemetry.cell96Voltages,
                    weakestCellIndex = telemetry.weakestCellIndex,
                    deltaMillivolts = telemetry.cellDeltaMillivolts
                )

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (under100kWarranty) RegenEmeraldDark else ElevatedGunmetal,
                    border = BorderStroke(1.dp, if (under100kWarranty) RegenEmerald else HairlineSlateBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (under100kWarranty)
                            "GM 8-YR / 100,000-MI HV BATTERY WARRANTY ACTIVE: Any BECM / 96-cell voltage delta fault is 100% covered at $0 cost!"
                        else
                            "OUT OF 100K WARRANTY: Use an independent EV/Hybrid specialist with GM GDS2 tools to save 40-60% vs dealership labor.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (under100kWarranty) RegenEmerald else CockpitTextPrimary,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.dispatchDiagnosticEmail() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("dispatch_96cell_email_btn")
                    ) {
                        Icon(Icons.Default.Email, contentDescription = "Email Report", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Email Report", maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { viewModel.openIndependentMechanicLocator() },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("find_ev_mechanic_btn")
                    ) {
                        Icon(Icons.Default.Build, contentDescription = "Find Independent Mechanic", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("EV Mechanic", maxLines = 1, softWrap = false)
                    }
                }

                // Configurable Default Mechanic Specialty (defaults to Independent EV) + Free Directories
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Search: ${selectedSpecialty.shortLabel} • ${selectedProvider.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = BoltElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { showMechanicOptions = !showMechanicOptions },
                        modifier = Modifier.testTag("toggle_mechanic_options_btn")
                    ) {
                        Text(if (showMechanicOptions) "Hide Options" else "Change Type / Directory")
                    }
                }

                if (showMechanicOptions) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Default Mechanic Type (App Default = Independent EV):", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                        MechanicSpecialty.entries.forEach { spec ->
                            FilterChip(
                                selected = selectedSpecialty == spec,
                                onClick = {
                                    viewModel.updateSettings { it.copy(mechanicDefaultSpecialty = spec.id) }
                                    viewModel.postStatus("Default mechanic search set to: ${spec.shortLabel}")
                                },
                                label = { Text(spec.shortLabel, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.fillMaxWidth().testTag("mech_spec_${spec.id.lowercase()}")
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text("Free Independent Mechanic Resource:", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                        MechanicLookupProvider.entries.forEach { prov ->
                            FilterChip(
                                selected = selectedProvider == prov,
                                onClick = {
                                    viewModel.updateSettings { it.copy(mechanicLookupProvider = prov.id) }
                                    viewModel.postStatus("Mechanic lookup directory set to: ${prov.label}")
                                },
                                label = { Text(prov.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.fillMaxWidth().testTag("mech_prov_${prov.id.lowercase()}")
                            )
                        }
                    }
                }
            }
        }

        // 4. PLAIN-ENGLISH GM EV DTC FAULT DECODER & MODE 04 CLEARER (Feature #12)
        item {
            CockpitCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Bolt EV Fault Decoder & Clearer",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = { viewModel.clearObdDtcFaults() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("clear_dtc_mode04_btn")
                    ) {
                        Text("Clear DTC", maxLines = 1, softWrap = false)
                    }
                }

                if (telemetry.activeDtcCodes.isNotEmpty()) {
                    telemetry.activeDtcCodes.forEach { code ->
                        val decoded = BoltObdPidDictionary.decodeBoltDtc(code)
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = FaultCrimsonDark,
                            border = BorderStroke(1.dp, FaultCrimson),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("${decoded.code}: ${decoded.title}", style = MaterialTheme.typography.titleSmall, color = FaultCrimson)
                                Text(decoded.plainEnglishCause, style = MaterialTheme.typography.bodySmall, color = CockpitTextPrimary)
                                Text(
                                    text = if (decoded.safeToClearAfterBuggyDcfc) "Safe to clear if triggered by a glitchy public DCFC stall." else "Inspect hardware / warranty before clearing.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ArbitrageGold
                                )
                            }
                        }
                    }
                } else {
                    Text("No active OBD2 fault codes reported.", style = MaterialTheme.typography.bodySmall, color = RegenEmerald)
                }

                HorizontalDivider(color = HairlineSlateBorder)
                Text("Plain-English Bolt DTC Quick Lookup (try U2603, P0BBD, P0534, U0100):", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                OutlinedTextField(
                    value = dtcLookupInput,
                    onValueChange = { dtcLookupInput = it.uppercase() },
                    label = { Text("Enter GM/OBD Fault Code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("dtc_lookup_input")
                )
                if (dtcLookupInput.length >= 4) {
                    val info = BoltObdPidDictionary.decodeBoltDtc(dtcLookupInput)
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = ElevatedGunmetal,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("${info.code} — ${info.title}", style = MaterialTheme.typography.titleSmall, color = BoltElectricCyan)
                            Text(info.plainEnglishCause, style = MaterialTheme.typography.bodySmall, color = CockpitTextSecondary)
                            Text(
                                text = "HV Warranty Eligible: ${if (info.coveredBy8Yr100kHvWarranty) "YES (8yr/100k)" else "No — Independent EV shop recommended"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (info.coveredBy8Yr100kHvWarranty) RegenEmerald else ThermalAmber
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBaselineDialog) {
        Save23kBaselineDialog(
            initialMiles = liveUntouchedTrip.takeIf { it > 0.0 } ?: baseline?.untouchedDashTripMiles,
            initialEff = baseline?.untouchedDashEfficiencyMiPerKwh,
            initialOdo = telemetry.odometerMiles.takeIf { it > 0.0 } ?: baseline?.ecuTotalOdometerMiles,
            initialAcKwh = telemetry.becmLifetimeAcKwh.takeIf { it > 0.0 } ?: baseline?.becmLifetimeKwhChargedAc,
            initialDcfcKwh = telemetry.becmLifetimeDcfcKwh.takeIf { it > 0.0 } ?: baseline?.becmLifetimeKwhChargedDcfc,
            initialRegenKwh = telemetry.becmLifetimeRegenKwh.takeIf { it > 0.0 } ?: baseline?.becmLifetimeKwhRegen,
            onDismiss = { showBaselineDialog = false },
            onSave = { tripMi, eff, odo, ac, dcfc, disch, regen ->
                viewModel.save23kVehicleBaseline(tripMi, eff, odo, ac, dcfc, disch, regen)
                showBaselineDialog = false
            }
        )
    }
}

@Composable
private fun Save23kBaselineDialog(
    initialMiles: Double?,
    initialEff: Double?,
    initialOdo: Double?,
    initialAcKwh: Double?,
    initialDcfcKwh: Double?,
    initialRegenKwh: Double?,
    onDismiss: () -> Unit,
    onSave: (Double, Double, Double, Double, Double, Double, Double) -> Unit
) {
    // Only pre-fill real saved or live OBD values — NEVER fake placeholder numbers!
    var tripMi by remember { mutableStateOf(initialMiles?.let { String.format(Locale.US, "%.1f", it) } ?: "") }
    var eff by remember { mutableStateOf(initialEff?.let { String.format(Locale.US, "%.1f", it) } ?: "") }
    var odo by remember { mutableStateOf(initialOdo?.let { String.format(Locale.US, "%.1f", it) } ?: "") }
    var acKwh by remember { mutableStateOf(initialAcKwh?.takeIf { it > 0.0 }?.toString() ?: "") }
    var dcfcKwh by remember { mutableStateOf(initialDcfcKwh?.takeIf { it > 0.0 }?.toString() ?: "") }
    var regenKwh by remember { mutableStateOf(initialRegenKwh?.takeIf { it > 0.0 }?.toString() ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateCockpit,
        title = { Text("Immortalize Vehicle Mileage Baseline") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (initialOdo != null) "Live OBD / saved odometer pre-filled. Enter your untouched Bolt dash Trip & mi/kWh."
                    else "OBD odometer not yet received — type values directly from your Bolt dash or connect Vgate 2S first.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )
                OutlinedTextField(
                    value = tripMi,
                    onValueChange = { tripMi = it },
                    label = { Text("Untouched Dash Trip Miles") },
                    placeholder = { Text("Read from Bolt dash") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                OutlinedTextField(
                    value = eff,
                    onValueChange = { eff = it },
                    label = { Text("Dash Lifetime mi/kWh") },
                    placeholder = { Text("e.g. 3.4") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                OutlinedTextField(
                    value = odo,
                    onValueChange = { odo = it },
                    label = { Text("Total ECU Odometer Miles") },
                    placeholder = { Text("Read from OBD or dash") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = acKwh,
                        onValueChange = { acKwh = it },
                        label = { Text("AC kWh (opt)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = dcfcKwh,
                        onValueChange = { dcfcKwh = it },
                        label = { Text("DCFC kWh (opt)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = regenKwh,
                    onValueChange = { regenKwh = it },
                    label = { Text("Lifetime Regen kWh (opt)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val ac = acKwh.toDoubleOrNull() ?: 0.0
                    val dc = dcfcKwh.toDoubleOrNull() ?: 0.0
                    onSave(
                        tripMi.toDoubleOrNull() ?: 0.0,
                        eff.toDoubleOrNull() ?: 0.0,
                        odo.toDoubleOrNull() ?: 0.0,
                        ac,
                        dc,
                        ac + dc,
                        regenKwh.toDoubleOrNull() ?: 0.0
                    )
                },
                modifier = Modifier.testTag("confirm_23k_baseline_btn")
            ) { Text("Lock Into Vault") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
