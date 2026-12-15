package com.example.overbolt.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.example.overbolt.data.local.ChargerType
import com.example.overbolt.data.local.TouPeriodType
import com.example.overbolt.obd.BoltObdPidDictionary
import com.example.overbolt.ui.OverBoltViewModel
import com.example.overbolt.ui.components.CockpitCard
import com.example.overbolt.ui.components.TelemetryStatTile
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * TAB 3: CHARGING VAULT, FIFO POOL, STATION DIRECTORY, TOU RATES & FROST CURVE PREDICTOR
 * =========================================================================================
 */
@Composable
fun ChargingAndFrostScreen(
    viewModel: OverBoltViewModel,
    modifier: Modifier = Modifier
) {
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sessions by viewModel.chargeSessions.collectAsStateWithLifecycle()
    val stations by viewModel.chargerStations.collectAsStateWithLifecycle()
    val touRates by viewModel.touRates.collectAsStateWithLifecycle()
    val frostForecast by viewModel.frostForecast.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var showAddChargeDialog by remember { mutableStateOf(false) }
    var showAddStationDialog by remember { mutableStateOf(false) }
    var showAddTouDialog by remember { mutableStateOf(false) }

    // Custom MP3/WAV pickers for Feature #6 (DCFC 55% & 68% Step-Down Cliffs)
    val step1AudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            viewModel.updateSettings { s -> s.copy(dcfcStep1AudioUri = it.toString()) }
            viewModel.postStatus("Assigned custom audio alert for 55% DCFC Step-Down!")
        }
    }
    val step2AudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            viewModel.updateSettings { s -> s.copy(dcfcStep2AudioUri = it.toString()) }
            viewModel.postStatus("Assigned custom audio alert for 68% 'Unplug Now!' DCFC Cliff!")
        }
    }

    val pool = viewModel.currentBatteryPoolState()
    val dcfcAdvice = remember(telemetry.packTempFahrenheit, telemetry.displayedSocPercent) {
        BoltObdPidDictionary.evaluateBoltDcfcReadiness(
            packTempF = telemetry.packTempFahrenheit,
            socPercent = telemetry.displayedSocPercent
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Charging Vault & Frost Coach", style = MaterialTheme.typography.headlineLarge)
            Text(
                text = "FIFO Free-vs-Paid Battery Pool • DCFC 55%/68% MP3 Alerter • Windshield Thaw Curve",
                style = MaterialTheme.typography.bodySmall,
                color = CockpitTextSecondary
            )
        }

        // 1. FIFO BATTERY ENERGY COST POOL CARD
        item {
            CockpitCard(borderColor = RegenEmerald.copy(alpha = 0.6f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "FIFO Battery Cost Pool (65 kWh)",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { showAddChargeDialog = true },
                        modifier = Modifier.testTag("log_charge_session_btn"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.EvStation, contentDescription = "Log Charge", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Log Charge", maxLines = 1, softWrap = false)
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryStatTile(
                        label = "Blended Rate",
                        value = String.format(Locale.US, "$%.3f", pool.blendedPaidRatePerKwh),
                        accentColor = RegenEmerald,
                        subtext = "Actual $/kWh in pack",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = "Free Charge %",
                        value = String.format(Locale.US, "%.0f%%", pool.freeElectronPercentage),
                        accentColor = BoltElectricCyan,
                        subtext = String.format(Locale.US, "%.1f kWh stored", pool.currentStoredKwh),
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = "Free Credit",
                        value = String.format(Locale.US, "$%.2f", pool.totalFreeWorkSubsidyDollarsInPack),
                        accentColor = ArbitrageGold,
                        subtext = "Free Public Pool",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 2. DCFC THERMAL PRE-CONDITIONING & CUSTOM MP3 STEP-DOWN ALERTER (Features #5 & #6)
        item {
            CockpitCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Bolt, contentDescription = "DCFC Coach", tint = ThermalAmber)
                        Text("DCFC Curve & Pre-Conditioning", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = "Est Peak: ${dcfcAdvice.expectedPeakKwAtCurrentTemp.toInt()} kW",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (dcfcAdvice.idealTempReached) RegenEmerald else ThermalAmber
                    )
                }

                Text(
                    text = dcfcAdvice.thermalCoachInstruction,
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextPrimary
                )

                HorizontalDivider(color = HairlineSlateBorder)
                Text("Custom MP3 / Sound Alerts for Bolt DCFC Cliffs:", style = MaterialTheme.typography.labelLarge)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { step1AudioPicker.launch(arrayOf("audio/*")) },
                        modifier = Modifier.weight(1f).testTag("pick_dcfc_step1_mp3")
                    ) {
                        Icon(Icons.Default.MusicNote, contentDescription = "Pick 55% MP3", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (settings.dcfcStep1AudioUri.isBlank()) "Pick 55% MP3" else "55% Audio Set")
                    }
                    IconButton(onClick = { viewModel.testDcfcStepDownAudio(1) }, modifier = Modifier.testTag("test_dcfc_step1_btn")) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Test 55% Alert", tint = BoltElectricCyan)
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { step2AudioPicker.launch(arrayOf("audio/*")) },
                        modifier = Modifier.weight(1f).testTag("pick_dcfc_step2_mp3")
                    ) {
                        Icon(Icons.Default.MusicNote, contentDescription = "Pick 68% MP3", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (settings.dcfcStep2AudioUri.isBlank()) "Pick 68% Unplug MP3" else "68% Audio Set")
                    }
                    IconButton(onClick = { viewModel.testDcfcStepDownAudio(2) }, modifier = Modifier.testTag("test_dcfc_step2_btn")) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Test 68% Alert", tint = ThermalAmber)
                    }
                }
            }
        }

        // 3. PREDICTIVE WINDSHIELD FROST & 7.5 kW THAW CURVE CALCULATOR (Feature #19)
        item {
            CockpitCard(borderColor = FrostIceBlue.copy(alpha = 0.6f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AcUnit, contentDescription = "Frost Predictor", tint = FrostIceBlue)
                        Text("Windshield Frost & Thaw Curve", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = String.format(Locale.US, "Depart %d:%02d", settings.plannedDepartureHour, settings.plannedDepartureMinute),
                        style = MaterialTheme.typography.labelMedium,
                        color = FrostIceBlue
                    )
                }

                if (frostForecast != null) {
                    val f = frostForecast!!
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TelemetryStatTile(
                            label = "Frost Threat",
                            value = f.frostThreatLevel.replace("_", " "),
                            accentColor = if (f.frostThreatLevel == "NONE") RegenEmerald else FrostIceBlue,
                            subtext = "${f.ambientTempF.toInt()}°F • Dew ${f.dewPointF.toInt()}°F",
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryStatTile(
                            label = "7.5kW Defrost",
                            value = "${f.estimatedDefrostMinutes} min",
                            accentColor = ThermalAmber,
                            subtext = "${f.relativeHumidityPct}% RH • ${f.windSpeedMph.toInt()} mph",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        text = "Recommended Remote Start: ${f.recommendedRemoteStartTime}",
                        style = MaterialTheme.typography.titleSmall,
                        color = BoltElectricCyan
                    )
                    Text(f.plugInColdWeatherAdvice, style = MaterialTheme.typography.bodySmall, color = CockpitTextSecondary)
                    Text(f.fetchedAtSummary, style = MaterialTheme.typography.labelSmall, color = CockpitTextDim)
                } else {
                    Text(
                        text = "Queries Open-Meteo dew point, cloud radiative cooling & humidity to calculate exact Bolt 7.5 kW heater defrost minutes before your morning commute.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.refreshFrostForecast() },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).testTag("refresh_frost_curve_btn")
                    ) {
                        Icon(Icons.Default.Thermostat, contentDescription = "Fetch Frost", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Check Live Frost")
                    }
                    OutlinedButton(
                        onClick = { viewModel.triggerEsp32Action("/api/remote-start", "ESP32 Climate Start") },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).testTag("esp32_remote_start_btn")
                    ) {
                        Icon(Icons.Default.PowerSettingsNew, contentDescription = "ESP32 Remote Start", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ESP32 Pre-Heat")
                    }
                }
            }
        }

        // 4. VISITED EV CHARGER STATION DIRECTORY (User Custom Feature)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Visited EV Charger Directory (${stations.size})",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { showAddStationDialog = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("add_station_btn")
                ) {
                    Icon(Icons.Default.AddLocationAlt, contentDescription = "Add Station", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Station", maxLines = 1, softWrap = false)
                }
            }
        }

        if (stations.isEmpty()) {
            item {
                CockpitCard {
                    Text(
                        text = "Save your Public Charger, Home NeoCharge, and favorite CCS1 stations here with exact $/kWh pricing and stall tips.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary
                    )
                }
            }
        } else {
            items(stations, key = { it.id }) { st ->
                CockpitCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(st.stationName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${st.networkName} • ${st.chargerType.name} • Max ${st.observedMaxKw} kW",
                                style = MaterialTheme.typography.bodySmall,
                                color = CockpitTextSecondary
                            )
                            if (st.stallNotesAndTips.isNotBlank()) {
                                Text(st.stallNotesAndTips, style = MaterialTheme.typography.bodySmall, color = CockpitTextDim)
                            }
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = if (st.isFreeCharging) "FREE" else String.format(Locale.US, "$%.2f/kWh", st.defaultCostPerKwhUsd),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (st.isFreeCharging) RegenEmerald else ArbitrageGold
                            )
                            IconButton(onClick = { viewModel.deleteChargerStation(st) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Station", tint = CockpitTextDim)
                            }
                        }
                    }
                }
            }
        }

        // 5. HISTORICAL TIME-OF-USE (TOU) UTILITY RATE ARCHIVE
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Utility TOU Rate Archive (${touRates.size})",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { showAddTouDialog = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("add_tou_rate_btn")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add TOU Rate", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("Archive Rate", maxLines = 1, softWrap = false)
                }
            }
        }

        items(touRates, key = { it.id }) { rate ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = SlateCockpit,
                border = BorderStroke(1.dp, HairlineSlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${rate.periodType.name.replace("_", " ")} (${rate.startHour24}:00–${rate.endHour24}:00 ${if (rate.isWeekendRate) "Wknd" else "Wkdy"})",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "${rate.utilityProviderName} • ${rate.ratePlanName} • Eff: ${rate.effectiveStartDate}",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextDim
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "$%.3f/kWh", rate.ratePerKwhUsd),
                        style = MaterialTheme.typography.labelLarge,
                        color = BoltElectricCyan
                    )
                    IconButton(onClick = { viewModel.deleteTouRate(rate) }) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Rate", tint = CockpitTextDim)
                    }
                }
            }
        }

        // 6. RECENT CHARGING SESSIONS LOG
        if (sessions.isNotEmpty()) {
            item {
                Text("Recent Charging Sessions (${sessions.size})", style = MaterialTheme.typography.titleLarge)
            }
            items(sessions.take(10), key = { it.id }) { cs ->
                val stamp = SimpleDateFormat("MMM d • h:mm a", Locale.US).format(Date(cs.startTimeEpochMs))
                CockpitCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(cs.stationName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "$stamp • +${String.format(Locale.US, "%.1f", cs.kwhAddedToPack)} kWh pack (${cs.importSource})",
                                style = MaterialTheme.typography.bodySmall,
                                color = CockpitTextSecondary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = if (cs.isFreeWorkSession) "$0.00 FREE" else String.format(Locale.US, "$%.2f", cs.paidCostUsd),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (cs.isFreeWorkSession) RegenEmerald else ThermalAmber
                            )
                            Text(
                                text = String.format(Locale.US, "Pool: $%.3f/kWh", cs.resultingPoolBlendedRatePerKwh),
                                style = MaterialTheme.typography.labelSmall,
                                color = CockpitTextDim
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddChargeDialog) {
        AddChargeSessionDialog(
            onDismiss = { showAddChargeDialog = false },
            onSave = { name, type, kwh, isFree, manualCost, useTou ->
                viewModel.logChargingSession(name, type, kwh, isFree, manualCost, useTou)
                showAddChargeDialog = false
            }
        )
    }

    if (showAddStationDialog) {
        AddStationDialog(
            onDismiss = { showAddStationDialog = false },
            onSave = { name, net, type, isFree, rate, kw, notes ->
                viewModel.addChargerStation(name, net, type, isFree, rate, kw, notes)
                showAddStationDialog = false
            }
        )
    }

    if (showAddTouDialog) {
        AddTouRateDialog(
            onDismiss = { showAddTouDialog = false },
            onSave = { prov, plan, startD, endD, period, wknd, sH, eH, rate ->
                viewModel.addTouRate(prov, plan, startD, endD, period, wknd, sH, eH, rate)
                showAddTouDialog = false
            }
        )
    }
}

@Composable
private fun AddChargeSessionDialog(
    onDismiss: () -> Unit,
    onSave: (String, ChargerType, Double, Boolean, Double?, Boolean) -> Unit
) {
    var stationName by remember { mutableStateOf("Public Charger") }
    var kwhText by remember { mutableStateOf("24.0") }
    var isFree by remember { mutableStateOf(true) }
    var manualCostText by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(ChargerType.WORK_FREE_L2) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateCockpit,
        title = { Text("Log Charging Session (FIFO Pool)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = stationName,
                    onValueChange = { stationName = it },
                    label = { Text("Station Name") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = kwhText,
                    onValueChange = { kwhText = it },
                    label = { Text("Wall Energy Delivered (kWh)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Free Public Charging ($0.00)", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isFree, onCheckedChange = {
                        isFree = it
                        selectedType = if (it) ChargerType.WORK_FREE_L2 else ChargerType.HOME_NEOCHARGE_L2
                        if (!it && stationName == "Public Charger") stationName = "Home NeoCharge"
                        if (it && stationName == "Home NeoCharge") stationName = "Public Charger"
                    })
                }
                if (!isFree) {
                    OutlinedTextField(
                        value = manualCostText,
                        onValueChange = { manualCostText = it },
                        label = { Text("Paid USD (Leave blank for TOU Auto-Calc)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val kwh = kwhText.toDoubleOrNull() ?: 0.0
                    if (kwh > 0.0) {
                        onSave(stationName, selectedType, kwh, isFree, manualCostText.toDoubleOrNull(), manualCostText.isBlank())
                    }
                },
                modifier = Modifier.testTag("confirm_log_charge_btn")
            ) { Text("Mix Into Pack") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AddStationDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, ChargerType, Boolean, Double, Double, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var network by remember { mutableStateOf("ChargePoint") }
    var isFree by remember { mutableStateOf(false) }
    var costText by remember { mutableStateOf("0.36") }
    var maxKwText by remember { mutableStateOf("6.6") }
    var notes by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ChargerType.PUBLIC_L2) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateCockpit,
        title = { Text("Save EV Charger Station") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Station Name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = network, onValueChange = { network = it }, label = { Text("Network (ChargePoint, EA, NeoCharge)") }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Free Station ($0.00/kWh)")
                    Switch(checked = isFree, onCheckedChange = { isFree = it })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isFree) {
                        OutlinedTextField(
                            value = costText,
                            onValueChange = { costText = it },
                            label = { Text("$/kWh") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = maxKwText,
                        onValueChange = { maxKwText = it },
                        label = { Text("Max kW") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Stall Tips / Reliability Notes") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        val kw = maxKwText.toDoubleOrNull() ?: 6.6
                        val resolvedType = if (kw >= 25.0) ChargerType.PUBLIC_DCFC else if (isFree) ChargerType.WORK_FREE_L2 else type
                        onSave(name, network, resolvedType, isFree, costText.toDoubleOrNull() ?: 0.0, kw, notes)
                    }
                },
                modifier = Modifier.testTag("confirm_add_station_btn")
            ) { Text("Save Station") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AddTouRateDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, TouPeriodType, Boolean, Int, Int, Double) -> Unit
) {
    var provider by remember { mutableStateOf("Home Utility") }
    var plan by remember { mutableStateOf("EV-TOU-2026") }
    var effectiveDate by remember { mutableStateOf("2026-01-01") }
    var startHr by remember { mutableStateOf("0") }
    var endHr by remember { mutableStateOf("6") }
    var rateText by remember { mutableStateOf("0.115") }
    var period by remember { mutableStateOf(TouPeriodType.SUPER_OFF_PEAK) }
    var isWeekend by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateCockpit,
        title = { Text("Archive Utility TOU Rate") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = provider, onValueChange = { provider = it }, label = { Text("Utility Provider") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = plan, onValueChange = { plan = it }, label = { Text("Rate Plan Name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = effectiveDate, onValueChange = { effectiveDate = it }, label = { Text("Effective Date (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = startHr, onValueChange = { startHr = it }, label = { Text("Start Hr") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = endHr, onValueChange = { endHr = it }, label = { Text("End Hr") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = rateText, onValueChange = { rateText = it }, label = { Text("$/kWh") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Weekend Rate Schedule")
                    Switch(checked = isWeekend, onCheckedChange = { isWeekend = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        provider, plan, effectiveDate, "9999-12-31", period, isWeekend,
                        startHr.toIntOrNull() ?: 0, endHr.toIntOrNull() ?: 6, rateText.toDoubleOrNull() ?: 0.14
                    )
                },
                modifier = Modifier.testTag("confirm_add_tou_btn")
            ) { Text("Save Rate") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
