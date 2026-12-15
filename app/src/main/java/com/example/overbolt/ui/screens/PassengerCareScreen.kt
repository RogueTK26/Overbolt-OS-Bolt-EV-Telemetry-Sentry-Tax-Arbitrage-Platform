package com.example.overbolt.ui.screens

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.overbolt.sentry.OverBoltQrCodeGenerator
import com.example.overbolt.sentry.PassengerCareStage
import com.example.overbolt.ui.OverBoltViewModel
import com.example.overbolt.ui.components.SensoryAacAndGuardianCard
import com.example.ui.theme.*
import java.util.Locale

/**
 * =========================================================================================
 * DEDICATED SCREEN: PASSENGER CARE & GUEST AUDIO MODE
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Built for leaving passengers (like your daughter) comfortably inside a running car with
 * climate control maintained, letting them enjoy the car speakers without cluttering their
 * phone with permanent Bluetooth pairings:
 *   - Permanent Spare-Phone Guest Mode: Starts a tiny local HTTP DJ remote on the in-car
 *     spare phone and displays a scannable QR code. When you return and toggle Guest Mode OFF,
 *     the server stops instantly—zero Bluetooth cleanup needed!
 *   - Guided Car Bluetooth Handoff: Walks guests through connecting, shows live Now Playing &
 *     Volume controls via Android's `AudioManager`, and shows a clean Driver-Return disconnect
 *     guide when you get back.
 */
