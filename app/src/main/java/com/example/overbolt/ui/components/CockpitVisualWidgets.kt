package com.example.overbolt.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.overbolt.data.local.TripClassification
import com.example.overbolt.domain.FifoEnergyAndTaxArbitrageEngine
import com.example.ui.theme.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * =========================================================================================
 * OVERBOLT OS — CUSTOM CANVAS AUTOMOTIVE COCKPIT WIDGETS
 * =========================================================================================
 *
 * Includes:
 *  1. CockpitCard             -> Sleek dark gunmetal card with subtle hairline border
 *  2. CoastingSweetSpotBar    -> Live Regen <-> 0.0 kW Green Coasting <-> Draw bar (Feature #13)
 *  3. ParasiticDrainPieChart  -> Live Traction vs 7.5kW Heater vs A/C vs Batt Heater donut (Feature #2)
 *  4. Cell96BalanceBarChart   -> 96-cell BECM voltage balance bar inspector (Feature #10)
 *  5. VirtualTpmsMatrixWidget -> 1-tap Tire Rotation Matrix solving Bolt TPMS retraining (Feature #14)
 *  6. PriusTripSummaryDialog  -> End-of-trip efficiency score + 1-tap IRS classifier (Feature #1)
 *  7. CampDogModeOverlay      -> Full-screen 10.2" dash custom pet/camp mode banner (Feature #15)
 */

@Composable
fun CockpitCard(
    modifier: Modifier = Modifier,
    borderColor: Color = HairlineSlateBorder,
    containerColor: Color = SlateCockpit,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun TelemetryStatTile(
    label: String,
    value: String,
    accentColor: Color = BoltElectricCyan,
    subtext: String? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = ElevatedGunmetal,
        border = BorderStroke(1.dp, HairlineSlateBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = CockpitTextSecondary,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = accentColor,
                maxLines = 1
            )
            if (subtext != null) {
                Text(
                    text = subtext,
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextDim,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Feature #13: Live Power & "0.0 kW Coasting Sweet-Spot" Bar.
 * Negative kW (left) lights up Regen Emerald; near 0.0 kW lights up the green glide target;
 * positive kW (right) sweeps Cyan -> Thermal Amber under hard acceleration.
 */
@Composable
fun CoastingSweetSpotBar(
    instantPowerKw: Double,
    isCoastingSweetSpot: Boolean,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "REGEN (-60 kW)",
                style = MaterialTheme.typography.labelSmall,
                color = RegenEmerald
            )
            Surface(
                shape = RoundedCornerShape(50),
                color = if (isCoastingSweetSpot) RegenEmeraldDark else SurfaceHighlight,
                border = BorderStroke(1.dp, if (isCoastingSweetSpot) RegenEmerald else HairlineSlateBorder)
            ) {
                Text(
                    text = if (isCoastingSweetSpot) "0.0 kW GLIDE SWEET SPOT" else String.format(Locale.US, "%+.1f kW", instantPowerKw),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isCoastingSweetSpot) RegenEmerald else CockpitTextPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
            Text(
                text = "DRAW (+150 kW)",
                style = MaterialTheme.typography.labelSmall,
                color = ThermalAmber
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .clip(RoundedCornerShape(9.dp))
        ) {
            val w = size.width
            val h = size.height
            val midX = w * 0.35f // Regen occupies left 35%, Draw occupies right 65%

            // Background track
            drawRoundRect(
                color = SurfaceHighlight,
                size = Size(w, h),
                cornerRadius = CornerRadius(h / 2f, h / 2f)
            )

            // Center 0.0 kW sweet spot zone highlight
            drawRect(
                color = RegenEmerald.copy(alpha = if (isCoastingSweetSpot) 0.55f else 0.22f),
                topLeft = Offset(midX - 6f, 0f),
                size = Size(12f, h)
            )

            if (instantPowerKw < -0.2) {
                val frac = (abs(instantPowerKw) / 60.0).coerceIn(0.0, 1.0).toFloat()
                val barW = midX * frac
                drawRoundRect(
                    color = RegenEmerald,
                    topLeft = Offset(midX - barW, 0f),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(h / 2f, h / 2f)
                )
            } else if (instantPowerKw > 0.2) {
                val frac = (instantPowerKw / 150.0).coerceIn(0.0, 1.0).toFloat()
                val barW = (w - midX) * frac
                val drawBrush = Brush.horizontalGradient(
                    colors = listOf(BoltElectricCyan, ThermalAmber, FaultCrimson),
                    startX = midX,
                    endX = w
                )
                drawRoundRect(
                    brush = drawBrush,
                    topLeft = Offset(midX, 0f),
                    size = Size(barW, h),
                    cornerRadius = CornerRadius(h / 2f, h / 2f)
                )
            }

            // Crisp zero tick line
            drawLine(
                color = CockpitTextPrimary,
                start = Offset(midX, 0f),
                end = Offset(midX, h),
                strokeWidth = 3f
            )
        }
    }
}

/**
 * Feature #2: Real-Time Parasitic Drain Donut Chart separating Traction Motor from the
 * Bolt's 7.5 kW Cabin Heater, A/C Compressor, and 2.2 kW Battery Conditioning Heater.
 */
@Composable
fun ParasiticDrainPieChart(
    tractionKw: Double,
    cabinHeaterKw: Double,
    acKw: Double,
    batteryHeaterKw: Double,
    modifier: Modifier = Modifier
) {
    val total = max(0.1, tractionKw + cabinHeaterKw + acKw + batteryHeaterKw)
    val slices = listOf(
        Triple("Traction", tractionKw, BoltElectricCyan),
        Triple("Cabin Heat", cabinHeaterKw, ThermalAmber),
        Triple("A/C Comp", acKw, FrostIceBlue),
        Triple("Batt Heat", batteryHeaterKw, FaultCrimson)
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier.size(96.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                val strokeWidth = 15.dp.toPx()
                val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)

                drawArc(
                    color = SurfaceHighlight,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth)
                )

                var startAngle = -90f
                slices.forEach { (_, kw, color) ->
                    if (kw > 0.01) {
                        val sweep = ((kw / total) * 360.0).toFloat()
                        drawArc(
                            color = color,
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                        )
                        startAngle += sweep
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = String.format(Locale.US, "%.1f", tractionKw + cabinHeaterKw + acKw + batteryHeaterKw),
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = CockpitTextPrimary,
                    maxLines = 1,
                    softWrap = false
                )
                Text("kW LOAD", style = MaterialTheme.typography.labelSmall, color = CockpitTextDim, maxLines = 1)
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            slices.forEach { (label, kw, color) ->
                val pct = ((kw / total) * 100.0).toInt()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(color))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = CockpitTextSecondary,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "%.1f kW (%d%%)", kw, pct),
                        style = MaterialTheme.typography.labelMedium,
                        color = CockpitTextPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/**
 * Feature #10: 96-Cell Voltage Balance Inspector Chart (BECM Header 7E4).
 * Highlights the weakest cell in Crimson when delta exceeds 40 mV.
 */
@Composable
fun Cell96BalanceBarChart(
    cellVoltages: List<Double>,
    weakestCellIndex: Int,
    deltaMillivolts: Double,
    modifier: Modifier = Modifier
) {
    if (cellVoltages.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(ElevatedGunmetal),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Connect Vgate iCar Pro 2S (or run Bench Simulation) to inspect all 96 HV cell groups",
                style = MaterialTheme.typography.bodySmall,
                color = CockpitTextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(16.dp)
            )
        }
        return
    }

    val minV = cellVoltages.minOrNull() ?: 3.5
    val maxV = cellVoltages.maxOrNull() ?: 4.0
    val floorV = (minV - 0.04).coerceAtLeast(2.8)
    val ceilV = (maxV + 0.02).coerceAtLeast(floorV + 0.08)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(ElevatedGunmetal)
                .padding(horizontal = 6.dp, vertical = 10.dp)
        ) {
            val count = cellVoltages.size
            val barSlotW = size.width / count.toFloat()
            val barW = (barSlotW * 0.72f).coerceAtLeast(1.5f)

            cellVoltages.forEachIndexed { i, volts ->
                val norm = ((volts - floorV) / (ceilV - floorV)).coerceIn(0.05, 1.0).toFloat()
                val barH = size.height * norm
                val isWeak = (i + 1 == weakestCellIndex) && deltaMillivolts > 35.0
                val barColor = when {
                    isWeak -> FaultCrimson
                    deltaMillivolts > 40.0 -> ThermalAmber
                    else -> BoltElectricCyan
                }
                drawRect(
                    color = barColor,
                    topLeft = Offset(i * barSlotW, size.height - barH),
                    size = Size(barW, barH)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Cell #1", style = MaterialTheme.typography.labelSmall, color = CockpitTextDim)
            Text(
                text = String.format(Locale.US, "Min %.3fV • Max %.3fV • Δ %.1fmV", minV, maxV, deltaMillivolts),
                style = MaterialTheme.typography.labelMedium,
                color = if (deltaMillivolts > 40.0) FaultCrimson else RegenEmerald
            )
            Text("Cell #96", style = MaterialTheme.typography.labelSmall, color = CockpitTextDim)
        }
    }
}

/**
 * Feature #14: Virtual TPMS 4-Wheel Rotation Matrix.
 * Remaps the Bolt BCM's 4 raw wheel feeds without needing the EL-50448 RF buzzer tool!
 */
@Composable
fun VirtualTpmsMatrixWidget(
    rawPsi: List<Double>,
    slotFL: Int,
    slotFR: Int,
    slotRL: Int,
    slotRR: Int,
    onSwapFrontRear: () -> Unit,
    onCrossRotate: () -> Unit,
    onReset: () -> Unit
) {
    fun psiFor(slot: Int): Double = rawPsi.getOrElse(slot) { 0.0 }
    val fl = psiFor(slotFL)
    val fr = psiFor(slotFR)
    val rl = psiFor(slotRL)
    val rr = psiFor(slotRR)

    CockpitCard {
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
                Icon(Icons.Default.TireRepair, contentDescription = "TPMS Matrix", tint = BoltElectricCyan)
                Text("Virtual TPMS Matrix (Target 38 PSI)", style = MaterialTheme.typography.titleMedium)
            }
            Text("BCM 241/741", style = MaterialTheme.typography.labelSmall, color = CockpitTextDim, maxLines = 1, softWrap = false)
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TpmsWheelPill("FRONT LEFT", fl, Modifier.weight(1f))
            TpmsWheelPill("FRONT RIGHT", fr, Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TpmsWheelPill("REAR LEFT", rl, Modifier.weight(1f))
            TpmsWheelPill("REAR RIGHT", rr, Modifier.weight(1f))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onSwapFrontRear,
                modifier = Modifier.weight(1f).testTag("tpms_swap_front_rear")
            ) {
                Text("Front ↔ Rear", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = onCrossRotate,
                modifier = Modifier.weight(1f).testTag("tpms_swap_cross")
            ) {
                Text("X-Cross", style = MaterialTheme.typography.labelLarge)
            }
            TextButton(onClick = onReset, modifier = Modifier.testTag("tpms_reset")) {
                Text("Reset")
            }
        }
    }
}

@Composable
private fun TpmsWheelPill(label: String, psi: Double, modifier: Modifier = Modifier) {
    val isLow = psi in 1.0..35.4
    val color = when {
        psi <= 0.5 -> CockpitTextDim
        isLow -> FaultCrimson
        else -> RegenEmerald
    }
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = if (isLow) FaultCrimsonDark else ElevatedGunmetal,
        border = BorderStroke(1.dp, if (isLow) FaultCrimson else HairlineSlateBorder)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
            Text(
                text = if (psi > 0.5) String.format(Locale.US, "%.1f PSI", psi) else "-- PSI",
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                color = color
            )
            if (isLow) {
                Text("LOW (-${String.format(Locale.US, "%.1f", 38.0 - psi)} PSI)", style = MaterialTheme.typography.labelSmall, color = FaultCrimson)
            }
        }
    }
}

/**
 * Feature #1: Prius-Style Instant End-of-Trip Summary Modal with 1-Tap IRS Classification.
 */
@Composable
fun PriusTripSummaryDialog(
    tripId: Long,
    summary: FifoEnergyAndTaxArbitrageEngine.PriusTripFinancialSummary,
    onClassify: (Long, TripClassification) -> Unit,
    onSpeakAgain: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateCockpit,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Eco, contentDescription = "Trip Efficiency", tint = RegenEmerald)
                Text("Prius-Style Trip Summary", style = MaterialTheme.typography.headlineMedium)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryStatTile(
                        label = "Efficiency",
                        value = String.format(Locale.US, "%.1f mi/kWh", summary.efficiencyMiPerKwh),
                        accentColor = RegenEmerald,
                        subtext = "${summary.equivalentMpge.toInt()} MPGe",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = "Distance",
                        value = String.format(Locale.US, "%.1f mi", summary.milesDriven),
                        accentColor = BoltElectricCyan,
                        subtext = String.format(Locale.US, "%.2f kWh used", summary.kwhConsumed),
                        modifier = Modifier.weight(1f)
                    )
                }

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = ElevatedGunmetal,
                    border = BorderStroke(1.dp, HairlineSlateBorder)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Actual Paid Electricity: $${String.format(Locale.US, "%.2f", summary.actualPaidElectricityCostUsd)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = RegenEmerald
                        )
                        Text(
                            text = "Free Public Charging Credit Used: $${String.format(Locale.US, "%.2f", summary.freeWorkElectricitySavedUsd)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = BoltElectricCyan
                        )
                        Text(
                            text = "50 MPG Prius Gas Equivalent: $${String.format(Locale.US, "%.2f", summary.prius50MpgGasCostUsd)} (Saved $${String.format(Locale.US, "%.2f", summary.netSavingsVsPriusUsd)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextSecondary
                        )
                        Text(
                            text = "IRS Schedule C Deduction: $${String.format(Locale.US, "%.2f", summary.irsTaxDeductionUsd)} • Net Arbitrage: $${String.format(Locale.US, "%.2f", summary.netEvArbitrageProfitUsd)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = ArbitrageGold
                        )
                        Text(
                            text = "Gas Source: ${summary.gasStationCitation}",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextDim
                        )
                    }
                }

                Text("1-Tap IRS Trip Classification:", style = MaterialTheme.typography.labelLarge, color = CockpitTextSecondary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { onClassify(tripId, TripClassification.BUSINESS) },
                        colors = ButtonDefaults.buttonColors(containerColor = ArbitrageGold, contentColor = CarbonObsidian),
                        modifier = Modifier.weight(1f).testTag("prius_classify_business"),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text("Business", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { onClassify(tripId, TripClassification.COMMUTE) },
                        modifier = Modifier.weight(1f).testTag("prius_classify_commute"),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text("Commute", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = { onClassify(tripId, TripClassification.PERSONAL) },
                        modifier = Modifier.weight(1f).testTag("prius_classify_personal"),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text("Personal", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSpeakAgain(summary.voiceAnnouncementScript) },
                modifier = Modifier.testTag("prius_speak_again")
            ) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Speak Summary")
                Spacer(Modifier.width(4.dp))
                Text("Read Aloud")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("prius_dismiss")) {
                Text("Close")
            }
        }
    )
}

