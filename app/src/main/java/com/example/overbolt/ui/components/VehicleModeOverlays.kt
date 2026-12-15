package com.example.overbolt.ui.components

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.overbolt.data.prefs.OverBoltSettings
import com.example.overbolt.sentry.*
import com.example.overbolt.ui.screens.authenticatePrimaryPhoneStop
import com.example.ui.theme.*
import java.util.Locale

/**
 * =========================================================================================
 * OVERBOLT OS — FULL-SCREEN CAR DASHBOARD OVERLAYS (SENTRY, PASSENGER CARE, TRAFFIC STOP)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * When projected onto a car's 10.2" center display (via AAWireless TWO+ / Android display
 * mirroring) or mounted on a dashboard phone holder, these three composables take over the
 * ENTIRE screen so passengers or people outside the car window can read large typography
 * and scan QR codes effortlessly:
 *   1. `SentryActivePlacardOverlay`  -> Car-On delivery/shopping deterrent + PIN disarm gate.
 *   2. `PassengerCareDashOverlay`    -> Giant cabin temp, battery %, custom note, and Guest DJ.
 *   3. `TrafficStopLockedOverlay`    -> High-contrast legal warning + scannable public stream
 *                                       QR link + `BackHandler(enabled = true)` lock so only
 *                                       Primary Phone biometric unlock can stop the recording!
 */
