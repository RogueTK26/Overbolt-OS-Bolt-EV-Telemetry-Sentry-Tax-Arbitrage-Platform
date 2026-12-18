package com.example.overbolt.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.overbolt.domain.OverBoltDriverSafetyAndCareEngine
import com.example.overbolt.ui.OverBoltViewModel
import com.example.ui.theme.*

/**
 * =========================================================================================
 * OVERBOLT OS v2.0 — SENSORY-SAFE COMFORT MODE, NONVERBAL AAC SCHEDULE, BLE GUARDIAN &
 * ESP32 LOST-KEY LOANER / 2-CYCLE BLIZZARD CONTROLS (100% PII-FREE OPEN SOURCE)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Modular card rendered inside `PassengerCareScreen.kt` giving passengers and caregivers:
 *   1. **Sensory-Safe Comfort Mode**: reduces jarring visual alerts and dims harsh flash cues.
 *   2. **Visual "FIRST -> THEN" Dash Schedule**: predictable two-step visual transition banner
 *      (e.g. `FIRST: Drive  ->  THEN: Home`) that eases transitions during errands and commutes.
 *   3. **6 High-Contrast Tap-to-Speak AAC Tiles**: large 56dp touch targets that immediately
 *      speak clear phrases through Android's audio-ducking TTS engine (`BoltAudioAndVoiceCoach`).
 *   4. **Optional BLE Guardian Proximity Tag Monitor**: matches real BLE scan RSSI against any
 *      user-configured beacon name or MAC prefix (zero hardcoded personal tags).
 *   5. **ESP32-S3 Lost-Key Loaner Mode & 2-Cycle Blizzard Defrost**: direct buttons calling the
 *      hardened `/api/loaner-unlock` and `/api/blizzard-cycle` endpoints on your T-SIM7670G-S3!
 */
