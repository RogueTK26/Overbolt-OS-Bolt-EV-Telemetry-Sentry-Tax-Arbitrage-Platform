package com.example.overbolt.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.overbolt.domain.OverBoltDriverSafetyAndCareEngine
import com.example.overbolt.ui.OverBoltViewModel
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * OVERBOLT OS v2.0 — DRIVER SAFETY, TOU PEAK GUARD, POTHOLE LOGGER & GIG OFFER SCREENER
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Modular UI cards mounted inside `CockpitScreen.kt` so the main screen stays clean and fast:
 *   1. **Parked 12V CAN-Wakeup Guard & Weekday TOU Peak Guard Banner**: confirms when the Vgate
 *      OBD scanner has dropped into passive 15-minute `ATRV` sleep (protecting the 12V AGM
 *      battery) AND warns if the Bolt is charging during expensive weekday ON-PEAK utility hours.
 *   2. **Dawn Photophobia Glare Guard & 200Hz Z-Axis Pothole Logger**: toggles the warm amber
 *      low-glare cockpit filter and turns on Android's real `Sensor.TYPE_LINEAR_ACCELERATION`
 *      pothole spike detector (`>= 2.2G`).
 *   3. **Gig Offer Net-Profit & IRS Tax Shelter Screener**: punch in payout, miles, and minutes
 *      to get instant accept/decline profit math using your Bolt's real FIFO blended $/kWh!
 */
