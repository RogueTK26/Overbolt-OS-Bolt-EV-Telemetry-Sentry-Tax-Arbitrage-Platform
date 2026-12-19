package com.example.overbolt.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.overbolt.data.local.EmpiricalTimewarpDistribution
import com.example.overbolt.data.local.ShiftAuditLogEntity
import com.example.overbolt.data.local.TripClassification
import com.example.overbolt.sentry.SentrySensorAndGuardMonitor
import com.example.overbolt.ui.OverBoltViewModel
import com.example.overbolt.ui.components.CockpitCard
import com.example.overbolt.watch.ArmedShiftState
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * =========================================================================================
 * IN-APP LIVE AMAZFIT BALANCE 2 (ZEPP OS 5) WATCH COMPANION SIMULATOR
 * =========================================================================================
 *
 * Mirrors the 480x480 circular AMOLED Zepp OS 5 watch companion (`watch/amazfit-balance-2/`)
 * natively in Jetpack Compose so it runs LIVE inside the Android preview emulator and on any
 * Android phone, wired 1:1 to [OverBoltViewModel] state and actions.
 *
 * Supports:
 *  - Live App Sync (reads real OBD2 / Bench Sim telemetry, FIFO pool, latest trip, Sentry,
 *    and Traffic Stop state) OR Interactive Slider Override mode for testing edge alerts.
 *  - Working physical Rotary Crown (cycles pages) and Lower Side Button (Quick Actions).
 *  - 270-degree AMOLED bezel SoC arc with 55% / 68% DCFC taper cliff tick marks & buzzes.
 *  - 1-tap IRS trip tagging, ESP32 Pre-Heat, 10m Family Pass, Sentry toggle, and Practice
 *    Traffic Stop trigger wired directly to real OverBolt OS ViewModel & SecurityCoordinator.
 */
private enum class WatchSimPage(val label: String) {
    COCKPIT("Cockpit"),
    ACTIONS("Actions"),
    BATTERY("96-Cell"),
    TIMEWARP("Timewarp")
}

private enum class TimewarpWatchStep {
    STEP_1_READY,
    STEP_2_PC_TYPE,
    STEP_3_TIMEWARP_WAIT,
    STEP_4_COMPLETE
}

private data class WatchAuditSnapshot(
    val step: TimewarpWatchStep,
    val t2DeskSearchUtc: Long?,
    val t3PcLoginUtc: Long?,
    val pcProfileType: String?,
    val t4TimewarpInUtc: Long?
)