/**
 * Feature #15: Full-Screen High-Contrast "Camp / Dog Mode" 10.2" Dash Banner.
 */
@Composable
fun CampDogModeOverlay(
    customMessage: String,
    cabinTempF: Double,
    socPercent: Double,
    remainingKwh: Double,
    onUpdateMessage: (String) -> Unit,
    onClose: () -> Unit
) {
    var editing by remember { mutableStateOf(false) }
    var draftMessage by remember(customMessage) { mutableStateOf(customMessage) }
    val estimatedAcHours = (remainingKwh / 1.1).toInt().coerceAtLeast(1)

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = CarbonObsidian
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Image(
                    painter = painterResource(id = R.drawable.img_camp_dog_mode),
                    contentDescription = "Bolt EV Camp and Dog Mode cabin illustration",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    CarbonObsidian.copy(alpha = 0.80f),
                                    CarbonObsidian.copy(alpha = 0.56f),
                                    CarbonObsidian.copy(alpha = 0.88f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = RegenEmeraldDark,
                        border = BorderStroke(1.dp, RegenEmerald)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Pets, contentDescription = "Camp Dog Mode", tint = RegenEmerald)
                            Text("BOLT CAMP / DOG MODE ACTIVE", style = MaterialTheme.typography.labelLarge, color = RegenEmerald)
                        }
                    }
                    Row {
                        IconButton(onClick = { editing = !editing }, modifier = Modifier.testTag("camp_edit_msg_button")) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Custom Message", tint = BoltElectricCyan)
                        }
                        IconButton(onClick = onClose, modifier = Modifier.testTag("camp_close_button")) {
                            Icon(Icons.Default.Close, contentDescription = "Exit Camp Mode", tint = CockpitTextPrimary)
                        }
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "${cabinTempF.toInt()}°F",
                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 76.sp),
                        color = BoltElectricCyan
                    )
                    Text(
                        text = "CABIN CLIMATE MAINTAINED",
                        style = MaterialTheme.typography.titleMedium,
                        color = RegenEmerald
                    )

                    if (editing) {
                        OutlinedTextField(
                            value = draftMessage,
                            onValueChange = { draftMessage = it },
                            label = { Text("Custom Dash Banner Message") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                onUpdateMessage(draftMessage)
                                editing = false
                            },
                            modifier = Modifier.testTag("camp_save_msg_button")
                        ) {
                            Text("Save Banner Message")
                        }
                    } else {
                        Text(
                            text = customMessage,
                            style = MaterialTheme.typography.headlineMedium,
                            color = CockpitTextPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }

                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = SlateCockpit,
                    border = BorderStroke(1.dp, BoltElectricCyan)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("HV BATTERY", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                            Text(
                                text = String.format(Locale.US, "%.0f%%", socPercent.coerceAtLeast(1.0)),
                                style = MaterialTheme.typography.displayMedium,
                                color = RegenEmerald
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("REMAINING", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                            Text(
                                text = String.format(Locale.US, "%.1f kWh", remainingKwh),
                                style = MaterialTheme.typography.displayMedium,
                                color = BoltElectricCyan
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("CLIMATE EST.", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                            Text(
                                text = "~$estimatedAcHours hrs",
                                style = MaterialTheme.typography.displayMedium,
                                color = ArbitrageGold
                            )
                        }
                    }
                }
                }
            }
        }
    }
}
