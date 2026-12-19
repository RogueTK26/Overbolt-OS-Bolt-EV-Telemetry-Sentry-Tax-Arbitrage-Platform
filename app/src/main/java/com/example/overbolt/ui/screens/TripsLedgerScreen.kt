package com.example.overbolt.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.example.overbolt.data.local.TripClassification
import com.example.overbolt.data.local.TripEntity
import com.example.overbolt.ui.OverBoltViewModel
import com.example.overbolt.ui.components.BackgroundAutoTripAndGeofenceCard
import com.example.overbolt.ui.components.CockpitCard
import com.example.overbolt.ui.components.TelemetryStatTile
import com.example.overbolt.ui.components.TripsTimewarpAndOvernightSection
import com.example.overbolt.ui.components.WatchConnectivityAndReceiptCard
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * TAB 2: TRIPS & PRIUS IRS SCHEDULE C LEDGER (MileAudit Pro Core + EV Arbitrage)
 * =========================================================================================
 */
@Composable
fun TripsLedgerScreen(
    viewModel: OverBoltViewModel,
    onOpenWatchSimulator: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val trips by viewModel.trips.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isDrivingLocked by viewModel.isDrivingLocked.collectAsStateWithLifecycle()
    var filterClassification by remember { mutableStateOf<TripClassification?>(null) }
    var showLogTripDialog by remember { mutableStateOf(false) }

    val filteredTrips = remember(trips, filterClassification) {
        if (filterClassification == null) trips else trips.filter { it.classification == filterClassification }
    }

    val totalBusinessMiles = remember(trips) {
        trips.filter { it.classification == TripClassification.BUSINESS }
            .sumOf { it.verifiedDistanceMiles ?: it.rawDistanceMiles }
    }
    val totalIrsDeduction = remember(trips) { trips.sumOf { it.irsDeductionValueUsd } }
    val totalNetArbitrage = remember(trips) { trips.sumOf { it.netEvTaxArbitrageProfitUsd } }
    val totalSavedVsPrius = remember(trips) {
        trips.sumOf { it.prius50MpgEquivalentCostUsd - it.paidElectricityCostUsd }
    }
    val avgEfficiency = remember(trips) {
        val valid = trips.filter { it.efficiencyMiPerKwh > 0.5 }
        if (valid.isEmpty()) 0.0 else valid.map { it.efficiencyMiPerKwh }.average()
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("Fuel Efficiency & IRS Tax Ledger (Estimate)", style = MaterialTheme.typography.headlineLarge)
                Text(
                    text = "2026 IRS Rates: $0.725/mi Biz • $0.205/mi Med • $0.14/mi Char | Gas Ref: ${settings.manualGasStationName} ($${String.format(Locale.US, "%.2f", settings.manualGasFallbackPrice)}/gal)",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )
            }

            if (isDrivingLocked) {
                item {
                    CockpitCard(borderColor = ThermalAmber) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = "Driving Lockout", tint = ThermalAmber)
                            Text(
                                text = "PARKED-ONLY SAFETY LOCK ACTIVE (> 5 mph): Manual trip editing and deletion are locked while driving.",
                                style = MaterialTheme.typography.labelMedium,
                                color = ThermalAmber
                            )
                        }
                    }
                }
            }

            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryStatTile(
                        label = "IRS Deduction",
                        value = String.format(Locale.US, "$%.2f", totalIrsDeduction),
                        accentColor = ArbitrageGold,
                        subtext = String.format(Locale.US, "%.1f biz mi", totalBusinessMiles),
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = "EV Arbitrage",
                        value = String.format(Locale.US, "$%.2f", totalNetArbitrage),
                        accentColor = RegenEmerald,
                        subtext = "IRS minus paid kWh",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryStatTile(
                        label = "Avg Efficiency",
                        value = if (avgEfficiency > 0.0) String.format(Locale.US, "%.1f mi/kWh", avgEfficiency) else "--",
                        accentColor = BoltElectricCyan,
                        subtext = if (avgEfficiency > 0.0) "${(avgEfficiency * 33.705).toInt()} MPGe" else "Log first trip",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = "Saved vs Prius",
                        value = String.format(Locale.US, "$%.2f", totalSavedVsPrius),
                        accentColor = RegenEmerald,
                        subtext = "vs 50 MPG baseline",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Low-Power Background Auto-Trip & Geofence Tag Watcher
            item {
                BackgroundAutoTripAndGeofenceCard(viewModel = viewModel)
            }

            // Filter Pills — horizontally scrollable so every chip stays crisp on one line
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = filterClassification == null,
                        onClick = { filterClassification = null },
                        label = { Text("All (${trips.size})", maxLines = 1, softWrap = false) },
                        modifier = Modifier.testTag("filter_trips_all")
                    )
                    TripClassification.entries.forEach { cls ->
                        FilterChip(
                            selected = filterClassification == cls,
                            onClick = { filterClassification = cls },
                            label = {
                                Text(
                                    text = cls.name.lowercase().replaceFirstChar { it.uppercase() },
                                    maxLines = 1,
                                    softWrap = false
                                )
                            },
                            modifier = Modifier.testTag("filter_trips_${cls.name.lowercase()}")
                        )
                    }
                }
            }

            if (filteredTrips.isEmpty()) {
                item {
                    CockpitCard {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.Route,
                                contentDescription = "No Trips Yet",
                                tint = BoltElectricCyan,
                                modifier = Modifier.size(44.dp)
                            )
                            Text("No trips recorded yet", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Connect Vgate iCar Pro 2S on Cockpit, stream your Google Timeline.json in Vault, or tap '+ Log Trip' below to record a drive.",
                                style = MaterialTheme.typography.bodySmall,
                                color = CockpitTextSecondary
                            )
                        }
                    }
                }
            } else {
                items(filteredTrips, key = { it.id }) { trip ->
                    TripAuditCard(
                        trip = trip,
                        isDrivingLocked = isDrivingLocked,
                        onReclassify = { newCls -> viewModel.reclassifyTrip(trip, newCls) },
                        onVerifyRoute = { viewModel.verifyTripRouteDistance(trip) },
                        onDelete = { viewModel.deleteTrip(trip) }
                    )
                }
            }

            // BOTTOM OF TRIPS SCREEN: Watch Connectivity & Data Receipt + Timewarp Audit + Overnight Vault
            item {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Watch Data Link, Shift Timewarp & Overnight Vault",
                    style = MaterialTheme.typography.titleLarge,
                    color = BoltElectricCyan
                )
                Text(
                    text = "Verify Amazfit Balance 2 packet receipts, audit workplace T0–T4 pre-shift logins, and manage SHA-256 overnight custody records.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )
            }

            item {
                WatchConnectivityAndReceiptCard(
                    viewModel = viewModel,
                    onOpenWatchSimulator = onOpenWatchSimulator
                )
            }

            item {
                TripsTimewarpAndOvernightSection(
                    viewModel = viewModel,
                    onOpenWatchSimulator = onOpenWatchSimulator
                )
            }
        }

        FloatingActionButton(
            onClick = {
                if (isDrivingLocked) {
                    viewModel.postStatus("Parked-Only Safety Lock: stop vehicle (<= 5 mph) to log or edit trips.")
                } else {
                    showLogTripDialog = true
                }
            },
            containerColor = if (isDrivingLocked) CockpitTextDim else BoltElectricCyan,
            contentColor = CarbonObsidian,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("fab_log_trip")
        ) {
            Icon(if (isDrivingLocked) Icons.Default.Lock else Icons.Default.Add, contentDescription = "Log Trip Manually")
        }
    }

    if (showLogTripDialog) {
        LogTripManualDialog(
            onDismiss = { showLogTripDialog = false },
            onSave = { miles, kwh, regen, startLbl, endLbl, cls, purpose, startOdo, endOdo ->
                viewModel.finishActiveOrLogTrip(
                    milesDriven = miles,
                    netKwhConsumed = kwh,
                    regenKwh = regen,
                    startLabel = startLbl,
                    endLabel = endLbl,
                    classification = cls,
                    businessPurpose = purpose,
                    startOdo = startOdo,
                    endOdo = endOdo
                )
                showLogTripDialog = false
            }
        )
    }
}