@Composable
fun SensoryAacAndGuardianCard(
    viewModel: OverBoltViewModel,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val bleDevices by viewModel.discoveredBleDevices.collectAsStateWithLifecycle()

    val scheduleOptions = remember { listOf("Drive", "School", "Therapy", "Store", "Park", "Snack", "Home") }
    val aacTiles = remember {
        listOf(
            "Need a Break" to "I need a quiet break please.",
            "Too Loud" to "The music or cabin is too loud right now.",
            "Hungry / Snack" to "I am hungry and would like a snack soon.",
            "Bathroom" to "I need to stop for the bathroom.",
            "Music Please" to "Can we turn on calm music please?",
            "All Done" to "I am all done and ready for the next step."
        )
    }

    var tagFilterDraft by remember(settings.guardianTagFilterName) {
        mutableStateOf(settings.guardianTagFilterName)
    }
    var lastSeenGuardianMs by remember(settings.guardianTagFilterName) {
        mutableStateOf<Long?>(null)
    }
    LaunchedEffect(bleDevices, settings.guardianTagFilterName) {
        val filter = settings.guardianTagFilterName.trim()
        if (filter.isNotBlank()) {
            val matched = bleDevices.any {
                it.name.contains(filter, ignoreCase = true) || it.address.contains(filter, ignoreCase = true)
            }
            if (matched) {
                lastSeenGuardianMs = System.currentTimeMillis()
            }
        }
    }
    val guardianStatus = remember(bleDevices, settings.guardianTagFilterName, lastSeenGuardianMs) {
        OverBoltDriverSafetyAndCareEngine.evaluateGuardianTag(
            discoveredDevices = bleDevices,
            configuredTagFilter = settings.guardianTagFilterName,
            lastSeenEpochMs = lastSeenGuardianMs
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. SENSORY-SAFE COMFORT MODE + VISUAL "FIRST -> THEN" AAC BOARD
        Surface(
            shape = MaterialTheme.shapes.large,
            color = SlateCockpit,
            border = BorderStroke(
                1.5.dp,
                if (settings.sensorySafeComfortMode) RegenEmerald else BoltElectricCyan.copy(alpha = 0.6f)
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
                            text = "SENSORY-SAFE COMFORT & AAC BOARD",
                            style = MaterialTheme.typography.titleMedium,
                            color = RegenEmerald
                        )
                        Text(
                            text = if (settings.sensorySafeComfortMode)
                                "Calm low-stimulation cabin mode ACTIVE • Predictable visual cues enabled"
                            else
                                "Tap-to-Speak nonverbal AAC tiles + Visual First -> Then transition strip",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextSecondary
                        )
                    }
                    Switch(
                        checked = settings.sensorySafeComfortMode,
                        onCheckedChange = { enabled ->
                            viewModel.updateSettings { it.copy(sensorySafeComfortMode = enabled) }
                            viewModel.postStatus(
                                if (enabled) "Sensory-Safe Comfort Mode enabled." else "Sensory-Safe Comfort Mode off."
                            )
                        },
                        modifier = Modifier.testTag("sensory_safe_mode_switch")
                    )
                }

                // Visual FIRST -> THEN Transition Banner
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = ElevatedGunmetal,
                    border = BorderStroke(1.dp, BoltElectricCyan.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("FIRST", style = MaterialTheme.typography.labelSmall, color = CockpitTextDim)
                                Text(
                                    text = settings.aacFirstItem.uppercase(),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = BoltElectricCyan
                                )
                            }
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Then", tint = RegenEmerald)
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("THEN", style = MaterialTheme.typography.labelSmall, color = CockpitTextDim)
                                Text(
                                    text = settings.aacThenItem.uppercase(),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = RegenEmerald
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val nextIdx = (scheduleOptions.indexOf(settings.aacFirstItem) + 1) % scheduleOptions.size
                                    viewModel.updateSettings { it.copy(aacFirstItem = scheduleOptions[nextIdx]) }
                                },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("aac_cycle_first_btn")
                            ) {
                                Text("Change FIRST", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    val nextIdx = (scheduleOptions.indexOf(settings.aacThenItem) + 1) % scheduleOptions.size
                                    viewModel.updateSettings { it.copy(aacThenItem = scheduleOptions[nextIdx]) }
                                },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("aac_cycle_then_btn")
                            ) {
                                Text("Change THEN", maxLines = 1)
                            }
                        }
                    }
                }

                // 6 Large High-Contrast Tap-to-Speak AAC Communication Tiles (2 columns x 3 rows)
                Text("TAP TO SPEAK OVER CAR SPEAKERS (TTS)", style = MaterialTheme.typography.labelMedium, color = CockpitTextSecondary)
                aacTiles.chunked(2).forEachIndexed { rowIdx, pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEachIndexed { colIdx, (label, spoken) ->
                            FilledTonalButton(
                                onClick = { viewModel.speakAacPhrase(spoken) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(56.dp)
                                    .testTag("aac_tile_${rowIdx}_${colIdx}")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = label,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(label, maxLines = 1, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        // 2. OPTIONAL BLE GUARDIAN PROXIMITY TAG MONITOR
        Surface(
            shape = MaterialTheme.shapes.large,
            color = SlateCockpit,
            border = BorderStroke(
                1.dp,
                when (guardianStatus.state) {
                    "SAFE_IN_RANGE" -> RegenEmerald
                    "WEAK_SIGNAL" -> ThermalAmber
                    "OUT_OF_RANGE_ALERT" -> FaultCrimson
                    else -> HairlineSlateBorder
                }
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
                        Text("BLE GUARDIAN PROXIMITY TAG", style = MaterialTheme.typography.labelLarge, color = BoltElectricCyan)
                        Text(
                            text = "${guardianStatus.state.replace("_", " ")} • ${guardianStatus.matchedLabel}",
                            style = MaterialTheme.typography.titleSmall,
                            color = when (guardianStatus.state) {
                                "SAFE_IN_RANGE" -> RegenEmerald
                                "WEAK_SIGNAL" -> ThermalAmber
                                "OUT_OF_RANGE_ALERT" -> FaultCrimson
                                else -> CockpitTextPrimary
                            }
                        )
                    }
                    Icon(Icons.Default.BluetoothSearching, contentDescription = "BLE Guardian", tint = BoltElectricCyan)
                }

                Text(guardianStatus.summary, style = MaterialTheme.typography.bodySmall, color = CockpitTextSecondary)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = tagFilterDraft,
                        onValueChange = { tagFilterDraft = it },
                        label = { Text("Beacon Name or MAC Substring") },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f).testTag("ble_guardian_filter_input")
                    )
                    Button(
                        onClick = {
                            viewModel.updateSettings { it.copy(guardianTagFilterName = tagFilterDraft.trim()) }
                            viewModel.startVgateScan()
                            viewModel.postStatus("Saved BLE Guardian tag filter & scanning nearby BLE beacons...")
                        },
                        modifier = Modifier.weight(0.8f).height(52.dp).testTag("ble_guardian_save_scan_btn")
                    ) {
                        Text("Scan")
                    }
                }
            }
        }

        // 3. ESP32-S3 T-SIM7670G REMOTE FOB SAFETY ACTIONS (LOANER UNLOCK & 2-CYCLE BLIZZARD)
        Surface(
            shape = MaterialTheme.shapes.large,
            color = SlateCockpit,
            border = BorderStroke(1.dp, ArbitrageGold.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("ESP32-S3 REMOTE FOB SAFETY CONTROLS", style = MaterialTheme.typography.labelLarge, color = ArbitrageGold)
                Text(
                    text = "Hardware-watchdog protected (<=4.5s max CH1 pulse) for HY-M154 optocoupler bridge.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.triggerLostKeyLoanerUnlock() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ArbitrageGold,
                            contentColor = CarbonObsidian
                        ),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("esp32_loaner_unlock_btn")
                    ) {
                        Icon(Icons.Default.Key, contentDescription = "Loaner Unlock", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Loaner Unlock", maxLines = 1, fontWeight = FontWeight.Bold)
                    }
                    FilledTonalButton(
                        onClick = { viewModel.triggerBlizzardTwoCycleDefrost() },
                        modifier = Modifier.weight(1f).height(48.dp).testTag("esp32_blizzard_2cycle_btn")
                    ) {
                        Icon(Icons.Default.AcUnit, contentDescription = "2-Cycle Blizzard", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("2-Cycle Blizzard", maxLines = 1)
                    }
                }
            }
        }
    }
}