@Composable
fun WatchCompanionSimulatorScreen(
    viewModel: OverBoltViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val trips by viewModel.trips.collectAsStateWithLifecycle()
    val watchBridgeRunning by viewModel.watchBridgeRunning.collectAsStateWithLifecycle()
    val armedShift by viewModel.armedShiftState.collectAsStateWithLifecycle()
    val timewarpDist by viewModel.empiricalTimewarpDistribution.collectAsStateWithLifecycle()

    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var activePage by remember { mutableStateOf(WatchSimPage.COCKPIT) }
    var useSliderOverrides by remember { mutableStateOf(false) }
    var squareWatchPreview by remember { mutableStateOf(false) }

    // Interactive override slider values (default to Bolt DCFC showcase values)
    var simSoc by remember { mutableFloatStateOf(68f) }
    var simKw by remember { mutableFloatStateOf(46.2f) }
    var simAux12v by remember { mutableFloatStateOf(12.84f) }
    var simCellDeltaMv by remember { mutableFloatStateOf(14f) }

    // Haptic shake animation + watch-face toast + event log
    val shakeOffsetPx = remember { Animatable(0f) }
    var watchToast by remember { mutableStateOf<String?>(null) }
    var lastDcfcCliffStage by remember { mutableIntStateOf(0) }
    val eventLogs = remember {
        mutableStateListOf(
            formatLogEntry("Amazfit Balance 2 live simulator ready (1:1 OverBolt sync).")
        )
    }

    fun appendLog(msg: String) {
        eventLogs.add(0, formatLogEntry(msg))
        if (eventLogs.size > 30) {
            eventLogs.removeAt(eventLogs.lastIndex)
        }
    }

    fun triggerWatchBuzz(label: String, doublePulse: Boolean = false) {
        watchToast = label
        appendLog("HAPTIC${if (doublePulse) " x2" else ""}: $label")
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            val sequence = if (doublePulse) {
                listOf(-12f, 12f, -10f, 10f, 0f, -12f, 12f, -8f, 8f, 0f)
            } else {
                listOf(-10f, 10f, -7f, 7f, 0f)
            }
            for (target in sequence) {
                shakeOffsetPx.animateTo(
                    targetValue = target,
                    animationSpec = spring(stiffness = Spring.StiffnessHigh)
                )
            }
        }
    }

    LaunchedEffect(watchToast) {
        if (watchToast != null) {
            delay(2400)
            watchToast = null
        }
    }

    // Resolve live telemetry vs manual override sliders
    val hasLiveObd = telemetry.rawHdSocPercent > 0.0 || telemetry.displayedSocPercent > 0.0
    val effectiveSoc = if (useSliderOverrides || !hasLiveObd) {
        simSoc.toDouble()
    } else {
        (telemetry.displayedSocPercent.takeIf { it > 0.0 } ?: telemetry.rawHdSocPercent)
    }
    val effectiveKw = if (useSliderOverrides || !hasLiveObd) {
        simKw.toDouble()
    } else {
        // Watch convention: positive kW = charging into pack, negative kW = driving draw
        -telemetry.instantPowerKw
    }
    val effectiveAux12v = if (useSliderOverrides || telemetry.aux12vVolts <= 0.1) {
        simAux12v.toDouble()
    } else {
        telemetry.aux12vVolts
    }
    val effectiveDeltaMv = if (useSliderOverrides || telemetry.cellDeltaMillivolts <= 0.0) {
        simCellDeltaMv.roundToInt()
    } else {
        telemetry.cellDeltaMillivolts.roundToInt()
    }
    val effectiveUsableKwh = if (!useSliderOverrides && telemetry.remainingKwh > 0.0) {
        telemetry.remainingKwh
    } else {
        (effectiveSoc / 100.0) * 65.0
    }

    val poolState = viewModel.currentBatteryPoolState()
    val latestTrip = trips.firstOrNull()
    val latestTripLabel = latestTrip?.classification?.name ?: "BUSINESS"
    val familyPassMin = SentrySensorAndGuardMonitor.familyPassRemainingMinutes(settings)

    // Detect DCFC 55% / 68% cliff crossings when charging >= 15 kW
    val isDcfc = effectiveKw >= 15.0
    LaunchedEffect(effectiveSoc.roundToInt(), isDcfc) {
        if (isDcfc) {
            val stage = when {
                effectiveSoc >= 68.0 -> 2
                effectiveSoc >= 55.0 -> 1
                else -> 0
            }
            if (stage > lastDcfcCliffStage) {
                lastDcfcCliffStage = stage
                if (stage == 2) {
                    triggerWatchBuzz("DCFC 68% Unplug Cliff!", doublePulse = true)
                } else {
                    triggerWatchBuzz("DCFC 55% Taper Step-1", doublePulse = false)
                }
            }
        } else {
            lastDcfcCliffStage = 0
        }
    }

    val animatedSocFraction by animateFloatAsState(
        targetValue = (effectiveSoc.toFloat() / 100f).coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "watch_soc_arc"
    )

    val arcColor = when {
        settings.trafficStopActive -> FaultCrimson
        effectiveSoc <= 15.0 -> FaultCrimson
        isDcfc && effectiveSoc >= 68.0 -> ThermalAmber
        isDcfc && effectiveSoc >= 55.0 -> ArbitrageGold
        else -> BoltElectricCyan
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(CarbonObsidian),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // HEADER BAR
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("watch_sim_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = CockpitTextPrimary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AMAZFIT BALANCE 2 SIMULATOR",
                        style = MaterialTheme.typography.titleLarge,
                        color = BoltElectricCyan
                    )
                    Text(
                        text = "480×480 Zepp OS 5 • Live 1:1 OverBolt OS Sync",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (watchBridgeRunning) RegenEmeraldDark else SurfaceHighlight,
                    border = BorderStroke(1.dp, if (watchBridgeRunning) RegenEmerald else HairlineSlateBorder)
                ) {
                    Text(
                        text = if (watchBridgeRunning) "BRIDGE ON" else "IN-APP",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (watchBridgeRunning) RegenEmerald else BoltElectricCyan,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // INTERACTIVE CIRCULAR WATCH HARDWARE BEZEL + PHYSICAL CROWN & SIDE BUTTON
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .widthIn(max = 356.dp)
                        .fillMaxWidth()
                        .offset { IntOffset(shakeOffsetPx.value.roundToInt(), 0) },
                    contentAlignment = Alignment.Center
                ) {
                    // Right-edge physical hardware buttons (Rotary Crown + Shortcut Side Button)
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(74.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Upper Rotary Crown — Cycles Watch Pages
                        Surface(
                            shape = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp),
                            color = Color(0xFF42526B),
                            border = BorderStroke(1.dp, Color(0xFF7B8FA8)),
                            modifier = Modifier
                                .width(18.dp)
                                .height(48.dp)
                                .clickable {
                                    val entries = WatchSimPage.entries
                                    activePage = entries[(activePage.ordinal + 1) % entries.size]
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    appendLog("CROWN PRESS → Page: ${activePage.label}")
                                }
                                .testTag("watch_sim_crown_btn")
                        ) {}

                        // Lower Side Shortcut Button — Jumps directly to Quick Actions
                        Surface(
                            shape = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp),
                            color = Color(0xFF334157),
                            border = BorderStroke(1.dp, Color(0xFF667A96)),
                            modifier = Modifier
                                .width(16.dp)
                                .height(44.dp)
                                .clickable {
                                    activePage = WatchSimPage.ACTIONS
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    appendLog("SIDE SHORTCUT → Quick Actions")
                                }
                                .testTag("watch_sim_side_btn")
                        ) {}
                    }

                    // Watch Titanium Bezel + 480x480 AMOLED Display
                    val bezelShape = if (squareWatchPreview) RoundedCornerShape(44.dp) else CircleShape
                    Box(
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .size(322.dp)
                            .clip(bezelShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(Color(0xFF334157), Color(0xFF101621))
                                )
                            )
                            .border(2.5.dp, Color(0xFF4F627E), bezelShape)
                            .padding(14.dp)
                    ) {
                        // Pure Black AMOLED Screen
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(bezelShape)
                                .background(Color.Black)
                        ) {
                            // Outer 270-degree SoC Arc Gauge + 55% & 68% DCFC Cliff Markers
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val strokePx = 10.dp.toPx()
                                val inset = strokePx / 2f + 4.dp.toPx()
                                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                                val topLeft = Offset(inset, inset)

                                // Background track (270 degrees starting at 135 deg)
                                drawArc(
                                    color = Color(0xFF1A2434),
                                    startAngle = 135f,
                                    sweepAngle = 270f,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                )
                                // Active SoC arc
                                drawArc(
                                    color = arcColor,
                                    startAngle = 135f,
                                    sweepAngle = 270f * animatedSocFraction,
                                    useCenter = false,
                                    topLeft = topLeft,
                                    size = arcSize,
                                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                )
                                // Subtle 55% and 68% DCFC taper cliff tick dots on the bezel track
                                val center = Offset(size.width / 2f, size.height / 2f)
                                val radius = arcSize.width / 2f
                                listOf(0.55f to ArbitrageGold, 0.68f to ThermalAmber).forEach { (pct, col) ->
                                    val rad = Math.toRadians((135.0 + 270.0 * pct))
                                    val dotPos = Offset(
                                        x = center.x + (radius * cos(rad)).toFloat(),
                                        y = center.y + (radius * sin(rad)).toFloat()
                                    )
                                    drawCircle(color = col, radius = 3.5.dp.toPx(), center = dotPos)
                                }
                            }

                            // Active Zepp OS 5 Watch Page Content
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 24.dp, vertical = 22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                // Top Status Pill
                                val topPillText = when {
                                    settings.trafficStopActive -> "TRAFFIC STOP • LIVE"
                                    activePage == WatchSimPage.TIMEWARP -> when {
                                        armedShift.t1ChargePluggedUtc != null -> "${armedShift.site.take(10)} • CHARGING"
                                        armedShift.armed -> "${armedShift.site.take(10)} • ARMED"
                                        else -> "TIMEWARP FLSA AUDIT"
                                    }
                                    activePage == WatchSimPage.ACTIONS -> "QUICK ACTIONS"
                                    activePage == WatchSimPage.BATTERY -> "96-CELL & 12V GUARD"
                                    useSliderOverrides -> "OVERBOLT • SIM MODE"
                                    hasLiveObd -> "OVERBOLT • CAN LIVE"
                                    else -> "OVERBOLT WRIST"
                                }
                                val topPillColor = when {
                                    settings.trafficStopActive -> FaultCrimson
                                    activePage == WatchSimPage.TIMEWARP -> RegenEmerald
                                    activePage == WatchSimPage.ACTIONS -> ArbitrageGold
                                    else -> BoltElectricCyan
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = topPillColor.copy(alpha = 0.16f),
                                    border = BorderStroke(1.dp, topPillColor.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = topPillText,
                                        color = topPillColor,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }

                                // Center Page Body
                                when (activePage) {
                                    WatchSimPage.COCKPIT -> {
                                        WatchCockpitFace(
                                            socPercent = effectiveSoc,
                                            powerKw = effectiveKw,
                                            latestTripLabel = latestTripLabel,
                                            aux12vVolts = effectiveAux12v,
                                            sentryArmed = settings.sentryArmed,
                                            familyPassMin = familyPassMin
                                        )
                                    }

                                    WatchSimPage.ACTIONS -> {
                                        WatchQuickActionsFace(
                                            sentryArmed = settings.sentryArmed,
                                            trafficStopActive = settings.trafficStopActive,
                                            onTagTrip = { cls ->
                                                if (latestTrip != null) {
                                                    viewModel.reclassifyTrip(latestTrip, cls)
                                                    triggerWatchBuzz("Trip → ${cls.name}")
                                                } else {
                                                    viewModel.postStatus("Watch tagged next trip as ${cls.name} (IRS).")
                                                    triggerWatchBuzz("Tagged ${cls.name}")
                                                }
                                                viewModel.recordWatchSimulatorReceipt(
                                                    endpoint = "/api/watch/trip-tag",
                                                    summary = "Simulator tagged trip as ${cls.name}"
                                                )
                                                appendLog("SYNC → Trip classified ${cls.name}")
                                            },
                                            onPreHeat = {
                                                viewModel.triggerEsp32Action(
                                                    "/api/remote-start",
                                                    "Amazfit Watch Remote Pre-Heat"
                                                )
                                                viewModel.recordWatchSimulatorReceipt(
                                                    endpoint = "/api/watch/remote-climate",
                                                    summary = "Simulator dispatched ESP32 /api/remote-start"
                                                )
                                                triggerWatchBuzz("ESP32 Pre-Heat Sent")
                                                appendLog("SYNC → ESP32 /api/remote-start dispatched")
                                            },
                                            onFamilyPass = {
                                                viewModel.securityCoordinator.grantFamilyPass(10)
                                                viewModel.recordWatchSimulatorReceipt(
                                                    endpoint = "/api/watch/family-pass",
                                                    summary = "Simulator granted 10-min Sentry Family Pass"
                                                )
                                                triggerWatchBuzz("Family Pass 10m ON")
                                                appendLog("SYNC → 10-min Sentry Family Pass granted")
                                            },
                                            onToggleSentry = {
                                                if (settings.sentryArmed) {
                                                    viewModel.securityCoordinator.disarmSentry()
                                                    viewModel.recordWatchSimulatorReceipt(
                                                        endpoint = "/api/watch/sentry",
                                                        summary = "Simulator disarmed Sentry Mode"
                                                    )
                                                    triggerWatchBuzz("Sentry Disarmed")
                                                    appendLog("SYNC → Sentry Mode disarmed")
                                                } else {
                                                    viewModel.securityCoordinator.armSentry(
                                                        carOnDeliveryPlacard = false,
                                                        skipCountdown = true
                                                    )
                                                    viewModel.recordWatchSimulatorReceipt(
                                                        endpoint = "/api/watch/sentry",
                                                        summary = "Simulator armed Sentry Mode"
                                                    )
                                                    triggerWatchBuzz("Sentry ARMED", doublePulse = true)
                                                    appendLog("SYNC → Sentry Mode armed")
                                                }
                                            },
                                            onTriggerTrafficStop = {
                                                if (settings.trafficStopActive) {
                                                    if (settings.trafficStopIsTestMode) {
                                                        viewModel.securityCoordinator.stopTrafficStopMode(
                                                            verifiedByPrimaryPhone = true
                                                        )
                                                        viewModel.recordWatchSimulatorReceipt(
                                                            endpoint = "/api/watch/traffic-stop",
                                                            summary = "Simulator ended Practice Test Drill"
                                                        )
                                                        triggerWatchBuzz("Drill Ended")
                                                        appendLog("SYNC → Practice Drill ended")
                                                    } else {
                                                        viewModel.postStatus("Live Traffic Stop cannot be disarmed from wrist — unlock via BiometricPrompt on primary phone.")
                                                        triggerWatchBuzz("Phone Biometric Req", doublePulse = true)
                                                        appendLog("LOCKED → Primary phone biometric required to stop live mode")
                                                    }
                                                } else {
                                                    viewModel.securityCoordinator.activateTrafficStopMode(
                                                        isTestMode = true
                                                    )
                                                    viewModel.recordWatchSimulatorReceipt(
                                                        endpoint = "/api/watch/traffic-stop",
                                                        summary = "Simulator triggered Traffic Stop Practice Drill"
                                                    )
                                                    triggerWatchBuzz("TRAFFIC STOP DRILL!", doublePulse = true)
                                                    appendLog("SYNC → Traffic Stop Practice Drill triggered")
                                                }
                                            }
                                        )
                                    }

                                    WatchSimPage.BATTERY -> {
                                        WatchBatteryFace(
                                            cellDeltaMv = effectiveDeltaMv,
                                            aux12vVolts = effectiveAux12v,
                                            usableKwh = effectiveUsableKwh,
                                            freePoolPercent = poolState.freeElectronPercentage,
                                            blendedRate = poolState.blendedPaidRatePerKwh
                                        )
                                    }

                                    WatchSimPage.TIMEWARP -> {
                                        WatchTimewarpAuditFace(
                                            armedShift = armedShift,
                                            defaultSite = settings.workGeofenceSiteLabel,
                                            onHapticFeedback = { msg, dbl -> triggerWatchBuzz(msg, dbl) },
                                            onShiftCompleted = { rawLog ->
                                                viewModel.saveWatchShiftAudit(rawLog)
                                                viewModel.recordWatchSimulatorReceipt(
                                                    endpoint = "/api/watch/shift-audit",
                                                    summary = "Simulator saved FLSA Shift Audit (${rawLog.totalUnpaidSeconds}s • ${rawLog.pcProfileType})"
                                                )
                                                appendLog("FLSA AUDIT SAVED → ${rawLog.totalUnpaidSeconds}s (${rawLog.pcProfileType})")
                                            }
                                        )
                                    }
                                }

                                // Bottom Watch Page Switcher Pills
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    WatchSimPage.entries.forEach { page ->
                                        val selected = activePage == page
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = if (selected) BoltElectricCyan else Color(0xFF141E2E),
                                            border = BorderStroke(
                                                1.dp,
                                                if (selected) BoltElectricCyan else Color(0xFF283A56)
                                            ),
                                            modifier = Modifier
                                                .clickable {
                                                    activePage = page
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                .testTag("watch_page_${page.name.lowercase()}")
                                        ) {
                                            Text(
                                                text = page.label,
                                                color = if (selected) CarbonObsidian else CockpitTextSecondary,
                                                fontSize = 9.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // Floating On-Watch Haptic Toast Pill
                            AnimatedVisibility(
                                visible = watchToast != null,
                                enter = fadeIn(),
                                exit = fadeOut(),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 52.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = Color(0xEE08121E),
                                    border = BorderStroke(1.dp, BoltElectricCyan)
                                ) {
                                    Text(
                                        text = watchToast.orEmpty(),
                                        color = CockpitTextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // HARDWARE TIP STRIP
        item {
            Text(
                text = "Tap the upper Rotary Crown to cycle watch pages (including Timewarp FLSA Audit), or the lower Side Button for Quick Actions. Every action syncs live to OverBolt OS Room storage.",
                style = MaterialTheme.typography.bodySmall,
                color = CockpitTextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // TIMEWARP & CHARGEPOINT FLSA AUDIT ARMING & EMPIRICAL MEDIAN DECK
        item {
            WatchTimewarpEmpiricalSummaryCard(
                armedShift = armedShift,
                distribution = timewarpDist,
                onOpenTimewarpFace = {
                    activePage = WatchSimPage.TIMEWARP
                    appendLog("WATCH → Opened Timewarp FLSA Audit face")
                },
                onArmGeofenceT0 = {
                    viewModel.armWorkShift()
                    activePage = WatchSimPage.TIMEWARP
                    triggerWatchBuzz("Shift Armed (T0)", doublePulse = false)
                    appendLog("GEOFENCE → Armed work shift (T0 stamped)")
                },
                onStampChargePlugInT1 = {
                    viewModel.recordWorkChargePlugIn()
                    activePage = WatchSimPage.TIMEWARP
                    triggerWatchBuzz("ChargePoint T1 Stamped", doublePulse = false)
                    appendLog("CHARGEPOINT → Stamped work L2 plug-in (T1)")
                }
            )
        }

        // TELEMETRY SOURCE & HAPTIC CLIFF TEST DECK
        item {
            CockpitCard(borderColor = BoltElectricCyan.copy(alpha = 0.55f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Watch Telemetry & Haptic Deck", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (useSliderOverrides) {
                                "Manual Simulator Sliders active (drag to test alerts)"
                            } else if (hasLiveObd) {
                                "Mirroring live OverBolt OBD2 / Bench telemetry 1:1"
                            } else {
                                "No live OBD2 stream — using showcase values until connected"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextSecondary
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !useSliderOverrides,
                        onClick = {
                            useSliderOverrides = false
                            appendLog("MODE → Live 1:1 OverBolt App Sync")
                        },
                        label = { Text("Live App Sync") },
                        modifier = Modifier.weight(1f).testTag("watch_mode_live_sync")
                    )
                    FilterChip(
                        selected = useSliderOverrides,
                        onClick = {
                            useSliderOverrides = true
                            appendLog("MODE → Interactive Watch Sliders")
                        },
                        label = { Text("Slider Override") },
                        modifier = Modifier.weight(1f).testTag("watch_mode_sliders")
                    )
                    FilterChip(
                        selected = squareWatchPreview,
                        onClick = { squareWatchPreview = !squareWatchPreview },
                        label = { Text(if (squareWatchPreview) "Square" else "Round") },
                        modifier = Modifier.testTag("watch_shape_toggle")
                    )
                }

                // Quick 1-Tap DCFC 55% / 68% Haptic Cliff Tests
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            useSliderOverrides = true
                            lastDcfcCliffStage = 0
                            simKw = 48f
                            simSoc = 55f
                            activePage = WatchSimPage.COCKPIT
                            viewModel.testDcfcStepDownAudio(1)
                            triggerWatchBuzz("DCFC 55% Taper Step-1", doublePulse = false)
                        },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("watch_test_55_btn")
                    ) {
                        Icon(Icons.Default.Bolt, contentDescription = "Test 55% Cliff", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("55% Buzz", maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = {
                            useSliderOverrides = true
                            lastDcfcCliffStage = 0
                            simKw = 48f
                            simSoc = 68f
                            activePage = WatchSimPage.COCKPIT
                            viewModel.testDcfcStepDownAudio(2)
                            triggerWatchBuzz("DCFC 68% Unplug Cliff!", doublePulse = true)
                        },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("watch_test_68_btn")
                    ) {
                        Icon(Icons.Default.Vibration, contentDescription = "Test 68% Unplug", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("68% Unplug", maxLines = 1)
                    }
                }

                // Interactive Sliders
                WatchSimSliderRow(
                    label = "State of Charge (DCFC @ 55% & 68%)",
                    valueLabel = "${simSoc.roundToInt()}%",
                    value = simSoc,
                    range = 5f..100f,
                    onValueChange = {
                        useSliderOverrides = true
                        simSoc = it
                    }
                )
                WatchSimSliderRow(
                    label = "Power (+Charging / -Driving kW)",
                    valueLabel = String.format(Locale.US, "%+.1f kW", simKw),
                    value = simKw,
                    range = -95f..55f,
                    onValueChange = {
                        useSliderOverrides = true
                        simKw = it
                    }
                )
                WatchSimSliderRow(
                    label = "12V Aux Battery (< 12.2V Alert)",
                    valueLabel = String.format(Locale.US, "%.2f V", simAux12v),
                    value = simAux12v,
                    range = 11.4f..14.4f,
                    onValueChange = {
                        useSliderOverrides = true
                        simAux12v = it
                    }
                )
                WatchSimSliderRow(
                    label = "96-Cell Voltage Delta (> 40 mV Warn)",
                    valueLabel = "${simCellDeltaMv.roundToInt()} mV",
                    value = simCellDeltaMv,
                    range = 4f..75f,
                    onValueChange = {
                        useSliderOverrides = true
                        simCellDeltaMv = it
                    }
                )
            }
        }

        // LIVE SYNC & HAPTIC EVENT TERMINAL
        item {
            CockpitCard(borderColor = HairlineSlateBorder) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Watch Sync & Haptic Log", style = MaterialTheme.typography.titleSmall, color = BoltElectricCyan)
                    TextButton(
                        onClick = {
                            eventLogs.clear()
                            appendLog("Log cleared.")
                        },
                        modifier = Modifier.testTag("watch_sim_clear_log_btn")
                    ) {
                        Text("Clear")
                    }
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = Color(0xFF060A10),
                    border = BorderStroke(1.dp, HairlineSlateBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        eventLogs.take(8).forEach { line ->
                            Text(
                                text = line,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = Color(0xFFA9C3E6),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchCockpitFace(
    socPercent: Double,
    powerKw: Double,
    latestTripLabel: String,
    aux12vVolts: Double,
    sentryArmed: Boolean,
    familyPassMin: Int
) {
    val modeLabel = when {
        powerKw >= 15.0 -> "DCFC"
        powerKw > 0.5 -> "Level 2"
        else -> "Driving"
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "${socPercent.roundToInt()}%",
            fontSize = 46.sp,
            fontWeight = FontWeight.ExtraBold,
            color = CockpitTextPrimary,
            lineHeight = 48.sp
        )
        Text(
            text = String.format(Locale.US, "%+.1f kW %s", powerKw, modeLabel),
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = if (powerKw >= 0.0) RegenEmerald else BoltElectricCyan
        )
        Text(
            text = when {
                familyPassMin > 0 -> "Family Pass: ${familyPassMin}m left"
                sentryArmed -> "Sentry Mode ARMED"
                else -> "Public Charger • 4.2 mi/kWh"
            },
            fontSize = 10.sp,
            color = if (sentryArmed) FaultCrimson else CockpitTextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WatchMiniTile(
                title = "LATEST TRIP",
                value = latestTripLabel,
                valueColor = ArbitrageGold,
                modifier = Modifier.weight(1f)
            )
            WatchMiniTile(
                title = "12V AUX",
                value = String.format(Locale.US, "%.2f V", aux12vVolts),
                valueColor = if (aux12vVolts < 12.2) FaultCrimson else RegenEmerald,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun WatchQuickActionsFace(
    sentryArmed: Boolean,
    trafficStopActive: Boolean,
    onTagTrip: (TripClassification) -> Unit,
    onPreHeat: () -> Unit,
    onFamilyPass: () -> Unit,
    onToggleSentry: () -> Unit,
    onTriggerTrafficStop: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Row 1: 1-Tap IRS Trip Classifier
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            WatchActionChip(
                label = "BIZ",
                bg = ArbitrageGold,
                fg = CarbonObsidian,
                onClick = { onTagTrip(TripClassification.BUSINESS) },
                modifier = Modifier.weight(1f).testTag("watch_act_biz")
            )
            WatchActionChip(
                label = "PER",
                bg = Color(0xFF1C293D),
                fg = CockpitTextPrimary,
                onClick = { onTagTrip(TripClassification.PERSONAL) },
                modifier = Modifier.weight(1f).testTag("watch_act_per")
            )
            WatchActionChip(
                label = "COM",
                bg = Color(0xFF1C293D),
                fg = CockpitTextPrimary,
                onClick = { onTagTrip(TripClassification.COMMUTE) },
                modifier = Modifier.weight(1f).testTag("watch_act_com")
            )
        }

        // Row 2: ESP32 Pre-Heat + 10m Family Pass + Sentry Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            WatchActionChip(
                label = "Pre-Heat",
                bg = RegenEmerald,
                fg = CarbonObsidian,
                onClick = onPreHeat,
                modifier = Modifier.weight(1f).testTag("watch_act_preheat")
            )
            WatchActionChip(
                label = "PASS 10m",
                bg = BoltElectricCyan,
                fg = CarbonObsidian,
                onClick = onFamilyPass,
                modifier = Modifier.weight(1f).testTag("watch_act_pass10")
            )
            WatchActionChip(
                label = if (sentryArmed) "Disarm" else "Sentry",
                bg = if (sentryArmed) ThermalAmber else Color(0xFF1C293D),
                fg = if (sentryArmed) CarbonObsidian else BoltElectricCyan,
                onClick = onToggleSentry,
                modifier = Modifier.weight(1f).testTag("watch_act_sentry")
            )
        }

        // Row 3: Crimson 1-Tap Traffic Stop Button
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = FaultCrimson,
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clickable(onClick = onTriggerTrafficStop)
                .testTag("watch_act_traffic_stop")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = if (trafficStopActive) "END TRAFFIC STOP" else "TRAFFIC STOP • DRILL",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.5.sp
                )
            }
        }
    }
}

@Composable
private fun WatchBatteryFace(
    cellDeltaMv: Int,
    aux12vVolts: Double,
    usableKwh: Double,
    freePoolPercent: Double,
    blendedRate: Double
) {
    val deltaColor = when {
        cellDeltaMv > 40 -> FaultCrimson
        cellDeltaMv > 25 -> ThermalAmber
        else -> RegenEmerald
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            WatchMiniTile(
                title = "CELL DELTA",
                value = "$cellDeltaMv mV",
                valueColor = deltaColor,
                modifier = Modifier.weight(1f)
            )
            WatchMiniTile(
                title = "12V GUARD",
                value = String.format(Locale.US, "%.2f V", aux12vVolts),
                valueColor = if (aux12vVolts < 12.2) FaultCrimson else RegenEmerald,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            WatchMiniTile(
                title = "USABLE KWH",
                value = String.format(Locale.US, "%.1f kWh", usableKwh),
                valueColor = BoltElectricCyan,
                modifier = Modifier.weight(1f)
            )
            WatchMiniTile(
                title = "FREE POOL",
                value = String.format(Locale.US, "%.0f%% ($%.2f)", freePoolPercent, blendedRate),
                valueColor = ArbitrageGold,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            text = if (cellDeltaMv > 40) "CHECK BECM: Delta > 40 mV!" else "96-Cell Pack Balanced (< 40 mV)",
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (cellDeltaMv > 40) FaultCrimson else CockpitTextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

/**
 * Interactive 4-Step FLSA Pre-Shift Timewarp Watch Face rendered directly inside the circular
 * 480x480 Amazfit Balance 2 AMOLED bezel. Supports:
 *   Step 1: START DESK SEARCH (T2)
 *   Step 2: CACHED PC vs NEW PROFILE (T3)
 *   Step 3: TIMEWARP IN (T4 -> saves live enriched ShiftAuditLogEntity to Room)
 *   Step 4: Completed summary + Arm Next Shift
 * Includes full Undo / Redo snapshot stacks so mis-taps during a busy shift are reversible.
 */
@Composable
private fun WatchTimewarpAuditFace(
    armedShift: ArmedShiftState,
    defaultSite: String,
    onHapticFeedback: (String, Boolean) -> Unit,
    onShiftCompleted: (ShiftAuditLogEntity) -> Unit
) {
    var step by remember { mutableStateOf(TimewarpWatchStep.STEP_1_READY) }
    var t2Utc by remember { mutableStateOf<Long?>(null) }
    var t3Utc by remember { mutableStateOf<Long?>(null) }
    var profileType by remember { mutableStateOf<String?>(null) }
    var t4Utc by remember { mutableStateOf<Long?>(null) }
    var undoStack by remember { mutableStateOf(listOf<WatchAuditSnapshot>()) }
    var redoStack by remember { mutableStateOf(listOf<WatchAuditSnapshot>()) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(step) {
        while (step == TimewarpWatchStep.STEP_2_PC_TYPE || step == TimewarpWatchStep.STEP_3_TIMEWARP_WAIT) {
            nowMs = System.currentTimeMillis()
            delay(250L)
        }
    }

    fun snapshot() = WatchAuditSnapshot(step, t2Utc, t3Utc, profileType, t4Utc)

    fun restore(s: WatchAuditSnapshot) {
        step = s.step
        t2Utc = s.t2DeskSearchUtc
        t3Utc = s.t3PcLoginUtc
        profileType = s.pcProfileType
        t4Utc = s.t4TimewarpInUtc
    }

    fun formatElapsed(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        when (step) {
            TimewarpWatchStep.STEP_1_READY -> {
                Text(
                    text = "Tap when leaving Bolt for desk",
                    color = CockpitTextSecondary,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = {
                        undoStack = undoStack + snapshot()
                        redoStack = emptyList()
                        val now = System.currentTimeMillis()
                        t2Utc = now
                        nowMs = now
                        step = TimewarpWatchStep.STEP_2_PC_TYPE
                        onHapticFeedback("T2 Desk Search Started", false)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ArbitrageGold,
                        contentColor = CarbonObsidian
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .height(64.dp)
                        .testTag("watch_tw_start_desk_btn")
                ) {
                    Text(
                        text = "START DESK\nSEARCH",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        lineHeight = 15.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }

            TimewarpWatchStep.STEP_2_PC_TYPE -> {
                val elapsed = nowMs - (t2Utc ?: nowMs)
                Text(
                    text = "Desk ${formatElapsed(elapsed)} • Profile?",
                    fontFamily = JetBrainsMonoFontFamily,
                    color = ArbitrageGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = {
                            undoStack = undoStack + snapshot()
                            redoStack = emptyList()
                            val now = System.currentTimeMillis()
                            t3Utc = now
                            nowMs = now
                            profileType = "CACHED"
                            step = TimewarpWatchStep.STEP_3_TIMEWARP_WAIT
                            onHapticFeedback("T3 Cached PC Login", false)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RegenEmerald,
                            contentColor = CarbonObsidian
                        ),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp)
                            .testTag("watch_tw_cached_pc_btn")
                    ) {
                        Text(
                            text = "CACHED\nPC",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                    }
                    Button(
                        onClick = {
                            undoStack = undoStack + snapshot()
                            redoStack = emptyList()
                            val now = System.currentTimeMillis()
                            t3Utc = now
                            nowMs = now
                            profileType = "NEW_PROFILE"
                            step = TimewarpWatchStep.STEP_3_TIMEWARP_WAIT
                            onHapticFeedback("T3 New Profile Build", false)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF8B5CF6),
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp)
                            .testTag("watch_tw_new_profile_btn")
                    ) {
                        Text(
                            text = "NEW\nPROFILE",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            TimewarpWatchStep.STEP_3_TIMEWARP_WAIT -> {
                val totalElapsed = nowMs - (t2Utc ?: nowMs)
                val pcElapsed = nowMs - (t3Utc ?: nowMs)
                val tag = if (profileType == "NEW_PROFILE") "NEW" else "CACHED"
                Text(
                    text = "Tot ${formatElapsed(totalElapsed)} | $tag ${formatElapsed(pcElapsed)}",
                    fontFamily = JetBrainsMonoFontFamily,
                    color = FaultCrimson,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = {
                        val finishNow = System.currentTimeMillis()
                        undoStack = undoStack + snapshot()
                        redoStack = emptyList()
                        t4Utc = finishNow
                        step = TimewarpWatchStep.STEP_4_COMPLETE

                        val startT2 = t2Utc ?: finishNow
                        val startT3 = t3Utc ?: finishNow
                        val deskS = ((startT3 - startT2) / 1000L).toInt().coerceAtLeast(1)
                        val pcS = ((finishNow - startT3) / 1000L).toInt().coerceAtLeast(1)
                        val dateIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(startT2))

                        onHapticFeedback("Timewarp Logged (${deskS + pcS}s)", true)
                        onShiftCompleted(
                            ShiftAuditLogEntity(
                                sessionId = "sim_shift_$startT2",
                                shiftDate = dateIso,
                                geofenceSite = armedShift.site.ifBlank { defaultSite },
                                t0ArrivedParkedUtc = armedShift.t0ArrivedParkedUtc,
                                t1ChargePluggedUtc = armedShift.t1ChargePluggedUtc,
                                chargeSessionId = armedShift.chargeSessionId,
                                t2DeskSearchStartUtc = startT2,
                                t3PcLoginStartUtc = startT3,
                                pcProfileType = profileType ?: "CACHED",
                                t4TimewarpPaidUtc = finishNow,
                                deskPrepSeconds = deskS,
                                pcBootLoginSeconds = pcS,
                                totalUnpaidSeconds = deskS + pcS,
                                isHistoricalBackfill = 0,
                                notes = "Captured live via Amazfit Balance 2 Simulator"
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = FaultCrimson,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .height(64.dp)
                        .testTag("watch_tw_clock_in_btn")
                ) {
                    Text(
                        text = "TIMEWARP\nIN",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        lineHeight = 16.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }

            TimewarpWatchStep.STEP_4_COMPLETE -> {
                val sT2 = t2Utc ?: 0L
                val sT3 = t3Utc ?: 0L
                val sT4 = t4Utc ?: 0L
                val deskS = ((sT3 - sT2) / 1000L).coerceAtLeast(0L)
                val pcS = ((sT4 - sT3) / 1000L).coerceAtLeast(0L)
                val totS = ((sT4 - sT2) / 1000L).coerceAtLeast(0L)
                Text(
                    text = "Saved: ${totS}s unpaid\nDesk ${deskS}s + ${if (profileType == "NEW_PROFILE") "New" else "Cached"} ${pcS}s",
                    color = RegenEmerald,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = {
                        step = TimewarpWatchStep.STEP_1_READY
                        t2Utc = null
                        t3Utc = null
                        profileType = null
                        t4Utc = null
                        undoStack = emptyList()
                        redoStack = emptyList()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BoltElectricCyan,
                        contentColor = CarbonObsidian
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(38.dp).testTag("watch_tw_reset_btn")
                ) {
                    Text("Arm Next Shift", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Undo / Redo Bar inside circular watch face
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(0.84f)
        ) {
            OutlinedButton(
                onClick = {
                    if (undoStack.isNotEmpty()) {
                        val prev = undoStack.last()
                        undoStack = undoStack.dropLast(1)
                        redoStack = redoStack + snapshot()
                        restore(prev)
                    }
                },
                enabled = undoStack.isNotEmpty(),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.weight(1f).height(30.dp).testTag("watch_tw_undo_btn")
            ) {
                Text("Undo", fontSize = 10.sp)
            }
            OutlinedButton(
                onClick = {
                    if (redoStack.isNotEmpty()) {
                        val next = redoStack.last()
                        redoStack = redoStack.dropLast(1)
                        undoStack = undoStack + snapshot()
                        restore(next)
                    }
                },
                enabled = redoStack.isNotEmpty(),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.weight(1f).height(30.dp).testTag("watch_tw_redo_btn")
            ) {
                Text("Redo", fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun WatchTimewarpEmpiricalSummaryCard(
    armedShift: ArmedShiftState,
    distribution: EmpiricalTimewarpDistribution,
    onOpenTimewarpFace: () -> Unit,
    onArmGeofenceT0: () -> Unit,
    onStampChargePlugInT1: () -> Unit
) {
    CockpitCard(borderColor = RegenEmerald.copy(alpha = 0.6f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Pre-Shift Timewarp & ChargePoint Audit", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Live Samples: ${distribution.liveSampleCount} • Medians: Desk ${distribution.medianDeskPrepSec}s | Cached ${distribution.medianCachedBootSec}s | New ${distribution.medianNewProfileBootSec}s",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )
            }
            IconButton(
                onClick = onOpenTimewarpFace,
                modifier = Modifier.size(48.dp).testTag("watch_open_timewarp_tab_btn")
            ) {
                Icon(Icons.Default.Timer, contentDescription = "Open Timewarp Watch Face", tint = RegenEmerald)
            }
        }
        Text(
            text = String.format(
                Locale.US,
                "Accumulated Unpaid: %.2f hrs • 1.5x OT Owed: $%.2f • 2x Liquidated (FLSA): $%.2f",
                distribution.totalUnpaidHoursAllShifts,
                distribution.totalFlsa15xOvertimeOwedUsd,
                distribution.totalFlsa2xLiquidatedOwedUsd
            ),
            style = MaterialTheme.typography.labelMedium,
            color = ArbitrageGold
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = onArmGeofenceT0,
                modifier = Modifier.weight(1f).height(48.dp).testTag("watch_arm_geofence_t0_btn")
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "Arm T0 Geofence", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (armedShift.armed) "T0 Armed" else "Arm T0 Park", maxLines = 1)
            }
            FilledTonalButton(
                onClick = onStampChargePlugInT1,
                modifier = Modifier.weight(1f).height(48.dp).testTag("watch_stamp_charge_t1_btn")
            ) {
                Icon(Icons.Default.EvStation, contentDescription = "Stamp T1 ChargePoint", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (armedShift.t1ChargePluggedUtc != null) "T1 Plugged" else "Stamp T1 L2", maxLines = 1)
            }
        }
    }
}

@Composable
private fun WatchMiniTile(
    title: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color(0xFF101723),
        border = BorderStroke(1.dp, Color(0xFF1F2D42)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                fontSize = 8.sp,
                color = CockpitTextSecondary,
                maxLines = 1
            )
            Text(
                text = value,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WatchActionChip(
    label: String,
    bg: Color,
    fg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        modifier = modifier
            .height(36.dp)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(
                text = label,
                color = fg,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun WatchSimSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = CockpitTextSecondary)
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = JetBrainsMonoFontFamily,
                color = CockpitTextPrimary
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}

private fun formatLogEntry(message: String): String {
    val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
    return "[$ts] $message"
}