@Composable
fun DriverSafetyAndGigCockpitSection(
    viewModel: OverBoltViewModel,
    modifier: Modifier = Modifier
) {
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val touRates by viewModel.touRates.collectAsStateWithLifecycle()
    val potholeEvents by viewModel.potholeEvents.collectAsStateWithLifecycle()
    val isPotholeActive by viewModel.isPotholeLoggerActive.collectAsStateWithLifecycle()

    val dawnGlare = remember { OverBoltDriverSafetyAndCareEngine.evaluateDawnGlareRisk() }
    val touGuard = remember(touRates, telemetry.isChargerPluggedIn) {
        OverBoltDriverSafetyAndCareEngine.evaluateTouPeakChargingGuard(
            touRates = touRates,
            isCurrentlyCharging = telemetry.isChargerPluggedIn
        )
    }

    val poolState = viewModel.currentBatteryPoolState()
    var offerPayoutDraft by remember { mutableStateOf("14.50") }
    var offerMilesDraft by remember { mutableStateOf("6.2") }
    var offerMinutesDraft by remember { mutableStateOf("24") }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val gigEval = remember(offerPayoutDraft, offerMilesDraft, offerMinutesDraft, poolState.blendedPaidRatePerKwh) {
        val pay = offerPayoutDraft.toDoubleOrNull() ?: 0.0
        val mi = offerMilesDraft.toDoubleOrNull() ?: 1.0
        val mins = offerMinutesDraft.toIntOrNull() ?: 20
        OverBoltDriverSafetyAndCareEngine.evaluateGigOffer(
            payoutUsd = pay,
            miles = mi,
            minutes = mins,
            blendedElecRatePerKwh = poolState.blendedPaidRatePerKwh,
            miPerKwh = 3.9,
            irsRatePerMile = 0.725
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. PARKED 12V CAN-WAKEUP GUARD + WEEKDAY TOU PEAK CHARGING GUARD
        CockpitCard(
            borderColor = when {
                telemetry.is12vAutoRescueTriggered -> FaultCrimson
                touGuard.isOnPeakNow -> ThermalAmber
                telemetry.isPassiveParkedAtRvMode -> RegenEmerald
                else -> HairlineSlateBorder
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("12V Battery Sleep Guard & TOU Tariff Watch", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = when {
                            telemetry.is12vAutoRescueTriggered ->
                                "12V AUTO-RESCUE TRIGGERED (${String.format(Locale.US, "%.2f", telemetry.aux12vVolts)}V) • ESP32 HV-to-12V Wake Dispatched"
                            telemetry.isPassiveParkedAtRvMode ->
                                "PASSIVE ATRV SLEEP ACTIVE • BECM Gateway Asleep (15-min Pin-16 Watch)"
                            else ->
                                "Active Drive Polling • Pin-16 12V: ${String.format(Locale.US, "%.2f", telemetry.aux12vVolts)}V"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            telemetry.is12vAutoRescueTriggered -> FaultCrimson
                            telemetry.isPassiveParkedAtRvMode -> RegenEmerald
                            else -> BoltElectricCyan
                        }
                    )
                }
                Icon(
                    if (touGuard.isOnPeakNow) Icons.Default.ElectricBolt else Icons.Default.BatterySaver,
                    contentDescription = "12V and TOU Guard",
                    tint = if (touGuard.isOnPeakNow) ThermalAmber else RegenEmerald
                )
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (touGuard.isOnPeakNow) ThermalAmber.copy(alpha = 0.14f) else ElevatedGunmetal,
                border = BorderStroke(1.dp, if (touGuard.isOnPeakNow) ThermalAmber else HairlineSlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = touGuard.activeWindowLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (touGuard.isOnPeakNow) ThermalAmber else RegenEmerald
                    )
                    Text(
                        text = touGuard.recommendation,
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary
                    )
                }
            }
        }

        // 2. DAWN PHOTOPHOBIA GLARE GUARD & 200Hz Z-AXIS POTHOLE LOGGER
        CockpitCard(
            borderColor = if (settings.amberGlareGuardEnabled) ThermalAmber else BoltElectricCyan.copy(alpha = 0.45f)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Dawn Photophobia Glare Guard", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = dawnGlare.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (dawnGlare.recommendAmberGuard) ThermalAmber else CockpitTextSecondary
                    )
                }
                Switch(
                    checked = settings.amberGlareGuardEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.updateSettings { it.copy(amberGlareGuardEnabled = enabled) }
                        viewModel.postStatus(
                            if (enabled) "Warm Amber Low-Glare Cockpit Shield ENABLED."
                            else "Warm Amber Low-Glare Cockpit Shield OFF."
                        )
                    },
                    modifier = Modifier.testTag("dawn_amber_glare_switch")
                )
            }

            HorizontalDivider(color = HairlineSlateBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("200Hz Z-Axis Pothole & Suspension Logger", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (isPotholeActive)
                            "IMU Linear Accel Active (>= 2.2G vertical spike capture) • ${potholeEvents.size} hit(s)"
                        else
                            "Off • Tap to monitor sharp road/pothole impacts via Snapdragon IMU",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isPotholeActive) RegenEmerald else CockpitTextSecondary
                    )
                }
                Switch(
                    checked = isPotholeActive,
                    onCheckedChange = { viewModel.togglePotholeLogger() },
                    modifier = Modifier.testTag("pothole_200hz_switch")
                )
            }

            if (potholeEvents.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Recent Road Impacts:", style = MaterialTheme.typography.labelSmall, color = CockpitTextDim)
                    TextButton(
                        onClick = { viewModel.clearPotholeEvents() },
                        modifier = Modifier.testTag("clear_potholes_btn")
                    ) {
                        Text("Clear", style = MaterialTheme.typography.labelSmall)
                    }
                }
                potholeEvents.take(3).forEach { hit ->
                    Text(
                        text = "• ${timeFmt.format(Date(hit.timestampEpochMs))} — ${String.format(Locale.US, "%.2fG", hit.peakVerticalG)} @ ${hit.speedMphAtImpact.toInt()} mph (${hit.severityLabel})",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (hit.peakVerticalG >= 3.5) FaultCrimson else ThermalAmber
                    )
                }
            }
        }

        // 3. GIG OFFER NET-PROFIT & IRS TAX SHELTER SCREENER
        CockpitCard(borderColor = ArbitrageGold.copy(alpha = 0.6f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Gig Offer Profit & IRS Tax Screener", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Uses live Bolt FIFO pool ($${String.format(Locale.US, "%.3f", poolState.blendedPaidRatePerKwh)}/kWh) & $0.725/mi IRS shield",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary
                    )
                }
                val verdictColor = when (gigEval.verdict) {
                    "STRONG_ACCEPT" -> RegenEmerald
                    "BORDERLINE" -> ThermalAmber
                    else -> FaultCrimson
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = verdictColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, verdictColor)
                ) {
                    Text(
                        text = gigEval.verdict.replace("_", " "),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = verdictColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = offerPayoutDraft,
                    onValueChange = { offerPayoutDraft = it },
                    label = { Text("Pay ($)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("gig_payout_input")
                )
                OutlinedTextField(
                    value = offerMilesDraft,
                    onValueChange = { offerMilesDraft = it },
                    label = { Text("Miles") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("gig_miles_input")
                )
                OutlinedTextField(
                    value = offerMinutesDraft,
                    onValueChange = { offerMinutesDraft = it },
                    label = { Text("Mins") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(0.9f).testTag("gig_mins_input")
                )
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = ElevatedGunmetal,
                border = BorderStroke(1.dp, HairlineSlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("HOURLY NET", style = MaterialTheme.typography.labelSmall, color = CockpitTextDim, maxLines = 1, softWrap = false)
                        Text(
                            text = String.format(Locale.US, "$%.2f/hr", gigEval.effectiveHourlyRateUsd),
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = RegenEmerald,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("ELEC COST", style = MaterialTheme.typography.labelSmall, color = CockpitTextDim, maxLines = 1, softWrap = false)
                        Text(
                            text = String.format(Locale.US, "$%.2f", gigEval.electricityCostUsd),
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = BoltElectricCyan,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text("IRS SHIELD", style = MaterialTheme.typography.labelSmall, color = CockpitTextDim, maxLines = 1, softWrap = false)
                        Text(
                            text = String.format(Locale.US, "$%.2f", gigEval.irsTaxShelterUsd),
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = ArbitrageGold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}