@Composable
fun SentryActivePlacardOverlay(
    settings: OverBoltSettings,
    aux12vVolts: Double,
    cabinTempF: Double,
    familyPassMin: Int,
    onDisarmWithPin: (String) -> Boolean,
    onMinimizePlacard: () -> Unit
) {
    val pulse by rememberInfiniteTransition(label = "sentryPulse").animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulseAlpha"
    )
    var showPinDialog by remember { mutableStateOf(false) }
    var pinEntry by remember { mutableStateOf("") }

    BackHandler(enabled = true) {
        showPinDialog = true
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CarbonObsidian)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(92.dp)
                    .background(FaultCrimsonDark, CircleShape)
                    .alpha(pulse),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Visibility,
                    contentDescription = "Sentry Recording Eye",
                    tint = FaultCrimson,
                    modifier = Modifier.size(52.dp)
                )
            }

            Text(
                text = "SENTRY MODE ACTIVE — RECORDING",
                style = MaterialTheme.typography.headlineLarge,
                color = FaultCrimson,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )

            Text(
                text = "MULTI-CAMERA MONITORING & CLOUD ALERTS ENABLED.\nMOVEMENT, TAMPERING, OR ENTRY AUTOMATICALLY UPLOADS VIDEO & LOCATION.",
                style = MaterialTheme.typography.titleMedium,
                color = CockpitTextPrimary,
                textAlign = TextAlign.Center
            )

            Surface(
                shape = MaterialTheme.shapes.large,
                color = SlateCockpit,
                border = BorderStroke(1.dp, HairlineSlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("CLIMATE", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                        Text(String.format(Locale.US, "%.0f°F", cabinTempF), style = MaterialTheme.typography.titleLarge, color = BoltElectricCyan)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("12V GUARD", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                        Text(
                            if (aux12vVolts > 0.1) String.format(Locale.US, "%.2fV", aux12vVolts) else "ACTIVE",
                            style = MaterialTheme.typography.titleLarge,
                            color = RegenEmerald
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("FAMILY PASS", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                        Text(
                            if (familyPassMin > 0) "${familyPassMin}m LEFT" else "OFF",
                            style = MaterialTheme.typography.titleLarge,
                            color = if (familyPassMin > 0) ArbitrageGold else CockpitTextSecondary
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onMinimizePlacard,
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("sentry_placard_minimize_btn")
                ) {
                    Text("Minimize Placard (Stay Armed)")
                }
                Button(
                    onClick = { showPinDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = RegenEmerald, contentColor = CarbonObsidian),
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("sentry_placard_disarm_btn")
                ) {
                    Icon(Icons.Default.LockOpen, contentDescription = "Disarm")
                    Spacer(Modifier.width(8.dp))
                    Text("Disarm Sentry", fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showPinDialog) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Enter Sentry Disarm PIN") },
            text = {
                OutlinedTextField(
                    value = pinEntry,
                    onValueChange = { pinEntry = it.filter { c -> c.isDigit() }.take(6) },
                    label = { Text("PIN (default 2021)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (onDisarmWithPin(pinEntry)) {
                        showPinDialog = false
                        pinEntry = ""
                    }
                }) {
                    Text("Disarm")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * =========================================================================================
 * FULL-SCREEN 10.2" DASHBOARD OVERLAY 2: PASSENGER CARE & GUEST AUDIO 4-STAGE EXPERIENCE
 * =========================================================================================
 */
@Composable
fun PassengerCareDashOverlay(
    settings: OverBoltSettings,
    audioState: PassengerCareAudioState,
    cabinTempF: Double,
    socPercent: Double,
    remainingKwh: Double,
    onActivateGuestAudio: () -> Unit,
    onConfirmGuestConnected: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onSendMediaKey: (Int) -> Unit,
    onAdjustVolume: (Boolean) -> Unit,
    onDriverReturned: () -> Unit,
    onClose: () -> Unit
) {
    val estHours = (remainingKwh / 1.4).coerceIn(1.0, 48.0)

    BackHandler(enabled = true) { onClose() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CarbonObsidian)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 820.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Top Climate & Battery Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("PASSENGER CARE MODE ACTIVE", style = MaterialTheme.typography.labelLarge, color = BoltElectricCyan)
                    Text(
                        text = String.format(Locale.US, "Climate %.0f°F • Bolt HV %.0f%% (~%.0f hrs)", cabinTempF, socPercent, estHours),
                        style = MaterialTheme.typography.titleMedium,
                        color = RegenEmerald
                    )
                }
                TextButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("care_overlay_close_btn")
                ) {
                    Text("Exit Care Dash", color = CockpitTextSecondary)
                }
            }

            when (audioState.guestStage) {
                PassengerCareStage.WELCOME_PROMPT -> {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = SlateCockpit,
                        border = BorderStroke(1.5.dp, BoltElectricCyan),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = settings.careModeCustomMessage,
                                style = MaterialTheme.typography.headlineSmall,
                                color = CockpitTextPrimary,
                                textAlign = TextAlign.Center
                            )
                            if (settings.careGuestPromptEnabled) {
                                Button(
                                    onClick = onActivateGuestAudio,
                                    colors = ButtonDefaults.buttonColors(containerColor = BoltElectricCyan, contentColor = CarbonObsidian),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(64.dp)
                                        .testTag("care_overlay_connect_music_btn")
                                ) {
                                    Icon(Icons.Default.MusicNote, contentDescription = "Connect Music", modifier = Modifier.size(26.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = "YES — CONNECT MY PHONE FOR MUSIC",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                }

                PassengerCareStage.CONNECT_GUIDE -> {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = SlateCockpit,
                        border = BorderStroke(1.5.dp, RegenEmerald),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (settings.careAudioMode == "SPARE_PHONE_GUEST") {
                                Text("ZERO-PAIRING GUEST SPEAKER CONTROL", style = MaterialTheme.typography.titleLarge, color = RegenEmerald)
                                val qrBmp = remember(audioState.guestWebUrl) {
                                    OverBoltQrCodeGenerator.generateQrImageBitmap(audioState.guestWebUrl.ifBlank { "http://192.168.43.1:8789" }, 380)
                                }
                                if (qrBmp != null) {
                                    Image(bitmap = qrBmp, contentDescription = "Guest DJ QR Code", modifier = Modifier.size(180.dp))
                                }
                                Text(
                                    text = "Scan the QR code with your phone camera to control the car speakers right away — nothing saved to your Bluetooth list!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = CockpitTextPrimary,
                                    textAlign = TextAlign.Center
                                )
                                Text(
                                    text = audioState.guestWebUrl.ifBlank { "Guest Web Controller starting on port 8789..." },
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = BoltElectricCyan
                                )
                            } else {
                                Text("CONNECT YOUR PHONE TO CAR SPEAKERS", style = MaterialTheme.typography.titleLarge, color = BoltElectricCyan)
                                Text(
                                    text = "1. Open Bluetooth on your phone\n2. Select 'Chevrolet Bolt EV' (or Car Spare Audio)\n3. Tap 'I'm Connected!' below for Now Playing controls",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = CockpitTextPrimary,
                                    textAlign = TextAlign.Center
                                )
                                OutlinedButton(
                                    onClick = onOpenBluetoothSettings,
                                    modifier = Modifier.height(50.dp)
                                ) {
                                    Icon(Icons.Default.Bluetooth, contentDescription = "Open Bluetooth")
                                    Spacer(Modifier.width(8.dp))
                                    Text("Open Car Bluetooth Settings")
                                }
                            }

                            Button(
                                onClick = onConfirmGuestConnected,
                                colors = ButtonDefaults.buttonColors(containerColor = RegenEmerald, contentColor = CarbonObsidian),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(58.dp)
                                    .testTag("care_overlay_confirm_connected_btn")
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = "Connected")
                                Spacer(Modifier.width(8.dp))
                                Text("I'M CONNECTED — SHOW NOW PLAYING", fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                }

                PassengerCareStage.CONNECTED_NOW_PLAYING -> {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = SlateCockpit,
                        border = BorderStroke(2.dp, RegenEmerald),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = RegenEmeraldDark,
                                border = BorderStroke(1.dp, RegenEmerald)
                            ) {
                                Text(
                                    text = "CONNECTED SUCCESSFULLY TO CAR SPEAKERS",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = RegenEmerald,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                )
                            }
                            Text(audioState.nowPlayingTitle, style = MaterialTheme.typography.headlineMedium, color = CockpitTextPrimary, textAlign = TextAlign.Center)
                            Text(audioState.nowPlayingSubtitle, style = MaterialTheme.typography.bodyMedium, color = CockpitTextSecondary, textAlign = TextAlign.Center)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = { onSendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(60.dp)
                                ) { Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(30.dp)) }

                                Button(
                                    onClick = { onSendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) },
                                    colors = ButtonDefaults.buttonColors(containerColor = BoltElectricCyan, contentColor = CarbonObsidian),
                                    modifier = Modifier
                                        .weight(1.5f)
                                        .height(60.dp)
                                ) {
                                    Icon(
                                        if (audioState.isMusicPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = "Play or Pause",
                                        modifier = Modifier.size(32.dp)
                                    )
                                }

                                FilledTonalButton(
                                    onClick = { onSendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(60.dp)
                                ) { Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(30.dp)) }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onAdjustVolume(false) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                ) { Text("Volume -") }
                                OutlinedButton(
                                    onClick = { onAdjustVolume(true) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                ) { Text("Volume + (${audioState.volumePercent}%)") }
                            }

                            Button(
                                onClick = onDriverReturned,
                                colors = ButtonDefaults.buttonColors(containerColor = ArbitrageGold, contentColor = CarbonObsidian),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .testTag("care_overlay_driver_returned_btn")
                            ) {
                                Text("DRIVER RETURNED — END GUEST MODE", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                PassengerCareStage.DRIVER_RETURN_DISCONNECT -> {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = SlateCockpit,
                        border = BorderStroke(1.5.dp, ArbitrageGold),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text("WELCOME BACK — QUICK BLUETOOTH CLEANUP", style = MaterialTheme.typography.titleLarge, color = ArbitrageGold)
                            Text(
                                text = "On the guest's phone:\n1. Open Settings -> Bluetooth\n2. Tap the gear/info icon next to 'Chevrolet Bolt EV'\n3. Tap 'Forget This Device' so it won't auto-hijack car audio later.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = CockpitTextPrimary,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = onClose,
                                colors = ButtonDefaults.buttonColors(containerColor = BoltElectricCyan, contentColor = CarbonObsidian),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .testTag("care_overlay_cleanup_done_btn")
                            ) {
                                Text("Done — Return to OverBolt OS", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * =========================================================================================
 * FULL-SCREEN 10.2" DASHBOARD OVERLAY 3: LOCKED POLICE TRAFFIC STOP LEGAL WARNING + PUBLIC QR
 * =========================================================================================
 */
@Composable
fun TrafficStopLockedOverlay(
    settings: OverBoltSettings,
    elapsedSeconds: Long,
    audioLevelDb: Int,
    segmentsUploaded: Int,
    preStopUploaded: Int,
    iiweyQueued: Int,
    socialResults: List<SocialPostResult>,
    onVerifiedPrimaryPhoneStop: () -> Unit,
    onAuthError: (String) -> Unit
) {
    val context = LocalContext.current
    val isTest = settings.trafficStopIsTestMode
    val accent = if (isTest) BoltElectricCyan else FaultCrimson
    val bgTint = if (isTest) Color(0xFF071A24) else Color(0xFF1D0608)

    // Consume hardware Back presses completely — cannot be dismissed from dash!
    BackHandler(enabled = true) { }

    val displayUrl = settings.trafficStopPublicViewerUrl.trim()
        .ifBlank { "https://youtube.com/@YourHandle/live" }
    val qrBitmap = remember(displayUrl) {
        OverBoltQrCodeGenerator.generateQrImageBitmap(displayUrl, 440)
    }
    val postedCount = socialResults.count {
        it.status == SocialDeliveryStatus.POSTED_LIVE || it.status == SocialDeliveryStatus.DRY_RUN_READY
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgTint)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 920.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Live Status Pill
            Surface(
                shape = RoundedCornerShape(50),
                color = accent.copy(alpha = 0.22f),
                border = BorderStroke(2.dp, accent)
            ) {
                Text(
                    text = if (isTest) {
                        "TEST MODE — PRACTICE DRILL ONLY (NO EMERGENCY) • ${elapsedSeconds / 60}m ${elapsedSeconds % 60}s"
                    } else {
                        "● LIVE MULTI-PLATFORM BROADCAST & AUDIO RECORDING • ${elapsedSeconds / 60}m ${elapsedSeconds % 60}s"
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = accent,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                )
            }

            // Main Split Card: Legal Warning + Accessible Public Link & Crisp Scannable QR Code
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = CarbonObsidian,
                border = BorderStroke(2.dp, accent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (isTest) {
                            "[TEST DRILL PREVIEW]\n" + settings.trafficStopLegalWarningText
                        } else {
                            settings.trafficStopLegalWarningText
                        },
                        style = MaterialTheme.typography.headlineSmall.copy(lineHeight = 30.sp),
                        color = CockpitTextPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )

                    // Public Anyone-Can-Open Link + High-Contrast White QR Tile
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = SlateCockpit,
                        border = BorderStroke(1.5.dp, ArbitrageGold),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (qrBitmap != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.White,
                                    modifier = Modifier.padding(2.dp)
                                ) {
                                    Image(
                                        bitmap = qrBitmap,
                                        contentDescription = "Scan to open public livestream",
                                        modifier = Modifier
                                            .size(152.dp)
                                            .padding(6.dp)
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "PUBLIC LIVESTREAM LINK (OPEN TO ANYONE • NO LOGIN)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ArbitrageGold,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = displayUrl,
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = BoltElectricCyan,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Scan QR or visit URL in any browser to watch live & view uploaded pre-stop footage.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CockpitTextSecondary
                                )
                            }
                        }
                    }

                    // Live Audio Meter & Upload Telemetry Strip
                    val audioPct = ((audioLevelDb + 60) / 60f).coerceIn(0.05f, 1f)
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "FULL AUDIO ACTIVE (${audioLevelDb} dB) • 15s Cloud Chunks: $segmentsUploaded • Pre-Stop 5m: $preStopUploaded • IIWEY 4-Ch: $iiweyQueued • Social Posts: $postedCount",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = RegenEmerald
                        )
                        LinearProgressIndicator(
                            progress = { audioPct },
                            color = RegenEmerald,
                            trackColor = SurfaceHighlight,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                        )
                    }
                }
            }

            // Primary-Phone-Only Authenticated Stop Lock
            // When deployed as IN_CAR_SPARE_NODE (non-test), hide stop button completely!
            if (settings.deviceRole == "IN_CAR_SPARE_NODE" && !isTest) {
                Text(
                    text = "LOCKED TO PRIMARY PERSONAL PHONE — Broadcast can only be stopped from the owner's unlocked primary phone.",
                    style = MaterialTheme.typography.labelMedium,
                    color = ThermalAmber,
                    textAlign = TextAlign.Center
                )
            } else {
                Button(
                    onClick = {
                        authenticatePrimaryPhoneStop(
                            context = context,
                            requireBiometric = settings.trafficStopRequireBiometricStop,
                            onVerified = onVerifiedPrimaryPhoneStop,
                            onError = onAuthError
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isTest) BoltElectricCyan else RegenEmerald,
                        contentColor = CarbonObsidian
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .testTag("overlay_primary_stop_traffic_btn")
                ) {
                    Icon(Icons.Default.Fingerprint, contentDescription = "Primary Phone Unlock Stop")
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isTest) "VERIFY & STOP TEST DRILL" else "UNLOCK PRIMARY PHONE TO STOP BROADCAST",
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}