@Composable
private fun TripAuditCard(
    trip: TripEntity,
    isDrivingLocked: Boolean,
    onReclassify: (TripClassification) -> Unit,
    onVerifyRoute: () -> Unit,
    onDelete: () -> Unit
) {
    val dateText = remember(trip.startTimeEpochMs) {
        SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.US).format(Date(trip.startTimeEpochMs))
    }
    val miles = trip.verifiedDistanceMiles ?: trip.rawDistanceMiles
    val badgeColor = when (trip.classification) {
        TripClassification.BUSINESS -> ArbitrageGold
        TripClassification.COMMUTE -> BoltElectricCyan
        TripClassification.MEDICAL -> RegenEmerald
        TripClassification.CHARITY -> ThermalAmber
        TripClassification.PERSONAL -> CockpitTextSecondary
    }

    CockpitCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("${trip.startLabel} → ${trip.endLabel}", style = MaterialTheme.typography.titleMedium)
                Text(dateText, style = MaterialTheme.typography.bodySmall, color = CockpitTextDim)
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = SurfaceHighlight,
                border = BorderStroke(1.dp, badgeColor)
            ) {
                Text(
                    text = trip.classification.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Text(trip.businessPurposeNote, style = MaterialTheme.typography.bodySmall, color = CockpitTextSecondary)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = String.format(Locale.US, "%.1f mi • %.1f mi/kWh (%d MPGe)", miles, trip.efficiencyMiPerKwh, trip.equivalentMpge.toInt()),
                style = MaterialTheme.typography.labelMedium,
                color = BoltElectricCyan
            )
            Text(
                text = String.format(Locale.US, "Regen %.0f%%", trip.regenCaptureScorePercent),
                style = MaterialTheme.typography.labelMedium,
                color = RegenEmerald
            )
        }

        if (trip.startOdometerMiles != null && trip.endOdometerMiles != null) {
            Text(
                text = String.format(Locale.US, "OBD Odometer: %.1f → %.1f mi (%s)", trip.startOdometerMiles, trip.endOdometerMiles, trip.verificationStatus.name),
                style = MaterialTheme.typography.labelSmall,
                color = CockpitTextDim
            )
        }

        Surface(
            shape = MaterialTheme.shapes.small,
            color = ElevatedGunmetal,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = String.format(
                        Locale.US,
                        "Paid Elec: $%.2f (Free Work: $%.2f) • Prius Gas: $%.2f • IRS: $%.2f",
                        trip.paidElectricityCostUsd,
                        trip.freeWorkElectricityValueUsd,
                        trip.prius50MpgEquivalentCostUsd,
                        trip.irsDeductionValueUsd
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = CockpitTextPrimary
                )
                Text(
                    text = "Gas Audit: ${trip.gasStationNameAndAddress} @ $${String.format(Locale.US, "%.2f", trip.gasReferencePricePerGal)}/gal (${trip.gasPriceSourceCitation})",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextDim
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                OutlinedButton(
                    onClick = onVerifyRoute,
                    enabled = !isDrivingLocked,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("verify_route_${trip.id}")
                ) {
                    Icon(Icons.Default.AltRoute, contentDescription = "Verify Route Distance", modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Verify Route", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
                TripClassification.entries.forEach { cls ->
                    if (cls != trip.classification) {
                        TextButton(
                            onClick = { onReclassify(cls) },
                            enabled = !isDrivingLocked,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("trip_${trip.id}_to_${cls.name.lowercase()}")
                        ) {
                            Text("Set ${cls.name.lowercase().replaceFirstChar { it.uppercase() }}", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }
            }
            IconButton(
                onClick = onDelete,
                enabled = !isDrivingLocked,
                modifier = Modifier.testTag("delete_trip_${trip.id}")
            ) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Trip", tint = CockpitTextDim)
            }
        }
    }
}

@Composable
private fun LogTripManualDialog(
    onDismiss: () -> Unit,
    onSave: (Double, Double, Double, String, String, TripClassification, String, Double?, Double?) -> Unit
) {
    var milesText by remember { mutableStateOf("14.2") }
    var kwhText by remember { mutableStateOf("3.3") }
    var startLabel by remember { mutableStateOf("Home") }
    var endLabel by remember { mutableStateOf("Costco Instacart Batch") }
    var purpose by remember { mutableStateOf("Instacart shopping & customer delivery") }
    var startOdo by remember { mutableStateOf("") }
    var endOdo by remember { mutableStateOf("") }
    var selectedCls by remember { mutableStateOf(TripClassification.BUSINESS) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateCockpit,
        title = { Text("Log Bolt EV Trip & Prius Score") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = milesText,
                        onValueChange = { milesText = it },
                        label = { Text("Miles") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = kwhText,
                        onValueChange = { kwhText = it },
                        label = { Text("kWh Used") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = startLabel,
                    onValueChange = { startLabel = it },
                    label = { Text("Start Location Label") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = endLabel,
                    onValueChange = { endLabel = it },
                    label = { Text("Destination Label") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = purpose,
                    onValueChange = { purpose = it },
                    label = { Text("IRS Business Purpose Note") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startOdo,
                        onValueChange = { startOdo = it },
                        label = { Text("Start Odo (opt)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endOdo,
                        onValueChange = { endOdo = it },
                        label = { Text("End Odo (opt)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TripClassification.entries.forEach { cls ->
                        FilterChip(
                            selected = selectedCls == cls,
                            onClick = { selectedCls = cls },
                            label = { Text(cls.name.take(4)) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val m = milesText.toDoubleOrNull() ?: 0.0
                    val k = kwhText.toDoubleOrNull() ?: 0.1
                    if (m > 0.0) {
                        onSave(
                            m, k, k * 0.14, startLabel, endLabel, selectedCls, purpose,
                            startOdo.toDoubleOrNull(), endOdo.toDoubleOrNull()
                        )
                    }
                },
                modifier = Modifier.testTag("confirm_log_trip_btn")
            ) {
                Text("Save & Score")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