@Composable
fun PassengerCareScreen(
    viewModel: OverBoltViewModel,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val coord = viewModel.securityCoordinator
    val audioState by coord.careAudioState.collectAsStateWithLifecycle()

    var messageDraft by remember(settings.careModeCustomMessage) { mutableStateOf(settings.careModeCustomMessage) }
    val soc = telemetry.displayedSocPercent.takeIf { it > 0.1 } ?: 68.0
    val remKwh = telemetry.remainingKwh.takeIf { it > 0.1 } ?: 44.0
    val estClimateHours = (remKwh / 1.4).coerceIn(1.0, 48.0)

    LaunchedEffect(Unit) {
        coord.careAudioController.refreshAudioState()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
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
                            modifier = Modifier.testTag("care_back_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CockpitTextPrimary)
                        }
                    }
                    Column {
                        Text("PASSENGER CARE & GUEST AUDIO", style = MaterialTheme.typography.headlineSmall, color = BoltElectricCyan)
                        Text(
                            text = "Climate Maintained • Temporary Guest Speaker Access",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextSecondary
                        )
                    }
                }
            }
        }

        // Custom CC0 Passenger Care & Guest Audio Hero Art
        item {
            Image(
                painter = painterResource(id = R.drawable.hero_passenger_care),
                contentDescription = "Passenger Care and Guest Audio cabin illustration",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(145.dp)
                    .clip(MaterialTheme.shapes.large)
            )
        }

        // 1. LIVE CLIMATE & LAUNCH FULL-SCREEN DASH MODE CARD
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = SlateCockpit,
                border = BorderStroke(1.5.dp, BoltElectricCyan),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("CABIN CLIMATE", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                            Text(
                                text = String.format(Locale.US, "%.0f°F", telemetry.cabinTempFahrenheit),
                                style = MaterialTheme.typography.displaySmall,
                                color = BoltElectricCyan
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("BOLT HV BATTERY", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                            Text(
                                text = String.format(Locale.US, "%.0f%% • ~%.0f hrs", soc, estClimateHours),
                                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = RegenEmerald
                            )
                        }
                    }

                    Button(
                        onClick = { coord.openPassengerCareDash() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BoltElectricCyan,
                            contentColor = CarbonObsidian
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("launch_care_dash_btn")
                    ) {
                        Icon(Icons.Default.Fullscreen, contentDescription = "Launch Full-Screen Care Mode")
                        Spacer(Modifier.width(8.dp))
                        Text("LAUNCH FULL-SCREEN PASSENGER CARE DASH", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 2. GUEST AUDIO ARCHITECTURE CHOICE (Spare Phone Zero-Forget vs Guided Car Bluetooth)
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
                    Text("GUEST SPEAKER CONNECTION METHOD", style = MaterialTheme.typography.labelLarge, color = CockpitTextPrimary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = settings.careAudioMode == "SPARE_PHONE_GUEST",
                            onClick = { viewModel.updateSettings { it.copy(careAudioMode = "SPARE_PHONE_GUEST") } },
                            label = { Text("Spare Phone Guest DJ (Recommended)") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("care_mode_spare_phone_chip")
                        )
                        FilterChip(
                            selected = settings.careAudioMode == "CAR_BLUETOOTH_GUIDED",
                            onClick = { viewModel.updateSettings { it.copy(careAudioMode = "CAR_BLUETOOTH_GUIDED") } },
                            label = { Text("Guided Car Bluetooth") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("care_mode_car_bt_chip")
                        )
                    }
                    Text(
                        text = if (settings.careAudioMode == "SPARE_PHONE_GUEST")
                            "Zero pairing to remove! The spare phone stays paired to the Bolt speakers; Guest Mode opens a temporary local QR controller and revokes access automatically when you return."
                        else
                            "Guides your passenger to pair with the Bolt's Bluetooth, confirms connection with a live Now Playing screen, and shows a quick Disconnect/Forget guide when you return.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Show \"Connect Your Phone for Music?\" prompt on dash", style = MaterialTheme.typography.bodyMedium, color = CockpitTextPrimary, modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.careGuestPromptEnabled,
                            onCheckedChange = { enabled -> viewModel.updateSettings { it.copy(careGuestPromptEnabled = enabled) } },
                            modifier = Modifier.testTag("care_guest_prompt_switch")
                        )
                    }
                }
            }
        }

        // 3. INTERACTIVE GUEST SPEAKER STATUS & NOW PLAYING PREVIEW
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = SlateCockpit,
                border = BorderStroke(
                    1.dp,
                    if (settings.careGuestModeActive || audioState.isBluetoothAudioConnected) RegenEmerald else HairlineSlateBorder
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (settings.careGuestModeActive) "GUEST AUDIO SESSION ACTIVE" else "SPEAKER & NOW PLAYING DECK",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (settings.careGuestModeActive) RegenEmerald else BoltElectricCyan
                            )
                            Text(audioState.nowPlayingTitle, style = MaterialTheme.typography.titleMedium, color = CockpitTextPrimary)
                            Text(audioState.nowPlayingSubtitle, style = MaterialTheme.typography.bodySmall, color = CockpitTextSecondary)
                        }
                        Icon(
                            if (audioState.isBluetoothAudioConnected) Icons.Default.BluetoothConnected else Icons.Default.MusicNote,
                            contentDescription = "Audio Status",
                            tint = if (audioState.isBluetoothAudioConnected) RegenEmerald else BoltElectricCyan
                        )
                    }

                    // Show live QR code when Spare-Phone Guest DJ web controller is running
                    if (audioState.guestWebServerRunning && audioState.guestWebUrl.isNotBlank()) {
                        val qrBitmap = remember(audioState.guestWebUrl) {
                            OverBoltQrCodeGenerator.generateQrImageBitmap(audioState.guestWebUrl, 360)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ElevatedGunmetal, MaterialTheme.shapes.medium)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (qrBitmap != null) {
                                Image(
                                    bitmap = qrBitmap,
                                    contentDescription = "Guest DJ QR Code",
                                    modifier = Modifier.size(110.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Scan to Control Bolt Speakers", style = MaterialTheme.typography.labelLarge, color = RegenEmerald)
                                Text(audioState.guestWebUrl, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = BoltElectricCyan)
                                Text("No Bluetooth pairing needed on guest phone.", style = MaterialTheme.typography.bodySmall, color = CockpitTextSecondary)
                            }
                        }
                    }

                    // Big Media & Volume Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = { coord.careAudioController.sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("care_prev_btn")
                        ) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous Track")
                        }
                        Button(
                            onClick = { coord.careAudioController.sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) },
                            modifier = Modifier
                                .weight(1.4f)
                                .height(48.dp)
                                .testTag("care_play_pause_btn")
                        ) {
                            Icon(
                                if (audioState.isMusicPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play or Pause"
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (audioState.isMusicPlaying) "Pause" else "Play")
                        }
                        FilledTonalIconButton(
                            onClick = { coord.careAudioController.sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("care_next_btn")
                        ) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Next Track")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { coord.careAudioController.adjustMusicVolume(false) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("care_vol_down_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeDown, contentDescription = "Volume Down")
                            Spacer(Modifier.width(4.dp))
                            Text("Vol -")
                        }
                        OutlinedButton(
                            onClick = { coord.careAudioController.adjustMusicVolume(true) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("care_vol_up_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Volume Up")
                            Spacer(Modifier.width(4.dp))
                            Text("Vol + (${audioState.volumePercent}%)")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { coord.activateGuestAudioFlow() },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("care_enable_guest_btn")
                        ) {
                            Text("Enable Guest Audio")
                        }
                        Button(
                            onClick = { coord.driverReturnedReclaimAudio() },
                            colors = ButtonDefaults.buttonColors(containerColor = ArbitrageGold, contentColor = CarbonObsidian),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("care_driver_returned_btn")
                        ) {
                            Text("Driver Returned", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 4. CUSTOM PASSENGER GREETING MESSAGE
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
                    Text("ON-DASH PASSENGER MESSAGE", style = MaterialTheme.typography.labelLarge, color = CockpitTextPrimary)
                    OutlinedTextField(
                        value = messageDraft,
                        onValueChange = { messageDraft = it },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            viewModel.updateSettings { it.copy(careModeCustomMessage = messageDraft.trim()) }
                            viewModel.postStatus("Saved Passenger Care dashboard message.")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_care_msg_btn")
                    ) {
                        Text("Save Passenger Greeting")
                    }
                }
            }
        }

        // 5. OVERBOLT OS v2.0 — SENSORY-SAFE COMFORT MODE, NONVERBAL AAC, BLE GUARDIAN & ESP32 SAFETY
        item {
            SensoryAacAndGuardianCard(viewModel = viewModel)
        }
    }
}
